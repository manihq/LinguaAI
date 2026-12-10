package com.manihq.linguaai.data.repository

import com.manihq.linguaai.data.image.PreparedImage
import com.manihq.linguaai.data.remote.ApiResponseDto
import com.manihq.linguaai.data.remote.ErrorMapper
import com.manihq.linguaai.data.remote.TranslationApi
import com.manihq.linguaai.data.remote.TranslationDataDto
import com.manihq.linguaai.data.remote.TranslationRequestDto
import com.manihq.linguaai.di.IoDispatcher
import com.manihq.linguaai.domain.ErrorType
import com.manihq.linguaai.domain.Translation
import com.manihq.linguaai.domain.TranslationResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import retrofit2.Response
import javax.inject.Inject
import javax.inject.Singleton

interface TranslationRepository {
    suspend fun translate(text: String, sourceLanguage: String, targetLanguage: String): TranslationResult

    /** Sends [image] to the backend, which reads its text and translates it. */
    suspend fun translateImage(image: PreparedImage, sourceLanguage: String, targetLanguage: String): TranslationResult
}

@Singleton
class DefaultTranslationRepository @Inject constructor(
    private val api: TranslationApi,
    private val json: Json,
    private val errorMapper: ErrorMapper,
    @IoDispatcher private val io: CoroutineDispatcher,
) : TranslationRepository {

    override suspend fun translate(text: String, sourceLanguage: String, targetLanguage: String): TranslationResult =
        withContext(io) {
            try {
                handle(api.translate(TranslationRequestDto(text, sourceLanguage, targetLanguage)))
            } catch (e: CancellationException) {
                throw e // Let coroutine cancellation propagate (e.g. screen closed, new request started).
            } catch (e: Exception) {
                TranslationResult.Failure(errorMapper.fromThrowable(e))
            }
        }

    override suspend fun translateImage(image: PreparedImage, sourceLanguage: String, targetLanguage: String): TranslationResult =
        withContext(io) {
            try {
                val imagePart = MultipartBody.Part.createFormData(
                    "image",
                    image.fileName,
                    image.bytes.toRequestBody(image.mimeType.toMediaType()),
                )
                handle(api.translateImage(imagePart, sourceLanguage.toRequestBody(TEXT), targetLanguage.toRequestBody(TEXT)))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                TranslationResult.Failure(errorMapper.fromThrowable(e))
            }
        }

    private fun handle(response: Response<ApiResponseDto<TranslationDataDto>>): TranslationResult {
        val body = response.body()
        if (response.isSuccessful && body != null) {
            val data = body.data
            return if (body.success && data != null && data.translatedText.isNotBlank()) {
                TranslationResult.Success(data.toDomain())
            } else {
                TranslationResult.Failure(errorMapper.fromCode(body.error?.code, response.code()).orFailed())
            }
        }
        // Error responses carry the same envelope; parse it from the error body.
        val error = response.errorBody()?.use { raw ->
            runCatching { json.decodeFromString<ApiResponseDto<TranslationDataDto>>(raw.string()).error }.getOrNull()
        }
        return TranslationResult.Failure(
            type = errorMapper.fromCode(error?.code, response.code()),
            retryAfterSeconds = response.headers()["Retry-After"]?.toIntOrNull(),
        )
    }

    private fun ErrorType.orFailed() = if (this == ErrorType.UNKNOWN_ERROR) ErrorType.TRANSLATION_FAILED else this

    private fun TranslationDataDto.toDomain() = Translation(originalText, translatedText, sourceLanguage, targetLanguage)

    private companion object {
        val TEXT = "text/plain; charset=utf-8".toMediaType()
    }
}
