"""Centralised exception handling. Every error leaves the API in the same envelope, without internals."""

import logging

from fastapi import FastAPI, Request
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse
from starlette.exceptions import HTTPException as StarletteHTTPException

from app.core.exceptions import AppError, ErrorCode
from app.core.logging import request_id_var
from app.schemas.common import ApiResponse, ErrorBody

logger = logging.getLogger("app.errors")


def error_response(status_code: int, code: str, message: str, details: object | None = None, headers: dict[str, str] | None = None) -> JSONResponse:
    body = ApiResponse[None](success=False, data=None, error=ErrorBody(code=code, message=message, details=details))
    response_headers = {"X-Request-ID": request_id_var.get()}
    if headers:
        response_headers.update(headers)
    return JSONResponse(status_code=status_code, content=body.model_dump(), headers=response_headers)


def _validation_details(exc: RequestValidationError) -> list[dict[str, str]]:
    # Only field locations and messages: pydantic also includes the rejected input, which may be user text.
    return [
        {"field": ".".join(str(part) for part in err.get("loc", ()) if part != "body"), "message": str(err.get("msg", "Invalid value"))}
        for err in exc.errors()
    ]


async def app_error_handler(_: Request, exc: AppError) -> JSONResponse:
    headers = None
    retry_after = getattr(exc, "retry_after_seconds", None)
    if retry_after:
        headers = {"Retry-After": str(retry_after)}
    log = logger.error if exc.status_code >= 500 else logger.info
    log("request failed", extra={"error_code": exc.code.value, "status": exc.status_code})
    return error_response(exc.status_code, exc.code.value, exc.message, exc.details, headers)


async def validation_error_handler(_: Request, exc: RequestValidationError) -> JSONResponse:
    details = _validation_details(exc)
    message = "Please check your request and try again."
    if any(d["field"] == "text" for d in details):
        message = "Please enter some text to translate."
    elif any(d["field"] == "image" for d in details):
        message = "Please choose an image to translate."
    elif any(d["field"].endswith("_language") for d in details):
        message = "Please choose valid source and target languages."
    return error_response(422, ErrorCode.VALIDATION_ERROR.value, message, details)


async def http_error_handler(_: Request, exc: StarletteHTTPException) -> JSONResponse:
    if exc.status_code == 404:
        return error_response(404, ErrorCode.NOT_FOUND.value, "The requested resource was not found.")
    if exc.status_code == 405:
        return error_response(405, ErrorCode.VALIDATION_ERROR.value, "This method is not allowed for this endpoint.")
    code = ErrorCode.INTERNAL_ERROR if exc.status_code >= 500 else ErrorCode.VALIDATION_ERROR
    return error_response(exc.status_code, code.value, "The request could not be processed.")


async def unhandled_error_handler(_: Request, exc: Exception) -> JSONResponse:
    # Full details go to the server log only.
    logger.exception("unhandled error", exc_info=exc)
    return error_response(500, ErrorCode.INTERNAL_ERROR.value, "Something went wrong. Please try again.")


def register_error_handlers(app: FastAPI) -> None:
    app.add_exception_handler(AppError, app_error_handler)  # type: ignore[arg-type]
    app.add_exception_handler(RequestValidationError, validation_error_handler)  # type: ignore[arg-type]
    app.add_exception_handler(StarletteHTTPException, http_error_handler)  # type: ignore[arg-type]
    app.add_exception_handler(Exception, unhandled_error_handler)
