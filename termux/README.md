# Mobile Code CLI for Termux

`mobile-code-cli` is a terminal coding agent for Termux. It is separate from the Android app in the parent directory and uses only the Python standard library at runtime.

It can inspect a project, edit files, search code, run tests and builds, use Git, and converse with a local model through llama.cpp's OpenAI-compatible server API.

## Requirements

- Termux with Python 3.10 or newer.
- A GGUF model and a llama.cpp server.
- Git for Git tools (optional for other tools).

Install the basic tools:

```bash
pkg update
pkg install python git
```

If your Termux repositories provide the llama.cpp package, install it with `pkg install llama.cpp`; otherwise use an existing llama.cpp build. Check which server executable is available:

```bash
command -v llama-server
```

## Start a local model

Put a GGUF file somewhere Termux can read, for example `$HOME/models/model.gguf`, then start the server on loopback:

```bash
llama-server -m "$HOME/models/model.gguf" -c 4096 --host 127.0.0.1 --port 8080
```

Use the options supported by your llama.cpp version (`llama-server --help` shows them). Keep the bind address at `127.0.0.1`; do not expose the model server to a public interface. The CLI defaults to `http://127.0.0.1:8080/v1`.

## Install and run

From this repository's `termux` directory, either run without installing:

```bash
cd ~/mobile-code/termux
PYTHONPATH=. python -m mobile_code_cli --model your-model-name
```

Or install the console command:

```bash
cd ~/mobile-code/termux
python -m pip install -e .
mobile-code-cli --model your-model-name
```

Run it from the project you want to work on:

```bash
cd ~/path/to/project
mobile-code-cli
```

For a single task, pass the task as arguments:

```bash
mobile-code-cli "inspect this project and explain its structure"
mobile-code-cli "fix the failing tests"
```

Use `--model` or `MOBILE_CODE_MODEL` to select a model. If no model is supplied, the CLI asks the server for its first available model.

### Configuration

Optional configuration is read from `~/.config/mobile-code/config.json`:

```json
{
  "endpoint": "http://127.0.0.1:8080",
  "model": "your-model-name",
  "tool_calling": "auto"
}
```

`tool_calling` can be `auto`, `enabled`, or `disabled`. In `auto` mode, the CLI retries without tools if the server rejects tool schemas with HTTP 400. Environment variables `MOBILE_CODE_ENDPOINT`, `MOBILE_CODE_MODEL`, and `MOBILE_CODE_API_KEY` are also supported. An API key is only needed for a protected compatible server; do not put secrets in project files or command output.

To check connectivity:

```bash
mobile-code-cli --doctor
mobile-code-cli --list-models
```

## Interactive commands

At the `mobile-code>` prompt:

- `/help` — show commands.
- `/status` — show project, endpoint, model, and saved-turn count.
- `/models` — list models reported by the server.
- `/context` — inspect persistent project context.
- `/tools` — list available tools.
- `/history` — show saved conversation turns.
- `/quit` — exit.

Project context and conversation history are stored in `.mobile-code/` inside the project. File edits are backed up to `.mobile-code/backups/` before they overwrite or delete an existing file. You can inspect or remove that directory manually when you want to clear stored context.

## Permissions and security

The model cannot mutate anything without the CLI's approval boundary:

- Listing, reading, searching, project inspection, `git status`, and `git diff` are read-only.
- Creates, overwrites, and replacements require `y` confirmation.
- Deletes require typing `DELETE`.
- Shell commands and Python execution require approval; potentially dangerous commands require typing `APPROVE`.
- Dependency installs and Git commits require approval.
- In a non-TTY/pipe, mutating and executable tools are denied instead of being approved automatically.

The file tools reject paths outside the project, refuse to modify CLI-managed `.mobile-code` files, and refuse to read or modify common credential/key files. Shell commands run with your user's permissions and still require approval, so do not ask the model to handle secrets.

By default, non-loopback AI endpoints are rejected. `--allow-remote-provider` or `allow_remote_provider: true` explicitly permits one, and project context/source may then be sent to that provider. The default and recommended setup is a loopback-only llama.cpp server.

## Tools

The initial tool set includes `list_files`, `read_file`, `write_file`, `create_file`, `delete_file`, `search_files`, `replace_text`, `execute_command`, `execute_python`, `inspect_project`, `install_dependency`, `run_tests`, `build_project`, `git_status`, `git_diff`, `git_commit`, and `get_build_logs`.

Run the standard-library test suite from the repository root:

```bash
PYTHONDONTWRITEBYTECODE=1 PYTHONPATH=termux python -m unittest discover -s termux/tests -v
```
