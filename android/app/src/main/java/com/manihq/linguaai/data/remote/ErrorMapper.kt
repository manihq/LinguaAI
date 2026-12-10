package com.manihq.linguaai.data.remote

import com.manihq.linguaai.domain.ErrorType
import kotlinx.serialization.SerializationException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import javax.inject.Inject
import javax.inject.Singleton

/** Single place that turns backend codes, HTTP statuses and exceptions into [ErrorType]. */
@Singleton
class ErrorMapper @Inject constructor() {

    fun fromCode(code: String?, httpStatus: Int? = null): ErrorType = when (code) {
        "VALIDATION_ERROR" -> ErrorType.VALIDATION_ERROR
        "INPUT_TOO_LONG", "REQUEST_TOO_LARGE" -> ErrorType.INPUT_TOO_LONG
        "RATE_LIMIT_EXCEEDED" -> ErrorType.RATE_LIMIT_EXCEEDED
        "TRANSLATION_TIMEOUT" -> ErrorType.TRANSLATION_TIMEOUT
        "SERVICE_UNAVAILABLE" -> ErrorType.SERVICE_UNAVAILABLE
        "INVALID_API_CONFIGURATION" -> ErrorType.INVALID_API_CONFIGURATION
        "UNAUTHORIZED" -> ErrorType.UNAUTHORIZED
        "TRANSLATION_FAILED" -> ErrorType.TRANSLATION_FAILED
        "UNSUPPORTED_IMAGE_TYPE" -> ErrorType.UNSUPPORTED_IMAGE
        "IMAGE_TOO_LARGE" -> ErrorType.IMAGE_TOO_LARGE
        "NO_TEXT_IN_IMAGE" -> ErrorType.NO_TEXT_IN_IMAGE
        else -> fromStatus(httpStatus)
    }

    /** Used when the response body isn't our JSON envelope (e.g. a proxy error page). */
    fun fromStatus(httpStatus: Int?): ErrorType = when (httpStatus) {
        401, 403 -> ErrorType.UNAUTHORIZED
        413 -> ErrorType.INPUT_TOO_LONG
        415 -> ErrorType.UNSUPPORTED_IMAGE
        400, 422 -> ErrorType.VALIDATION_ERROR
        429 -> ErrorType.RATE_LIMIT_EXCEEDED
        502 -> ErrorType.TRANSLATION_FAILED
        503 -> ErrorType.SERVICE_UNAVAILABLE
        504, 408 -> ErrorType.TRANSLATION_TIMEOUT
        else -> ErrorType.UNKNOWN_ERROR
    }

    fun fromThrowable(throwable: Throwable): ErrorType = when (throwable) {
        is SocketTimeoutException -> ErrorType.TRANSLATION_TIMEOUT
        is InterruptedIOException -> ErrorType.TRANSLATION_TIMEOUT
        is IOException -> ErrorType.NETWORK_ERROR
        is SerializationException -> ErrorType.UNKNOWN_ERROR
        else -> ErrorType.UNKNOWN_ERROR
    }
}
