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
        | adjacent-frame pairing: not implemented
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

FrameBufferLease defines a lifecycle boundary without depending on Android classes. A decoder-borrowed lease ends this consumer's access but must not release the decoder's underlying buffer. A pipeline-owned lease releases the pipeline's backing resource. Implementations must make release idempotent. This is an interface contract only; no concrete decoder buffer is acquired or leased yet. Synchronization/fence semantics must be specified by the chosen integration.

## Implemented: bounded decoded-frame queue

BoundedFrameQueue is a thread-safe FIFO with a fixed capacity and two overflow policies:

- DROP_OLDEST keeps the freshest frames and releases the evicted lease.
- REJECT_NEWEST refuses the incoming frame without taking ownership of its lease.

Accepted offers transfer lease responsibility to the queue. Rejected offers remain caller-owned. poll() transfers the oldest frame and its lease back to the caller. Frames must have strictly increasing presentation timestamps. clear() releases queued leases; timestamp history is preserved unless resetTimestamp is explicitly requested for a seek/discontinuity. close() is idempotent, releases queued leases and rejects later offers.

This queue is a building block, not yet an adjacent-frame pair assembler. It has no decoder integration and must not be fed synthetic descriptors.

## Media3 acquisition investigation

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

## Backend contract: not implemented yet

The eventual backend interface must expose capability checks, input/output format constraints, asynchronous processing, cancellation, resource release, and a deterministic bypass path. Do not bind the contract to Vulkan, OpenGL ES, NCNN or RIFE before comparing platform constraints and license obligations.

## Validation boundary

- GitHub Actions run [52318736495](https://github.com/dhanzwh/OpenFrame/actions/runs/52318736495) passed the initial timestamp-planner tests, debug APK build and artifact upload.
- Run [52319925100](https://github.com/dhanzwh/OpenFrame/actions/runs/52319925100) passed frame metadata tests, unit tests, debug APK build and artifact upload.
- Queue implementation and tests are awaiting their own CI result.

These results validate compilation and pure Kotlin unit tests, not runtime decoder acquisition or actual interpolation.

## Next milestones

1. Validate BoundedFrameQueue in CI and add adjacent-frame pair assembly with explicit lease handling.
2. Prototype the Media3 custom VideoFrameProcessor path and determine what data it exposes.
3. Compare custom renderer/video-sink and controlled decoder/output strategies for actual intermediate-frame insertion.
4. Specify asynchronous backend and deterministic bypass contracts.
5. Add timing/queue instrumentation and runtime validation.
