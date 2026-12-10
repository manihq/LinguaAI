"""OpenAI service tests with a mocked SDK client: request shape, retries and error mapping."""

import asyncio
from types import SimpleNamespace

import httpx
import openai
import pytest

from app.core.exceptions import (
    InputTooLongError,
    InvalidConfigurationError,
    RateLimitError,
    ServiceUnavailableError,
    TranslationFailedError,
    TranslationTimeoutError,
)
from app.services.openai_service import OpenAIService, RetryPolicy, is_transient, map_openai_error
from tests.conftest import make_settings

REQUEST = httpx.Request("POST", "https://api.openai.com/v1/responses")


def status_error(cls, status: int, code: str | None = None, message: str = "provider says no", headers=None):
    body = {"error": {"message": message, "code": code}} if code else None
    return cls(message, response=httpx.Response(status, request=REQUEST, headers=headers or {}), body=body)


class FakeResponses:
    def __init__(self, outcomes):
        self.outcomes = list(outcomes)
        self.calls: list[dict] = []

    async def create(self, **kwargs):
        self.calls.append(kwargs)
        outcome = self.outcomes.pop(0)
        if isinstance(outcome, Exception):
            raise outcome
        return outcome


def make_service(outcomes, **settings_overrides):
    responses = FakeResponses(outcomes)
    sleeps: list[float] = []

    async def fake_sleep(seconds: float) -> None:
        sleeps.append(seconds)

    service = OpenAIService(make_settings(**settings_overrides), client=SimpleNamespace(responses=responses), sleep=fake_sleep)
    return service, responses, sleeps


def ok(text: str = "Bonjour"):
    return SimpleNamespace(output_text=text, status="completed")


def run(coro):
    return asyncio.run(coro)


def test_sends_configured_model_tokens_and_temperature():
    service, responses, _ = make_service([ok("  Hola  ")], openai_model="my-model", openai_max_output_tokens=321, openai_temperature=0.3)
    assert run(service.generate("SYSTEM", "INPUT")) == "Hola"
    call = responses.calls[0]
    assert call == {"model": "my-model", "instructions": "SYSTEM", "input": "INPUT", "max_output_tokens": 321, "temperature": 0.3}


def test_retries_transient_errors_with_backoff_then_succeeds():
    service, responses, sleeps = make_service(
        [openai.APITimeoutError(request=REQUEST), status_error(openai.InternalServerError, 500), ok()], openai_max_retries=2
    )
    assert run(service.generate("s", "i")) == "Bonjour"
    assert len(responses.calls) == 3
    assert len(sleeps) == 2


def test_gives_up_after_max_retries():
    service, responses, sleeps = make_service([openai.APITimeoutError(request=REQUEST)] * 3, openai_max_retries=2)
    with pytest.raises(TranslationTimeoutError):
        run(service.generate("s", "i"))
    assert len(responses.calls) == 3
    assert len(sleeps) == 2


def test_does_not_retry_authentication_errors():
    service, responses, sleeps = make_service([status_error(openai.AuthenticationError, 401)], openai_max_retries=2)
    with pytest.raises(InvalidConfigurationError):
        run(service.generate("s", "i"))
    assert len(responses.calls) == 1 and sleeps == []


def test_insufficient_quota_is_not_retried_and_maps_to_unavailable():
    service, responses, _ = make_service([status_error(openai.RateLimitError, 429, code="insufficient_quota")], openai_max_retries=2)
    with pytest.raises(ServiceUnavailableError):
        run(service.generate("s", "i"))
    assert len(responses.calls) == 1


def test_rate_limit_is_retried_then_reported_with_retry_after():
    error = status_error(openai.RateLimitError, 429, code="rate_limit_exceeded", headers={"retry-after": "12"})
    service, responses, _ = make_service([error, error], openai_max_retries=1)
    with pytest.raises(RateLimitError) as raised:
        run(service.generate("s", "i"))
    assert raised.value.retry_after_seconds == 12
    assert len(responses.calls) == 2


def test_retries_without_temperature_when_model_rejects_it():
    rejection = status_error(openai.BadRequestError, 400, code="unsupported_parameter", message="Unsupported parameter: 'temperature'")
    service, responses, _ = make_service([rejection, ok(), ok()])
    assert run(service.generate("s", "i")) == "Bonjour"
    assert "temperature" in responses.calls[0] and "temperature" not in responses.calls[1]
    run(service.generate("s", "i"))
    assert "temperature" not in responses.calls[2], "remembered for later requests"


def test_empty_output_is_a_translation_failure():
    service, _, _ = make_service([ok("   ")])
    with pytest.raises(TranslationFailedError):
        run(service.generate("s", "i"))


def test_incomplete_response_without_text_means_input_too_long():
    service, _, _ = make_service([SimpleNamespace(output_text="", status="incomplete")])
    with pytest.raises(InputTooLongError):
        run(service.generate("s", "i"))


def test_missing_api_key_is_a_configuration_error():
    service = OpenAIService(make_settings(openai_api_key=""))
    with pytest.raises(InvalidConfigurationError):
        run(service.generate("s", "i"))


@pytest.mark.parametrize(
    ("error", "expected"),
    [
        (openai.APITimeoutError(request=REQUEST), TranslationTimeoutError),
        (openai.APIConnectionError(request=REQUEST), ServiceUnavailableError),
        (status_error(openai.AuthenticationError, 401), InvalidConfigurationError),
        (status_error(openai.PermissionDeniedError, 403), InvalidConfigurationError),
        (status_error(openai.NotFoundError, 404, code="model_not_found"), InvalidConfigurationError),
        (status_error(openai.BadRequestError, 400, code="context_length_exceeded"), InputTooLongError),
        (status_error(openai.BadRequestError, 400, code="invalid_value"), TranslationFailedError),
        (status_error(openai.RateLimitError, 429, code="rate_limit_exceeded"), RateLimitError),
        (status_error(openai.RateLimitError, 429, code="insufficient_quota"), ServiceUnavailableError),
        (status_error(openai.InternalServerError, 503), ServiceUnavailableError),
        (ValueError("unexpected"), TranslationFailedError),
    ],
)
def test_error_mapping(error, expected):
    mapped = map_openai_error(error)
    assert isinstance(mapped, expected)
    assert "provider says no" not in mapped.message, "provider messages never reach clients"


def test_transient_classification():
    assert is_transient(openai.APITimeoutError(request=REQUEST))
    assert is_transient(status_error(openai.InternalServerError, 502))
    assert not is_transient(status_error(openai.BadRequestError, 400))
    assert not is_transient(status_error(openai.AuthenticationError, 401))


def test_backoff_delay_is_bounded_and_grows():
    policy = RetryPolicy(max_retries=5, base_delay=0.5, max_delay=4)
    for attempt in range(8):
        assert 0 <= policy.delay_for(attempt) <= min(4, 0.5 * 2**attempt)


DATA_URL = "data:image/png;base64,iVBORw0KGgo="


def test_image_request_sends_the_image_and_asks_for_structured_output():
    reply = '{"original_text": "EXIT", "translated_text": "Sortie"}'
    service, responses, _ = make_service([ok(reply)], openai_model="vision-model", openai_image_detail="low")
    assert run(service.generate_from_image("SYSTEM", "INPUT", DATA_URL)) == reply

    call = responses.calls[0]
    assert call["model"] == "vision-model"
    assert call["instructions"] == "SYSTEM"
    assert call["input"] == [
        {
            "role": "user",
            "content": [
                {"type": "input_text", "text": "INPUT"},
                {"type": "input_image", "image_url": DATA_URL, "detail": "low"},
            ],
        }
    ]
    text_format = call["text"]["format"]
    assert text_format["type"] == "json_schema"
    assert text_format["strict"] is True
    assert set(text_format["schema"]["required"]) == {"original_text", "translated_text"}


def test_text_requests_do_not_ask_for_structured_output():
    service, responses, _ = make_service([ok()])
    run(service.generate("s", "i"))
    assert "text" not in responses.calls[0]


def test_image_requests_share_retries_and_error_mapping():
    service, responses, sleeps = make_service(
        [openai.APITimeoutError(request=REQUEST), ok('{"original_text": "a", "translated_text": "b"}')], openai_max_retries=1
    )
    assert run(service.generate_from_image("s", "i", DATA_URL)).startswith("{")
    assert len(responses.calls) == 2
    assert len(sleeps) == 1

    service, _, _ = make_service([status_error(openai.AuthenticationError, 401)])
    with pytest.raises(InvalidConfigurationError):
        run(service.generate_from_image("s", "i", DATA_URL))


def test_image_detail_setting_is_validated():
    with pytest.raises(ValueError):
        make_settings(openai_image_detail="ultra")
