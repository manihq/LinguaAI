# LinguaAI Android

Kotlin + Jetpack Compose translation app. It sends text to the LinguaAI backend and shows the AI translation
with loading, success and error states. The app never contains an OpenAI key; it only knows the backend URL.

<p align="center">
  <img src="../docs/screenshots/02-translation.png" width="220" alt="Translation" />
  <img src="../docs/screenshots/06-dark.png" width="220" alt="Dark theme" />
  <img src="../docs/screenshots/04-error.png" width="220" alt="Error" />
</p>

## Features

- Source and target language pickers (searchable bottom sheets, 36 languages + Auto Detect)
- Swap languages: a finished translation becomes the new input
- Multi-line input with character count and limit, clear button
- Translate button with an inline progress state, disabled during requests, with cancel
- Animated result card with selectable text and **Copy translation**
- Inline error card with user-friendly messages and **Retry** for transient failures; input is never lost
- Offline banner, plus a friendly network error without calling the API
- Material 3 with a custom violet/teal brand palette, light and dark themes, edge-to-edge, splash screen
- State survives rotation (ViewModel) and process death (input and languages in `SavedStateHandle`)

## Architecture

```
ui/translate     Compose screens (stateless TranslatorScreen + TranslatorRoute)
     │ StateFlow<TranslatorUiState>, one-off events
     ▼
TranslatorViewModel   validation, duplicate-request guard, cancel, retry
     │
     ▼
TranslationRepository  maps responses/exceptions to TranslationResult via ErrorMapper
     │
     ▼
TranslationApi (Retrofit + kotlinx.serialization)  ──▶  OkHttp (timeouts, request id, API key)
```

| Layer | Files |
| --- | --- |
| UI | `ui/translate/TranslatorScreen.kt`, `LanguagePicker.kt`, `ErrorMessages.kt`, `ui/theme/Theme.kt` |
| ViewModel | `ui/translate/TranslatorViewModel.kt` with sealed `TranslationUiState` (Idle, Loading, Success, Error) |
| Repository | `data/repository/TranslationRepository.kt` |
| Network | `data/remote/TranslationApi.kt`, `data/network/Interceptors.kt`, `di/AppModules.kt` |
| Models | `data/remote/Dtos.kt` (wire format, matches the backend), `domain/` (app models) |
| Errors | `data/remote/ErrorMapper.kt` (backend codes, HTTP statuses, exceptions → `ErrorType`) |

### Translating images

Tap the photo button on the input card to pick an image with the system photo picker (no storage permission).
The image replaces the text field; Translate uploads it to `POST /api/v1/translate/image`, and the result card
shows the text found in the image above its translation. Before upload, `data/image/AndroidImageReader` decodes
the photo at most 2048 px on its long edge (without loading the full-resolution bitmap) and re-encodes it as
JPEG under 4 MB. That keeps uploads small, applies the EXIF rotation, strips location metadata and converts
HEIC photos. Decoding runs on `Dispatchers.IO` and encoding on `Dispatchers.Default`.

Dependency injection uses Hilt. Requests run on `Dispatchers.IO`; cancelling the ViewModel job (Cancel button,
leaving the screen) cancels the HTTP call.

### Error messages

| Backend code / failure | Shown to the user |
| --- | --- |
| No connection | Please check your internet connection. |
| `VALIDATION_ERROR` | Please enter some text to translate. |
| `RATE_LIMIT_EXCEEDED` | Too many requests. Please try again shortly. |
| `TRANSLATION_TIMEOUT` | Translation is taking too long. Please try again. |
| `SERVICE_UNAVAILABLE` | Translation service is temporarily unavailable. |
| `INVALID_API_CONFIGURATION` | Translation service configuration error. |
| `TRANSLATION_FAILED` | Unable to translate your text. Please try again. |
| `UNSUPPORTED_IMAGE_TYPE` | This image format isn't supported. Please choose a photo or screenshot. |
| `IMAGE_TOO_LARGE` | The image is too large. Please choose a smaller one. |
| `NO_TEXT_IN_IMAGE` | We couldn't find any text in this image. |
| Image can't be opened on the device | Couldn't open this image. Please pick it again. |
| anything else | Something went wrong. Please try again. |

## Configuration

Set in `android/local.properties` (git-ignored) or as environment variables:

```properties
# Debug default is http://10.0.2.2:8000/ (your computer, seen from the emulator)
LINGUAAI_API_BASE_URL=http://10.0.2.2:8000/
# Only if the backend sets APP_API_KEYS. This is a client key, not the OpenAI key.
LINGUAAI_API_KEY=
# Optional timeouts (seconds). Read timeout must exceed the backend's OpenAI timeout x retries.
LINGUAAI_CONNECT_TIMEOUT=15
LINGUAAI_READ_TIMEOUT=90
```

Release builds require an `https://` base URL (the build fails otherwise) and block cleartext traffic. Debug
builds allow HTTP only to `10.0.2.2`, `localhost` and `127.0.0.1`.

## Run locally

1. Start the backend (see [`../backend/README.md`](../backend/README.md)): `uvicorn app.main:app --host 0.0.0.0 --port 8000`.
2. Open the `android/` folder in Android Studio (Ladybug or newer, JDK 17).
3. Run the `app` configuration on an emulator. On a physical device, set `LINGUAAI_API_BASE_URL` to your
   computer's LAN address (and add it to `src/debug/res/xml/network_security_config.xml`) or to an HTTPS URL.

Command line:

```bash
cd android
./gradlew installDebug
```

## Tests

```bash
./gradlew testDebugUnitTest            # ViewModel, repository (MockWebServer), error mapper
./gradlew connectedDebugAndroidTest    # Compose UI tests (device or emulator)
```

- `TranslatorViewModelTest`: loading → success, error with input preserved, retry, empty/too-long/same-language
  validation, duplicate tap guard, skipping unchanged requests, offline, cancel, swap, clear, SavedStateHandle
  restore, retry-after.
- `TranslationRepositoryTest`: request JSON format, success parsing, every backend error code, `Retry-After`,
  non-JSON error pages, malformed bodies, dropped connections, timeouts.
- `ErrorMapperTest`: codes, HTTP fallbacks, exceptions, retryability.

## Release build

```bash
LINGUAAI_API_BASE_URL=https://translate-api.example.com/ ./gradlew assembleRelease
```

R8 minification and resource shrinking are enabled. Configure your own signing config before publishing; the
project signs release builds with the debug key only so CI can build them.
