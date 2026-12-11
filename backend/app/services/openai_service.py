"""All OpenAI access lives here: request building, retries and mapping provider errors to safe app errors."""

import asyncio
import logging
import random
from collections.abc import Awaitable, Callable
from dataclasses import dataclass
from typing import Any, Protocol

import openai
from openai import AsyncOpenAI

from app.config import Settings
from app.core.exceptions import (
    AppError,
    InputTooLongError,
    InvalidConfigurationError,
    RateLimitError,
    ServiceUnavailableError,
    TranslationFailedError,
    TranslationTimeoutError,
)

logger = logging.getLogger("app.openai")


class TextGenerator(Protocol):
    """What the translation service needs from a model provider. Lets tests swap in a fake."""

    async def generate(self, instructions: str, user_input: str) -> str: ...

    async def generate_from_image(self, instructions: str, user_input: str, image_data_url: str) -> str:
        """Returns the model's JSON reply matching IMAGE_TRANSLATION_SCHEMA."""
        ...


# Structured output for image translation: the text read from the image and its translation.
IMAGE_TRANSLATION_SCHEMA: dict[str, Any] = {
    "type": "object",
    "properties": {
        "original_text": {"type": "string", "description": "All text in the image, exactly as written, in reading order."},
        "translated_text": {"type": "string", "description": "original_text translated into the target language."},
    },
    "required": ["original_text", "translated_text"],
    "additionalProperties": False,
}


@dataclass(frozen=True)
class RetryPolicy:
    max_retries: int
    base_delay: float = 0.5
    max_delay: float = 8.0

    def delay_for(self, attempt: int) -> float:
        # Exponential backoff with full jitter: random value in [0, min(max, base * 2^attempt)].
        return random.uniform(0, min(self.max_delay, self.base_delay * (2**attempt)))


def _error_code(exc: openai.APIStatusError) -> str | None:
    body = exc.body if isinstance(exc.body, dict) else {}
    error = body.get("error", body) if isinstance(body, dict) else {}
    code = error.get("code") if isinstance(error, dict) else None
    return code or getattr(exc, "code", None)


def map_openai_error(exc: Exception) -> AppError:
    """Translates SDK exceptions into application errors. Provider messages are never passed to clients."""
    if isinstance(exc, openai.APITimeoutError):
        return TranslationTimeoutError()
    if isinstance(exc, openai.APIConnectionError):
        return ServiceUnavailableError()
    if isinstance(exc, openai.AuthenticationError | openai.PermissionDeniedError):
        return InvalidConfigurationError()
    if isinstance(exc, openai.RateLimitError):
        if _error_code(exc) == "insufficient_quota":
            # Our account is out of credit: not something the user can fix by waiting a few seconds.
            return ServiceUnavailableError()
        return RateLimitError(retry_after_seconds=_retry_after(exc))
    if isinstance(exc, openai.NotFoundError):
        # Usually an invalid or unavailable model name in OPENAI_MODEL.
        return InvalidConfigurationError()
    if isinstance(exc, openai.BadRequestError):
        if _error_code(exc) in {"context_length_exceeded", "string_above_max_length"}:
            return InputTooLongError()
        if _error_code(exc) in {"model_not_found", "invalid_model"}:
            return InvalidConfigurationError()
        return TranslationFailedError()
    if isinstance(exc, openai.InternalServerError):
        return ServiceUnavailableError()
    if isinstance(exc, openai.APIStatusError) and exc.status_code >= 500:
        return ServiceUnavailableError()
    return TranslationFailedError()


def _retry_after(exc: openai.APIStatusError) -> int | None:
    try:
        value = exc.response.headers.get("retry-after")
        return max(1, int(float(value))) if value else None
    except (ValueError, AttributeError):
        return None


def is_transient(exc: Exception) -> bool:
    """Only failures that can succeed on retry. Auth, bad requests and quota errors are not retried."""
    if isinstance(exc, openai.APITimeoutError | openai.APIConnectionError | openai.InternalServerError):
        return True
    if isinstance(exc, openai.RateLimitError):
        return _error_code(exc) != "insufficient_quota"
    return isinstance(exc, openai.APIStatusError) and exc.status_code >= 500


class OpenAIService:
    """Calls the Responses API. The SDK's own retries are disabled so this class controls backoff."""

    def __init__(
        self,
        settings: Settings,
        client: Any | None = None,
        sleep: Callable[[float], Awaitable[None]] = asyncio.sleep,
    ) -> None:
        self._settings = settings
        self._retry = RetryPolicy(max_retries=settings.openai_max_retries)
        self._sleep = sleep
        self._send_temperature = True
        if client is not None:
            self._client = client
        elif settings.openai_api_key is not None:
            self._client = AsyncOpenAI(
                api_key=settings.openai_api_key.get_secret_value(),
                base_url=settings.openai_base_url,
                timeout=settings.openai_timeout,
                max_retries=0,
            )
        else:
            self._client = None

    async def generate(self, instructions: str, user_input: str) -> str:
        return await self._generate(instructions, user_input)

    async def generate_from_image(self, instructions: str, user_input: str, image_data_url: str) -> str:
        content = [
            {"type": "input_text", "text": user_input},
            {"type": "input_image", "image_url": image_data_url, "detail": self._settings.openai_image_detail},
        ]
        text_format = {"format": {"type": "json_schema", "name": "image_translation", "strict": True, "schema": IMAGE_TRANSLATION_SCHEMA}}
        return await self._generate(instructions, [{"role": "user", "content": content}], text_format)

    async def _generate(self, instructions: str, user_input: str | list[dict[str, Any]], text_format: dict[str, Any] | None = None) -> str:
        """Sends one request with retries. Shared by text and image translation."""
        if self._client is None:
            raise InvalidConfigurationError()
        attempt = 0
        while True:
            try:
                return await self._request(instructions, user_input, text_format)
            except openai.BadRequestError as exc:
                # Some models (e.g. reasoning models) reject `temperature`. Retry once without it.
                if self._send_temperature and "temperature" in str(exc).lower():
                    logger.warning("model rejected temperature; retrying without it", extra={"model": self._settings.openai_model})
                    self._send_temperature = False
                    continue
                raise map_openai_error(exc) from exc
            except openai.OpenAIError as exc:
                if is_transient(exc) and attempt < self._retry.max_retries:
                    delay = self._retry.delay_for(attempt)
                    attempt += 1
                    logger.warning(
                        "transient OpenAI error; retrying",
                        extra={"attempt": attempt, "delay_seconds": round(delay, 2), "error_type": type(exc).__name__},
                    )
                    await self._sleep(delay)
                    continue
                logger.error("OpenAI request failed", extra={"error_type": type(exc).__name__, "attempts": attempt + 1})
                raise map_openai_error(exc) from exc

    async def _request(self, instructions: str, user_input: str | list[dict[str, Any]], text_format: dict[str, Any] | None = None) -> str:
        params: dict[str, Any] = {
            "model": self._settings.openai_model,
            "instructions": instructions,
            "input": user_input,
            # Responses API token limit parameter.
            "max_output_tokens": self._settings.openai_max_output_tokens,
        }
        if self._send_temperature:
            params["temperature"] = self._settings.openai_temperature
        if text_format is not None:
            params["text"] = text_format
        response = await self._client.responses.create(**params)
        text = (getattr(response, "output_text", None) or "").strip()
        if not text:
            if getattr(response, "status", None) == "incomplete":
                # Ran out of output tokens before producing text.
                raise InputTooLongError()
            raise TranslationFailedError()
        return text
