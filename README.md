# HindiDub

An on-device Android app (Kotlin + Jetpack Compose, `minSdk 26`, `targetSdk 35`, `arm64-v8a`) that dubs videos into Hindi **fully on the phone** with **smooth, timeline-synced neural Hindi speech**.

## What's Fixed in v1.2.2
- **Fixed `Cannot coerce value to an empty range: maximum 1.48 is less than minimum ...` crash** across Piper, Kokoro, and Supertonic 3 during re-synthesis when a fast segment's `currentSpeed` was between `1.40×` and `1.46×` (causing `currentSpeed + 0.08f > MAX_MODEL_SPEED (1.48f)`).
- **Hardened end-of-video timeline bounds** in `TimelineMath` and `WsolaTimeStretcher` so no `.coerceIn(...)` call can ever receive an empty range.

## What's Fixed in v1.2.1
- **Fixed Piper & Kokoro `Could not initialize Hindi phonemizer (code 0)`:** `piperPhonemizeInitialize()` returns `22050` on the first call and `0` when already initialized (`-1` on failure). Now tracks initialization **process-wide**, treats `>= 0` as success, and auto-recovers incomplete `espeak-ng-data` extractions.
- **Hardened Supertonic 3 & Real TTS Error Reporting:** Uses 2 CPU threads for Supertonic 3 (matching upstream `sherpa-onnx` defaults for its 4 ONNX sessions) with automatic 1-thread fallback, normalizes Devanagari danda (`।` → `.`) for Supertonic's frontend, verifies all required model files on load, guards against null native returns, and shows real TTS error details instead of hiding them behind a generic internet-connection message.

## What's New in v1.2.0
- **Custom HindiDub App Logo:** Applied as adaptive launcher icon (rounded square & circle safe-zone) and inside the app header.
- **Zero-Truncation Hindi Speech Fitting:** Never cuts words off mid-sentence. Uses calibrated per-model/voice speed estimation, post-synthesis duration checks with faster re-synthesis (up to `1.48×`), natural spillover into following silence gaps, and gentle WSOLA residue fitting (`0.90×–1.50×`).
- **Voice Preview (`Voice suno`):** Preview every model and every speaker (Piper Rohan, Kokoro 4 Hindi voices, Supertonic 10 voices) right in Settings with disk caching, stop control, and download-then-preview when missing.
- **Live Process Stepper:** Real stage-by-stage checklist showing ticks for done, `"Cached"` pills on cache hits, active spinner with `"Awaaz ban rahi hai: X / Y"` and latest transcribed/Hindi lines, overall `%`, and live elapsed timer synced with the foreground notification.
- **In-App Playback (`Yahin dekho / suno`):** Play finished videos (`VideoView`) or audio-only outputs (`MediaPlayer`) inside the app with play/pause, seek bar, MediaStore & SAF URI support, and external player fallback.

## What's New in v1.1.0
- **Three Selectable Neural Hindi TTS Models** (via `sherpa-onnx v2.0.4` — downloaded on demand in Settings, NOT bundled in the APK):
  - **Piper Hindi (`hi_IN-rohan-medium`)** — `64 MB` (`67,221,139` bytes), 22.05 kHz, fastest & lightest (single male voice).
  - **Kokoro-82M Hindi (`kokoro-multi-lang-v1_0`)** — `334 MB` (`349,894,751` bytes), 24 kHz, most natural (`hf_alpha`/`hf_beta` female `sid 31–32`, `hm_omega`/`hm_psi` male `sid 33–34`, default `33`).
  - **Supertonic 3 Hindi (`int8`)** — `123 MB` (`128,774,318` bytes), 44.1 kHz, balanced speed & quality (10 voices: `F1–F5` `sid 0–4`, `M1–M5` `sid 5–9`, default `5`).
- **Proper Hindi Phonemization:** Uses `com.github.csukuangfj.piper-phonemize:piper-phonemize:v1.6.1` with explicit `"hi"` language code for Piper & Kokoro (`GenerationConfig.phonemeCodepoints`), and Devanagari text directly with `extra = {"lang": "hi"}` for Supertonic.
- **Full In-App Model Manager:** Progress bar, cancel, retry, exact size + SHA-256 checksum verification, safe `.tar.bz2` extraction (deletes archive afterwards), delete button, Download All, and automatic download if you start dubbing with an undownloaded model.
- **Smoother, Non-Stuttering Speech:** Merges tiny choppy fragments into natural sentence-level segments, normalizes Hindi text (symbols, URLs, danda prosody), prefers the neural model's own speed parameter (`0.85×–1.25×`), keeps WSOLA gentle (`0.88×–1.18×`), trims leading/trailing silence, and allows natural spillover into trailing silence gaps without overlapping the next line.
- **Output Type Option:** Choose **Dubbed Audio Only** (fast route — M4A/AAC or streaming WAV, no video copy/mux; YouTube downloads audio stream only!) or **Dubbed Video (MP4)**.
- **Custom Save Folder:** Choose any folder with Android's Storage Access Framework (`ACTION_OPEN_DOCUMENT_TREE`) with persisted permission and collision-safe naming (defaults to `Movies/HindiDub` for video and `Music/HindiDub` for audio via `MediaStore`).
- **Transcript & Translation Cache:** Cached by YouTube URL or local file identity/size/duration + source language — switching TTS models skips ASR & translation and only regenerates voice! Clear cache button & size shown in Settings.

## Honest Limits & Licenses
- Generated Hindi audio is **machine-generated synthetic speech**.
- **Piper Hindi (Rohan)** is trained on the IIT Madras IndicTTS Hindi Mono Male dataset (attribution required).
- **Kokoro-82M** weights are Apache-2.0.
- **Supertonic 3** weights are licensed under **BigScience Open RAIL-M** (see [THIRD_PARTY_LICENSES/SUPERTONIC_OPENRAIL_M_LICENSE.txt](THIRD_PARTY_LICENSES/SUPERTONIC_OPENRAIL_M_LICENSE.txt)).
- See full notices in [THIRD_PARTY_LICENSES/NOTICES.md](THIRD_PARTY_LICENSES/NOTICES.md).
- YouTube extraction can break when YouTube changes things; local gallery video dubbing always works.
- Very long videos (1–3 hours) take time and battery; keep your phone charging.

## Build Instructions

```bash
# 1. Download sherpa-onnx v2.0.4 Android AAR into app/libs/
mkdir -p app/libs
curl -fL "https://github.com/k2-fsa/sherpa-onnx/releases/download/v2.0.4/sherpa-onnx-2.0.4.aar" -o app/libs/sherpa-onnx-2.0.4.aar

# 2. Clone & build TinyASR static library for arm64-v8a
./scripts/build_tinyasr_android.sh

# 3. Run unit tests & build debug APK
gradle testDebugUnitTest assembleDebug
```
