# Phase 2 — Interpolation foundation

## Objective

Define a safe, measurable boundary between ordinary Media3 playback and future frame-processing backends. Phase 2 does not yet synthesize pixels or change the playback renderer.

## Pipeline contract

    Media3 decoder / presentation timestamps
        |
        | decoded-frame access: integration work, not yet implemented
        v
    Frame descriptor + explicit buffer ownership
        |
        v
    Bounded frame-pair queue (design pending)
        |
        v
    Interpolation backend contract (design pending)
        |-- bypass / original-frame path
        |-- future GPU backend
        |-- future neural backend
        |
        v
    Output scheduler / renderer (design pending)

The standard Media3 renderer remains authoritative until a real decoded-frame integration path is proven. A normal ExoPlayer Player.Listener does not expose decoded pixel buffers.

## First implemented slice: timestamp planning

FrameTimingPlanner calculates presentation timestamps strictly between two source presentation timestamps. It supports interpolation factors 2 through 8, rejects invalid or non-monotonic input, and returns no intermediate timestamps if the interval cannot represent distinct integer microseconds.

This is a pure timing utility. It does not create frames, estimate motion, access decoder surfaces, or claim a higher output frame rate.

## Frame metadata requirements

A future frame descriptor must carry, at minimum:

- Presentation timestamp in microseconds, with an explicit timebase.
- Width and height after coded/display geometry are distinguished.
- Pixel format and plane layout/strides.
- Bit depth and chroma subsampling.
- Colour primaries, transfer, matrix and range.
- HDR static/dynamic metadata when available.
- Rotation/orientation and crop information.
- Buffer identity, ownership and release/fence semantics.

Metadata must be copied or retained independently of short-lived Media3 Format objects. Pixel buffers must never be retained past their decoder-owned lifetime.

## Queue and scheduling rules

- Bounded capacity only; no unbounded frame accumulation.
- Explicit backpressure/drop policy, prioritizing audio/video sync and freshness.
- Monotonic presentation timestamps.
- Scene cuts and unsupported formats must bypass interpolation safely.
- No blocking decode, GPU, or inference work on the UI thread.
- Measure queue depth, processing latency, deadline misses and dropped frames.

## Backend contract: not implemented yet

The eventual backend interface must expose capability checks, input/output format constraints, asynchronous processing, cancellation, resource release, and a deterministic bypass path. Do not bind the interface to Vulkan, OpenGL ES, NCNN or RIFE before comparing platform constraints and license obligations.

## Next milestones

1. Validate timestamp planner with unit tests and CI.
2. Define frame metadata and ownership types.
3. Investigate supported Media3 decoder integration options and their API/extension constraints.
4. Prototype frame acquisition without changing the default renderer.
5. Add instrumentation for timestamps, queue depth and processing deadlines.
