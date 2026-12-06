package com.manihq.linguaai.data.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

// These mirror backend/app/schemas exactly (snake_case on the wire).

@Serializable
data class TranslationRequestDto(
    val text: String,
    @SerialName("source_language") val sourceLanguage: String,
    @SerialName("target_language") val targetLanguage: String,
)

@Serializable
data class TranslationDataDto(
    @SerialName("original_text") val originalText: String,
    @SerialName("translated_text") val translatedText: String,
    @SerialName("source_language") val sourceLanguage: String,
    @SerialName("target_language") val targetLanguage: String,
)

@Serializable
data class ErrorDto(
    val code: String,
    val message: String,
    val details: JsonElement? = null,
)

@Serializable
data class ApiResponseDto<T>(
    val success: Boolean,
    val data: T? = null,
    val error: ErrorDto? = null,
)
