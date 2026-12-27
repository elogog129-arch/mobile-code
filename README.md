# Mobile Code

Mobile Code is an Android mobile software-development agent. It is intended to provide project-aware file editing, AI-assisted coding, terminal and Git workflows, and explicit permission boundaries on a phone.

## Project status

The repository contains the minimal Kotlin Android application skeleton and a standalone Termux CLI implementation under [`termux/`](termux/README.md).

## Android build

Use JDK 17 and an Android SDK with platform 34 installed:

```bash
./gradlew assembleDebug
```

The application ID is `com.elogog.mobilecode`.

## Termux CLI

The Termux version provides `mobile-code-cli`, an interactive or one-shot coding agent that can use a local llama.cpp server. See the [Termux setup and usage guide](termux/README.md) for installation, loopback server configuration, permissions, and tools.

Quick start:

```bash
cd termux
PYTHONPATH=. python -m mobile_code_cli --model your-model-name
```
