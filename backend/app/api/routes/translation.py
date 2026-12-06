from fastapi import APIRouter, Depends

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


@router.get("/languages", response_model=ApiResponse[LanguagesData])
async def languages(settings: Settings = Depends(get_settings)) -> ApiResponse[LanguagesData]:
    """Supported languages and the input size limit."""
    return ApiResponse.ok(LanguagesData(max_input_chars=settings.max_input_chars))
