from __future__ import annotations

import json
from dataclasses import replace
from pathlib import Path
from typing import Any, Callable

from .config import Config
from .errors import ProviderError, ToolError
from .memory import ProjectMemory
from .permissions import PermissionManager
from .provider import LlamaCppProvider, message_content, tool_calls
from .tools import TOOL_SCHEMAS, ToolExecutor


class CodingAgent:
    def __init__(
        self,
        root: Path,
        config: Config,
        permissions: PermissionManager,
        *,
        output_fn: Callable[[str], None] = print,
        provider: LlamaCppProvider | None = None,
    ):
        self.root = root.resolve()
        self.config = config
        self.output_fn = output_fn
        self.memory = ProjectMemory(self.root)
        self.tools = ToolExecutor(self.root, permissions, self.memory)
        self.provider = provider or LlamaCppProvider(config)

    def _ensure_model(self) -> None:
        if self.config.model:
            return
        models = self.provider.list_models()
        if not models:
            raise ProviderError("llama.cpp reported no models; pass --model or set MOBILE_CODE_MODEL")
        self.config = replace(self.config, model=models[0])
        self.provider.config = self.config
        self.output_fn(f"Using model: {self.config.model}")

    @staticmethod
    def _arguments(call: dict[str, Any]) -> dict[str, Any]:
        function = call.get("function")
        if not isinstance(function, dict):
            raise ToolError("tool call has no function")
        arguments = function.get("arguments", {})
        if isinstance(arguments, str):
            arguments = json.loads(arguments or "{}")
        if not isinstance(arguments, dict):
            raise ToolError("tool call arguments must be a JSON object")
        return arguments

    def run_task(self, task: str) -> str:
        task = task.strip()
        if not task:
            raise ToolError("task cannot be empty")
        self._ensure_model()
        previous_messages = self.memory.history()
        self.memory.append_history("user", task)
        messages: list[dict[str, Any]] = previous_messages + [
            {"role": "user", "content": task}
        ]
        tools = TOOL_SCHEMAS if self.config.tools_enabled else None
        for round_number in range(self.config.max_tool_rounds):
            try:
                response = self.provider.chat(messages, tools)
            except ProviderError as exc:
                if tools and exc.status == 400 and self.config.tool_calling == "auto":
                    self.output_fn("Model rejected tool schemas; continuing in text-only mode.")
                    tools = None
                    response = self.provider.chat(messages, None)
                else:
                    raise
            calls = tool_calls(response)
            if not calls:
                content = message_content(response)
                if not content:
                    content = "The model returned no text or tool call."
                self.memory.append_history("assistant", content)
                return content
            try:
                assistant_message = response["choices"][0]["message"]
            except (KeyError, IndexError, TypeError) as exc:
                raise ProviderError("llama.cpp response has no assistant message") from exc
            messages.append(assistant_message)
            for index, call in enumerate(calls):
                function = call.get("function") if isinstance(call.get("function"), dict) else {}
                name = function.get("name", "")
                call_id = call.get("id") or f"call_{round_number}_{index}"
                if not isinstance(name, str) or not name:
                    result = {"name": name, "success": False, "status": "error", "output": "Missing tool name"}
                else:
                    try:
                        arguments = self._arguments(call)
                        result = self.tools.execute(name, arguments).as_dict()
                    except (ToolError, json.JSONDecodeError) as exc:
                        result = {"name": name, "success": False, "status": "error", "output": str(exc)}
                self.output_fn(f"[{name or 'tool'}] {result['status']}")
                if not result["success"]:
                    self.output_fn(str(result["output"])[:2000])
                messages.append({
                    "role": "tool",
                    "tool_call_id": str(call_id),
                    "content": json.dumps(result, ensure_ascii=False),
                })
        message = "Stopped after the configured tool-round limit; no final answer was generated."
        self.memory.append_history("assistant", message)
        return message

    def status(self) -> str:
        return "\n".join([
            f"Project: {self.root}",
            f"Provider: llama.cpp ({self.config.endpoint})",
            f"Model: {self.config.model or 'auto-detect on first task'}",
            f"Tool calling: {self.config.tool_calling}",
            f"Saved turns: {len(self.memory.history())}",
        ])

    def show_context(self) -> str:
        return json.dumps(self.memory.load_context(), indent=2)

    def show_history(self, limit: int = 10) -> str:
        records = self.memory.recent_history(limit)
        if not records:
            return "No saved conversation turns"
        return "\n".join(f"{record['role']}: {record['content']}" for record in records)

    def interactive(self) -> None:
        self.output_fn("Mobile Code CLI — local coding agent")
        self.output_fn(self.status())
        self.output_fn("Type /help for commands, or describe a development task.")
        while True:
            try:
                task = input("mobile-code> ").strip()
            except (EOFError, KeyboardInterrupt):
                self.output_fn("")
                return
            if not task:
                continue
            if task in {"/quit", "/exit"}:
                return
            if task == "/help":
                self.output_fn(
                    "/help      show this help\n"
                    "/status    show provider and project status\n"
                    "/models    list models reported by llama.cpp\n"
                    "/context   show persistent project context\n"
                    "/tools     list available tools\n"
                    "/history   show saved conversation turns\n"
                    "/quit      exit"
                )
                continue
            if task == "/status":
                self.output_fn(self.status())
                continue
            if task == "/models":
                try:
                    self.output_fn("\n".join(self.provider.list_models()) or "No models reported")
                except ProviderError as exc:
                    self.output_fn(f"Error: {exc}")
                continue
            if task == "/context":
                self.output_fn(self.show_context())
                continue
            if task == "/tools":
                self.output_fn("\n".join(schema["function"]["name"] for schema in TOOL_SCHEMAS))
                continue
            if task == "/history":
                self.output_fn(self.show_history())
                continue
            try:
                answer = self.run_task(task)
            except (ProviderError, ToolError) as exc:
                self.output_fn(f"Error: {exc}")
                continue
            self.output_fn("")
            self.output_fn(answer)
