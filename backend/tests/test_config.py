import pytest
from pydantic import ValidationError

from app.config import Settings


def test_defaults_and_list_parsing():
    settings = Settings(_env_file=None, app_api_keys=" a, b ,", cors_origins="https://x.dev, https://y.dev")
    assert settings.openai_temperature == 0.2
    assert settings.api_keys == {"a", "b"}
    assert settings.cors_origin_list == ["https://x.dev", "https://y.dev"]
    assert settings.openai_configured is False


@pytest.mark.parametrize(
    "overrides",
    [{"openai_temperature": 3}, {"openai_max_output_tokens": 0}, {"openai_timeout": 0}, {"openai_max_retries": 9}, {"log_level": "LOUD"}],
)
def test_invalid_configuration_is_rejected(overrides):
    with pytest.raises(ValidationError):
        Settings(_env_file=None, **overrides)


def test_reads_environment(monkeypatch):
    monkeypatch.setenv("OPENAI_MODEL", "custom-model")
    monkeypatch.setenv("OPENAI_API_KEY", "sk-env")
    settings = Settings(_env_file=None)
    assert settings.openai_model == "custom-model"
    assert settings.openai_api_key.get_secret_value() == "sk-env"
