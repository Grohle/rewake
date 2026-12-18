# Third-party notices

Rewake's own source code is MIT-licensed (see [LICENSE](LICENSE)). The release APK and the build
include the following components.

## Bundled in the APK

| Component | Licence | Notes |
|---|---|---|
| [llama.cpp](https://github.com/ggml-org/llama.cpp) (`llama-server`, tag v1.2.0) | MIT | Built by `scripts/build-llama-server.sh`, shipped as `libllama_server.so` |
| [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) 1.13.8 (static onnxruntime) | Apache-2.0 | Offline text-to-speech. Fetched by `scripts/fetch-sherpa.sh` |
| [ONNX Runtime](https://github.com/microsoft/onnxruntime) (inside sherpa-onnx) | MIT | |
| [espeak-ng](https://github.com/espeak-ng/espeak-ng) (inside sherpa-onnx) | **GPL-3.0** | Phonemizer for Piper voices. Because of it, **the APK as a whole is distributed under the GPL-3.0**. The complete corresponding source is this repository plus the upstream projects at the pinned versions |
| [Vosk API](https://github.com/alphacep/vosk-api) (`vosk-android` 0.3.47) and Kaldi | Apache-2.0 | Offline speech recognition |
| [JNA](https://github.com/java-native-access/jna) 5.13.0 | Apache-2.0 / LGPL-2.1 | Used by Vosk |
| [ZXing core](https://github.com/zxing/zxing) 3.5.3 | Apache-2.0 | QR codes |
| [Apache Commons Compress](https://commons.apache.org/proper/commons-compress/) 1.27.1 | Apache-2.0 | Unpacks voice archives |
| AndroidX / Jetpack Compose, Kotlin, kotlinx.coroutines | Apache-2.0 | |
| [Inter](https://rsms.me/inter/) typeface | SIL OFL 1.1 | `android/app/src/main/assets/INTER-LICENSE.txt` |

## Downloaded by the user, not redistributed here

| Component | Licence | Source |
|---|---|---|
| Vosk small models (es 0.42, en-us 0.15) | Apache-2.0 | alphacephei.com |
| Qwen3 0.6B (GGUF, Q4_0) | Apache-2.0 | Hugging Face (unsloth) |
| FunctionGemma 270M (GGUF) | Gemma terms of use | Hugging Face (ggml-org) |
| Piper voices (davefx, sharvard, carlfm, lessac, amy) | See each voice's MODEL_CARD (mostly CC BY / MIT / public-domain datasets) | sherpa-onnx `tts-models` releases |
| Tailscale static binaries | BSD-3-Clause | pkgs.tailscale.com (downloaded and verified by `03-build-system-image.sh`) |
| LineageOS GSI (AndyYan's builds, TrebleDroid based) | Apache-2.0 / GPL-2.0 (kernel not included) | Downloaded by you |

## Data

- Weather data by [Open-Meteo](https://open-meteo.com), CC BY 4.0.
