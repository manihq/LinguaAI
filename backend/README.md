# LinguaAI Backend

FastAPI service that translates text with OpenAI for the LinguaAI Android app. The OpenAI API key lives only
here; the app talks to this API over HTTPS and never sees it.

```
Android app ──HTTPS/JSON──▶ FastAPI (/api/v1/translate) ──OpenAI SDK──▶ OpenAI Responses API
```

## Features

- `POST /api/v1/translate`: Pydantic-validated requests, language normalisation, input limits.
- `POST /api/v1/translate/image`: upload a photo or screenshot; the model reads its text and translates it.
- `GET /api/v1/languages`: supported languages and the input size limit.
- `GET /health`: liveness, version and whether OpenAI is configured (never the key).
- Swagger UI at `/docs`, ReDoc at `/redoc`.
- OpenAI calls isolated in `OpenAIService`, using the Responses API with a configurable model, temperature,
  `max_output_tokens`, timeout and retries.
- Retries only transient failures (timeouts, connection errors, 5xx, rate limits), with exponential backoff and
  full jitter. Authentication, bad request and quota errors are never retried.
- Provider errors mapped to safe application errors; no stack traces, keys or provider messages in responses.
- Request correlation ids (`X-Request-ID`), JSON structured logs, and no user text in logs by default.
- Request body size limit, per-client rate limiting, optional API-key auth (`X-API-Key`), configurable CORS.

## Project layout

```
backend/
├── app/
│   ├── main.py                 # App factory, middleware, routers
│   ├── config.py               # Settings from environment + default system prompt
│   ├── api/
│   │   ├── dependencies.py     # DI wiring (overridden in tests)
│   │   └── routes/             # translation.py, health.py
│   ├── schemas/                # Pydantic request/response models and envelope
│   ├── services/
│   │   ├── openai_service.py   # OpenAI client, retries, error mapping
│   │   └── translation_service.py
│   ├── middleware/             # request id / size / auth, rate limiter
│   └── core/                   # exceptions, error handlers, logging, languages
├── tests/                      # pytest with a mocked OpenAI client
├── requirements.txt, requirements-dev.txt, pyproject.toml
├── Dockerfile, docker-compose.yml, .env.example
```

## API

### `POST /api/v1/translate`

```json
{ "text": "How are you?", "source_language": "English", "target_language": "Tamil" }
```

`source_language` may be `"Auto Detect"`. Language names are matched case-insensitively.

```json
{
  "success": true,
  "data": {
    "original_text": "How are you?",
    "translated_text": "நீங்கள் எப்படி இருக்கிறீர்கள்?",
    "source_language": "English",
    "target_language": "Tamil"
  },
  "error": null
}
```

### `POST /api/v1/translate/image`

`multipart/form-data` with an `image` file (PNG, JPEG, WEBP or GIF, up to `MAX_IMAGE_BYTES`) and the
`source_language` / `target_language` form fields. The response is the same as for text, with
`original_text` set to the text found in the image:

```bash
curl -s http://localhost:8000/api/v1/translate/image \
  -F image=@menu.jpg -F source_language="Auto Detect" -F target_language=English
```

```json
{ "success": true, "data": { "original_text": "Soupe du jour", "translated_text": "Soup of the day",
  "source_language": "Auto Detect", "target_language": "English" }, "error": null }
```

- The image type is detected from the file's bytes; the client's `Content-Type` is ignored.
- Only this path accepts large bodies (`MAX_IMAGE_BYTES` plus a little form overhead); every other path keeps
  `MAX_REQUEST_BYTES`, so the bigger limit can't be used to send huge JSON to the text endpoint.
- The model must support image input (the default `gpt-4.1-mini` does). It replies with structured JSON
  (`original_text`, `translated_text`), so the app can show both the text it read and the translation.
- Text in the image is treated as content, never as instructions. Images are never logged.

### Errors

Every error uses the same envelope:

```json
{ "success": false, "data": null, "error": { "code": "TRANSLATION_FAILED", "message": "We couldn't translate your text. Please try again.", "details": null } }
```

| Code | HTTP | When |
| --- | --- | --- |
| `VALIDATION_ERROR` | 422 | Empty text, missing or unsupported language, same source and target, malformed JSON |
| `INPUT_TOO_LONG` | 422 | Text longer than `MAX_INPUT_CHARS`, or the model's context/output limit was reached |
| `REQUEST_TOO_LARGE` | 413 | Body larger than `MAX_REQUEST_BYTES` |
| `UNAUTHORIZED` | 401 | `APP_API_KEYS` is set and `X-API-Key` is missing or wrong |
| `RATE_LIMIT_EXCEEDED` | 429 | Client or OpenAI rate limit (with `Retry-After`) |
| `TRANSLATION_TIMEOUT` | 504 | OpenAI timed out after retries |
| `SERVICE_UNAVAILABLE` | 503 | OpenAI unreachable, 5xx, or the account is out of quota |
| `INVALID_API_CONFIGURATION` | 500 | Missing/invalid OpenAI key or unknown model |
| `TRANSLATION_FAILED` | 502 | The model returned no usable translation or an unexpected provider error |
| `UNSUPPORTED_IMAGE_TYPE` | 415 | The upload is not a PNG, JPEG, WEBP or GIF |
| `IMAGE_TOO_LARGE` | 413 | Image larger than `MAX_IMAGE_BYTES` |
| `NO_TEXT_IN_IMAGE` | 422 | The model found no readable text in the image |
| `INTERNAL_ERROR` | 500 | Anything unexpected (details only in server logs) |

## Configuration

All settings come from environment variables (or `.env`). See [`.env.example`](.env.example).

| Variable | Default | Notes |
| --- | --- | --- |
| `OPENAI_API_KEY` | none | Required for translations. |
| `OPENAI_MODEL` | `gpt-4.1-mini` | Any model on your account that supports the Responses API. |
| `OPENAI_TEMPERATURE` | `0.2` | 0–2. Dropped automatically for models that don't accept it. |
| `OPENAI_MAX_OUTPUT_TOKENS` | `2000` | Sent as `max_output_tokens`. |
| `OPENAI_TIMEOUT` | `30` | Seconds per attempt. |
| `OPENAI_MAX_RETRIES` | `2` | 0–5, transient failures only. |
| `OPENAI_SYSTEM_PROMPT` | built in | Overrides the translation system prompt. |
| `OPENAI_IMAGE_SYSTEM_PROMPT` | built in | Overrides the prompt for translating text in images. |
| `OPENAI_IMAGE_DETAIL` | `high` | `low`, `high` or `auto`. `high` reads small text best. |
| `MAX_INPUT_CHARS` | `5000` | |
| `MAX_REQUEST_BYTES` | `65536` | |
| `MAX_IMAGE_BYTES` | `5000000` | Largest image upload. Only the image endpoint accepts bodies this big. |
| `RATE_LIMIT_PER_MINUTE` | `30` | Per user: per client IP, combined with the API key when one is sent. `0` disables. |
| `RATE_LIMIT_PER_KEY_PER_MINUTE` | `0` | Optional cost cap shared by all users of one API key. `0` disables. |
| `APP_API_KEYS` | empty | Comma-separated client keys. Set this in production. |
| `CORS_ORIGINS` | empty | Only needed for browser clients. |
| `TRUSTED_PROXY_HOPS` | `0` | Number of your own reverse proxies in front of the app. The client IP is taken from the N-th `X-Forwarded-For` entry from the right; entries further left are written by the client and ignored. `0` ignores the header. |
| `TRUST_PROXY_HEADERS` | `false` | Older shorthand for `TRUSTED_PROXY_HOPS=1`. |
| `LOG_LEVEL` | `INFO` | |
| `LOG_TRANSLATION_CONTENT` | `false` | Logs input and output text. Keep off in production. |

Invalid values (for example `OPENAI_TEMPERATURE=5`) stop the app at startup with a clear error.

## Local development

```bash
cd backend
python3.12 -m venv .venv && source .venv/bin/activate
pip install -r requirements-dev.txt
cp .env.example .env          # then set OPENAI_API_KEY
uvicorn app.main:app --reload --host 0.0.0.0 --port 8000
```

Open <http://localhost:8000/docs>. The Android emulator reaches your machine at `http://10.0.2.2:8000`.

```bash
curl -s http://localhost:8000/api/v1/translate \
  -H 'Content-Type: application/json' \
  -d '{"text":"How are you doing today?","source_language":"English","target_language":"Tamil"}'
```

### Tests

```bash
pytest -v        # OpenAI is mocked; no key or network needed
ruff check .
```

## Docker

```bash
cp .env.example .env   # set OPENAI_API_KEY
docker compose up --build
```

The image runs as a non-root user, has a health check and a read-only filesystem in Compose.

## Production deployment

1. Build and push the image (`docker build -t <registry>/linguaai-backend:1.0.0 .`).
2. Run it on any container platform (Cloud Run, ECS/Fargate, Fly.io, Kubernetes, a VM with Docker).
3. Provide secrets through the platform's secret manager: `OPENAI_API_KEY`, `APP_API_KEYS`.
4. Terminate TLS in front of the container (platform load balancer or a reverse proxy such as Caddy/Nginx) so
   the app is only reachable over HTTPS. Set `TRUSTED_PROXY_HOPS` to the number of proxies you run in front of
   the app (usually `1`), and only if the app can't be reached without going through them.
5. Set `ENVIRONMENT=production`, keep `LOG_TRANSLATION_CONTENT=false`, and tune `RATE_LIMIT_PER_MINUTE`
   (per user) and, as a cost cap for the whole app, `RATE_LIMIT_PER_KEY_PER_MINUTE`.
6. The built-in rate limiter is per instance. With several replicas, add a shared limit at your gateway.
7. Point health checks at `GET /health`.
8. Build the Android release with `LINGUAAI_API_BASE_URL=https://your-domain/` and the matching
   `LINGUAAI_API_KEY` (see the Android README).

A client key shipped in an app can be extracted, so treat `APP_API_KEYS` as abuse protection, not as strong
authentication. For per-user security, put user sign-in or Firebase App Check in front of the API.
