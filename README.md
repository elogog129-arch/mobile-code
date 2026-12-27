# Mobile Code

Mobile Code is an Android on-device software-development agent with a standalone Termux CLI implementation available on the Termux task branch.

## Android app: local GGUF inference

The app can load a GGUF model directly inside the APK using the pinned official llama.cpp Android binding. It does not require a remote AI provider or a local network server.

### Requirements

- Android 13 (API 33) or newer on `arm64-v8a` or `x86_64`.
- Android SDK platform 36.
- Android NDK `29.0.13113456`.
- CMake `3.31.6`.
- JDK 17.

Install the SDK/NDK/CMake packages through Android Studio or SDK Manager, then initialize the pinned engine submodule:

```bash
git submodule update --init --recursive
./gradlew :app:assembleDebug
```

The native module is based on the official `examples/llama.android/lib` binding from llama.cpp `v1.2.0`; its license and adaptation notes are in `native/llama.android/`.

### Use

1. Tap **Choose GGUF model** and select a `.gguf` file with Android's document picker.
2. The app validates the header, copies the model to private app storage, and loads it on-device.
3. Customize the agent name, instructions, and maximum new tokens, then save the settings. Reload the model after changing instructions.
4. Send prompts in the conversation panel. Generation happens locally and can be cancelled by leaving the screen.

The app requests no storage or network permissions. Models are stored under the app's private `files/models` directory, and cloud backup is disabled. Model quality, memory use, and generation speed depend on the phone and the selected GGUF quantization; small quantized models are recommended for phones with limited RAM.

### Tests

```bash
./gradlew :app:testDebugUnitTest
```

## Termux CLI

The separate Termux task branch provides `mobile-code-cli`, an interactive or one-shot coding agent that can use a local llama.cpp server. Its setup guide is in `termux/README.md` on that branch.
