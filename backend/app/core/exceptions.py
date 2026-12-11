"""Application errors. Each carries a stable code, an HTTP status and a message that is safe to show users."""

from enum import StrEnum


class ErrorCode(StrEnum):
    VALIDATION_ERROR = "VALIDATION_ERROR"
    INPUT_TOO_LONG = "INPUT_TOO_LONG"
    REQUEST_TOO_LARGE = "REQUEST_TOO_LARGE"
    UNAUTHORIZED = "UNAUTHORIZED"
    NOT_FOUND = "NOT_FOUND"
    RATE_LIMIT_EXCEEDED = "RATE_LIMIT_EXCEEDED"
    TRANSLATION_TIMEOUT = "TRANSLATION_TIMEOUT"
    SERVICE_UNAVAILABLE = "SERVICE_UNAVAILABLE"
    INVALID_API_CONFIGURATION = "INVALID_API_CONFIGURATION"
    TRANSLATION_FAILED = "TRANSLATION_FAILED"
    UNSUPPORTED_IMAGE_TYPE = "UNSUPPORTED_IMAGE_TYPE"
    IMAGE_TOO_LARGE = "IMAGE_TOO_LARGE"
    NO_TEXT_IN_IMAGE = "NO_TEXT_IN_IMAGE"
    INTERNAL_ERROR = "INTERNAL_ERROR"


class AppError(Exception):
    code: ErrorCode = ErrorCode.INTERNAL_ERROR
    status_code: int = 500
    message: str = "Something went wrong. Please try again."
    # Whether retrying the same request later can succeed.
    retryable: bool = False

    def __init__(self, message: str | None = None, details: object | None = None) -> None:
        super().__init__(message or self.message)
        if message:
            self.message = message
        self.details = details


class ValidationAppError(AppError):
    code = ErrorCode.VALIDATION_ERROR
    status_code = 422
    message = "Please check your request and try again."


class InputTooLongError(AppError):
    code = ErrorCode.INPUT_TOO_LONG
    status_code = 422
    message = "The text is too long to translate. Please shorten it and try again."


class RequestTooLargeError(AppError):
    code = ErrorCode.REQUEST_TOO_LARGE
    status_code = 413
    message = "The request is too large."


class UnauthorizedError(AppError):
    code = ErrorCode.UNAUTHORIZED
    status_code = 401
    message = "A valid API key is required."


class NotFoundError(AppError):
    code = ErrorCode.NOT_FOUND
    status_code = 404
    message = "The requested resource was not found."


class RateLimitError(AppError):
    code = ErrorCode.RATE_LIMIT_EXCEEDED
    status_code = 429
    message = "Too many requests. Please try again shortly."
    retryable = True

    def __init__(self, retry_after_seconds: int | None = None, message: str | None = None) -> None:
        super().__init__(message)
        self.retry_after_seconds = retry_after_seconds


class TranslationTimeoutError(AppError):
    code = ErrorCode.TRANSLATION_TIMEOUT
    status_code = 504
    message = "Translation is taking too long. Please try again."
    retryable = True


class ServiceUnavailableError(AppError):
    code = ErrorCode.SERVICE_UNAVAILABLE
    status_code = 503
    message = "Translation service is temporarily unavailable. Please try again later."
    retryable = True


class InvalidConfigurationError(AppError):
    code = ErrorCode.INVALID_API_CONFIGURATION
    status_code = 500
    message = "The translation service is not configured correctly."


class TranslationFailedError(AppError):
    code = ErrorCode.TRANSLATION_FAILED
    status_code = 502
    message = "We couldn't translate your text. Please try again."
    retryable = True


class UnsupportedImageTypeError(AppError):
    code = ErrorCode.UNSUPPORTED_IMAGE_TYPE
    status_code = 415
    message = "This image format isn't supported. Please use a PNG, JPEG, WEBP or GIF image."


class ImageTooLargeError(AppError):
    code = ErrorCode.IMAGE_TOO_LARGE
    status_code = 413
    message = "The image is too large. Please choose a smaller image."


class NoTextInImageError(AppError):
    code = ErrorCode.NO_TEXT_IN_IMAGE
    status_code = 422
    message = "We couldn't find any text in this image."
