"""Dependency wiring. Tests override these with FastAPI's dependency_overrides."""

from functools import lru_cache

from fastapi import Depends, Request

from app.config import Settings, get_settings
from app.middleware.rate_limit import SlidingWindowRateLimiter, api_key_bucket, client_key
from app.services.openai_service import OpenAIService, TextGenerator
from app.services.translation_service import TranslationService


@lru_cache
def _generator() -> OpenAIService:
    return OpenAIService(get_settings())


def get_text_generator() -> TextGenerator:
    return _generator()


def get_translation_service(
    settings: Settings = Depends(get_settings),
    generator: TextGenerator = Depends(get_text_generator),
) -> TranslationService:
    return TranslationService(settings, generator)


@lru_cache
def get_rate_limiter() -> SlidingWindowRateLimiter:
    return SlidingWindowRateLimiter(get_settings().rate_limit_per_minute)


@lru_cache
def get_key_rate_limiter() -> SlidingWindowRateLimiter:
    return SlidingWindowRateLimiter(get_settings().rate_limit_per_key_per_minute)


async def enforce_rate_limit(
    request: Request,
    settings: Settings = Depends(get_settings),
    limiter: SlidingWindowRateLimiter = Depends(get_rate_limiter),
    key_limiter: SlidingWindowRateLimiter = Depends(get_key_rate_limiter),
) -> None:
    # Per user first, so one heavy user is stopped before they use up the app-wide allowance.
    await limiter.check(client_key(request, settings))
    bucket = api_key_bucket(request, settings)
    if bucket is not None:
        await key_limiter.check(bucket)
