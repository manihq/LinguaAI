from fastapi import APIRouter, Depends

from app import __version__
from app.config import Settings, get_settings
from app.schemas.common import ApiResponse
from app.schemas.translation import HealthData

router = APIRouter(tags=["health"])


@router.get("/health", response_model=ApiResponse[HealthData])
async def health(settings: Settings = Depends(get_settings)) -> ApiResponse[HealthData]:
    """Liveness check. Reports whether OpenAI is configured, never the key itself."""
    return ApiResponse.ok(
        HealthData(status="ok", version=__version__, openai_configured=settings.openai_configured, model=settings.openai_model)
    )
