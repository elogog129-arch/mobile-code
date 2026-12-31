from __future__ import annotations

import re
from dataclasses import dataclass
from typing import Callable


DANGEROUS_COMMAND = re.compile(
    r"(?:\brm\s+-[a-z]*r|\bmkfs\b|\bdd\s+of=|\bchmod\s+-[a-z]*[Ss]|"
    r"\bchown\b|\bcurl\b[^\n|]*\||\bwget\b[^\n|]*\||:\(\)|\bhack\b)",
    re.IGNORECASE,
)


@dataclass(frozen=True)
class ApprovalRequest:
    action: str
    summary: str
    destructive: bool = False
    dangerous: bool = False


class PermissionManager:
    """Interactive approval boundary for every mutating or executable tool."""

    def __init__(
        self,
        *,
        interactive: bool = True,
        input_fn: Callable[[str], str] = input,
        output_fn: Callable[[str], None] = print,
    ):
        self.interactive = interactive
        self.input_fn = input_fn
        self.output_fn = output_fn

    def _ask(self, prompt: str) -> str:
        try:
            return self.input_fn(prompt).strip()
        except EOFError:
            self.output_fn("")
            return ""

    def authorize(self, request: ApprovalRequest) -> bool:
        if not self.interactive:
            self.output_fn(
                f"Approval required for {request.action}; rerun in an interactive terminal."
            )
            return False
        if request.dangerous:
            self.output_fn(f"Potentially dangerous command: {request.summary}")
            answer = self._ask("Type APPROVE to run it, or anything else to cancel: ")
            return answer == "APPROVE"
        if request.destructive:
            self.output_fn(f"Destructive operation: {request.summary}")
            answer = self._ask("Type DELETE to confirm, or anything else to cancel: ")
            return answer == "DELETE"
        self.output_fn(request.summary)
        answer = self._ask("Approve? [y/N]: ").lower()
        return answer in {"y", "yes"}
