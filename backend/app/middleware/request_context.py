"""Correlation ids, body size limits, access logging and API-key auth, as plain ASGI middleware."""

import hmac
import logging
import re
import time
import uuid

from starlette.types import ASGIApp, Message, Receive, Scope, Send

from app.config import Settings
from app.core.error_handlers import error_response
from app.core.exceptions import RequestTooLargeError, UnauthorizedError
from app.core.logging import request_id_var

logger = logging.getLogger("app.access")

_VALID_REQUEST_ID = re.compile(r"^[A-Za-z0-9._-]{1,64}$")
# Paths that never require an API key.
PUBLIC_PATHS = {"/health", "/docs", "/redoc", "/openapi.json", "/docs/oauth2-redirect"}
# The only endpoint that accepts large bodies (image uploads). Everything else keeps MAX_REQUEST_BYTES.
IMAGE_UPLOAD_PATH = "/api/v1/translate/image"
# Room for the multipart boundaries and the language form fields around the image.
MULTIPART_OVERHEAD_BYTES = 16_384


def _header(scope: Scope, name: bytes) -> str | None:
    for key, value in scope.get("headers", []):
        if key == name:
            return value.decode("latin-1")
    return None


class RequestContextMiddleware:
    def __init__(self, app: ASGIApp, settings: Settings) -> None:
        self.app = app
        self.settings = settings

    async def __call__(self, scope: Scope, receive: Receive, send: Send) -> None:
        if scope["type"] != "http":
            await self.app(scope, receive, send)
            return

        incoming = _header(scope, b"x-request-id")
        request_id = incoming if incoming and _VALID_REQUEST_ID.match(incoming) else uuid.uuid4().hex
        token = request_id_var.set(request_id)
        started = time.perf_counter()
        status_holder = {"status": 500}

        async def send_with_id(message: Message) -> None:
            if message["type"] == "http.response.start":
                status_holder["status"] = message["status"]
                headers = [(k, v) for k, v in message.get("headers", []) if k.lower() != b"x-request-id"]
                headers.append((b"x-request-id", request_id.encode()))
                message["headers"] = headers
            await send(message)

        try:
            limit = self._body_limit(scope)
            rejection = self._check_auth(scope) or self._check_declared_size(scope, limit)
            if rejection is not None:
                await rejection(scope, receive, send_with_id)
                return
            await self.app(scope, self._limited_receive(receive, limit), send_with_id)
        except RequestTooLargeError as exc:
            await error_response(exc.status_code, exc.code.value, exc.message)(scope, receive, send_with_id)
        finally:
            logger.info(
                "request",
                extra={
                    "method": scope.get("method"),
                    "path": scope.get("path"),
                    "status": status_holder["status"],
                    "duration_ms": round((time.perf_counter() - started) * 1000),
                },
            )
            request_id_var.reset(token)

    def _check_auth(self, scope: Scope):
        keys = self.settings.api_keys
        if not keys or scope.get("path") in PUBLIC_PATHS or scope.get("method") == "OPTIONS":
            return None
        provided = _header(scope, b"x-api-key") or ""
        # Constant-time comparison against every configured key.
        if any(hmac.compare_digest(provided, key) for key in keys):
            return None
        exc = UnauthorizedError()
        return error_response(exc.status_code, exc.code.value, exc.message)

    def _body_limit(self, scope: Scope) -> int:
        if scope.get("path") == IMAGE_UPLOAD_PATH:
            return self.settings.max_image_bytes + MULTIPART_OVERHEAD_BYTES
        return self.settings.max_request_bytes

    def _check_declared_size(self, scope: Scope, limit: int):
        length = _header(scope, b"content-length")
        if length and length.isdigit() and int(length) > limit:
            exc = RequestTooLargeError()
            return error_response(exc.status_code, exc.code.value, exc.message)
        return None

    def _limited_receive(self, receive: Receive, limit: int) -> Receive:
        # Also enforce the limit while streaming, for chunked bodies without Content-Length.
        received = 0

        async def wrapped() -> Message:
            nonlocal received
            message = await receive()
            if message["type"] == "http.request":
                received += len(message.get("body", b""))
                if received > limit:
                    raise RequestTooLargeError()
            return message

        return wrapped
