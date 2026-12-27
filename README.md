# Mobile Code

Mobile Code is an Android mobile software-development agent prototype. It combines project-aware file browsing and editing, persistent AI conversations, project memory, and approval-gated development commands on a phone.

## Included

- SAF-backed projects with persistent read/write URI permission grants
- Recursive file inspection, text editor tabs, file creation, and deletion
- Timestamped backups before approved edits and deletes
- OpenAI-compatible, Ollama, and llama.cpp chat endpoints
- Encrypted API-key storage and persistent per-project conversations
- Editable project memory stored locally
- Approval-gated Git, test, and build command handoff to Termux
- Local command policy checks and command history

## Build

Use JDK 17 and an Android SDK with platform 34 installed:

```bash
./gradlew testDebugUnitTest
./gradlew assembleDebug
```

The application ID is `com.elogog.mobilecode`.

## Security model

Reading files is read-only until the user approves a modification. Saves and deletes require confirmation and attempt to create a backup first. Commands are never executed directly by the Android app; they require approval and are copied to the clipboard for review in Termux. API keys are stored with Android encrypted preferences and are never hardcoded.

Conversation text and the selected project name are sent to the configured AI endpoint. Project file contents are not attached automatically. Review the endpoint and provider before entering an API key.

## Termux limitation

Standard Android apps cannot directly spawn a shell or capture another app's terminal output. This version therefore opens Termux and copies the approved command instead of claiming to execute it in-process. Install Termux from a trusted source to use the handoff. Remote SSH and build execution can be added through Termux or a desktop development environment without weakening these approval boundaries.
