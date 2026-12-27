from __future__ import annotations

import argparse
import os
import sys
from pathlib import Path

from . import __version__
from .agent import CodingAgent
from .config import Config, load_config
from .errors import ConfigurationError, MobileCodeError, ProviderError
from .permissions import PermissionManager
from .provider import LlamaCppProvider


def _parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        prog="mobile-code-cli",
        description="A project-aware coding agent for Termux with a local llama.cpp model.",
    )
    parser.add_argument("task", nargs="*", help="development task; omit for interactive mode")
    parser.add_argument("--project", default=os.getcwd(), help="project root (default: current directory)")
    parser.add_argument("--endpoint", help="llama.cpp OpenAI-compatible base URL")
    parser.add_argument("--model", help="model name reported by llama.cpp")
    parser.add_argument("--no-tools", action="store_true", help="disable model tool calling")
    parser.add_argument(
        "--allow-remote-provider",
        action="store_true",
        help="allow a non-loopback AI endpoint (project data will be sent there)",
    )
    parser.add_argument("--list-models", action="store_true", help="list models and exit")
    parser.add_argument("--doctor", action="store_true", help="check project and provider connectivity")
    parser.add_argument("--version", action="version", version=f"%(prog)s {__version__}")
    return parser


def _config_from_args(args: argparse.Namespace) -> Config:
    config = load_config()
    return config.with_overrides(
        endpoint=args.endpoint,
        model=args.model,
        allow_remote_provider=True if args.allow_remote_provider else None,
        tool_calling="disabled" if args.no_tools else None,
    )


def main(argv: list[str] | None = None) -> int:
    args = _parser().parse_args(argv)
    try:
        config = _config_from_args(args)
        root = Path(args.project).expanduser().resolve()
        if not root.is_dir():
            raise ConfigurationError(f"project directory does not exist: {root}")
        provider = LlamaCppProvider(config)
        if args.list_models:
            models = provider.list_models()
            print("\n".join(models) if models else "No models reported")
            return 0
        if args.doctor:
            print(f"Project: {root}")
            print(f"Endpoint: {config.endpoint}")
            print(f"Tool calling: {config.tool_calling}")
            models = provider.list_models()
            print("Models: " + (", ".join(models) if models else "none reported"))
            return 0
        interactive = sys.stdin.isatty()
        permissions = PermissionManager(interactive=interactive)
        agent = CodingAgent(root, config, permissions, provider=provider)
        if args.task:
            answer = agent.run_task(" ".join(args.task))
            print(answer)
            return 0
        agent.interactive()
        return 0
    except KeyboardInterrupt:
        print("\nCancelled", file=sys.stderr)
        return 130
    except (MobileCodeError, OSError) as exc:
        print(f"error: {exc}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
