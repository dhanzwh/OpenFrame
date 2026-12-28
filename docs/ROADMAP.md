# OpenFrame Roadmap

Status: Planned, In progress, Completed or Blocked. Status reflects implementation and validation, not aspiration.

## Phase 1 — Player foundation

**Goal:** establish stable Android playback before introducing frame interpolation.

| Task | Status | Acceptance criteria |
|---|---|---|
| Android project scaffold | Completed | Gradle project, app module and launcher activity exist |
| Material 3 system theme | Completed | UI follows Android light/dark system setting |
| Media3 dependency baseline | Completed | Playback framework declared and version pinned |
| Local media picker | In progress | User selects a local video through Storage Access Framework |
| Media3 playback screen | In progress | Selected video plays, pauses and seeks |
| Audio/subtitle controls | Planned | Available tracks can be inspected and selected |
| Lifecycle handling | Planned | Player releases resources correctly |
| Playback diagnostics | Planned | Playback state, dimensions and available frame-rate information are surfaced |
| CI build | Planned | GitHub Actions builds debug variant on pushes and PRs |
| Device validation | Planned | Playback verified on a physical Android device |

## Phase 2 — Interpolation foundation

- Specify frame timestamps, pixel formats, colour metadata and buffer ownership.
- Prototype decoded-frame acquisition and rendering integration.
- Establish latency and frame-pacing instrumentation.
- Define backend interface and safe bypass path.
- Validate on Poco Pad and another device/API profile.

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
