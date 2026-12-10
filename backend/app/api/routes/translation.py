from fastapi import APIRouter, Depends, File, Form, UploadFile

from app.api.dependencies import enforce_rate_limit, get_translation_service
from app.config import Settings, get_settings
from app.schemas.common import ApiResponse
from app.schemas.translation import LanguagesData, TranslationData, TranslationRequest
from app.services.translation_service import TranslationService

router = APIRouter(prefix="/api/v1", tags=["translation"])

_ERRORS = {
    401: {"description": "Missing or invalid API key (when APP_API_KEYS is set)"},
    413: {"description": "Request body too large"},
    422: {"description": "Validation error: empty text, unsupported language or text too long"},
    429: {"description": "Rate limit exceeded"},
    500: {"description": "Server or configuration error"},
    502: {"description": "Translation failed"},
    503: {"description": "Translation provider unavailable"},
    504: {"description": "Translation timed out"},
}


@router.post("/translate", response_model=ApiResponse[TranslationData], responses=_ERRORS, dependencies=[Depends(enforce_rate_limit)])
async def translate(
    request: TranslationRequest,
    service: TranslationService = Depends(get_translation_service),
) -> ApiResponse[TranslationData]:
    """Translates text from the source language (or "Auto Detect") into the target language."""
    return ApiResponse.ok(await service.translate(request))


_IMAGE_ERRORS = {
    **_ERRORS,
    413: {"description": "Image larger than MAX_IMAGE_BYTES (IMAGE_TOO_LARGE), or request body too large"},
    415: {"description": "Not a PNG, JPEG, WEBP or GIF image"},
    422: {"description": "Validation error (missing image or unsupported language), or no text found in the image"},
}


@router.post(
    "/translate/image",
    response_model=ApiResponse[TranslationData],
    responses=_IMAGE_ERRORS,
    dependencies=[Depends(enforce_rate_limit)],
)
async def translate_image(
    image: UploadFile = File(..., description="PNG, JPEG, WEBP or GIF image. The type is checked from the file's bytes."),
    source_language: str = Form(..., min_length=1, max_length=64, description='A supported language or "Auto Detect".'),
    target_language: str = Form(..., min_length=1, max_length=64, description="A supported language."),
    service: TranslationService = Depends(get_translation_service),
    settings: Settings = Depends(get_settings),
) -> ApiResponse[TranslationData]:
    """Reads the text in an image and translates it. `original_text` in the response is the text found in the image."""
    # Read at most one byte past the limit: enough to know it's too big without buffering more.
    data = await image.read(settings.max_image_bytes + 1)
    return ApiResponse.ok(await service.translate_image(data, source_language, target_language))


@router.get("/languages", response_model=ApiResponse[LanguagesData])
async def languages(settings: Settings = Depends(get_settings)) -> ApiResponse[LanguagesData]:
    """Supported languages, image types and the input size limits."""
    return ApiResponse.ok(LanguagesData(max_input_chars=settings.max_input_chars, max_image_bytes=settings.max_image_bytes))
