from __future__ import annotations

import json
from typing import Any
from urllib.error import HTTPError, URLError
from urllib.request import Request, urlopen

from .config import Config
from .errors import ProviderError


class LlamaCppProvider:
    """OpenAI-compatible client for a llama.cpp server."""

    def __init__(self, config: Config):
        self.config = config

    def _request(self, url: str, payload: dict[str, Any] | None = None) -> dict[str, Any]:
        headers = {"Accept": "application/json", "User-Agent": "mobile-code-cli/0.1"}
        data = None
        if payload is not None:
            data = json.dumps(payload).encode("utf-8")
            headers["Content-Type"] = "application/json"
        if self.config.api_key:
            headers["Authorization"] = "Bearer " + self.config.api_key
        request = Request(url, data=data, headers=headers, method="POST" if data else "GET")
        try:
            with urlopen(request, timeout=self.config.timeout) as response:
                body = response.read(2_000_000)
        except HTTPError as exc:
            detail = exc.read(4_000).decode("utf-8", errors="replace")
            raise ProviderError(
                f"llama.cpp returned HTTP {exc.code}: {detail}", status=exc.code
            ) from exc
        except (URLError, TimeoutError, OSError) as exc:
            raise ProviderError(
                f"could not reach llama.cpp at {self.config.endpoint}. "
                "Start llama-server on 127.0.0.1:8080 or check MOBILE_CODE_ENDPOINT."
            ) from exc
        try:
            decoded = json.loads(body.decode("utf-8"))
        except (UnicodeDecodeError, json.JSONDecodeError) as exc:
            raise ProviderError("llama.cpp returned an invalid JSON response") from exc
        if not isinstance(decoded, dict):
            raise ProviderError("llama.cpp returned an unexpected response")
        return decoded

    def list_models(self) -> list[str]:
        response = self._request(self.config.models_url)
        models = response.get("data", [])
        if not isinstance(models, list):
            raise ProviderError("llama.cpp models response has an invalid data field")
        names = [
            item.get("id", "")
            for item in models
            if isinstance(item, dict) and isinstance(item.get("id", ""), str)
        ]
        return [name for name in names if name]

    def chat(
        self,
        messages: list[dict[str, Any]],
        tools: list[dict[str, Any]] | None = None,
    ) -> dict[str, Any]:
        payload: dict[str, Any] = {
            "messages": messages,
            "temperature": 0.2,
            "stream": False,
        }
        if self.config.model:
            payload["model"] = self.config.model
        if tools and self.config.tools_enabled:
            payload["tools"] = tools
            payload["tool_choice"] = "auto"
        response = self._request(self.config.chat_url, payload)
        if not isinstance(response.get("choices"), list) or not response["choices"]:
            raise ProviderError("llama.cpp response did not contain a choice")
        return response


def message_content(response: dict[str, Any]) -> str:
    try:
        message = response["choices"][0]["message"]
    except (KeyError, IndexError, TypeError) as exc:
        raise ProviderError("llama.cpp response has no message") from exc
    content = message.get("content")
    if content is None:
        return ""
    if not isinstance(content, str):
        raise ProviderError("llama.cpp message content is not text")
    return content


def tool_calls(response: dict[str, Any]) -> list[dict[str, Any]]:
    try:
        message = response["choices"][0]["message"]
    except (KeyError, IndexError, TypeError) as exc:
        raise ProviderError("llama.cpp response has no message") from exc
    calls = message.get("tool_calls") or []
    if not isinstance(calls, list):
        raise ProviderError("llama.cpp tool_calls is not a list")
    return [call for call in calls if isinstance(call, dict)]
