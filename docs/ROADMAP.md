# OpenFrame Roadmap

Status: Planned, In progress, Implemented; validation pending, Completed or Blocked.

## Phase 1 — Player foundation

<badge>Completed</badge>

- Android project scaffold and Material 3 theme.
- Media3 playback, local media selection, controls and track selection.
- Playback lifecycle handling and diagnostics.
- GitHub Actions debug build and packaging using the committed Gradle 8.11.1 Wrapper.
- Playback URI/position/play-intent restoration across Activity recreation.
- Physical-device runtime checks remain recommended, not mandatory for phase closure.

The Phase 1 implementation audit on 2026-12-29 found and fixed playback-state restoration, same-URI reselection, restart play/pause semantics, and selected-video-format diagnostics. Those code changes passed unit tests and the debug APK build in [run 52449393379](https://github.com/dhanzwh/OpenFrame/actions/runs/52449393379). The Gradle Wrapper was also missing despite its properties file being present; the official 8.11.1 wrapper scripts/JAR and distribution checksum are now committed, and wrapper-based CI passed in [run 52449873357](https://github.com/dhanzwh/OpenFrame/actions/runs/52449873357). Runtime behavior still requires the optional device smoke test.

## Phase 2 — Interpolation foundation

<badge color="info">In progress</badge>

**Goal:** establish the timing, frame metadata, ownership and scheduling contracts required for safe real-time interpolation, without compromising ordinary playback.

| Task | Status | Acceptance criteria |
|---|---|---|
| Pipeline architecture and constraints | Completed | Data flow, bypass requirements, metadata and ownership risks documented |
| Presentation timestamp planner | Completed | Factors 2–8, monotonic timestamps, invalid-input and overflow tests pass |
| Unit-test and CI integration | Completed | GitHub Actions run 52318736495 passed unit tests and debug APK build |
| Frame metadata model | Completed | Timestamp, geometry, pixel layout, colour/HDR and rotation validation tests pass in runs 52319925100 and [52329806267](https://github.com/dhanzwh/OpenFrame/actions/runs/52329806267); plane metadata is defensively copied and immutable |
| Buffer ownership contract | Implemented; integration pending | Borrowed vs pipeline-owned lease semantics documented; concrete decoder lease not yet wired |
| Bounded decoded-frame queue | Completed | Fixed capacity, overflow policy, monotonic timestamps, ownership transfer, exception-safe cleanup, explicit accepted-frame ownership when an evicted lease callback fails, and concurrent shared-lease release coverage; runs [52447267232](https://github.com/dhanzwh/OpenFrame/actions/runs/52447267232) and [52447342224](https://github.com/dhanzwh/OpenFrame/actions/runs/52447342224) passed; unit tests, debug APK build and artifact upload passed in [run 52328391792](https://github.com/dhanzwh/OpenFrame/actions/runs/52328391792) |
| Shared reference-counted lease | Completed | Final resource callback occurs once after all retained tokens are released; run 52322201322 passed |
| Adjacent-frame pair assembly | Completed | A,B,C produces overlapping A-B/B-C pairs without premature release; close/reset are exception-safe and pair close is concurrency-safe; runs 52322201322, 52325924461 and [52446310249](https://github.com/dhanzwh/OpenFrame/actions/runs/52446310249) passed |
| Media3 acquisition decision record | Completed | Surface/texture processing path distinguished from CPU pixel access and arbitrary frame insertion |
| Decoded-pixel acquisition decision record | Completed | ImageReader YUV and SurfaceTexture/GLES paths compared with queue, timestamp and lifetime proof criteria; see [PIXEL_ACQUISITION.md](PIXEL_ACQUISITION.md) |
| Diagnostic ImageReader source and YUV descriptor adapter | Implemented; CI passed | YUV_420_888 FIFO acquisition surface, bounded Image leases, maxImages backpressure reporting, affine matched-sample clock mapper, bounded PTS/Image FIFO association and conversion to `FrameDescriptor`; not yet connected to Media3; runs [52451060849](https://github.com/dhanzwh/OpenFrame/actions/runs/52451060849), [52451791134](https://github.com/dhanzwh/OpenFrame/actions/runs/52451791134), [52452048228](https://github.com/dhanzwh/OpenFrame/actions/runs/52452048228) and [52452272934](https://github.com/dhanzwh/OpenFrame/actions/runs/52452272934) passed; hardware validation required |
| Media3 listener observation adapter | Implemented; CI passed | Reusable listener decorator records format/timing/lifecycle callbacks; run 52325146775 passed tests and APK build; not wired to production playback because Media3 1.6.1 lacks a direct public VideoFrameProcessor.Factory injection seam; the separate custom VideoSink route is now prototyped |
| Bounded Media3 frame-handler queue | Implemented; CI passed | Playback-thread FIFO for `VideoFrameHandler`, bounded capacity, caller-owned retry on rejection, callback-free renderer teardown, exception-safe flush/close, next-frame metadata and timestamp regression protection; runs [52445772685](https://github.com/dhanzwh/OpenFrame/actions/runs/52445772685) and [52447726281](https://github.com/dhanzwh/OpenFrame/actions/runs/52447726281) passed |
| Sink stream metadata timeline | Implemented; CI passed | Format/stream changes are applied at their frame boundary, size notifications survive skipped frames, and disable/re-enable resets size state; runs [52446848788](https://github.com/dhanzwh/OpenFrame/actions/runs/52446848788), [52448184816](https://github.com/dhanzwh/OpenFrame/actions/runs/52448184816) and [52448306045](https://github.com/dhanzwh/OpenFrame/actions/runs/52448306045) passed |
| Pass-through Media3 VideoSink prototype | Implemented; CI passed | Surface pass-through sink using public `VideoFrameReleaseControl`, bounded handler queue and release actions; unit tests and debug APK build passed in [run 52445990121](https://github.com/dhanzwh/OpenFrame/actions/runs/52445990121); device validation required |
| Sink-enabled renderer factory | Implemented; CI passed | Opt-in `DefaultRenderersFactory` override injects the sink through `MediaCodecVideoRenderer.Builder.setVideoSink`; preserves extension ordering and supplies a matching secondary renderer for pre-warming and exposes explicit sink cleanup after player release; unit tests and APK build passed in [run 52448072153](https://github.com/dhanzwh/OpenFrame/actions/runs/52448072153) |
| Decoder/frame acquisition prototype | Planned | Validate actual pixel/texture access, ownership, synchronization and output scheduling |
| Asynchronous backend contract | Implemented; CI passed | Capability checks, async completion, cancellation, explicit ownership/bypass semantics, exact planned output cadence, and defensive immutable output-frame list snapshot; unit tests, debug APK build and artifact upload passed in [run 52329243642](https://github.com/dhanzwh/OpenFrame/actions/runs/52329243642) |
| Timing instrumentation primitives | Implemented; CI steps passed | Fixed-size queue-depth, outcome, latency and deadline-miss aggregates; run 52323694998 passed unit tests, APK build and artifact upload; live wiring waits for decoder/backend integration |

Detailed acquisition trade-offs and prototype acceptance criteria: [Media3 frame acquisition investigation](MEDIA3_FRAME_ACQUISITION.md).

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
- Android 16 Pixel/AOSP is the primary compatibility reference; device-specific validation is optional.
