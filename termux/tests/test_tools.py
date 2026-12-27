from __future__ import annotations

import json
import tempfile
import unittest
from pathlib import Path

from mobile_code_cli.memory import ProjectMemory
from mobile_code_cli.permissions import PermissionManager
from mobile_code_cli.tools import ToolExecutor


class StubPermissions:
    def __init__(self, allowed: bool = True):
        self.allowed = allowed
        self.requests = []

    def authorize(self, request):
        self.requests.append(request)
        return self.allowed


class ToolExecutorTests(unittest.TestCase):
    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory()
        self.root = Path(self.temporary.name)
        self.permissions = StubPermissions()
        self.memory = ProjectMemory(self.root)
        self.tools = ToolExecutor(self.root, self.permissions, self.memory)

    def tearDown(self):
        self.temporary.cleanup()

    def test_edit_search_backup_and_delete(self):
        path = self.root / "hello.txt"
        path.write_text("hello world\n", encoding="utf-8")
        self.assertEqual(self.tools.execute("read_file", {"path": "hello.txt"}).output, "hello world\n")
        self.assertIn("hello.txt:1", self.tools.execute("search_files", {"query": "world"}).output)

        result = self.tools.execute("write_file", {"path": "hello.txt", "content": "hello mobile\n"})
        self.assertTrue(result.success)
        self.assertEqual(path.read_text(encoding="utf-8"), "hello mobile\n")
        self.assertEqual(len(list((self.root / ".mobile-code" / "backups").iterdir())), 1)

        result = self.tools.execute("replace_text", {
            "path": "hello.txt", "old_text": "mobile", "new_text": "termux",
        })
        self.assertTrue(result.success)
        self.assertEqual(path.read_text(encoding="utf-8"), "hello termux\n")

        result = self.tools.execute("delete_file", {"path": "hello.txt"})
        self.assertTrue(result.success)
        self.assertFalse(path.exists())
        self.assertTrue(self.permissions.requests[-1].destructive)

    def test_non_tty_denies_mutation(self):
        output = []
        permissions = PermissionManager(interactive=False, output_fn=output.append)
        tools = ToolExecutor(self.root, permissions)
        result = tools.execute("create_file", {"path": "new.txt", "content": "hello"})
        self.assertEqual(result.status, "denied")
        self.assertFalse((self.root / "new.txt").exists())
        self.assertIn("Approval required", output[0])

    def test_path_traversal_and_credentials_are_refused(self):
        outside = self.root.parent / "outside-mobile-code.txt"
        outside.write_text("outside", encoding="utf-8")
        try:
            result = self.tools.execute("read_file", {"path": "../outside-mobile-code.txt"})
            self.assertFalse(result.success)
            self.assertIn("outside the project", result.output)
        finally:
            outside.unlink()
        (self.root / ".env").write_text("SECRET=do-not-read", encoding="utf-8")
        result = self.tools.execute("read_file", {"path": ".env"})
        self.assertFalse(result.success)
        self.assertIn("credential", result.output)
        result = self.tools.execute("write_file", {"path": ".env", "content": "changed"})
        self.assertFalse(result.success)

    def test_invalid_regex_returns_a_tool_error(self):
        result = self.tools.execute("search_files", {"query": "[", "regex": True})
        self.assertFalse(result.success)
        self.assertEqual(result.status, "error")

    def test_inspect_project_refreshes_context(self):
        (self.root / "build.gradle.kts").write_text("plugins {}", encoding="utf-8")
        (self.root / "Main.kt").write_text("fun main() {}", encoding="utf-8")
        (self.root / "package.json").write_text(json.dumps({
            "dependencies": {"react": "1.0.0"},
        }), encoding="utf-8")
        result = self.tools.execute("inspect_project", {})
        self.assertTrue(result.success)
        context = json.loads(result.output)
        self.assertIn("Kotlin", context["languages"])
        self.assertIn("Gradle", context["build_systems"])
        self.assertIn("react", context["dependencies"])
        self.assertTrue((self.root / ".mobile-code" / "context.json").exists())

    def test_dependency_names_cannot_inject_options_or_paths(self):
        for package in ("--index-url", "/tmp/package", "../package"):
            with self.subTest(package=package):
                result = self.tools.execute("install_dependency", {"package": package})
                self.assertFalse(result.success)
        self.assertTrue(self.tools._valid_package("requests"))
        self.assertTrue(self.tools._valid_package("@scope/package"))

    def test_command_execution_requires_approval(self):
        denied = ToolExecutor(self.root, StubPermissions(False))
        result = denied.execute("execute_command", {"command": "touch should-not-exist"})
        self.assertEqual(result.status, "denied")
        self.assertFalse((self.root / "should-not-exist").exists())

        allowed = ToolExecutor(self.root, StubPermissions(True))
        result = allowed.execute("execute_command", {"command": "printf hello"})
        self.assertTrue(result.success)
        self.assertIn("hello", result.output)
        self.assertTrue((self.root / ".mobile-code" / "last-command.log").exists())


if __name__ == "__main__":
    unittest.main()
