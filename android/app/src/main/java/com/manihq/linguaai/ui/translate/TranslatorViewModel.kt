package com.manihq.linguaai.ui.translate

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manihq.linguaai.data.network.NetworkMonitor
import com.manihq.linguaai.data.repository.TranslationRepository
import com.manihq.linguaai.domain.ErrorType
import com.manihq.linguaai.domain.Languages
import com.manihq.linguaai.domain.Translation
import com.manihq.linguaai.domain.TranslationResult
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** State of the current translation request. */
sealed interface TranslationUiState {
    data object Idle : TranslationUiState
    data object Loading : TranslationUiState
    data class Success(val translation: Translation) : TranslationUiState
    data class Error(val type: ErrorType, val retryAfterSeconds: Int? = null) : TranslationUiState
}

data class TranslatorUiState(
    val input: String = "",
    val sourceLanguage: String = Languages.DEFAULT_SOURCE,
    val targetLanguage: String = Languages.DEFAULT_TARGET,
    val translation: TranslationUiState = TranslationUiState.Idle,
    val isOnline: Boolean = true,
    val maxChars: Int = Languages.MAX_INPUT_CHARS,
) {
    val charCount: Int get() = input.length
    val isOverLimit: Boolean get() = charCount > maxChars
    val isLoading: Boolean get() = translation is TranslationUiState.Loading
    val canTranslate: Boolean get() = input.isNotBlank() && !isOverLimit && !isLoading
    val canSwap: Boolean get() = sourceLanguage != Languages.AUTO_DETECT && !isLoading
}

sealed interface TranslatorEvent {
    data object Copied : TranslatorEvent
}

@HiltViewModel
class TranslatorViewModel @Inject constructor(
    private val repository: TranslationRepository,
    private val networkMonitor: NetworkMonitor,
    private val savedState: SavedStateHandle,
) : ViewModel() {

    // Input and language choices survive configuration changes and process death.
    private val _state = MutableStateFlow(
        TranslatorUiState(
            input = savedState[KEY_INPUT] ?: "",
            sourceLanguage = savedState[KEY_SOURCE] ?: Languages.DEFAULT_SOURCE,
            targetLanguage = savedState[KEY_TARGET] ?: Languages.DEFAULT_TARGET,
        ),
    )
    val state: StateFlow<TranslatorUiState> = _state.asStateFlow()

    private val _events = Channel<TranslatorEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    private var translateJob: Job? = null

    init {
        viewModelScope.launch {
            networkMonitor.isOnline.collect { online -> _state.update { it.copy(isOnline = online) } }
        }
    }

    fun onInputChange(text: String) {
        savedState[KEY_INPUT] = text
        _state.update { current ->
            // Clear input-related validation errors as soon as the user edits.
            val translation = when (val t = current.translation) {
                is TranslationUiState.Error -> if (t.type.retryable) t else TranslationUiState.Idle
                else -> t
            }
            current.copy(input = text, translation = translation)
        }
    }

    fun onSourceLanguageChange(language: String) {
        savedState[KEY_SOURCE] = language
        _state.update { it.copy(sourceLanguage = language, translation = it.translation.clearedValidation()) }
    }

    fun onTargetLanguageChange(language: String) {
        savedState[KEY_TARGET] = language
        _state.update { it.copy(targetLanguage = language, translation = it.translation.clearedValidation()) }
    }

    /** Swaps languages; a finished translation becomes the new input, like a two-way conversation. */
    fun swapLanguages() {
        val current = _state.value
        if (!current.canSwap) return
        val newInput = (current.translation as? TranslationUiState.Success)?.translation?.translatedText ?: current.input
        savedState[KEY_SOURCE] = current.targetLanguage
        savedState[KEY_TARGET] = current.sourceLanguage
        savedState[KEY_INPUT] = newInput
        _state.update {
            it.copy(
                sourceLanguage = current.targetLanguage,
                targetLanguage = current.sourceLanguage,
                input = newInput,
                translation = TranslationUiState.Idle,
            )
        }
    }

    fun clear() {
        translateJob?.cancel()
        savedState[KEY_INPUT] = ""
        _state.update { it.copy(input = "", translation = TranslationUiState.Idle) }
    }

    fun translate() {
        val current = _state.value
        // A request is already running: ignore repeated taps.
        if (current.isLoading) return

        validate(current)?.let { error ->
            _state.update { it.copy(translation = TranslationUiState.Error(error)) }
            return
        }
        // Same text and languages as the translation already on screen: no need to call the API again.
        val shown = (current.translation as? TranslationUiState.Success)?.translation
        if (shown != null && shown.originalText == current.input && shown.targetLanguage == current.targetLanguage &&
            requestedSourceMatches(shown.sourceLanguage, current.sourceLanguage)
        ) {
            return
        }
        if (!networkMonitor.isOnlineNow()) {
            _state.update { it.copy(translation = TranslationUiState.Error(ErrorType.NETWORK_ERROR)) }
            return
        }

        _state.update { it.copy(translation = TranslationUiState.Loading) }
        translateJob = viewModelScope.launch {
            val result = repository.translate(current.input, current.sourceLanguage, current.targetLanguage)
            _state.update {
                it.copy(
                    translation = when (result) {
                        is TranslationResult.Success -> TranslationUiState.Success(result.translation)
                        is TranslationResult.Failure -> TranslationUiState.Error(result.type, result.retryAfterSeconds)
                    },
                )
            }
        }
    }

    /** Re-sends the request after a failure. The input was never cleared, so this uses the same text. */
    fun retry() {
        if (_state.value.translation is TranslationUiState.Error) translate()
    }

    /** Stops a running request (the coroutine cancellation also cancels the HTTP call). */
    fun cancel() {
        if (translateJob?.isActive == true) {
            translateJob?.cancel()
            _state.update { it.copy(translation = TranslationUiState.Idle) }
        }
    }

    fun onCopied() {
        _events.trySend(TranslatorEvent.Copied)
    }

    private fun validate(state: TranslatorUiState): ErrorType? = when {
        state.input.isBlank() -> ErrorType.VALIDATION_ERROR
        state.isOverLimit -> ErrorType.INPUT_TOO_LONG
        state.sourceLanguage == state.targetLanguage -> ErrorType.SAME_LANGUAGES
        else -> null
    }

    private fun requestedSourceMatches(returned: String, requested: String) =
        returned.equals(requested, ignoreCase = true)

    private fun TranslationUiState.clearedValidation() =
        if (this is TranslationUiState.Error && !type.retryable) TranslationUiState.Idle else this

    private companion object {
        const val KEY_INPUT = "input"
        const val KEY_SOURCE = "source"
        const val KEY_TARGET = "target"
    }
}
