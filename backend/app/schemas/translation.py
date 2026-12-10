"""Request and response models for the translation API. Field names match the Android DTOs."""

from pydantic import BaseModel, ConfigDict, Field, field_validator

from app.core.images import SUPPORTED_IMAGE_TYPES
from app.core.languages import AUTO_DETECT, SUPPORTED_LANGUAGES


class TranslationRequest(BaseModel):
    model_config = ConfigDict(
        str_strip_whitespace=False,
        json_schema_extra={"example": {"text": "How are you?", "source_language": "English", "target_language": "Tamil"}},
    )

    text: str = Field(..., description="Text to translate. Formatting and line breaks are preserved.")
    source_language: str = Field(..., min_length=1, max_length=64, description=f'A supported language or "{AUTO_DETECT}".')
    target_language: str = Field(..., min_length=1, max_length=64, description="A supported language.")

    @field_validator("text")
    @classmethod
    def _not_blank(cls, value: str) -> str:
        if not value.strip():
            raise ValueError("Text must not be empty.")
        return value


class TranslationData(BaseModel):
    original_text: str
    translated_text: str
    source_language: str
    target_language: str


class LanguagesData(BaseModel):
    auto_detect: str = AUTO_DETECT
    languages: list[str] = Field(default_factory=lambda: list(SUPPORTED_LANGUAGES))
    max_input_chars: int
    max_image_bytes: int
    image_types: list[str] = Field(default_factory=lambda: list(SUPPORTED_IMAGE_TYPES))


class HealthData(BaseModel):
    status: str
    version: str
    openai_configured: bool
    model: str
