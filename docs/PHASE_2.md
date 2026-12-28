# Phase 2 — Interpolation foundation

## Objective

Define a safe, measurable boundary between ordinary Media3 playback and future frame-processing backends. Phase 2 does not yet synthesize pixels or change the playback renderer.

## Pipeline contract

    Media3 decoder / presentation timestamps
        |
        | decoded-frame access: integration work, not yet implemented
        v
    FrameDescriptor + FrameBufferLease
        |
        v
    BoundedFrameQueue
        |
        v
    AdjacentFramePairAssembler
        |
        v
    Interpolation backend contract (not implemented)
        |-- bypass / original-frame path
        |-- future GPU backend
        |-- future neural backend
        |
        v
    Output scheduler / renderer (not implemented)

The standard Media3 renderer remains authoritative until a real decoded-frame integration path is proven. A normal ExoPlayer Player.Listener does not expose decoded pixel buffers.

## Implemented: timestamp planning

FrameTimingPlanner calculates presentation timestamps strictly between two source presentation timestamps. It supports interpolation factors 2 through 8, rejects invalid or non-monotonic input, and returns no intermediate timestamps if the interval cannot represent distinct integer microseconds. Arithmetic is structured to avoid multiplying the full timestamp interval by the interpolation step.

This is a pure timing utility. It does not create frames, estimate motion, access decoder surfaces, or claim a higher output frame rate.

## Implemented: frame metadata and lease contract

FrameDescriptor is a platform-neutral metadata value. It currently models:

- Presentation timestamp in microseconds, with an explicit timebase marker.
- Coded and display dimensions, rotation and an optional crop rectangle.
- Pixel format, bit depth, chroma subsampling and per-plane byte offset/row stride/pixel stride.
- Colour primaries, transfer function, matrix and range.
- Optional HDR static metadata when the source actually provides it.

Unknown colour values remain explicitly unspecified. Do not fill missing values with assumed BT.709 or SDR values. Dynamic HDR metadata and format-specific plane geometry remain future extensions once the acquisition path is selected.

FrameBufferLease defines a lifecycle boundary without depending on Android classes. SharedFrameBufferLease adds reference-counted tokens: the resource callback runs once after the final token is released. This allows overlapping frame pairs to share a source frame safely. The current implementation is a pipeline-managed lease primitive; it is not yet connected to a decoder. A future decoder-borrowed implementation must respect the decoder's actual release/fence contract.

## Implemented: bounded decoded-frame queue

BoundedFrameQueue is a thread-safe FIFO with a fixed capacity and two overflow policies:

- DROP_OLDEST keeps the freshest frames and releases the evicted lease.
- REJECT_NEWEST refuses the incoming frame without taking ownership of its lease.

Accepted offers transfer lease responsibility to the queue. Rejected offers remain caller-owned. poll() transfers the oldest frame and its lease back to the caller. Frames must have strictly increasing presentation timestamps. clear() releases queued leases; timestamp history is preserved unless resetTimestamp is explicitly requested for a seek/discontinuity. close() is idempotent, releases queued leases and rejects later offers.

## Implemented: adjacent-frame pair assembly

AdjacentFramePairAssembler converts a sequence A, B, C into overlapping pairs (A,B) and (B,C). The assembler retains one lease token for its newest source frame, and each emitted FramePair receives independent retained tokens for both inputs. Closing one pair therefore cannot invalidate the shared middle frame while the next pair is still being processed.

The assembler accepts only retainable leases, rejects non-monotonic timestamps without taking ownership, and releases its held frame on reset/close. It is intentionally single-thread confined; callers should run it on one processing thread. A FramePair is caller-owned and must be closed after processing.

This is pair/lifetime infrastructure only. No decoder integration or pixel processing is connected yet.

## Media3 acquisition investigation

The first source-level prototype is now implemented. OpenFrame injects an observing `VideoFrameProcessor.Factory` through a custom MediaCodec renderer subclass and records stream metadata, output cadence, processing errors and lifecycle callbacks. It does not expose pixels or synthesize frames. See [MEDIA3_FRAME_ACQUISITION.md](MEDIA3_FRAME_ACQUISITION.md) for the exact API boundary and restrictions.


A dedicated decision record now compares the custom VideoFrameProcessor/video-sink route, a custom renderer/video sink, and a separately controlled decode/output pipeline. The public VideoFrameProcessor contract is surface/texture-oriented and does not provide a generic decoded CPU pixel-buffer callback. The custom factory route is therefore a GPU-processing investigation, not proof of raw frame access or arbitrary timestamp insertion. See [MEDIA3_FRAME_ACQUISITION.md](MEDIA3_FRAME_ACQUISITION.md) for the candidate paths, risks and proof-of-concept acceptance criteria.



The project currently pins Media3 1.6.1.

There are two distinct integration problems:

1. **Per-frame processing:** Media3's ExoPlayer video-effects path uses the default MediaCodecVideoRenderer and a VideoFrameProcessor pipeline. It is a plausible route for shader-based effects that preserve the existing frame cadence.
2. **Frame insertion:** interpolation must produce additional output presentation times and coordinate them with playback. ExoPlayer's documented video-effects path does not support effects that update frame timestamps, and it is limited to the default renderer and non-DRM playback. Therefore it is not, by itself, a complete frame-interpolation solution.

Media3 1.6.1 release notes allow MediaCodecVideoRenderer to use a custom VideoFrameProcessor.Factory. That is worth prototyping for processing, but it does not by itself prove access to reusable decoded pixel buffers or permit inserting output frames. A custom renderer/video-sink strategy or a separately controlled decode/output pipeline may still be required. Compare these options against decoder-buffer lifetime, surface/texture synchronization, audio sync, DRM, codec fallback and maintenance cost before selecting one.

References:
- [Media3 1.6.1 release notes](https://github.com/androidx/media/blob/release/RELEASENOTES.md#161-2025-04-14)
- [ExoPlayer video-effects API](https://developer.android.com/reference/androidx/media3/exoplayer/ExoPlayer)
- [VideoFrameProcessor API](https://developer.android.com/reference/androidx/media3/common/VideoFrameProcessor)
- [MediaCodecVideoRenderer API](https://developer.android.com/reference/androidx/media3/exoplayer/video/MediaCodecVideoRenderer)

## Queue and scheduling rules

- Bounded capacity only; no unbounded frame accumulation.
- Explicit backpressure/drop policy, prioritizing audio/video sync and freshness.
- Monotonic presentation timestamps.
- Scene cuts and unsupported formats must bypass interpolation safely.
- No blocking decode, GPU, or inference work on the UI thread.
- Measure queue depth, processing latency, deadline misses and dropped frames.

## Implemented: asynchronous backend contract

InterpolationBackend defines capability queries, asynchronous submission, cancellation and shutdown. InterpolationRequest constrains supported factors and carries an optional monotonic-clock deadline. InterpolationOutput validates that exactly factor-minus-one generated frames use the exact integer-microsecond cadence produced by FrameTimingPlanner. Merely monotonic timestamps are not sufficient: a backend must return the planned presentation times, and intervals too short to represent the requested factor are rejected. BackendCompletion makes ownership explicit: successful output transfers generated-frame leases to the callback; bypass/failure/cancellation returns the original pair to the callback for safe fallback. A rejected submission leaves the pair with the caller. Accepted submissions must complete exactly once.

This is an interface contract only. There is no production backend, no GPU/neural implementation, and no pixel synthesis. Do not bind the contract to Vulkan, OpenGL ES, NCNN or RIFE before comparing platform constraints and license obligations.

## Implemented: bounded pipeline metrics

FramePipelineMetrics records the current and peak queue depth, terminal backend outcomes (interpolated, bypassed, failed and cancelled), deadline misses, and aggregate processing latency (sample count, total, maximum and average). It is synchronized for calls from multiple pipeline threads and stores only fixed-size aggregates, never per-frame history. Durations must come from a monotonic clock. These are instrumentation primitives; they are not yet wired into a live decoder/backend because those components do not exist.

## Validation boundary

- GitHub Actions run [52318736495](https://github.com/dhanzwh/OpenFrame/actions/runs/52318736495) passed the initial timestamp-planner tests, debug APK build and artifact upload.
- Run [52319925100](https://github.com/dhanzwh/OpenFrame/actions/runs/52319925100) passed frame metadata tests, unit tests, debug APK build and artifact upload.
- Run [52320134564](https://github.com/dhanzwh/OpenFrame/actions/runs/52320134564) passed bounded queue tests, unit tests, debug APK build and artifact upload.
- Run [52322201322](https://github.com/dhanzwh/OpenFrame/actions/runs/52322201322) passed shared-lease and adjacent-pair unit tests, the debug APK build, and artifact upload.
- Runs [52322554339](https://github.com/dhanzwh/OpenFrame/actions/runs/52322554339), [52322560405](https://github.com/dhanzwh/OpenFrame/actions/runs/52322560405), [52322591536](https://github.com/dhanzwh/OpenFrame/actions/runs/52322591536), [52322597445](https://github.com/dhanzwh/OpenFrame/actions/runs/52322597445) and [52322603605](https://github.com/dhanzwh/OpenFrame/actions/runs/52322603605) all completed successfully with unit tests and debug APK builds. These runs validate the initial asynchronous backend contract; the stricter exact-cadence checks passed in runs [52323591443](https://github.com/dhanzwh/OpenFrame/actions/runs/52323591443), [52323597986](https://github.com/dhanzwh/OpenFrame/actions/runs/52323597986), [52323605868](https://github.com/dhanzwh/OpenFrame/actions/runs/52323605868) and [52323611040](https://github.com/dhanzwh/OpenFrame/actions/runs/52323611040). The bounded metrics collector's unit-test, debug APK build and artifact-upload steps passed in [run 52323694998](https://github.com/dhanzwh/OpenFrame/actions/runs/52323694998). GitHub Actions was still completing its post-job cleanup when last checked. An initial pair-lifetime assertion was corrected; the final implementation preserves the shared middle frame until both pair consumers release it.

These results validate compilation and pure Kotlin unit tests, not runtime decoder acquisition or actual interpolation.

## Next milestones

1. Build a disposable Media3 1.6.1 custom VideoFrameProcessor/video-sink prototype and inspect surface/texture callbacks and lifecycle.
2. Compare custom renderer/video-sink and controlled decoder/output strategies for actual intermediate-frame insertion.
3. Specify asynchronous backend and deterministic bypass contracts.
4. Add timing/queue instrumentation and runtime validation.
