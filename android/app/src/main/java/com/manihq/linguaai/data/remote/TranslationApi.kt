package com.manihq.linguaai.data.remote

import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.POST

interface TranslationApi {
    @POST("api/v1/translate")
    suspend fun translate(@Body request: TranslationRequestDto): Response<ApiResponseDto<TranslationDataDto>>
}
