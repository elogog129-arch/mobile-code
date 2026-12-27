from __future__ import annotations

import json
import os
import re
import subprocess
import sys
import tempfile
from dataclasses import dataclass
from pathlib import Path
from typing import Any, Callable

from .errors import ApprovalDenied, ToolError
from .memory import ProjectMemory
from .permissions import ApprovalRequest, PermissionManager, DANGEROUS_COMMAND


MAX_FILE_BYTES = 250_000
MAX_OUTPUT_CHARS = 30_000
IGNORED_DIRECTORIES = {
    ".git",
    ".gradle",
    ".idea",
    ".mobile-code",
    "__pycache__",
    "build",
    "dist",
    "node_modules",
    ".venv",
    "venv",
}
SENSITIVE_NAMES = {
    ".env",
    ".env.local",
    ".env.production",
    ".npmrc",
    ".pypirc",
    "id_rsa",
    "id_dsa",
    "id_ecdsa",
    "id_ed25519",
    "credentials",
    "credentials.json",
    "secret.json",
}
SENSITIVE_SUFFIXES = {".pem", ".key", ".p12", ".pfx", ".jks", ".keystore"}


@dataclass
class ToolResult:
    name: str
    success: bool
    output: str
    status: str = "completed"

    def as_dict(self) -> dict[str, Any]:
        return {
            "name": self.name,
            "success": self.success,
            "status": self.status,
            "output": self.output,
        }


def _schema(
    name: str,
    description: str,
    properties: dict[str, Any],
    required: list[str] | None = None,
) -> dict[str, Any]:
    return {
        "type": "function",
        "function": {
            "name": name,
            "description": description,
            "parameters": {
                "type": "object",
                "properties": properties,
                "required": required or [],
                "additionalProperties": False,
            },
        },
    }


TOOL_SCHEMAS = [
    _schema("list_files", "List project files without reading their contents.", {
        "path": {"type": "string", "description": "Directory relative to the project root."},
        "limit": {"type": "integer", "minimum": 1, "maximum": 500},
    }),
    _schema("read_file", "Read a UTF-8 source or text file. Credential files are refused.", {
        "path": {"type": "string"},
    }, ["path"]),
    _schema("search_files", "Search text in project files.", {
        "query": {"type": "string"},
        "path": {"type": "string"},
        "regex": {"type": "boolean"},
        "limit": {"type": "integer", "minimum": 1, "maximum": 200},
    }, ["query"]),
    _schema("inspect_project", "Inspect languages, dependencies, build systems, and project instructions.", {}),
    _schema("write_file", "Create or overwrite a text file after user approval.", {
        "path": {"type": "string"}, "content": {"type": "string"},
    }, ["path", "content"]),
    _schema("create_file", "Create a new text file after user approval.", {
        "path": {"type": "string"}, "content": {"type": "string"},
    }, ["path", "content"]),
    _schema("replace_text", "Replace one occurrence of text after user approval.", {
        "path": {"type": "string"}, "old_text": {"type": "string"}, "new_text": {"type": "string"},
    }, ["path", "old_text", "new_text"]),
    _schema("delete_file", "Back up and delete a file. Requires DELETE confirmation.", {
        "path": {"type": "string"},
    }, ["path"]),
    _schema("execute_command", "Run a shell command in the project after explicit approval.", {
        "command": {"type": "string"}, "timeout": {"type": "integer", "minimum": 1, "maximum": 600},
    }, ["command"]),
    _schema("execute_python", "Run Python code in the project after explicit approval.", {
        "code": {"type": "string"}, "timeout": {"type": "integer", "minimum": 1, "maximum": 600},
    }, ["code"]),
    _schema("install_dependency", "Install a dependency using the detected package manager after approval.", {
        "package": {"type": "string"},
    }, ["package"]),
    _schema("run_tests", "Run the detected test command after approval.", {}),
    _schema("build_project", "Run the detected build command after approval.", {}),
    _schema("git_status", "Show git working tree status.", {}),
    _schema("git_diff", "Show unstaged or staged git changes.", {
        "cached": {"type": "boolean"},
    }),
    _schema("git_commit", "Stage named paths and commit them after approval.", {
        "message": {"type": "string"}, "paths": {"type": "array", "items": {"type": "string"}, "minItems": 1},
    }, ["message", "paths"]),
    _schema("get_build_logs", "Read output from the most recent approved command.", {}),
]


class ToolExecutor:
    def __init__(
        self,
        root: Path,
        permissions: PermissionManager,
        memory: ProjectMemory | None = None,
    ):
        self.root = root.resolve()
        if not self.root.is_dir():
            raise ToolError(f"project directory does not exist: {self.root}")
        self.permissions = permissions
        self.memory = memory or ProjectMemory(self.root)
        self.handlers: dict[str, Callable[[dict[str, Any]], ToolResult]] = {
            "list_files": self.list_files,
            "read_file": self.read_file,
            "search_files": self.search_files,
            "inspect_project": self.inspect_project,
            "write_file": self.write_file,
            "create_file": self.create_file,
            "replace_text": self.replace_text,
            "delete_file": self.delete_file,
            "execute_command": self.execute_command,
            "execute_python": self.execute_python,
            "install_dependency": self.install_dependency,
            "run_tests": self.run_tests,
            "build_project": self.build_project,
            "git_status": self.git_status,
            "git_diff": self.git_diff,
            "git_commit": self.git_commit,
            "get_build_logs": self.get_build_logs,
        }

    def execute(self, name: str, arguments: dict[str, Any]) -> ToolResult:
        handler = self.handlers.get(name)
        if handler is None:
            return ToolResult(name, False, f"Unknown tool: {name}", "error")
        if not isinstance(arguments, dict):
            return ToolResult(name, False, "Tool arguments must be a JSON object", "error")
        try:
            return handler(arguments)
        except ApprovalDenied as exc:
            return ToolResult(name, False, str(exc), "denied")
        except (
            ToolError, OSError, ValueError, TypeError, AttributeError, re.error,
            subprocess.SubprocessError,
        ) as exc:
            return ToolResult(name, False, str(exc), "error")

    def _path(self, value: Any, *, mutable: bool = False) -> Path:
        if not isinstance(value, str) or not value.strip():
            raise ToolError("path must be a non-empty string")
        candidate = Path(value).expanduser()
        resolved = (candidate if candidate.is_absolute() else self.root / candidate).resolve()
        try:
            resolved.relative_to(self.root)
        except ValueError as exc:
            raise ToolError("path is outside the project root") from exc
        if mutable:
            if resolved == self.root or self.memory.directory == resolved or self.memory.directory in resolved.parents:
                raise ToolError("the .mobile-code directory is managed by the CLI")
            if self._sensitive(resolved):
                raise ToolError("refusing to modify credential or key files")
        return resolved

    @staticmethod
    def _sensitive(path: Path) -> bool:
        return path.name in SENSITIVE_NAMES or path.suffix.lower() in SENSITIVE_SUFFIXES

    def _relative(self, path: Path) -> str:
        return str(path.relative_to(self.root))

    def _read_text(self, path: Path) -> str:
        if self._sensitive(path):
            raise ToolError("refusing to read credential or key files")
        if not path.is_file():
            raise ToolError(f"not a file: {self._relative(path)}")
        size = path.stat().st_size
        if size > MAX_FILE_BYTES:
            raise ToolError(f"file is too large to read ({size} bytes)")
        data = path.read_bytes()
        try:
            return data.decode("utf-8")
        except UnicodeDecodeError as exc:
            raise ToolError("file is not UTF-8 text") from exc

    @staticmethod
    def _atomic_write(path: Path, content: str) -> None:
        path.parent.mkdir(parents=True, exist_ok=True)
        descriptor, temporary_name = tempfile.mkstemp(prefix=".mobile-code-", dir=path.parent)
        try:
            with os.fdopen(descriptor, "w", encoding="utf-8") as handle:
                handle.write(content)
            os.replace(temporary_name, path)
        finally:
            if os.path.exists(temporary_name):
                os.unlink(temporary_name)

    def _approval(self, action: str, summary: str, *, destructive: bool = False, dangerous: bool = False) -> None:
        if not self.permissions.authorize(
            ApprovalRequest(action, summary, destructive=destructive, dangerous=dangerous)
        ):
            raise ApprovalDenied(f"{action} was not approved")

    def list_files(self, arguments: dict[str, Any]) -> ToolResult:
        base = self._path(arguments.get("path", "."))
        limit = arguments.get("limit", 200)
        if not isinstance(limit, int) or limit < 1:
            raise ToolError("limit must be a positive integer")
        if base.is_file():
            return ToolResult("list_files", True, self._relative(base))
        if not base.is_dir():
            raise ToolError(f"not a directory: {self._relative(base)}")
        files: list[str] = []
        for current, directories, names in os.walk(base, followlinks=False):
            current_path = Path(current)
            directories[:] = sorted(
                directory
                for directory in directories
                if directory not in IGNORED_DIRECTORIES
                and not (current_path / directory).is_symlink()
            )
            for name in sorted(names):
                path = current_path / name
                try:
                    resolved = path.resolve()
                    resolved.relative_to(self.root)
                except (OSError, ValueError):
                    continue
                files.append(self._relative(resolved))
                if len(files) >= limit:
                    return ToolResult("list_files", True, "\n".join(files))
        return ToolResult("list_files", True, "\n".join(files) if files else "No files found")

    def read_file(self, arguments: dict[str, Any]) -> ToolResult:
        path = self._path(arguments.get("path"))
        return ToolResult("read_file", True, self._read_text(path))

    def search_files(self, arguments: dict[str, Any]) -> ToolResult:
        query = arguments.get("query")
        if not isinstance(query, str) or not query:
            raise ToolError("query must be a non-empty string")
        expression = re.compile(query) if arguments.get("regex", False) else re.compile(re.escape(query))
        base = self._path(arguments.get("path", "."))
        limit = arguments.get("limit", 100)
        if not isinstance(limit, int) or limit < 1:
            raise ToolError("limit must be a positive integer")
        if base.is_file():
            paths = [base]
        elif base.is_dir():
            listing = self.list_files({"path": str(base), "limit": 500}).output
            paths = [
                self.root / line
                for line in listing.splitlines()
                if line and line != "No files found"
            ]
        else:
            paths = []
        matches: list[str] = []
        for path in paths:
            if self._sensitive(path):
                continue
            try:
                text = self._read_text(path)
            except ToolError:
                continue
            for number, line in enumerate(text.splitlines(), 1):
                if expression.search(line):
                    matches.append(f"{self._relative(path)}:{number}: {line[:500]}")
                    if len(matches) >= limit:
                        return ToolResult("search_files", True, "\n".join(matches))
        return ToolResult("search_files", True, "\n".join(matches) if matches else "No matches found")

    def inspect_project(self, arguments: dict[str, Any]) -> ToolResult:
        del arguments
        listing = self.list_files({"limit": 500}).output
        names = [] if listing == "No files found" else listing.splitlines()
        extensions = {
            ".kt": "Kotlin", ".java": "Java", ".py": "Python", ".js": "JavaScript",
            ".ts": "TypeScript", ".tsx": "TypeScript", ".jsx": "JavaScript",
            ".rs": "Rust", ".go": "Go", ".rb": "Ruby", ".php": "PHP", ".c": "C",
            ".cc": "C++", ".cpp": "C++", ".h": "C/C++", ".swift": "Swift",
        }
        languages = sorted({extensions[Path(name).suffix] for name in names if Path(name).suffix in extensions})
        build_systems: list[str] = []
        dependencies: list[str] = []
        frameworks: list[str] = []
        if any(name.endswith("gradle") or name.endswith("gradle.kts") for name in names):
            build_systems.append("Gradle")
        if "package.json" in names:
            build_systems.append("npm")
            try:
                package = json.loads(self._read_text(self.root / "package.json"))
                dependencies.extend((package.get("dependencies") or {}).keys())
                dependencies.extend((package.get("devDependencies") or {}).keys())
            except (OSError, ToolError, json.JSONDecodeError, AttributeError):
                pass
        if "requirements.txt" in names or "pyproject.toml" in names:
            build_systems.append("Python")
            if "requirements.txt" in names:
                try:
                    dependencies.extend(
                        line.split("==")[0].split(">=")[0].strip()
                        for line in self._read_text(self.root / "requirements.txt").splitlines()
                        if line.strip() and not line.startswith("#")
                    )
                except ToolError:
                    pass
        if "Cargo.toml" in names:
            build_systems.append("Cargo")
        if "pom.xml" in names:
            build_systems.append("Maven")
        if any(name.startswith("app/src/main") and name.endswith(".kt") for name in names):
            frameworks.append("Android")
        context = self.memory.load_context()
        context.update({
            "languages": languages,
            "build_systems": sorted(set(build_systems)),
            "dependencies": sorted(set(dependencies)),
            "frameworks": sorted(set(frameworks)),
            "instructions": [name for name in names if Path(name).name in {"README.md", "AGENTS.md", "CONTRIBUTING.md"}],
        })
        self.memory.save_context(context)
        return ToolResult("inspect_project", True, json.dumps(context, indent=2))

    def write_file(self, arguments: dict[str, Any]) -> ToolResult:
        path = self._path(arguments.get("path"), mutable=True)
        content = arguments.get("content")
        if not isinstance(content, str):
            raise ToolError("content must be a string")
        relative = self._relative(path)
        preview = content[:300].replace("\n", "\\n")
        self._approval("write_file", f"Overwrite {relative} ({len(content)} characters)? Preview: {preview!r}")
        backup = self.memory.backup(path) if path.exists() else None
        self._atomic_write(path, content)
        suffix = f" Backup: {self._relative(backup)}" if backup else ""
        return ToolResult("write_file", True, f"Wrote {relative}.{suffix}")

    def create_file(self, arguments: dict[str, Any]) -> ToolResult:
        path = self._path(arguments.get("path"), mutable=True)
        content = arguments.get("content")
        if not isinstance(content, str):
            raise ToolError("content must be a string")
        if path.exists():
            raise ToolError(f"file already exists: {self._relative(path)}")
        relative = self._relative(path)
        preview = content[:300].replace("\n", "\\n")
        self._approval("create_file", f"Create {relative} ({len(content)} characters)? Preview: {preview!r}")
        self._atomic_write(path, content)
        return ToolResult("create_file", True, f"Created {relative}")

    def replace_text(self, arguments: dict[str, Any]) -> ToolResult:
        path = self._path(arguments.get("path"), mutable=True)
        old = arguments.get("old_text")
        new = arguments.get("new_text")
        if not isinstance(old, str) or not old or not isinstance(new, str):
            raise ToolError("old_text must be non-empty and new_text must be a string")
        text = self._read_text(path)
        if old not in text:
            raise ToolError("old_text was not found")
        relative = self._relative(path)
        self._approval("replace_text", f"Replace text in {relative}? Old: {old[:120]!r} New: {new[:120]!r}")
        self.memory.backup(path)
        self._atomic_write(path, text.replace(old, new, 1))
        return ToolResult("replace_text", True, f"Replaced one occurrence in {relative}")

    def delete_file(self, arguments: dict[str, Any]) -> ToolResult:
        path = self._path(arguments.get("path"), mutable=True)
        if not path.is_file():
            raise ToolError(f"not a file: {self._relative(path)}")
        relative = self._relative(path)
        self._approval("delete_file", f"Delete {relative}?", destructive=True)
        backup = self.memory.backup(path)
        path.unlink()
        suffix = f" Backup: {self._relative(backup)}" if backup else ""
        return ToolResult("delete_file", True, f"Deleted {relative}.{suffix}")

    def _run_process(
        self,
        name: str,
        command: list[str] | str,
        *,
        shell: bool,
        timeout: int,
        summary: str,
        dangerous: bool = False,
    ) -> ToolResult:
        self._approval(name, summary, dangerous=dangerous)
        try:
            completed = subprocess.run(
                command,
                shell=shell,
                cwd=self.root,
                capture_output=True,
                text=True,
                timeout=timeout,
                check=False,
            )
            output = (completed.stdout or "") + (completed.stderr or "")
            output = output[-MAX_OUTPUT_CHARS:]
            output = f"exit code: {completed.returncode}\n{output}"
            self.memory.directory.mkdir(parents=True, exist_ok=True)
            (self.memory.directory / "last-command.log").write_text(output, encoding="utf-8")
            return ToolResult(name, completed.returncode == 0, output, "completed" if completed.returncode == 0 else "error")
        except subprocess.TimeoutExpired as exc:
            stdout = exc.stdout if isinstance(exc.stdout, str) else ""
            stderr = exc.stderr if isinstance(exc.stderr, str) else ""
            output = (stdout + stderr)[-MAX_OUTPUT_CHARS:]
            return ToolResult(name, False, f"command timed out after {timeout}s\n{output}", "error")

    def execute_command(self, arguments: dict[str, Any]) -> ToolResult:
        command = arguments.get("command")
        if not isinstance(command, str) or not command.strip():
            raise ToolError("command must be a non-empty string")
        timeout = arguments.get("timeout", 120)
        if not isinstance(timeout, int) or not 1 <= timeout <= 600:
            raise ToolError("timeout must be between 1 and 600 seconds")
        dangerous = bool(DANGEROUS_COMMAND.search(command))
        return self._run_process(
            "execute_command", command, shell=True, timeout=timeout,
            summary=f"Run shell command: {command[:500]}", dangerous=dangerous,
        )

    def execute_python(self, arguments: dict[str, Any]) -> ToolResult:
        code = arguments.get("code")
        if not isinstance(code, str) or not code.strip():
            raise ToolError("code must be a non-empty string")
        timeout = arguments.get("timeout", 120)
        if not isinstance(timeout, int) or not 1 <= timeout <= 600:
            raise ToolError("timeout must be between 1 and 600 seconds")
        return self._run_process(
            "execute_python", [sys.executable, "-c", code], shell=False, timeout=timeout,
            summary=f"Run Python code: {code[:300]}", dangerous=True,
        )

    @staticmethod
    def _valid_package(package: str) -> bool:
        if package.startswith("-") or ".." in package:
            return False
        if package.startswith("@"):
            return bool(re.fullmatch(r"@[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+", package))
        return bool(re.fullmatch(r"[A-Za-z0-9_.-]+", package))

    def install_dependency(self, arguments: dict[str, Any]) -> ToolResult:
        package = arguments.get("package")
        if not isinstance(package, str) or not self._valid_package(package):
            raise ToolError("package must be a valid package name")
        if (self.root / "package.json").exists():
            command: list[str] | str = ["npm", "install", package]
            shell = False
        else:
            command = [sys.executable, "-m", "pip", "install", package]
            shell = False
        return self._run_process(
            "install_dependency", command, shell=shell, timeout=300,
            summary=f"Install dependency {package}", dangerous=True,
        )

    def _test_command(self) -> list[str] | str:
        if (self.root / "gradlew").exists():
            return "./gradlew test"
        if (self.root / "package.json").exists():
            return "npm test"
        if (self.root / "Cargo.toml").exists():
            return ["cargo", "test"]
        if any((self.root / name).exists() for name in {"pyproject.toml", "setup.py", "requirements.txt"}):
            return [sys.executable, "-m", "pytest"]
        return [sys.executable, "-m", "unittest", "discover"]

    def run_tests(self, arguments: dict[str, Any]) -> ToolResult:
        del arguments
        command = self._test_command()
        return self._run_process(
            "run_tests", command, shell=isinstance(command, str), timeout=300,
            summary=f"Run tests: {command}", dangerous=False,
        )

    def build_project(self, arguments: dict[str, Any]) -> ToolResult:
        del arguments
        if (self.root / "gradlew").exists():
            command: list[str] | str = "./gradlew assembleDebug"
        elif (self.root / "package.json").exists():
            command = "npm run build"
        elif (self.root / "Cargo.toml").exists():
            command = ["cargo", "build"]
        else:
            raise ToolError("could not detect a build system")
        return self._run_process(
            "build_project", command, shell=isinstance(command, str), timeout=600,
            summary=f"Build project: {command}", dangerous=False,
        )

    def _git(self, arguments: list[str], name: str) -> ToolResult:
        try:
            completed = subprocess.run(
                ["git", *arguments], cwd=self.root, capture_output=True, text=True,
                timeout=30, check=False,
            )
        except (OSError, subprocess.SubprocessError) as exc:
            return ToolResult(name, False, str(exc), "error")
        output = ((completed.stdout or "") + (completed.stderr or ""))[-MAX_OUTPUT_CHARS:]
        return ToolResult(name, completed.returncode == 0, output, "completed" if completed.returncode == 0 else "error")

    def git_status(self, arguments: dict[str, Any]) -> ToolResult:
        del arguments
        return self._git(["status", "--short"], "git_status")

    def git_diff(self, arguments: dict[str, Any]) -> ToolResult:
        return self._git(["diff", "--cached"] if arguments.get("cached", False) else ["diff"], "git_diff")

    def git_commit(self, arguments: dict[str, Any]) -> ToolResult:
        message = arguments.get("message")
        paths = arguments.get("paths")
        if not isinstance(message, str) or not message.strip():
            raise ToolError("message must be a non-empty string")
        if not isinstance(paths, list) or not paths or not all(isinstance(path, str) for path in paths):
            raise ToolError("paths must be a non-empty list of project paths")
        relative_paths = [self._relative(self._path(path, mutable=True)) for path in paths]
        self._approval("git_commit", f"Stage {relative_paths} and commit: {message}")
        added = subprocess.run(
            ["git", "add", "--", *relative_paths], cwd=self.root,
            capture_output=True, text=True, timeout=30, check=False,
        )
        if added.returncode != 0:
            return ToolResult("git_commit", False, added.stderr or added.stdout, "error")
        return self._git(["commit", "-m", message], "git_commit")

    def get_build_logs(self, arguments: dict[str, Any]) -> ToolResult:
        del arguments
        path = self.memory.directory / "last-command.log"
        if not path.exists():
            return ToolResult("get_build_logs", True, "No approved command output is stored yet")
        return ToolResult("get_build_logs", True, path.read_text(encoding="utf-8")[-MAX_OUTPUT_CHARS:])
