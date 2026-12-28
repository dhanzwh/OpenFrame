# OpenFrame

**An open-source Android video player with its own real-time frame interpolation engine.**

OpenFrame is an Android-first project exploring smooth, high-frame-rate video playback through a modular player and interpolation architecture. Android 16 on a Pixel/AOSP-derived ROM is the primary compatibility reference. The Poco Pad is an optional test device, not a required target for Phase 1 completion.

> **Status:** Early development · Phase 1: player foundation  
> OpenFrame does not yet implement frame interpolation and is not a production-ready player.

## Goals

- Build reliable local video playback using Android hardware decoding.
- Establish playback lifecycle, audio synchronization and frame pacing.
- Design a modular pipeline for future GPU and neural interpolation backends.
- Measure sustained performance, latency, dropped frames, battery use and thermals on real devices.
- Remain free, offline-first and usable without an account, advertisements or subscriptions.

## Roadmap

### Phase 1 — Player foundation
- [x] Android project scaffold and development documentation.
- [x] Material 3 system light/dark theme baseline.
- [x] Media3 playback dependencies.
- [x] Local media selection and playback (implementation; runtime validation recommended).
- [x] Playback controls and seeking (Media3 controller).
- [x] Audio/subtitle track selection.
- [x] Basic playback diagnostics (state, video dimensions/frame rate, track counts).
- [x] GitHub Actions debug-build workflow.
- [ ] Optional physical-device runtime smoke test.

### Later phases
1. Interpolation foundation: decoded-frame boundary, timestamps, buffers and renderer integration.
2. GPU interpolation: motion estimation and intermediate-frame synthesis.
3. Performance: asynchronous processing, adaptive quality and thermal-aware fallback.
4. Neural interpolation: evaluate RIFE/NCNN Vulkan and other compatible models.
5. Advanced playback: higher refresh rates, HDR-aware processing and experimental codec motion vectors.

See [the roadmap](docs/ROADMAP.md), [architecture notes](docs/ARCHITECTURE.md) and [optional runtime-validation checklist](docs/DEVICE_VALIDATION.md).

## Technology

| Area | Technology |
|---|---|
| Application | Kotlin |
| UI | Jetpack Compose + Material 3 |
| Playback | AndroidX Media3 |
| Hardware decoding | Android MediaCodec |
| Native processing | C++ / Android NDK, when justified |
| GPU processing | OpenGL ES and/or Vulkan, subject to device testing |
| Build | Gradle, Android Gradle Plugin, GitHub Actions |

The initial dependency set is intentionally small. Native and AI dependencies will be evaluated only when the playback foundation is validated.

## Build

Requirements: Android Studio, JDK 17, Android SDK Platform 35 and Gradle 8.11.1.

Open the repository in Android Studio and sync the Gradle project. The GitHub Actions workflow uses Gradle 8.11.1. If that version is installed locally, run:

    gradle :app:assembleDebug

The debug APK is generated under app/build/outputs/apk/debug/.

## Device strategy

Android 16 on a Pixel/AOSP-derived ROM is the primary compatibility reference. The Poco Pad with Snapdragon 7s Gen 2 and Adreno 710 can be used for additional testing, but is not a Phase 1 completion requirement. API availability does not guarantee useful GPU performance; capabilities and sustained performance must be measured on-device before making performance claims.

## Licensing and attribution

Original OpenFrame project code is licensed under Apache License 2.0; see [LICENSE](LICENSE). Third-party libraries, tools, models, media and assets retain their respective owners' licenses and terms. They are not relicensed by this repository.

Every dependency or asset added later must be recorded with its exact version, owner, upstream URL, license identifier and required notices in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md). No third-party model weights or media are bundled at this stage.

## Contributing

Read [CONTRIBUTING.md](CONTRIBUTING.md) before opening a pull request. Please discuss substantial architectural changes in an issue first.

## Principles

- No ads, subscriptions, paywalls or mandatory accounts.
- Local playback by default.
- No unlicensed redistribution of dependencies, models or media.
- Performance claims must be supported by reproducible measurements.
- Optional processing must fail safely to ordinary playback.

## Disclaimer

OpenFrame is an independent project. It is not affiliated with or endorsed by SmoothVideo Project (SVP), Qualcomm, Google or the Android Open Source Project.
