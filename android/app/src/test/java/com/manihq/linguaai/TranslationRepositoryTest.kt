package com.manihq.linguaai

import com.manihq.linguaai.data.remote.ErrorMapper
import com.manihq.linguaai.data.remote.TranslationApi
import com.manihq.linguaai.data.repository.DefaultTranslationRepository
import com.manihq.linguaai.di.NetworkModule
import com.manihq.linguaai.domain.ErrorType
import com.manihq.linguaai.domain.Translation
import com.manihq.linguaai.domain.TranslationResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.concurrent.TimeUnit

class TranslationRepositoryTest {
    private val server = MockWebServer()
    private val json: Json = NetworkModule.provideJson()
    private lateinit var repository: DefaultTranslationRepository

    @Before
    fun setUp() {
        server.start()
        val client = OkHttpClient.Builder().readTimeout(1, TimeUnit.SECONDS).retryOnConnectionFailure(false).build()
        val api = Retrofit.Builder()
            .baseUrl(server.url("/"))
            .client(client)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(TranslationApi::class.java)
        repository = DefaultTranslationRepository(api, json, ErrorMapper(), Dispatchers.IO)
    }

    @After
    fun tearDown() = server.shutdown()

    private fun enqueue(code: Int, body: String, headers: Map<String, String> = emptyMap()) {
        server.enqueue(MockResponse().setResponseCode(code).setBody(body).apply { headers.forEach { (k, v) -> addHeader(k, v) } })
    }

    @Test
    fun `parses a successful response and sends the backend request format`() = runTest {
        enqueue(
            200,
            """{"success":true,"data":{"original_text":"How are you?","translated_text":"நீங்கள் எப்படி இருக்கிறீர்கள்?",
               "source_language":"English","target_language":"Tamil"},"error":null}""",
        )
        val result = repository.translate("How are you?", "English", "Tamil")
        assertEquals(TranslationResult.Success(Translation("How are you?", "நீங்கள் எப்படி இருக்கிறீர்கள்?", "English", "Tamil")), result)

        val request = server.takeRequest()
        assertEquals("/api/v1/translate", request.path)
        assertEquals("POST", request.method)
        val sent = json.parseToJsonElement(request.body.readUtf8()).jsonObject
        assertEquals("How are you?", sent["text"]!!.jsonPrimitive.content)
        assertEquals("English", sent["source_language"]!!.jsonPrimitive.content)
        assertEquals("Tamil", sent["target_language"]!!.jsonPrimitive.content)
    }

    @Test
    fun `maps backend error envelopes to error types`() = runTest {
        val cases = listOf(
            422 to "VALIDATION_ERROR" to ErrorType.VALIDATION_ERROR,
            429 to "RATE_LIMIT_EXCEEDED" to ErrorType.RATE_LIMIT_EXCEEDED,
            504 to "TRANSLATION_TIMEOUT" to ErrorType.TRANSLATION_TIMEOUT,
            503 to "SERVICE_UNAVAILABLE" to ErrorType.SERVICE_UNAVAILABLE,
            500 to "INVALID_API_CONFIGURATION" to ErrorType.INVALID_API_CONFIGURATION,
            502 to "TRANSLATION_FAILED" to ErrorType.TRANSLATION_FAILED,
            401 to "UNAUTHORIZED" to ErrorType.UNAUTHORIZED,
            500 to "INTERNAL_ERROR" to ErrorType.UNKNOWN_ERROR,
        )
        for ((statusAndCode, expected) in cases) {
            val (status, code) = statusAndCode
            enqueue(status, """{"success":false,"data":null,"error":{"code":"$code","message":"raw","details":null}}""")
            assertEquals(code, TranslationResult.Failure(expected), repository.translate("Hi", "English", "Tamil"))
        }
    }

    @Test
    fun `reads retry-after on rate limit`() = runTest {
        enqueue(429, """{"success":false,"data":null,"error":{"code":"RATE_LIMIT_EXCEEDED","message":"x"}}""", mapOf("Retry-After" to "9"))
        assertEquals(TranslationResult.Failure(ErrorType.RATE_LIMIT_EXCEEDED, 9), repository.translate("Hi", "English", "Tamil"))
    }

    @Test
    fun `non-json error bodies fall back to the http status`() = runTest {
        enqueue(503, "<html>Bad gateway</html>")
        assertEquals(TranslationResult.Failure(ErrorType.SERVICE_UNAVAILABLE), repository.translate("Hi", "English", "Tamil"))
    }

    @Test
    fun `validation details with arrays are parsed`() = runTest {
        enqueue(
            422,
            """{"success":false,"data":null,"error":{"code":"VALIDATION_ERROR","message":"x","details":[{"field":"text","message":"Field required"}]}}""",
        )
        assertEquals(TranslationResult.Failure(ErrorType.VALIDATION_ERROR), repository.translate("Hi", "English", "Tamil"))
    }

    @Test
    fun `success without data is a translation failure`() = runTest {
        enqueue(200, """{"success":true,"data":null,"error":null}""")
        assertEquals(TranslationResult.Failure(ErrorType.TRANSLATION_FAILED), repository.translate("Hi", "English", "Tamil"))
    }

    @Test
    fun `malformed success body is an unknown error`() = runTest {
        enqueue(200, """{"unexpected": true""")
        assertEquals(TranslationResult.Failure(ErrorType.UNKNOWN_ERROR), repository.translate("Hi", "English", "Tamil"))
    }

    @Test
    fun `dropped connection is a network error`() = runTest {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
        assertEquals(TranslationResult.Failure(ErrorType.NETWORK_ERROR), repository.translate("Hi", "English", "Tamil"))
    }

    @Test
    fun `slow response is a timeout`() = runTest {
        server.enqueue(MockResponse().setBody("{}").setHeadersDelay(3, TimeUnit.SECONDS))
        assertEquals(TranslationResult.Failure(ErrorType.TRANSLATION_TIMEOUT), repository.translate("Hi", "English", "Tamil"))
    }
}
