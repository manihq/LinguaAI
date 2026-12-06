"""Supported languages. Names (not codes) are sent to the model and shared with the Android app."""

AUTO_DETECT = "Auto Detect"

SUPPORTED_LANGUAGES: tuple[str, ...] = (
    "English", "Tamil", "Hindi", "Telugu", "Malayalam", "Kannada", "Bengali", "Marathi",
    "Gujarati", "Punjabi", "Urdu", "Spanish", "French", "German", "Italian", "Portuguese",
    "Dutch", "Russian", "Ukrainian", "Polish", "Turkish", "Greek", "Swedish", "Arabic",
    "Hebrew", "Persian", "Chinese (Simplified)", "Chinese (Traditional)", "Japanese", "Korean",
    "Thai", "Vietnamese", "Indonesian", "Malay", "Filipino", "Swahili",
)

_BY_KEY = {name.casefold(): name for name in SUPPORTED_LANGUAGES}
_AUTO_ALIASES = {"auto", "auto detect", "auto-detect", "detect", "automatic"}


def normalize_language(value: str, *, allow_auto: bool) -> str | None:
    """Returns the canonical language name, or None when the value isn't supported."""
    key = " ".join(value.split()).casefold()
    if key in _AUTO_ALIASES:
        return AUTO_DETECT if allow_auto else None
    return _BY_KEY.get(key)
