import json

import pytest
from fastapi.testclient import TestClient

from app.api.dependencies import get_key_rate_limiter, get_rate_limiter, get_text_generator
from app.config import Settings, get_settings
from app.main import create_app
from app.middleware.rate_limit import SlidingWindowRateLimiter


class FakeGenerator:
    """Stands in for OpenAI. Returns `reply`, or raises `error` when set."""

    def __init__(self, reply: str = "நீங்கள் எப்படி இருக்கிறீர்கள்?") -> None:
        self.reply = reply
        self.image_reply = json.dumps({"original_text": "EXIT", "translated_text": "வெளியேறு"}, ensure_ascii=False)
        self.error: Exception | None = None
        self.calls: list[tuple[str, str]] = []
        self.image_calls: list[tuple[str, str, str]] = []

    async def generate(self, instructions: str, user_input: str) -> str:
        self.calls.append((instructions, user_input))
        if self.error is not None:
            raise self.error
        return self.reply

    async def generate_from_image(self, instructions: str, user_input: str, image_data_url: str) -> str:
        self.image_calls.append((instructions, user_input, image_data_url))
        if self.error is not None:
            raise self.error
        return self.image_reply


def make_settings(**overrides) -> Settings:
    values = {"openai_api_key": "sk-test-not-real", "rate_limit_per_minute": 0, "max_input_chars": 200, "max_request_bytes": 4096}
    values.update(overrides)
    return Settings(_env_file=None, **values)


@pytest.fixture
def generator() -> FakeGenerator:
    return FakeGenerator()


@pytest.fixture
def build_client(generator):
    def _build(**overrides) -> TestClient:
        settings = make_settings(**overrides)
        app = create_app(settings)
        app.dependency_overrides[get_settings] = lambda: settings
        app.dependency_overrides[get_text_generator] = lambda: generator
        limiter = SlidingWindowRateLimiter(settings.rate_limit_per_minute)
        app.dependency_overrides[get_rate_limiter] = lambda: limiter
        key_limiter = SlidingWindowRateLimiter(settings.rate_limit_per_key_per_minute)
        app.dependency_overrides[get_key_rate_limiter] = lambda: key_limiter
        return TestClient(app, raise_server_exceptions=False)

    return _build


@pytest.fixture
def client(build_client) -> TestClient:
    return build_client()
