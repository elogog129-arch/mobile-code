from __future__ import annotations

import tempfile
import unittest
from pathlib import Path

from mobile_code_cli.agent import CodingAgent
from mobile_code_cli.config import Config
from mobile_code_cli.errors import ProviderError
from mobile_code_cli.permissions import PermissionManager


class StubPermissions:
    def authorize(self, request):
        return True


class FakeProvider:
    def __init__(self, responses):
        self.responses = list(responses)
        self.config = Config(model="test-model")
        self.calls = []

    def list_models(self):
        return ["test-model"]

    def chat(self, messages, tools=None):
        self.calls.append({"messages": messages, "tools": tools})
        response = self.responses.pop(0)
        if isinstance(response, Exception):
            raise response
        return response


def text_response(text):
    return {"choices": [{"message": {"role": "assistant", "content": text}}]}


def tool_response(name, arguments, call_id="call-1"):
    return {"choices": [{"message": {
        "role": "assistant",
        "content": "",
        "tool_calls": [{
            "id": call_id,
            "type": "function",
            "function": {"name": name, "arguments": arguments},
        }],
    }}]}


class AgentTests(unittest.TestCase):
    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory()
        self.root = Path(self.temporary.name)
        (self.root / "hello.txt").write_text("hello from project", encoding="utf-8")

    def tearDown(self):
        self.temporary.cleanup()

    def make_agent(self, provider, output=None):
        return CodingAgent(
            self.root,
            Config(model="test-model"),
            StubPermissions(),
            output_fn=(output or (lambda message: None)),
            provider=provider,
        )

    def test_tool_call_is_executed_and_returned_to_model(self):
        provider = FakeProvider([
            tool_response("read_file", '{"path": "hello.txt"}'),
            text_response("I read the file."),
        ])
        agent = self.make_agent(provider)
        answer = agent.run_task("read hello.txt")
        self.assertEqual(answer, "I read the file.")
        self.assertEqual(len(provider.calls), 2)
        self.assertEqual(provider.calls[1]["messages"][-1]["role"], "tool")
        self.assertIn("hello from project", provider.calls[1]["messages"][-1]["content"])
        self.assertEqual([item["role"] for item in agent.memory.history()], ["user", "assistant"])

    def test_auto_falls_back_when_tool_schemas_are_rejected(self):
        output = []
        provider = FakeProvider([
            ProviderError("bad tools", status=400),
            text_response("text only answer"),
        ])
        agent = self.make_agent(provider, output.append)
        self.assertEqual(agent.run_task("hello"), "text only answer")
        self.assertIsNotNone(provider.calls[0]["tools"])
        self.assertIsNone(provider.calls[1]["tools"])
        self.assertIn("text-only", output[0])

    def test_disabled_tools_are_not_sent(self):
        provider = FakeProvider([text_response("plain answer")])
        agent = CodingAgent(
            self.root,
            Config(model="test-model", tool_calling="disabled"),
            PermissionManager(interactive=False),
            provider=provider,
        )
        self.assertEqual(agent.run_task("hello"), "plain answer")
        self.assertIsNone(provider.calls[0]["tools"])


if __name__ == "__main__":
    unittest.main()
