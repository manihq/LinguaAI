package com.manihq.linguaai.data.network

import okhttp3.Interceptor
import okhttp3.Response
import java.util.UUID

/** Adds a correlation id so app requests can be matched with backend logs. */
class RequestIdInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response =
        chain.proceed(chain.request().newBuilder().header("X-Request-ID", UUID.randomUUID().toString().replace("-", "")).build())
}

/** Sends the client API key when one is configured (backend APP_API_KEYS). This is not the OpenAI key. */
class ApiKeyInterceptor(private val apiKey: String) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        if (apiKey.isBlank()) return chain.proceed(chain.request())
        return chain.proceed(chain.request().newBuilder().header("X-API-Key", apiKey).build())
    }
}
