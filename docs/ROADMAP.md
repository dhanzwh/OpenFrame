# OpenFrame Roadmap

Status: Planned, In progress, Implemented; validation pending, Completed or Blocked.

## Phase 1 — Player foundation

<badge>Completed</badge>

- Android project scaffold and Material 3 theme.
- Media3 playback, local media selection, controls and track selection.
- Playback lifecycle handling and diagnostics.
- GitHub Actions debug build and packaging.
- Physical-device runtime checks remain recommended, not mandatory for phase closure.

## Phase 2 — Interpolation foundation

<badge color="info">In progress</badge>

**Goal:** establish the timing, frame metadata, ownership and scheduling contracts required for safe real-time interpolation, without compromising ordinary playback.

| Task | Status | Acceptance criteria |
|---|---|---|
| Pipeline architecture and constraints | Completed | Data flow, bypass requirements, metadata and ownership risks documented |
| Presentation timestamp planner | Implemented; tests pending | Produces monotonic intermediate timestamps for factors 2–8 and handles invalid inputs |
| Unit-test and CI integration | In progress | Unit tests run before APK build in GitHub Actions |
| Frame metadata model | Planned | Explicit timestamps, geometry, pixel layout, colour/HDR and rotation metadata |
| Buffer ownership contract | Planned | Lifetime, release and synchronization semantics are explicit |
| Bounded frame-pair queue | Planned | Bounded memory, documented backpressure and drop policy |
| Decoder/frame acquisition investigation | Planned | Supported Media3 integration options and constraints documented |
| Backend interface and bypass path | Planned | Capability checks and deterministic original-frame fallback |
| Timing instrumentation | Planned | Queue depth, processing latency and deadline misses measurable |

## Phase 3 — Classical GPU interpolation

- Evaluate shader-based optical-flow approaches.
- Handle occlusion, scene cuts and motion boundaries.
- Benchmark GPU time, memory, dropped frames and sustained thermals.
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

## Engineering guardrails

- The current Media3 playback renderer remains authoritative.
- Do not claim interpolation or higher output FPS until real pixel synthesis and presentation are implemented and measured.
- Never assume ExoPlayer Player.Listener exposes decoded pixel buffers.
- No unbounded frame queues or decoder-buffer lifetime violations.
- Keep all heavy work off the UI thread.
- Unsupported formats and backend failures must bypass to ordinary playback.
- Android 16 Pixel/AOSP is the primary compatibility reference; device-specific validation is useful but not a gate for Phase 1.
