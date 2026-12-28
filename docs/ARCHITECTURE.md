# Architecture

## Current playback path

    Compose UI
       |
    Player controller / playback state
       |
    AndroidX Media3 ExoPlayer
       |
    Android MediaCodec (hardware decoder when supported)
       |
    Android audio/video output

The standard Media3 renderer remains authoritative.

## Phase 2 target pipeline

    Media3 decoder / presentation timestamps
       |
       | decoded-frame access (not implemented)
       v
    Frame descriptor + explicit buffer ownership
       |
       v
    Bounded frame-pair queue
       |
       v
    Interpolation backend contract
       |-- bypass / original-frame path
       |-- future GPU backend
       |-- future neural backend
       |
       v
    Output scheduler / renderer

This is a target architecture, not a claim that decoded frames are currently exposed or processed by OpenFrame. A normal ExoPlayer Player.Listener provides playback events and track information, not decoded pixel buffers. A separate supported integration strategy must be proven before attempting pixel processing.

## Phase 2 timing primitive

FrameTimingPlanner is a pure Kotlin utility that calculates intermediate presentation timestamps between two source timestamps. It supports factors 2–8, rejects invalid inputs, preserves strict ordering, and avoids multiplication overflow. It does not create frames or alter playback.

## Frame metadata requirements

A future frame descriptor must represent:

- Presentation timestamp and explicit timebase.
- Coded dimensions and display dimensions.
- Pixel format, plane layout and strides.
- Bit depth and chroma subsampling.
- Colour primaries, transfer, matrix and range.
- HDR static/dynamic metadata where available.
- Rotation/orientation and crop information.
- Buffer identity, ownership, release and synchronization/fence semantics.

Metadata must outlive transient Media3 Format references safely. Decoder-owned pixel buffers must never be retained beyond their valid lifetime.

## Queue and scheduling constraints

- Bounded capacity and explicit backpressure/drop policy.
- Monotonic output presentation timestamps.
- Prioritize audio/video synchronization and freshness.
- Scene cuts, unsupported formats and backend failures bypass safely.
- Keep decode, GPU and inference work off the UI thread.
- Measure queue depth, processing latency, deadline misses and dropped frames.

## Backend constraints

The eventual backend interface must expose capability checks, input/output format constraints, asynchronous processing, cancellation, resource release and deterministic bypass. Do not bind the contract to Vulkan, OpenGL ES, NCNN or RIFE before comparing platform constraints and license obligations.

## Device strategy

Android 16 on a Pixel/AOSP-derived ROM is the primary compatibility reference. The Poco Pad / Snapdragon 7s Gen 2 / Adreno 710 is an optional additional test target. Query device capabilities at runtime; do not infer useful performance from API or Vulkan availability alone.

## Dependency policy

Keep the core dependency set small. New native libraries, inference runtimes, models and assets require license review and an entry in THIRD_PARTY_NOTICES.md before merge.
