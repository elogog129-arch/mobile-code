# On-device GGUF inference

This module adapts the official `examples/llama.android/lib` binding from
[llama.cpp](https://github.com/ggml-org/llama.cpp), pinned to `v1.2.0` in
`native/llama.cpp`. The JNI implementation and Kotlin API are derived from that
binding; the upstream MIT license is included in `LICENSE`.

The module loads GGUF models directly inside the app process. It does not start a
server, open a socket, or send model data to a remote service. Supported Android
ABIs are `arm64-v8a` and `x86_64`; Android 13 (API 33) or newer is required by the
pinned binding.

To build, initialize the submodule and install Android SDK 36, NDK
`29.0.13113456`, and CMake `3.31.6` through Android Studio/SDK Manager:

```bash
git submodule update --init --recursive
./gradlew :app:assembleDebug
```

The model is selected with Android's Storage Access Framework and copied to the
app's private `files/models` directory. No broad storage permission is requested.
