package com.manihq.linguaai.ui.translate

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.GTranslate
import androidx.compose.material.icons.outlined.Photo
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manihq.linguaai.R
import com.manihq.linguaai.data.image.decodeScaled
import com.manihq.linguaai.domain.ErrorType
import com.manihq.linguaai.domain.Languages
import com.manihq.linguaai.domain.Translation
import com.manihq.linguaai.ui.theme.InputTextStyle
import com.manihq.linguaai.ui.theme.LinguaTheme
import com.manihq.linguaai.ui.theme.TranslationTextStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.NumberFormat

@Composable
fun TranslatorRoute(viewModel: TranslatorViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    // System photo picker: no storage permission needed, and the app only sees the one photo picked.
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri?.let { viewModel.onImageSelected(it.toString()) }
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                TranslatorEvent.Copied -> snackbar.showSnackbar(context.getString(R.string.copied))
            }
        }
    }

    TranslatorScreen(
        state = state,
        snackbar = snackbar,
        actions = TranslatorActions(
            onInputChange = viewModel::onInputChange,
            onSourceChange = viewModel::onSourceLanguageChange,
            onTargetChange = viewModel::onTargetLanguageChange,
            onSwap = viewModel::swapLanguages,
            onClear = viewModel::clear,
            onTranslate = viewModel::translate,
            onRetry = viewModel::retry,
            onCancel = viewModel::cancel,
            onCopied = viewModel::onCopied,
            onAddImage = { pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            onRemoveImage = viewModel::removeImage,
        ),
    )
}

data class TranslatorActions(
    val onInputChange: (String) -> Unit = {},
    val onSourceChange: (String) -> Unit = {},
    val onTargetChange: (String) -> Unit = {},
    val onSwap: () -> Unit = {},
    val onClear: () -> Unit = {},
    val onTranslate: () -> Unit = {},
    val onRetry: () -> Unit = {},
    val onCancel: () -> Unit = {},
    val onCopied: () -> Unit = {},
    val onAddImage: () -> Unit = {},
    val onRemoveImage: () -> Unit = {},
)

private enum class Picker { SOURCE, TARGET }

@Composable
fun TranslatorScreen(state: TranslatorUiState, actions: TranslatorActions, snackbar: SnackbarHostState = remember { SnackbarHostState() }) {
    var picker by rememberSaveable { mutableStateOf<Picker?>(null) }
    val scheme = MaterialTheme.colorScheme

    Scaffold(
        containerColor = scheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(shape = CircleShape, color = scheme.primary, modifier = Modifier.size(32.dp)) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Outlined.GTranslate, contentDescription = null, tint = scheme.onPrimary, modifier = Modifier.size(18.dp))
                            }
                        }
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge)
                            Text(stringResource(R.string.app_tagline), style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
                        }
                    }
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = Color.Transparent),
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(0f to scheme.primaryContainer.copy(alpha = 0.55f), 0.45f to scheme.background)),
        ) {
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                OfflineBanner(visible = !state.isOnline)
                LanguageBar(state, onSourceClick = { picker = Picker.SOURCE }, onTargetClick = { picker = Picker.TARGET }, onSwap = actions.onSwap)
                InputCard(state, actions)
                TranslateButton(state, actions)
                ResultSection(state, actions)
                Text(
                    stringResource(R.string.powered_by),
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
        }
    }

    when (picker) {
        Picker.SOURCE -> LanguagePickerSheet(
            title = stringResource(R.string.choose_source_language),
            languages = Languages.sources,
            selected = state.sourceLanguage,
            onSelect = { actions.onSourceChange(it); picker = null },
            onDismiss = { picker = null },
        )
        Picker.TARGET -> LanguagePickerSheet(
            title = stringResource(R.string.choose_target_language),
            languages = Languages.targets,
            selected = state.targetLanguage,
            onSelect = { actions.onTargetChange(it); picker = null },
            onDismiss = { picker = null },
        )
        null -> Unit
    }
}

@Composable
private fun OfflineBanner(visible: Boolean) {
    AnimatedVisibility(visible, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
        Surface(
            color = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
            shape = MaterialTheme.shapes.small,
            modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        ) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.WifiOff, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(12.dp))
                Text(stringResource(R.string.offline_banner), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun LanguageBar(state: TranslatorUiState, onSourceClick: () -> Unit, onTargetClick: () -> Unit, onSwap: () -> Unit) {
    var swapTurns by remember { mutableStateOf(0) }
    val rotation by animateFloatAsState(targetValue = swapTurns * 180f, animationSpec = tween(350), label = "swapRotation")

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        shape = MaterialTheme.shapes.large,
    ) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            LanguageButton(stringResource(R.string.from), state.sourceLanguage, enabled = !state.isLoading, onClick = onSourceClick, modifier = Modifier.weight(1f))
            FilledTonalIconButton(
                onClick = { swapTurns++; onSwap() },
                enabled = state.canSwap,
                modifier = Modifier.padding(horizontal = 6.dp).testTag("swap"),
            ) {
                Icon(Icons.Outlined.SwapHoriz, contentDescription = stringResource(R.string.swap_languages), modifier = Modifier.rotate(rotation))
            }
            LanguageButton(stringResource(R.string.to), state.targetLanguage, enabled = !state.isLoading, onClick = onTargetClick, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun InputCard(state: TranslatorUiState, actions: TranslatorActions) {
    val scheme = MaterialTheme.colorScheme
    Card(
        colors = CardDefaults.cardColors(containerColor = scheme.surfaceContainerLowest),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        shape = MaterialTheme.shapes.large,
    ) {
        Column(Modifier.padding(top = 12.dp, bottom = 8.dp)) {
            Row(Modifier.padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                LanguagePill(state.sourceLanguage, scheme.secondaryContainer, scheme.onSecondaryContainer)
                Spacer(Modifier.weight(1f))
                AnimatedVisibility(!state.isImageMode, enter = fadeIn(), exit = fadeOut()) {
                    IconButton(onClick = actions.onAddImage, enabled = !state.isLoading, modifier = Modifier.testTag("addImage")) {
                        Icon(Icons.Outlined.AddPhotoAlternate, contentDescription = stringResource(R.string.add_image))
                    }
                }
                AnimatedVisibility(state.input.isNotEmpty() && !state.isImageMode, enter = fadeIn(), exit = fadeOut()) {
                    IconButton(onClick = actions.onClear, enabled = !state.isLoading) {
                        Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.clear_input))
                    }
                }
            }
            val image = state.image
            if (image != null) {
                ImageInput(image, targetLanguage = state.targetLanguage, enabled = !state.isLoading, onRemove = actions.onRemoveImage)
            } else {
                TextInput(state, actions)
            }
        }
    }
}

@Composable
private fun ColumnScope.TextInput(state: TranslatorUiState, actions: TranslatorActions) {
    val scheme = MaterialTheme.colorScheme
    val format = remember { NumberFormat.getIntegerInstance() }
    TextField(
        value = state.input,
        onValueChange = actions.onInputChange,
        modifier = Modifier.fillMaxWidth().heightIn(min = 160.dp).testTag("input"),
        textStyle = InputTextStyle.copy(color = scheme.onSurface),
        placeholder = { Text(stringResource(R.string.input_placeholder), style = InputTextStyle, color = scheme.onSurfaceVariant.copy(alpha = 0.7f)) },
        isError = state.isOverLimit,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Color.Transparent,
            unfocusedContainerColor = Color.Transparent,
            errorContainerColor = Color.Transparent,
            disabledContainerColor = Color.Transparent,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            errorIndicatorColor = Color.Transparent,
        ),
        minLines = 5,
    )
    Text(
        text = stringResource(R.string.char_count, format.format(state.charCount), format.format(state.maxChars)),
        style = MaterialTheme.typography.labelMedium,
        color = if (state.isOverLimit) scheme.error else scheme.onSurfaceVariant,
        modifier = Modifier.align(Alignment.End).padding(horizontal = 20.dp).testTag("charCount"),
    )
}

@Composable
private fun TranslateButton(state: TranslatorUiState, actions: TranslatorActions) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        Button(
            onClick = actions.onTranslate,
            enabled = state.canTranslate,
            modifier = Modifier.fillMaxWidth().height(56.dp).testTag("translate"),
            shape = MaterialTheme.shapes.large,
        ) {
            if (state.isLoading) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                Spacer(Modifier.width(12.dp))
                Text(stringResource(if (state.isImageMode) R.string.translating_image else R.string.translating))
            } else {
                Icon(Icons.Outlined.Translate, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text(stringResource(R.string.translate), style = MaterialTheme.typography.titleMedium)
            }
        }
        AnimatedVisibility(state.isLoading) {
            TextButton(onClick = actions.onCancel) { Text(stringResource(R.string.cancel)) }
        }
    }
}

@Composable
private fun ResultSection(state: TranslatorUiState, actions: TranslatorActions) {
    AnimatedContent(
        targetState = state.translation,
        transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(150)) },
        contentKey = { it::class },
        label = "result",
    ) { translation ->
        when (translation) {
            TranslationUiState.Idle -> PlaceholderCard()
            TranslationUiState.Loading -> LoadingCard(state.targetLanguage)
            is TranslationUiState.Success -> ResultCard(
                translation.translation,
                isStale = state.isResultStale,
                fromImage = translation.image != null,
                staleMessage = if (translation.image != null || state.isImageMode) R.string.translation_stale_image else R.string.translation_stale,
                onCopied = actions.onCopied,
            )
            is TranslationUiState.Error -> ErrorCard(translation, onRetry = actions.onRetry)
        }
    }
}

@Composable
private fun PlaceholderCard() {
    val scheme = MaterialTheme.colorScheme
    Surface(shape = MaterialTheme.shapes.large, color = scheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Surface(shape = CircleShape, color = scheme.primaryContainer, modifier = Modifier.size(56.dp)) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Translate, contentDescription = null, tint = scheme.onPrimaryContainer)
                }
            }
            Spacer(Modifier.height(14.dp))
            Text(stringResource(R.string.result_placeholder_title), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(R.string.result_placeholder_body),
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
    }
}

@Composable
private fun LoadingCard(targetLanguage: String) {
    val transition = rememberInfiniteTransition(label = "shimmer")
    val alpha by transition.animateFloat(0.35f, 0.9f, infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "alpha")
    val scheme = MaterialTheme.colorScheme
    Card(
        colors = CardDefaults.cardColors(containerColor = scheme.surfaceContainerLowest),
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().testTag("loading"),
    ) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            LanguagePill(targetLanguage, scheme.primaryContainer, scheme.onPrimaryContainer)
            listOf(1f, 0.85f, 0.6f).forEach { fraction ->
                Box(
                    Modifier
                        .fillMaxWidth(fraction)
                        .height(18.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .alpha(alpha)
                        .background(scheme.surfaceContainerHighest),
                )
            }
        }
    }
}

@Composable
private fun ResultCard(translation: Translation, isStale: Boolean, fromImage: Boolean, staleMessage: Int, onCopied: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val clipboard = LocalClipboardManager.current
    Card(
        colors = CardDefaults.cardColors(containerColor = scheme.surfaceContainerLowest),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().testTag("result"),
    ) {
        Box(Modifier.fillMaxWidth().height(4.dp).background(Brush.horizontalGradient(listOf(scheme.primary, scheme.secondary))))
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (translation.sourceLanguage == Languages.AUTO_DETECT) {
                    Text(stringResource(R.string.detected_source), style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
                } else {
                    Text(translation.sourceLanguage, style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
                }
                Icon(
                    Icons.AutoMirrored.Outlined.ArrowForward,
                    contentDescription = null,
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 6.dp).size(14.dp),
                )
                LanguagePill(translation.targetLanguage, scheme.primaryContainer, scheme.onPrimaryContainer)
            }
            Spacer(Modifier.height(14.dp))
            if (fromImage) {
                Text(stringResource(R.string.text_in_image), style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
                Spacer(Modifier.height(4.dp))
                SelectionContainer {
                    Text(
                        translation.originalText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.testTag("imageText"),
                    )
                }
                HorizontalDivider(Modifier.padding(vertical = 12.dp))
            }
            SelectionContainer {
                Text(
                    translation.translatedText,
                    style = TranslationTextStyle,
                    color = scheme.onSurface,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }.alpha(if (isStale) 0.6f else 1f),
                )
            }
            if (isStale) {
                Spacer(Modifier.height(8.dp))
                Text(stringResource(staleMessage), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(16.dp))
            FilledTonalButton(
                onClick = {
                    clipboard.setText(AnnotatedString(translation.translatedText))
                    onCopied()
                },
                modifier = Modifier.testTag("copy"),
            ) {
                Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.copy_translation))
            }
        }
    }
}

@Composable
private fun ErrorCard(error: TranslationUiState.Error, onRetry: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Card(
        colors = CardDefaults.cardColors(containerColor = scheme.errorContainer, contentColor = scheme.onErrorContainer),
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().testTag("error").semantics { liveRegion = LiveRegionMode.Assertive },
    ) {
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.Top) {
            Icon(Icons.Outlined.ErrorOutline, contentDescription = null)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(error.type.messageRes()), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.semantics { heading() })
                error.retryAfterSeconds?.let {
                    Spacer(Modifier.height(4.dp))
                    Text(stringResource(R.string.retry_after, it), style = MaterialTheme.typography.bodySmall)
                }
                if (error.type.retryable) {
                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(onClick = onRetry, modifier = Modifier.testTag("retry")) {
                        Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.retry))
                    }
                }
            }
        }
    }
}

/** The picked photo, shown instead of the text field. The preview is decoded small, off the main thread. */
@Composable
private fun ImageInput(uri: String, targetLanguage: String, enabled: Boolean, onRemove: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val maxPx = with(LocalDensity.current) { 360.dp.roundToPx() }
    val preview by produceState<ImageBitmap?>(initialValue = null, uri) { value = loadPreview(context, uri, maxPx) }

    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 160.dp, max = 280.dp)
                .clip(MaterialTheme.shapes.medium)
                .background(scheme.surfaceContainerHigh)
                .testTag("imagePreview"),
            contentAlignment = Alignment.Center,
        ) {
            val bitmap = preview
            if (bitmap != null) {
                Image(
                    bitmap,
                    contentDescription = stringResource(R.string.selected_image),
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth().heightIn(max = 280.dp),
                )
            } else {
                Icon(Icons.Outlined.Photo, contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(40.dp))
            }
            FilledTonalIconButton(
                onClick = onRemove,
                enabled = enabled,
                modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).testTag("removeImage"),
            ) {
                Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.remove_image))
            }
        }
        Text(
            stringResource(R.string.image_hint, targetLanguage),
            style = MaterialTheme.typography.labelMedium,
            color = scheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp, start = 4.dp),
        )
    }
}

private suspend fun loadPreview(context: Context, uri: String, maxPx: Int): ImageBitmap? = withContext(Dispatchers.IO) {
    runCatching { decodeScaled(context, android.net.Uri.parse(uri), maxPx).asImageBitmap() }.getOrNull()
}

@Composable
private fun LanguagePill(language: String, container: Color, content: Color) {
    Surface(shape = CircleShape, color = container, contentColor = content) {
        Text(language, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
    }
}

@Preview(showBackground = true)
@Composable
private fun TranslatorSuccessPreview() {
    LinguaTheme {
        TranslatorScreen(
            state = TranslatorUiState(
                input = "How are you doing today?",
                translation = TranslationUiState.Success(Translation("How are you doing today?", "இன்று நீங்கள் எப்படி இருக்கிறீர்கள்?", "English", "Tamil")),
            ),
            actions = TranslatorActions(),
        )
    }
}

@Preview(showBackground = true, uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun TranslatorErrorDarkPreview() {
    LinguaTheme(darkTheme = true) {
        TranslatorScreen(
            state = TranslatorUiState(input = "Hello", translation = TranslationUiState.Error(ErrorType.SERVICE_UNAVAILABLE)),
            actions = TranslatorActions(),
        )
    }
}
