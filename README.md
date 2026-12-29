# HindiDub

An on-device Android app (Kotlin + Jetpack Compose, `minSdk 26`, `targetSdk 35`, `arm64-v8a`) that dubs videos into Hindi fully on the phone with timeline-synced audio.

> **Current status: Phase 1 complete**
> - Local video picking via Storage Access Framework (no broad storage permission)
> - First-run auto-download of TinyASR INT4 speech model + Silero VAD (with progress bars and retry)
> - Streaming `MediaExtractor`/`MediaCodec` audio extraction and downmix/resampling to 16 kHz mono float32
> - On-device TinyASR (`dkaraush/tinyasr`, Apache-2.0) Rust C API built for `arm64-v8a` via NDK/JNI (`libtinyasr_jni.so`, 16 KB page aligned)
> - Timestamped transcript segments with expandable word-level timestamps

## Roadmap
- **Phase 1 (done):** App skeleton, local file picker, streaming audio extraction, TinyASR transcription with timestamps.
- **Phase 2 (next):** ML Kit on-device Hindi translation, Android Hindi `TextToSpeech` per segment, WSOLA / rate fitting (0.7×–1.4×), silent-track timeline placement, AAC encode + `MediaMuxer` mux + `MediaStore` save to `Movies/HindiDub`.
- **Phase 3:** YouTube URL input via NewPipeExtractor with download progress.
- **Phase 4:** Long-video hardening (foreground service, cancel notification, chunked temp files, cleanup) and polish.

## Build Instructions

```bash
# 1. Build TinyASR static library for arm64-v8a
./scripts/build_tinyasr_android.sh

# 2. Run unit tests & build debug APK
gradle testDebugUnitTest assembleDebug
```

Output APK: `app/build/outputs/apk/debug/app-debug.apk`

## Honest Limits
- **TinyASR is speech-to-text only.** It cannot generate voice; Hindi voice synthesis uses Android's installed Hindi `TextToSpeech` engine (Phase 2).
- **Hindi voice quality** depends on the Hindi TTS voice installed on your phone.
- **YouTube extraction** (Phase 3) can break when YouTube changes things; local video file dubbing always works.
- **Long videos (1–3 hours)** take time and battery; keep the phone charging.

## Models & Licensing
- Speech recognition engine & INT4 Zipformer models: [dkaraush/tinyasr](https://github.com/dkaraush/tinyasr) (Apache-2.0) + [Silero VAD](https://github.com/snakers4/silero-vad) (MIT).
- Models are **not** bundled inside the APK. They are downloaded automatically inside the app on first run from GitHub raw (with Hugging Face fallback).
