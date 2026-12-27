from __future__ import annotations

import unittest

from mobile_code_cli.config import Config
from mobile_code_cli.errors import ConfigurationError
from mobile_code_cli.provider import message_content, tool_calls


class ConfigTests(unittest.TestCase):
    def test_loopback_endpoint_is_normalized(self):
        config = Config(endpoint="http://127.0.0.1:8080")
        self.assertEqual(config.chat_url, "http://127.0.0.1:8080/v1/chat/completions")
        self.assertEqual(config.models_url, "http://127.0.0.1:8080/v1/models")

    def test_remote_endpoint_requires_explicit_opt_in(self):
        with self.assertRaises(ConfigurationError):
            Config(endpoint="https://ai.example.com/v1")
        config = Config(endpoint="https://ai.example.com/v1", allow_remote_provider=True)
        self.assertEqual(config.endpoint, "https://ai.example.com/v1")

    def test_invalid_values_are_configuration_errors(self):
        with self.assertRaises(ConfigurationError):
            Config(timeout="120")
        with self.assertRaises(ConfigurationError):
            Config(tool_calling=[])

    def test_response_helpers(self):
        response = {"choices": [{"message": {"content": "hello", "tool_calls": [{"id": "1"}]}}]}
        self.assertEqual(message_content(response), "hello")
        self.assertEqual(tool_calls(response), [{"id": "1"}])


if __name__ == "__main__":
    unittest.main()
