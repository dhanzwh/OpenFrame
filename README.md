# OpenFrame

**An open-source Android video player exploring real-time frame interpolation.**

OpenFrame is an Android-first project exploring smooth, high-frame-rate video playback through a modular player and interpolation architecture. The project compiles against the latest Android SDK (API 37, Android 17 Cinnamon Bun preview), targets API 36 and runs automated smoke tests on an Android 16 (API 36) emulator. Device-specific ROM requirements are not part of the compatibility contract.

> **Status:** Early development · Phase 2: interpolation foundation  
> The timing, metadata, ownership and asynchronous backend contracts are in place. A diagnostic ImageReader/YUV ingress bridge can transfer matched acquired images into the bounded frame queue, but its surface is not connected to Media3's decoder. No live decoded pixels reach an interpolation backend and no intermediate frames are generated. The normal app player still uses Media3's default renderer.

## Goals

- Build reliable local video playback using Android hardware decoding.
- Establish playback lifecycle, audio synchronization and frame pacing.
- Design a modular pipeline for future GPU and neural interpolation backends.
- Measure sustained performance, latency, dropped frames, battery use and thermals on real devices.
- Remain free, offline-first and usable without an account, advertisements or subscriptions.

## Roadmap

### Phase 1 — Player foundation
- [x] Android project scaffold, Material 3 UI and Media3 playback.
- [x] Local media selection, playback controls, seeking and track selection, with Media3 audio-focus handling.
- [x] Playback lifecycle handling and basic diagnostics.
- [x] GitHub Actions unit-test, Android Lint and debug-build workflow with APK/lint-report artifacts.
- [x] Android 16 emulator launch smoke test in CI.
- [ ] Optional physical-device runtime smoke test.

### Phase 2 — Interpolation foundation (in progress)
- [x] Timestamp planner, frame metadata and colour/HDR descriptors.
- [x] Bounded decoded-frame queue, shared lease and adjacent-pair assembly.
- [x] Asynchronous backend contract and bounded metrics primitives.
- [x] Bounded Media3 frame-handler queue and pass-through sink prototype.
- [x] Opt-in renderer factory using Media3's protected renderer extension point.
- [x] Diagnostic YUV_420_888 ImageReader source, YUV descriptor adapter, bounded PTS/Image association, affine timestamp mapper and ownership-safe ingress into the bounded frame queue (decoder connection still pending).
- [ ] Hardware validation of surface lifecycle, seeking, readiness and A/V synchronization.
- [ ] Prove decoded pixel/texture access and a safe intermediate-frame output path.

### Later phases
3. Classical GPU interpolation: motion estimation and intermediate-frame synthesis.
4. Neural interpolation: evaluate model/runtime options and license obligations.
5. Advanced playback: higher refresh rates, HDR-aware processing and experimental codec motion vectors.

See [the roadmap](docs/ROADMAP.md), [architecture notes](docs/ARCHITECTURE.md), [decoded-pixel acquisition investigation](docs/PIXEL_ACQUISITION.md) and [device-validation checklist](docs/DEVICE_VALIDATION.md).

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

Requirements: Android Studio, JDK 17, Android 17 SDK Platform (API 37 preview), and Gradle 9.6.0. The app currently targets API 36.

Open the repository in Android Studio and sync the Gradle project. The committed Gradle Wrapper pins Gradle 9.6.0, so a separate Gradle installation is not required. Build with:

    ./gradlew :app:assembleDebug

On Windows:

    gradlew.bat :app:assembleDebug

The debug APK is generated under app/build/outputs/apk/debug/.

## Device strategy

CI uses an Android 16 (API 36) emulator for automated UI smoke tests. The app's minimum supported OS remains Android 8.0 (API 26); compile/target SDK versions do not force a device ROM or OEM skin. Physical-device testing is still needed for codec quirks, audio focus interactions, thermals and sustained GPU performance. No specific tablet or AOSP-derived ROM is required to complete Phase 1.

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
