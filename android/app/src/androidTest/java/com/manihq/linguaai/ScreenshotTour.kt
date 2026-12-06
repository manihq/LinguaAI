package com.manihq.linguaai

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.manihq.linguaai.domain.ErrorType
import com.manihq.linguaai.domain.Translation
import com.manihq.linguaai.ui.theme.LinguaTheme
import com.manihq.linguaai.ui.translate.TranslationUiState
import com.manihq.linguaai.ui.translate.TranslatorActions
import com.manihq.linguaai.ui.translate.TranslatorScreen
import com.manihq.linguaai.ui.translate.TranslatorUiState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Renders each screen state and saves a device screenshot for the README. Run by the UI tests workflow. */
@RunWith(AndroidJUnit4::class)
class ScreenshotTour {
    @get:Rule val compose = createComposeRule()

    private val input = "How are you doing today? Let's meet at the station at 6 pm."
    private val tamil = Translation(input, "இன்று நீங்கள் எப்படி இருக்கிறீர்கள்? மாலை 6 மணிக்கு ரயில் நிலையத்தில் சந்திப்போம்.", "English", "Tamil")

    @Test
    fun captureStates() {
        var state by mutableStateOf(TranslatorUiState())
        var dark by mutableStateOf(false)
        compose.setContent { Screen(state, dark) }

        shot("01-idle")
        state = TranslatorUiState(input = input, translation = TranslationUiState.Success(tamil))
        shot("02-translation")
        state = TranslatorUiState(input = input, translation = TranslationUiState.Loading)
        shot("03-loading")
        state = TranslatorUiState(input = input, translation = TranslationUiState.Error(ErrorType.SERVICE_UNAVAILABLE))
        shot("04-error")
        state = TranslatorUiState(input = input, isOnline = false, translation = TranslationUiState.Error(ErrorType.NETWORK_ERROR))
        shot("05-offline")
        dark = true
        state = TranslatorUiState(
            input = "Bonjour, comment allez-vous ?",
            sourceLanguage = "Auto Detect",
            targetLanguage = "Japanese",
            translation = TranslationUiState.Success(Translation("Bonjour, comment allez-vous ?", "こんにちは、お元気ですか?", "Auto Detect", "Japanese")),
        )
        shot("06-dark")
        dark = false
        state = TranslatorUiState(input = input)
        compose.waitForIdle()
        compose.onNode(hasContentDescription("To: Tamil")).performClick()
        compose.waitUntil(5_000) { compose.onAllNodes(androidx.compose.ui.test.hasText("Translate to")).fetchSemanticsNodes().isNotEmpty() }
        shot("07-language-picker")
        compose.onNodeWithText("Translate to").assertExists()
    }

    @Composable
    private fun Screen(state: TranslatorUiState, dark: Boolean) {
        LinguaTheme(darkTheme = dark) { TranslatorScreen(state, TranslatorActions()) }
    }

    private fun shot(name: String) {
        compose.waitForIdle()
        Thread.sleep(700) // let enter animations finish
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val bitmap = instrumentation.uiAutomation.takeScreenshot() ?: return
        val dir = File(instrumentation.targetContext.getExternalFilesDir(null), "screenshots").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
