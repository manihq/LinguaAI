package com.manihq.linguaai

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.manihq.linguaai.data.image.ImageReadException
import com.manihq.linguaai.data.image.ImageReader
import com.manihq.linguaai.data.image.PreparedImage
import com.manihq.linguaai.data.network.NetworkMonitor
import com.manihq.linguaai.data.repository.TranslationRepository
import com.manihq.linguaai.domain.ErrorType
import com.manihq.linguaai.domain.Languages
import com.manihq.linguaai.domain.Translation
import com.manihq.linguaai.domain.TranslationResult
import com.manihq.linguaai.ui.translate.TranslationUiState
import com.manihq.linguaai.ui.translate.TranslatorEvent
import com.manihq.linguaai.ui.translate.TranslatorViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

private class FakeRepository : TranslationRepository {
    val calls = mutableListOf<Triple<String, String, String>>()
    val imageCalls = mutableListOf<Triple<PreparedImage, String, String>>()
    var next: CompletableDeferred<TranslationResult> = CompletableDeferred()

    override suspend fun translate(text: String, sourceLanguage: String, targetLanguage: String): TranslationResult {
        calls += Triple(text, sourceLanguage, targetLanguage)
        return next.await()
    }

    override suspend fun translateImage(image: PreparedImage, sourceLanguage: String, targetLanguage: String): TranslationResult {
        imageCalls += Triple(image, sourceLanguage, targetLanguage)
        return next.await()
    }

    fun respond(result: TranslationResult) {
        next.complete(result)
    }
}

private class FakeImageReader : ImageReader {
    val reads = mutableListOf<String>()
    var failWith: ImageReadException? = null

    override suspend fun read(uri: String): PreparedImage {
        reads += uri
        failWith?.let { throw it }
        return PreparedImage(uri.toByteArray(), "image/jpeg")
    }
}

private class FakeNetwork(online: Boolean = true) : NetworkMonitor {
    val flow = MutableStateFlow(online)
    override val isOnline = flow
    override fun isOnlineNow() = flow.value
}

class TranslatorViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private val repository = FakeRepository()
    private val network = FakeNetwork()
    private val imageReader = FakeImageReader()
    private val tamil = Translation("How are you?", "நீங்கள் எப்படி இருக்கிறீர்கள்?", "English", "Tamil")

    private fun viewModel(saved: SavedStateHandle = SavedStateHandle()) = TranslatorViewModel(repository, network, imageReader, saved)

    @Test
    fun `starts idle with default languages`() = runTest {
        val vm = viewModel()
        val state = vm.state.value
        assertEquals(TranslationUiState.Idle, state.translation)
        assertEquals(Languages.DEFAULT_SOURCE, state.sourceLanguage)
        assertEquals(Languages.DEFAULT_TARGET, state.targetLanguage)
        assertFalse(state.canTranslate)
    }

    @Test
    fun `translate moves through loading to success`() = runTest {
        val vm = viewModel()
        vm.onInputChange("How are you?")
        vm.translate()
        assertEquals(TranslationUiState.Loading, vm.state.value.translation)
        assertFalse("button disabled while loading", vm.state.value.canTranslate)

        runCurrent()
        repository.respond(TranslationResult.Success(tamil))
        advanceUntilIdle()

        assertEquals(TranslationUiState.Success(tamil), vm.state.value.translation)
        assertEquals(listOf(Triple("How are you?", "English", "Tamil")), repository.calls)
    }

    @Test
    fun `error keeps the input and retry sends the same request`() = runTest {
        val vm = viewModel()
        vm.onInputChange("How are you?")
        vm.translate()
        runCurrent()
        repository.respond(TranslationResult.Failure(ErrorType.SERVICE_UNAVAILABLE))
        advanceUntilIdle()

        assertEquals(TranslationUiState.Error(ErrorType.SERVICE_UNAVAILABLE), vm.state.value.translation)
        assertEquals("How are you?", vm.state.value.input)

        repository.next = CompletableDeferred()
        vm.retry()
        runCurrent()
        repository.respond(TranslationResult.Success(tamil))
        advanceUntilIdle()

        assertEquals(TranslationUiState.Success(tamil), vm.state.value.translation)
        assertEquals(2, repository.calls.size)
        assertEquals(repository.calls[0], repository.calls[1])
    }

    @Test
    fun `empty input is a validation error without an API call`() = runTest {
        val vm = viewModel()
        vm.onInputChange("   ")
        vm.translate()
        advanceUntilIdle()
        assertEquals(TranslationUiState.Error(ErrorType.VALIDATION_ERROR), vm.state.value.translation)
        assertTrue(repository.calls.isEmpty())

        vm.onInputChange("Hello")
        assertEquals("editing clears the validation error", TranslationUiState.Idle, vm.state.value.translation)
    }

    @Test
    fun `same source and target languages are rejected`() = runTest {
        val vm = viewModel()
        vm.onInputChange("Hello")
        vm.onTargetLanguageChange("English")
        vm.translate()
        assertEquals(TranslationUiState.Error(ErrorType.SAME_LANGUAGES), vm.state.value.translation)
        assertTrue(repository.calls.isEmpty())
    }

    @Test
    fun `text over the limit is rejected`() = runTest {
        val vm = viewModel()
        vm.onInputChange("a".repeat(Languages.MAX_INPUT_CHARS + 1))
        assertTrue(vm.state.value.isOverLimit)
        vm.translate()
        assertEquals(TranslationUiState.Error(ErrorType.INPUT_TOO_LONG), vm.state.value.translation)
    }

    @Test
    fun `duplicate taps while loading send one request`() = runTest {
        val vm = viewModel()
        vm.onInputChange("How are you?")
        vm.translate()
        vm.translate()
        vm.translate()
        runCurrent()
        assertEquals(1, repository.calls.size)
    }

    @Test
    fun `unchanged request after success does not call the API again`() = runTest {
        val vm = viewModel()
        vm.onInputChange("How are you?")
        vm.translate()
        runCurrent()
        repository.respond(TranslationResult.Success(tamil))
        advanceUntilIdle()

        vm.translate()
        advanceUntilIdle()
        assertEquals(1, repository.calls.size)
    }

    @Test
    fun `offline shows network error without calling the API`() = runTest {
        network.flow.value = false
        val vm = viewModel()
        advanceUntilIdle()
        assertFalse(vm.state.value.isOnline)
        vm.onInputChange("Hello")
        vm.translate()
        assertEquals(TranslationUiState.Error(ErrorType.NETWORK_ERROR), vm.state.value.translation)
        assertTrue(repository.calls.isEmpty())
    }

    @Test
    fun `cancel returns to idle and keeps the input`() = runTest {
        val vm = viewModel()
        vm.onInputChange("Long text")
        vm.translate()
        runCurrent()
        vm.cancel()
        advanceUntilIdle()
        assertEquals(TranslationUiState.Idle, vm.state.value.translation)
        assertEquals("Long text", vm.state.value.input)
    }

    @Test
    fun `swap exchanges languages and moves the translation into the input`() = runTest {
        val vm = viewModel()
        vm.onInputChange("How are you?")
        vm.translate()
        runCurrent()
        repository.respond(TranslationResult.Success(tamil))
        advanceUntilIdle()

        vm.swapLanguages()
        val state = vm.state.value
        assertEquals("Tamil", state.sourceLanguage)
        assertEquals("English", state.targetLanguage)
        assertEquals(tamil.translatedText, state.input)
        assertEquals(TranslationUiState.Idle, state.translation)
    }

    @Test
    fun `swap is disabled for auto detect`() = runTest {
        val vm = viewModel()
        vm.onSourceLanguageChange(Languages.AUTO_DETECT)
        assertFalse(vm.state.value.canSwap)
        vm.swapLanguages()
        assertEquals(Languages.AUTO_DETECT, vm.state.value.sourceLanguage)
    }

    @Test
    fun `clear empties input and result`() = runTest {
        val vm = viewModel()
        vm.onInputChange("Hello")
        vm.clear()
        assertEquals("", vm.state.value.input)
        assertEquals(0, vm.state.value.charCount)
        assertEquals(TranslationUiState.Idle, vm.state.value.translation)
    }

    @Test
    fun `input and languages survive process death through SavedStateHandle`() = runTest {
        val saved = SavedStateHandle()
        viewModel(saved).apply {
            onInputChange("Saved text")
            onSourceLanguageChange("French")
            onTargetLanguageChange("Japanese")
        }
        val restored = viewModel(saved).state.value
        assertEquals("Saved text", restored.input)
        assertEquals("French", restored.sourceLanguage)
        assertEquals("Japanese", restored.targetLanguage)
    }

    @Test
    fun `copy emits a one-off event`() = runTest {
        val vm = viewModel()
        vm.events.test {
            vm.onCopied()
            assertEquals(TranslatorEvent.Copied, awaitItem())
        }
    }

    @Test
    fun `rate limit error exposes retry-after`() = runTest {
        val vm = viewModel()
        vm.onInputChange("Hi there")
        vm.translate()
        runCurrent()
        repository.respond(TranslationResult.Failure(ErrorType.RATE_LIMIT_EXCEEDED, retryAfterSeconds = 12))
        advanceUntilIdle()
        assertEquals(TranslationUiState.Error(ErrorType.RATE_LIMIT_EXCEEDED, 12), vm.state.value.translation)
    }

    // ---- Image translation ----

    private val photo = "content://media/picker/0/photo/1"
    private val exitSign = Translation("EXIT", "வெளியேறு", "English", "Tamil")

    @Test
    fun `a picked image can be translated without any text`() = runTest {
        val vm = viewModel()
        assertFalse(vm.state.value.canTranslate)

        vm.onImageSelected(photo)
        assertTrue(vm.state.value.isImageMode)
        assertTrue(vm.state.value.canTranslate)

        vm.translate()
        assertEquals(TranslationUiState.Loading, vm.state.value.translation)
        runCurrent()
        repository.respond(TranslationResult.Success(exitSign))
        advanceUntilIdle()

        assertEquals(listOf(photo), imageReader.reads)
        val (sent, source, target) = repository.imageCalls.single()
        assertEquals(photo, String(sent.bytes))
        assertEquals("English" to "Tamil", source to target)
        assertTrue("the text endpoint is not used", repository.calls.isEmpty())
        assertEquals(TranslationUiState.Success(exitSign, image = photo), vm.state.value.translation)
        assertFalse(vm.state.value.isResultStale)
    }

    @Test
    fun `an unreadable image is an error and nothing is uploaded`() = runTest {
        imageReader.failWith = ImageReadException("permission revoked")
        val vm = viewModel()
        vm.onImageSelected(photo)
        vm.translate()
        advanceUntilIdle()

        assertEquals(TranslationUiState.Error(ErrorType.IMAGE_UNREADABLE), vm.state.value.translation)
        assertTrue(repository.imageCalls.isEmpty())
    }

    @Test
    fun `image translation still rejects identical languages and offline use`() = runTest {
        val vm = viewModel()
        vm.onImageSelected(photo)
        vm.onTargetLanguageChange("English")
        vm.translate()
        assertEquals(TranslationUiState.Error(ErrorType.SAME_LANGUAGES), vm.state.value.translation)

        vm.onTargetLanguageChange("Tamil")
        network.flow.value = false
        vm.translate()
        advanceUntilIdle()
        assertEquals(TranslationUiState.Error(ErrorType.NETWORK_ERROR), vm.state.value.translation)
        assertTrue(imageReader.reads.isEmpty())
    }

    @Test
    fun `the same image is not sent twice, a new image is`() = runTest {
        val vm = viewModel()
        vm.onImageSelected(photo)
        vm.translate()
        runCurrent()
        repository.respond(TranslationResult.Success(exitSign))
        advanceUntilIdle()

        vm.translate()
        advanceUntilIdle()
        assertEquals(1, repository.imageCalls.size)

        val other = "content://media/picker/0/photo/2"
        vm.onImageSelected(other)
        assertTrue("old result is marked stale", vm.state.value.isResultStale)
        repository.next = kotlinx.coroutines.CompletableDeferred()
        vm.translate()
        runCurrent()
        repository.respond(TranslationResult.Success(exitSign))
        advanceUntilIdle()
        assertEquals(listOf(photo, other), imageReader.reads)
        assertEquals(TranslationUiState.Success(exitSign, image = other), vm.state.value.translation)
    }

    @Test
    fun `removing the image returns to text mode and clears its result but keeps typed text`() = runTest {
        val vm = viewModel()
        vm.onInputChange("Good morning")
        vm.onImageSelected(photo)
        vm.translate()
        runCurrent()
        repository.respond(TranslationResult.Success(exitSign))
        advanceUntilIdle()

        vm.removeImage()
        val state = vm.state.value
        assertFalse(state.isImageMode)
        assertEquals(TranslationUiState.Idle, state.translation)
        assertEquals("Good morning", state.input)
    }

    @Test
    fun `swap after an image translation continues as text`() = runTest {
        val vm = viewModel()
        vm.onImageSelected(photo)
        vm.translate()
        runCurrent()
        repository.respond(TranslationResult.Success(exitSign))
        advanceUntilIdle()

        vm.swapLanguages()
        val state = vm.state.value
        assertEquals(null, state.image)
        assertEquals("வெளியேறு", state.input)
        assertEquals("Tamil" to "English", state.sourceLanguage to state.targetLanguage)
    }

    @Test
    fun `cancelling an image translation keeps the image`() = runTest {
        val vm = viewModel()
        vm.onImageSelected(photo)
        vm.translate()
        runCurrent()
        vm.cancel()
        advanceUntilIdle()

        assertEquals(TranslationUiState.Idle, vm.state.value.translation)
        assertEquals(photo, vm.state.value.image)
    }

    @Test
    fun `picking an image while a request runs is ignored`() = runTest {
        val vm = viewModel()
        vm.onInputChange("Hello")
        vm.translate()
        vm.onImageSelected(photo)
        assertEquals(null, vm.state.value.image)
    }

    @Test
    fun `the picked image survives process death`() = runTest {
        val saved = SavedStateHandle()
        viewModel(saved).onImageSelected(photo)
        assertEquals(photo, viewModel(saved).state.value.image)

        val restored = viewModel(saved)
        restored.clear()
        assertEquals(null, viewModel(saved).state.value.image)
    }
}
