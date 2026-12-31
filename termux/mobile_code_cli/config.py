from __future__ import annotations

import json
import os
from dataclasses import dataclass, replace
from pathlib import Path
from typing import Any
from urllib.parse import urlparse

from .errors import ConfigurationError


DEFAULT_ENDPOINT = "http://127.0.0.1:8080/v1"


def _loopback(hostname: str | None) -> bool:
    if not hostname:
        return False
    return hostname in {"localhost", "127.0.0.1", "::1"}


@dataclass(frozen=True)
class Config:
    endpoint: str = DEFAULT_ENDPOINT
    model: str = ""
    api_key: str = ""
    tool_calling: str = "auto"
    allow_remote_provider: bool = False
    timeout: int = 120
    max_tool_rounds: int = 8

    def __post_init__(self) -> None:
        if not isinstance(self.endpoint, str) or not self.endpoint.strip():
            raise ConfigurationError("endpoint must be a non-empty URL")
        if not isinstance(self.model, str) or not isinstance(self.api_key, str):
            raise ConfigurationError("model and api_key must be strings")
        if not isinstance(self.allow_remote_provider, bool):
            raise ConfigurationError("allow_remote_provider must be a boolean")
        if not isinstance(self.tool_calling, str) or self.tool_calling not in {"auto", "enabled", "disabled"}:
            raise ConfigurationError("tool_calling must be auto, enabled, or disabled")
        if (
            not isinstance(self.timeout, int) or isinstance(self.timeout, bool)
            or not isinstance(self.max_tool_rounds, int) or isinstance(self.max_tool_rounds, bool)
            or self.timeout < 1 or self.max_tool_rounds < 1
        ):
            raise ConfigurationError("timeout and max_tool_rounds must be positive integers")
        endpoint = self.endpoint.rstrip("/")
        if endpoint.endswith("/v1"):
            endpoint = endpoint[:-3]
        parsed = urlparse(endpoint + "/")
        if parsed.scheme not in {"http", "https"} or not parsed.hostname:
            raise ConfigurationError("endpoint must be an HTTP(S) URL")
        if parsed.username or parsed.password:
            raise ConfigurationError("endpoint must not contain credentials")
        if not self.allow_remote_provider and not _loopback(parsed.hostname):
            raise ConfigurationError(
                "remote AI providers are disabled; use a loopback llama.cpp server "
                "or explicitly enable allow_remote_provider"
            )
        object.__setattr__(self, "endpoint", endpoint + "/v1")

    @property
    def chat_url(self) -> str:
        return self.endpoint + "/chat/completions"

    @property
    def models_url(self) -> str:
        return self.endpoint + "/models"

    @property
    def tools_enabled(self) -> bool:
        return self.tool_calling != "disabled"

    def with_overrides(
        self,
        *,
        endpoint: str | None = None,
        model: str | None = None,
        allow_remote_provider: bool | None = None,
        tool_calling: str | None = None,
    ) -> "Config":
        values: dict[str, Any] = {
            "endpoint": endpoint or self.endpoint,
            "model": self.model if model is None else model,
            "api_key": self.api_key,
            "tool_calling": self.tool_calling if tool_calling is None else tool_calling,
            "allow_remote_provider": (
                self.allow_remote_provider
                if allow_remote_provider is None
                else allow_remote_provider
            ),
            "timeout": self.timeout,
            "max_tool_rounds": self.max_tool_rounds,
        }
        return replace(Config(**values))


def _config_path() -> Path:
    override = os.environ.get("MOBILE_CODE_CONFIG")
    if override:
        return Path(override).expanduser()
    xdg = os.environ.get("XDG_CONFIG_HOME")
    base = Path(xdg).expanduser() if xdg else Path.home() / ".config"
    return base / "mobile-code" / "config.json"


def load_config() -> Config:
    path = _config_path()
    values: dict[str, Any] = {}
    if path.exists():
        try:
            loaded = json.loads(path.read_text(encoding="utf-8"))
        except (OSError, json.JSONDecodeError) as exc:
            raise ConfigurationError(f"could not read config {path}: {exc}") from exc
        if not isinstance(loaded, dict):
            raise ConfigurationError("config must contain a JSON object")
        allowed = {
            "endpoint",
            "model",
            "api_key",
            "tool_calling",
            "allow_remote_provider",
            "timeout",
            "max_tool_rounds",
        }
        unknown = set(loaded) - allowed
        if unknown:
            raise ConfigurationError(f"unknown config keys: {', '.join(sorted(unknown))}")
        values = loaded
    values["endpoint"] = os.environ.get("MOBILE_CODE_ENDPOINT", values.get("endpoint", DEFAULT_ENDPOINT))
    values["model"] = os.environ.get("MOBILE_CODE_MODEL", values.get("model", ""))
    values["api_key"] = os.environ.get("MOBILE_CODE_API_KEY", values.get("api_key", ""))
    return Config(**values)


def save_config(config: Config, path: Path | None = None) -> Path:
    """Save non-secret settings; API keys remain in the environment or config file."""
    target = path or _config_path()
    target.parent.mkdir(parents=True, exist_ok=True)
    values = {
        "endpoint": config.endpoint.removesuffix("/v1"),
        "model": config.model,
        "tool_calling": config.tool_calling,
        "allow_remote_provider": config.allow_remote_provider,
        "timeout": config.timeout,
        "max_tool_rounds": config.max_tool_rounds,
    }
    target.write_text(json.dumps(values, indent=2) + "\n", encoding="utf-8")
    try:
        target.chmod(0o600)
    except OSError:
        pass
    return target
