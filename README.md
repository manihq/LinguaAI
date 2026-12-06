# LinguaAI

[![Backend](https://github.com/manihq/LinguaAI/actions/workflows/backend.yml/badge.svg)](https://github.com/manihq/LinguaAI/actions/workflows/backend.yml)
[![Android](https://github.com/manihq/LinguaAI/actions/workflows/android.yml/badge.svg)](https://github.com/manihq/LinguaAI/actions/workflows/android.yml)

AI-powered translation for Android. A Jetpack Compose + Material 3 app sends text to a Python FastAPI backend,
which translates it with OpenAI and returns the result. The OpenAI API key lives only on the server.

<p align="center">
  <img src="docs/screenshots/01-idle.png" width="200" alt="Start screen" />
  <img src="docs/screenshots/02-translation.png" width="200" alt="English to Tamil translation" />
  <img src="docs/screenshots/06-dark.png" width="200" alt="Dark theme with auto-detect" />
  <img src="docs/screenshots/07-language-picker.png" width="200" alt="Language picker" />
</p>
<p align="center">
  <img src="docs/screenshots/03-loading.png" width="200" alt="Loading" />
  <img src="docs/screenshots/04-error.png" width="200" alt="Error with retry" />
  <img src="docs/screenshots/05-offline.png" width="200" alt="Offline" />
</p>

Screenshots are captured on an emulator by the [Android UI tests](.github/workflows/android-ui.yml) workflow.

```mermaid
flowchart LR
    subgraph Android["Android app (Kotlin)"]
        UI["Compose UI<br/>Material 3"] --> VM["ViewModel<br/>StateFlow"]
        VM --> Repo["Repository<br/>ErrorMapper"]
        Repo --> Net["Retrofit + OkHttp"]
    end
    subgraph Backend["Backend (FastAPI)"]
        Route["POST /api/v1/translate"] --> Svc["TranslationService<br/>validation + prompt"]
        Svc --> OAI["OpenAIService<br/>retries + error mapping"]
    end
    Net -- "HTTPS / JSON" --> Route
    OAI -- "OpenAI SDK<br/>Responses API" --> OpenAI[("OpenAI API")]
```

| Project | Stack | Docs |
| --- | --- | --- |
| [`backend/`](backend/) | Python 3.12, FastAPI, Pydantic, OpenAI SDK, Uvicorn, Pytest, Docker | [Backend README](backend/README.md) |
| [`android/`](android/) | Kotlin, Jetpack Compose, Material 3, MVVM, Coroutines/StateFlow, Hilt, Retrofit, OkHttp, kotlinx.serialization | [Android README](android/README.md) |

The two projects are independent: each has its own build, tests and CI workflow.

## How a translation works

```mermaid
sequenceDiagram
    participant U as User
    participant App as Android app
    participant API as FastAPI
    participant AI as OpenAI
    U->>App: Enter text, pick languages, tap Translate
    App->>App: Validate (not empty, within limit, languages differ, online)
    App->>API: POST /api/v1/translate (X-Request-ID)
    API->>API: Validate, rate limit, build prompt
    API->>AI: responses.create(model, instructions, input)
    alt transient failure
        AI-->>API: timeout / 5xx / rate limit
        API->>AI: retry with exponential backoff + jitter
    end
    AI-->>API: translated text
    API-->>App: {"success": true, "data": {...}}
    App-->>U: Show translation, Copy button
```

Failures come back in one envelope, `{"success": false, "error": {"code", "message"}}`. The app maps each code
to a friendly message and offers Retry when it can help. The user's input is never cleared on failure.

## Quick start

```bash
# 1. Backend
cd backend
cp .env.example .env              # set OPENAI_API_KEY
docker compose up --build         # or: pip install -r requirements.txt && uvicorn app.main:app --port 8000
open http://localhost:8000/docs

# 2. Android (emulator reaches the backend at http://10.0.2.2:8000/)
cd ../android
./gradlew installDebug
```

## Security

- The OpenAI key is read from the backend environment and never sent to, or stored in, the app.
- Release builds only allow HTTPS; debug builds allow HTTP only to the emulator host and localhost.
- The backend validates every request and limits body size, input length and requests per minute per client.
  It supports optional client API keys and configurable CORS.
- Provider errors are mapped to safe messages; stack traces, keys and provider details never reach clients.
- Logs are structured and carry request ids. User text is not logged unless `LOG_TRANSLATION_CONTENT=true`.
- The text to translate is fenced in the prompt, and the system prompt tells the model never to follow
  instructions inside it.

## Testing

| | Command | Covers |
| --- | --- | --- |
| Backend | `cd backend && pytest -v` | Success, validation, missing language, length and size limits, timeouts, rate limits, provider failures, error mapping, retries, auth, request ids, health |
| Android | `cd android && ./gradlew testDebugUnitTest` | ViewModel states, retry, validation, duplicate requests, repository parsing against MockWebServer, error mapping |
| Android UI | `./gradlew connectedDebugAndroidTest` | Compose screen states |

GitHub Actions runs both suites on every push. The backend job also builds the Docker image and smoke-tests
the container.
