package com.manihq.linguaai.domain

data class Translation(
    val originalText: String,
    val translatedText: String,
    val sourceLanguage: String,
    val targetLanguage: String,
)

/** App-level error categories. Backend error codes and transport failures are mapped onto these. */
enum class ErrorType(val retryable: Boolean) {
    NETWORK_ERROR(true),
    VALIDATION_ERROR(false),
    SAME_LANGUAGES(false),
    INPUT_TOO_LONG(false),
    RATE_LIMIT_EXCEEDED(true),
    TRANSLATION_TIMEOUT(true),
    SERVICE_UNAVAILABLE(true),
    INVALID_API_CONFIGURATION(false),
    UNAUTHORIZED(false),
    TRANSLATION_FAILED(true),
    UNKNOWN_ERROR(true),

    // Image translation
    UNSUPPORTED_IMAGE(false),
    IMAGE_TOO_LARGE(false),
    NO_TEXT_IN_IMAGE(false),
    /** The picked image couldn't be opened or decoded on the device. */
    IMAGE_UNREADABLE(false),
}

sealed interface TranslationResult {
    data class Success(val translation: Translation) : TranslationResult
    data class Failure(val type: ErrorType, val retryAfterSeconds: Int? = null) : TranslationResult
}
