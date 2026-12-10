package com.manihq.linguaai

import com.manihq.linguaai.data.remote.ErrorMapper
import com.manihq.linguaai.domain.ErrorType
import kotlinx.serialization.SerializationException
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class ErrorMapperTest {
    private val mapper = ErrorMapper()

    @Test
    fun `known backend codes map directly`() {
        assertEquals(ErrorType.VALIDATION_ERROR, mapper.fromCode("VALIDATION_ERROR"))
        assertEquals(ErrorType.INPUT_TOO_LONG, mapper.fromCode("INPUT_TOO_LONG"))
        assertEquals(ErrorType.INPUT_TOO_LONG, mapper.fromCode("REQUEST_TOO_LARGE"))
        assertEquals(ErrorType.RATE_LIMIT_EXCEEDED, mapper.fromCode("RATE_LIMIT_EXCEEDED"))
        assertEquals(ErrorType.TRANSLATION_TIMEOUT, mapper.fromCode("TRANSLATION_TIMEOUT"))
        assertEquals(ErrorType.SERVICE_UNAVAILABLE, mapper.fromCode("SERVICE_UNAVAILABLE"))
        assertEquals(ErrorType.INVALID_API_CONFIGURATION, mapper.fromCode("INVALID_API_CONFIGURATION"))
        assertEquals(ErrorType.TRANSLATION_FAILED, mapper.fromCode("TRANSLATION_FAILED"))
        assertEquals(ErrorType.UNSUPPORTED_IMAGE, mapper.fromCode("UNSUPPORTED_IMAGE_TYPE"))
        assertEquals(ErrorType.IMAGE_TOO_LARGE, mapper.fromCode("IMAGE_TOO_LARGE"))
        assertEquals(ErrorType.NO_TEXT_IN_IMAGE, mapper.fromCode("NO_TEXT_IN_IMAGE"))
        assertEquals(ErrorType.UNSUPPORTED_IMAGE, mapper.fromStatus(415))
    }

    @Test
    fun `unknown codes fall back to the http status`() {
        assertEquals(ErrorType.SERVICE_UNAVAILABLE, mapper.fromCode("SOMETHING_NEW", 503))
        assertEquals(ErrorType.TRANSLATION_TIMEOUT, mapper.fromCode(null, 504))
        assertEquals(ErrorType.UNAUTHORIZED, mapper.fromCode(null, 401))
        assertEquals(ErrorType.UNKNOWN_ERROR, mapper.fromCode(null, 418))
    }

    @Test
    fun `exceptions map to network, timeout or unknown`() {
        assertEquals(ErrorType.NETWORK_ERROR, mapper.fromThrowable(UnknownHostException("no dns")))
        assertEquals(ErrorType.NETWORK_ERROR, mapper.fromThrowable(IOException("reset")))
        assertEquals(ErrorType.TRANSLATION_TIMEOUT, mapper.fromThrowable(SocketTimeoutException()))
        assertEquals(ErrorType.UNKNOWN_ERROR, mapper.fromThrowable(SerializationException("bad json")))
        assertEquals(ErrorType.UNKNOWN_ERROR, mapper.fromThrowable(IllegalStateException()))
    }

    @Test
    fun `only transient errors are retryable`() {
        assertEquals(
            setOf(
                ErrorType.NETWORK_ERROR, ErrorType.RATE_LIMIT_EXCEEDED, ErrorType.TRANSLATION_TIMEOUT,
                ErrorType.SERVICE_UNAVAILABLE, ErrorType.TRANSLATION_FAILED, ErrorType.UNKNOWN_ERROR,
            ),
            ErrorType.entries.filter { it.retryable }.toSet(),
        )
    }
}
