package com.manihq.linguaai.data.remote

import okhttp3.MultipartBody
import okhttp3.RequestBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.Part

interface TranslationApi {
    @POST("api/v1/translate")
    suspend fun translate(@Body request: TranslationRequestDto): Response<ApiResponseDto<TranslationDataDto>>

    /** Uploads an image; the backend reads its text and translates it. Same response envelope as [translate]. */
    @Multipart
    @POST("api/v1/translate/image")
    suspend fun translateImage(
        @Part image: MultipartBody.Part,
        @Part("source_language") sourceLanguage: RequestBody,
        @Part("target_language") targetLanguage: RequestBody,
    ): Response<ApiResponseDto<TranslationDataDto>>
}
