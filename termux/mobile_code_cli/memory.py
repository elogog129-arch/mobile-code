from __future__ import annotations

import json
import shutil
from datetime import datetime, timezone
from pathlib import Path
from typing import Any


DEFAULT_CONTEXT: dict[str, Any] = {
    "version": 1,
    "languages": [],
    "frameworks": [],
    "dependencies": [],
    "build_systems": [],
    "instructions": [],
    "known_issues": [],
    "outstanding_tasks": [],
    "previous_changes": [],
}


class ProjectMemory:
    def __init__(self, root: Path):
        self.root = root
        self.directory = root / ".mobile-code"
        self.context_path = self.directory / "context.json"
        self.history_path = self.directory / "history.jsonl"
        self.backup_directory = self.directory / "backups"

    def load_context(self) -> dict[str, Any]:
        if not self.context_path.exists():
            return dict(DEFAULT_CONTEXT)
        try:
            value = json.loads(self.context_path.read_text(encoding="utf-8"))
        except (OSError, json.JSONDecodeError):
            return dict(DEFAULT_CONTEXT)
        if not isinstance(value, dict):
            return dict(DEFAULT_CONTEXT)
        return {**DEFAULT_CONTEXT, **value}

    def save_context(self, context: dict[str, Any]) -> None:
        self.directory.mkdir(parents=True, exist_ok=True)
        temporary = self.context_path.with_suffix(".tmp")
        temporary.write_text(json.dumps(context, indent=2) + "\n", encoding="utf-8")
        temporary.replace(self.context_path)

    def append_history(self, role: str, content: str) -> None:
        if not content:
            return
        self.directory.mkdir(parents=True, exist_ok=True)
        record = {"role": role, "content": content}
        with self.history_path.open("a", encoding="utf-8") as handle:
            handle.write(json.dumps(record, ensure_ascii=False) + "\n")

    def history(self, limit: int = 30) -> list[dict[str, str]]:
        if not self.history_path.exists():
            return []
        records: list[dict[str, str]] = []
        try:
            lines = self.history_path.read_text(encoding="utf-8").splitlines()
        except OSError:
            return []
        for line in lines[-limit:]:
            try:
                value = json.loads(line)
            except json.JSONDecodeError:
                continue
            if (
                isinstance(value, dict)
                and value.get("role") in {"user", "assistant"}
                and isinstance(value.get("content"), str)
            ):
                records.append({"role": value["role"], "content": value["content"]})
        return records

    def backup(self, path: Path) -> Path | None:
        if not path.exists() or not path.is_file():
            return None
        self.backup_directory.mkdir(parents=True, exist_ok=True)
        timestamp = datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%S%fZ")
        relative = str(path.relative_to(self.root)).replace("/", "__")
        target = self.backup_directory / f"{timestamp}__{relative}"
        shutil.copy2(path, target)
        return target

    def recent_history(self, limit: int = 10) -> list[dict[str, str]]:
        return self.history(limit)
