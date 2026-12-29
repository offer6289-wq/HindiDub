# HindiDub

An on-device Android app (Kotlin + Jetpack Compose, `minSdk 26`, `targetSdk 35`, `arm64-v8a`) that dubs videos into Hindi **fully on the phone** with **timeline-synced audio**, saving directly to the gallery (`Movies/HindiDub`).

## Status: v1.0.0 — All 4 Phases Complete
- **Phase 1:** Local video picker (Storage Access Framework, no broad storage permission), first-run TinyASR INT4 model + Silero VAD auto-download, streaming `MediaExtractor`/`MediaCodec` audio extraction to 16 kHz mono float32, and on-device TinyASR JNI (`libtinyasr_jni.so`, 16 KB page-aligned) with word/sentence timestamps.
- **Phase 2:** ML Kit on-device segment-by-segment Hindi translation, Android Hindi `TextToSpeech` per segment (with one-tap TTS Settings button if missing), pitch-preserving WSOLA time-stretching (`0.7×–1.4×`), exact-duration silent-track placement (silence gaps stay silent), AAC encoding, `MediaMuxer` video copy (preserving resolution, FPS, and rotation), and `MediaStore` save to `Movies/HindiDub` with Open & Share actions.
- **Phase 3:** YouTube URL input via **NewPipeExtractor** (`v0.26.5`) supporting muxed MP4 and adaptive MP4+M4A streams with ranged download progress and plain-language errors.
- **Phase 4:** Long-video hardening (1–3 hours) with streaming/temp files, `dataSync` foreground service, progress notification with **Cancel** button, partial `WakeLock`, free-disk check, and automatic temp-file cleanup on success, error, or cancellation.

## Honest Limits
- **TinyASR is speech-to-text only.** Hindi voice synthesis uses Android's installed Hindi `TextToSpeech` engine.
- **Hindi voice quality** depends on the phone's installed Hindi TTS voice.
- **YouTube extraction** can break when YouTube changes things; local video file dubbing always works.
- **Very long videos (1–3 hours)** take time and battery; keep the phone charging.

## Build Instructions

```bash
# 1. Clone & build TinyASR static library for arm64-v8a
./scripts/build_tinyasr_android.sh

# 2. Run unit tests & build debug APK
gradle testDebugUnitTest assembleDebug
```

Output APK: `app/build/outputs/apk/debug/app-debug.apk`

## Licensing & Credits
- Speech recognition & INT4 Zipformer models: [dkaraush/tinyasr](https://github.com/dkaraush/tinyasr) (Apache-2.0) + [Silero VAD](https://github.com/snakers4/silero-vad) (MIT).
- Translation: Google ML Kit Translate on-device (free, offline after model download).
- YouTube extraction: [TeamNewPipe/NewPipeExtractor](https://github.com/TeamNewPipe/NewPipeExtractor) (GPL-3.0-or-later).
