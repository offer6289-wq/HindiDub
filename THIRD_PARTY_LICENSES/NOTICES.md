# Third-Party Licenses & Notices

HindiDub uses the following open-source libraries and models (downloaded on-device on first use; model weights are not bundled inside the APK):

1. **TinyASR** (`dkaraush/tinyasr`) — Apache License 2.0
   - Silero VAD (`snakers4/silero-vad`) — MIT License
2. **sherpa-onnx v2.0.4** (`k2-fsa/sherpa-onnx`) — Apache License 2.0
3. **piper-phonemize v1.6.1** (`csukuangfj/piper-phonemize`, includes espeak-ng data) — GPL-3.0
4. **Piper Hindi (`hi_IN-rohan-medium`)**
   - Voice trained from the **IIT Madras IndicTTS Hindi Mono Male** dataset (`https://www.iitm.ac.in/donlab/indictts`). Attribution required.
5. **Kokoro-82M (`kokoro-multi-lang-v1_0`)** — Apache License 2.0
6. **Supertonic 3 (`sherpa-onnx-supertonic-3-tts-int8-2026-05-11`)**
   - Model weights licensed under **BigScience Open RAIL-M License** — full text included at [SUPERTONIC_OPENRAIL_M_LICENSE.txt](SUPERTONIC_OPENRAIL_M_LICENSE.txt).
   - **Disclosure:** Audio produced by HindiDub neural TTS models is **machine-generated synthetic speech** and should be labeled appropriately when shared or published.
7. **NewPipeExtractor v0.26.5** (`TeamNewPipe/NewPipeExtractor`) — GPL-3.0-or-later
8. **Google ML Kit Translate** — Google ML Kit Terms of Service (free on-device inference)
9. **Apache Commons Compress** — Apache License 2.0
10. **whisper.cpp v1.9.6** (`ggml-org/whisper.cpp`) — MIT License
    - Built as isolated `libwhisper_jni.so` (static `ggml`, hidden visibility, 16 KB page aligned).
11. **OpenAI Whisper GGML weights (`ggerganov/whisper.cpp`)** — MIT License
    - `ggml-large-v3-turbo-q5_0.bin`, `ggml-small.en-q5_1.bin`, `ggml-small-q5_1.bin`, `ggml-base.en-q5_1.bin`, `ggml-tiny.en-q5_1.bin`.
    - All downloaded on demand inside the app (not bundled in the APK), SHA-256 verified.
12. **llama.cpp v1.2.0** (`ggml-org/llama.cpp`) — MIT License
    - Built as isolated `libllama_jni.so` (static `ggml`, hidden visibility, 16 KB page aligned).
13. **Qwen2.5 & Qwen3 GGUF models** — Apache License 2.0
    - `Qwen/Qwen3-4B-GGUF` (`Qwen3-4B-Q4_K_M.gguf`, `2,497,280,256` bytes)
    - `ggml-org/Qwen3-1.7B-GGUF` (`Qwen3-1.7B-Q4_K_M.gguf`, `1,282,439,264` bytes)
    - `Qwen/Qwen2.5-1.5B-Instruct-GGUF` (`qwen2.5-1.5b-instruct-q4_k_m.gguf`, `1,117,320,736` bytes)
    - `Qwen/Qwen3-0.6B-GGUF` (`Qwen3-0.6B-Q8_0.gguf`, `639,446,688` bytes)
    - `Qwen/Qwen2.5-0.5B-Instruct-GGUF` (`qwen2.5-0.5b-instruct-q4_k_m.gguf`, `491,400,032` bytes)
    - Qwen2.5-3B is intentionally excluded due to its non-commercial license.
