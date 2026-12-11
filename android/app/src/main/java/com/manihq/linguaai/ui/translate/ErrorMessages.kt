package com.manihq.linguaai.ui.translate

import androidx.annotation.StringRes
import com.manihq.linguaai.R
import com.manihq.linguaai.domain.ErrorType

/** User-facing copy for each error type. Raw backend messages are never shown. */
@StringRes
fun ErrorType.messageRes(): Int = when (this) {
    ErrorType.NETWORK_ERROR -> R.string.error_network
    ErrorType.VALIDATION_ERROR -> R.string.error_validation
    ErrorType.SAME_LANGUAGES -> R.string.error_same_languages
    ErrorType.INPUT_TOO_LONG -> R.string.error_input_too_long
    ErrorType.RATE_LIMIT_EXCEEDED -> R.string.error_rate_limit
    ErrorType.TRANSLATION_TIMEOUT -> R.string.error_timeout
    ErrorType.SERVICE_UNAVAILABLE -> R.string.error_unavailable
    ErrorType.INVALID_API_CONFIGURATION -> R.string.error_configuration
    ErrorType.UNAUTHORIZED -> R.string.error_unauthorized
    ErrorType.TRANSLATION_FAILED -> R.string.error_failed
    ErrorType.UNKNOWN_ERROR -> R.string.error_unknown
    ErrorType.UNSUPPORTED_IMAGE -> R.string.error_unsupported_image
    ErrorType.IMAGE_TOO_LARGE -> R.string.error_image_too_large
    ErrorType.NO_TEXT_IN_IMAGE -> R.string.error_no_text_in_image
    ErrorType.IMAGE_UNREADABLE -> R.string.error_image_unreadable
}
