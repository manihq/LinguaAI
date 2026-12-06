package com.manihq.linguaai

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manihq.linguaai.domain.ErrorType
import com.manihq.linguaai.domain.Translation
import com.manihq.linguaai.ui.theme.LinguaTheme
import com.manihq.linguaai.ui.translate.TranslationUiState
import com.manihq.linguaai.ui.translate.TranslatorActions
import com.manihq.linguaai.ui.translate.TranslatorScreen
import com.manihq.linguaai.ui.translate.TranslatorUiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TranslatorScreenTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun translateButtonDisabledForEmptyInputAndShowsCount() {
        compose.setContent { LinguaTheme { TranslatorScreen(TranslatorUiState(), TranslatorActions()) } }
        compose.onNodeWithTag("translate").assertIsNotEnabled()
        compose.onNodeWithText("0 / 5,000").assertIsDisplayed()
    }

    @Test
    fun successShowsTranslationAndCopyButton() {
        var copied = 0
        val translation = Translation("How are you?", "நீங்கள் எப்படி இருக்கிறீர்கள்?", "English", "Tamil")
        compose.setContent {
            LinguaTheme {
                TranslatorScreen(
                    TranslatorUiState(input = "How are you?", translation = TranslationUiState.Success(translation)),
                    TranslatorActions(onCopied = { copied++ }),
                )
            }
        }
        compose.onNodeWithText("நீங்கள் எப்படி இருக்கிறீர்கள்?").assertIsDisplayed()
        compose.onNodeWithTag("copy").performClick()
        assertEquals(1, copied)
        compose.onNodeWithTag("translate").assertIsEnabled()
    }

    @Test
    fun retryableErrorShowsRetry() {
        var retries = 0
        compose.setContent {
            LinguaTheme {
                TranslatorScreen(
                    TranslatorUiState(input = "Hi", translation = TranslationUiState.Error(ErrorType.SERVICE_UNAVAILABLE)),
                    TranslatorActions(onRetry = { retries++ }),
                )
            }
        }
        compose.onNodeWithText("Translation service is temporarily unavailable.").assertIsDisplayed()
        compose.onNodeWithTag("retry").performClick()
        assertEquals(1, retries)
    }
}
