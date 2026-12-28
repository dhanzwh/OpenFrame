# OpenFrame Roadmap

Status: Planned, In progress, Implemented; validation pending, Completed or Blocked. Status reflects implementation and validation, not aspiration.

## Phase 1 — Player foundation

**Goal:** establish stable Android playback before introducing frame interpolation.

**Platform baseline:** Android 16 on a Pixel/AOSP-derived ROM is the primary compatibility reference. The Poco Pad is a useful optional test device, not a required gate. Phase 1 does not require device-specific testing on that tablet.

| Task | Status | Acceptance criteria |
|---|---|---|
| Android project scaffold | Completed | Gradle project, app module and launcher activity exist |
| Material 3 system theme | Completed | UI follows Android light/dark system setting |
| Media3 dependency baseline | Completed | Playback framework declared and version pinned |
| Local media picker | Implemented; validation pending | User selects a local video through Storage Access Framework |
| Media3 playback screen | Implemented; validation pending | Selected video plays, pauses and seeks |
| Audio/subtitle controls | Implemented; validation pending | Available audio and subtitle tracks can be inspected and selected; subtitle disable is supported by Media3 dialog |
| Lifecycle handling | Implemented; validation pending | Playback pauses in background, resumes when appropriate, and player is released on disposal |
| Playback diagnostics | Implemented; validation pending | Playback state, video dimensions/frame rate and audio/subtitle track counts are surfaced |
| CI build | Completed | GitHub Actions successfully builds and uploads the debug APK |
| Device validation | Optional; not a Phase 1 gate | Physical-device checks can reveal runtime/codec issues, but Phase 1 can close without a Poco Pad-specific test |

### Phase 1 completion criteria

Phase 1 can be marked complete when the Android implementation is present, the debug build passes in CI, and the repository documentation accurately describes known limitations. Physical-device testing remains recommended, but is not mandatory for closure. A successful CI build proves compilation and packaging only; it does not prove every codec, track-selection path or lifecycle transition works at runtime.

## Phase 2 — Interpolation foundation

- Specify frame timestamps, pixel formats, colour metadata and buffer ownership.
- Prototype decoded-frame acquisition and rendering integration.
- Establish latency and frame-pacing instrumentation.
- Define backend interface and safe bypass path.
- Validate on Android 16 Pixel/AOSP as the primary reference; use additional devices for broader compatibility.

## Phase 3 — Classical GPU interpolation

- Evaluate shader-based optical-flow approaches.
- Handle occlusion, scene cuts and motion boundaries.
- Benchmark GPU time, memory, dropped frames and thermal behaviour.
- Support adaptive fallback to original-rate playback.

## Phase 4 — Neural interpolation

- Audit code, model-weight and dataset licenses independently.
- Evaluate NCNN/Vulkan and alternative runtimes.
- Benchmark quality, latency, memory and sustained thermals.
- Keep model downloads optional and disclose provenance.

## Phase 5 — Advanced playback

- Higher refresh-rate output where supported.
- HDR-aware processing and output.
- More interpolation ratios and quality controls.
- Experimental codec motion-vector-assisted processing.
- External display and broader device compatibility.

## Phase 1 non-goals

No interpolation implementation, bundled model weights, cloud processing, account system, advertisements or subscription. No claim of generated 60/90/120 FPS until measured.
