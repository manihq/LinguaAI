"""FastAPI application factory."""

import logging

from fastapi import FastAPI
from fastapi.middleware.cors import CORSMiddleware

from app import __version__
from app.api.routes import health, translation
from app.config import Settings, get_settings
from app.core.error_handlers import register_error_handlers
from app.core.logging import configure_logging
from app.middleware.request_context import RequestContextMiddleware

logger = logging.getLogger("app")


def create_app(settings: Settings | None = None) -> FastAPI:
    settings = settings or get_settings()
    configure_logging(settings.log_level)

    app = FastAPI(
        title=settings.app_name,
        version=__version__,
        description="Translates text and the text in images with OpenAI for the LinguaAI Android app. The OpenAI key stays on the server.",
        docs_url="/docs",
        redoc_url="/redoc",
    )
    register_error_handlers(app)
    app.include_router(health.router)
    app.include_router(translation.router)

    if settings.cors_origin_list:
        app.add_middleware(
            CORSMiddleware,
            allow_origins=settings.cors_origin_list,
            allow_methods=["GET", "POST", "OPTIONS"],
            allow_headers=["Content-Type", "X-API-Key", "X-Request-ID"],
            expose_headers=["X-Request-ID", "Retry-After"],
        )
    # Added last so it runs first: every response, including errors, gets a request id.
    app.add_middleware(RequestContextMiddleware, settings=settings)

    if not settings.openai_configured:
        logger.warning("OPENAI_API_KEY is not set; /api/v1/translate will return INVALID_API_CONFIGURATION")
    if not settings.api_keys and settings.environment == "production":
        logger.warning("APP_API_KEYS is empty in production; the API is open to anyone who can reach it")
    return app


app = create_app()
