# Architecture

## Current playback path

    Compose UI
       |
    Player controller / playback state
       |
    AndroidX Media3 ExoPlayer
       |
    Default Media3 renderer
       |
    Android MediaCodec (hardware decoder when supported)
       |
    Android audio/video output

The normal app player still uses Media3's default renderer. The experimental `OpenFrameRenderersFactory` is opt-in and is not connected to the app's player.

## Phase 2 target pipeline

    Media3 decoder / presentation timestamps + VideoFrameHandler
       |
       v
    PendingVideoFrameQueue (implemented, bounded)
       |
       | custom sink prototype controls original-frame release
       | decoded pixel/texture access is not implemented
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
    Interpolation backend contract (implemented interface; no production backend)
       |-- bypass / original-frame path
       |-- future GPU backend
       |-- future neural backend
       |
       v
    Output scheduler / renderer (not implemented)

This is a target architecture, not a claim that decoded pixels are currently exposed or processed by OpenFrame. A normal ExoPlayer Player.Listener provides playback events and track information, not decoded pixel buffers. The experimental pass-through sink only controls when Media3 releases original decoder output frames to the same display surface.

## Timing, metadata and ownership primitives

FrameTimingPlanner is a pure Kotlin utility that calculates intermediate presentation timestamps between two source timestamps. It supports factors 2–8, rejects invalid inputs, preserves strict ordering, and avoids multiplication overflow. It does not create frames or alter playback.

FrameDescriptor captures timestamp, coded/display geometry, crop and rotation, pixel format, bit depth, chroma subsampling, plane strides, colour description and optional HDR static metadata. Missing colour values remain unspecified rather than being guessed.

FrameBufferLease documents the lifetime boundary for decoder-borrowed versus pipeline-owned resources. SharedFrameBufferLease implements reference-counted tokens for pipeline-managed resources and invokes the resource release callback once, after the final token is released. A real decoder integration must implement its actual ownership and synchronization semantics; this utility does not itself acquire decoder buffers.

## Bounded queue and pair assembly

BoundedFrameQueue is a thread-safe, fixed-capacity FIFO. DROP_OLDEST releases the evicted lease to keep fresh frames; REJECT_NEWEST leaves the incoming lease with the caller. Successful offer transfers lease responsibility to the queue, poll transfers it back, and clear/close release any queued leases. If DROP_OLDEST accepts the incoming frame but release of the evicted lease throws, FrameQueueEvictionReleaseException reports that the incoming frame remains queue-owned. Presentation timestamps must be strictly increasing. A seek or stream discontinuity requires an explicit timestamp reset.

AdjacentFramePairAssembler turns A, B, C into overlapping pairs (A,B) and (B,C). It retains one assembler-owned token for the newest frame and gives each pair independent retained tokens. Pair close releases those tokens exactly once, including concurrent close calls; assembler reset/close releases its held source frame. The assembler is single-thread confined and rejects non-retainable leases rather than risking premature release. It does not yet acquire frames from Media3.

## Media3 integration investigation

`PendingVideoFrameQueue` retains `VideoSink.VideoFrameHandler` callbacks in input order and obeys the renderer's retry ownership contract when full. `PassThroughVideoSink` uses the public `VideoFrameReleaseControl` to schedule the original frames. Its timeline applies stream-start changes before release decisions and defers video-size notifications until a frame receives an immediate or scheduled render action. `OpenFrameRenderersFactory` replaces the primary MediaCodec renderer through `DefaultRenderersFactory.buildVideoRenderers(...)` and supplies a matching secondary renderer if pre-warming is enabled. These prototypes compile and pass CI, but are not device-validated or connected to the normal player.

The diagnostic `ImageReaderFrameSource`, `ImageTimestampMapper`, `ImageFrameTimestampAssociationQueue`, `Yuv420FrameDescriptorFactory` and `YuvImageFrameIngress` are implemented. The ingress can convert an acquired image into a leased `FrameDescriptor` and transfer it into `BoundedFrameQueue` with explicit rejection/cleanup behavior. However, the ImageReader surface is not connected to Media3's decoder and the renderer does not yet reserve PTS / forward matching frame handlers through this path. It is therefore not a live acquisition path. The factory describes the acquired image's YUV planes without copying them, so the owning `AcquiredImageFrame` lease must remain open while those planes are consumed. The current renderer/sink integration trade-offs are recorded in [MEDIA3_FRAME_ACQUISITION.md](MEDIA3_FRAME_ACQUISITION.md). The CPU-visible ImageReader path and GPU-resident SurfaceTexture path are compared in [PIXEL_ACQUISITION.md](PIXEL_ACQUISITION.md). In particular, VideoFrameProcessor exposes surface/texture input and output scheduling, not a generic CPU-readable decoded-buffer callback. Treat it as a possible GPU processing stage, not as a solved frame-acquisition or frame-insertion mechanism.



The app currently uses Media3 1.6.1. A custom `VideoSink` can be injected through an opt-in `DefaultRenderersFactory` override, but a custom `VideoFrameProcessor.Factory` cannot be injected directly into the stock renderer through a public application-level provider in this version. This distinction matters: the sink prototype is a pass-through scheduling experiment, not a GPU processing or interpolation path.

ExoPlayer's documented video-effects path is constrained to the default MediaCodecVideoRenderer, does not support effects that update frame timestamps, and does not support DRM-protected content. It can therefore support a future cadence-preserving effects mode, but cannot alone establish arbitrary intermediate-frame insertion. The project must prototype and compare a custom renderer/video-sink approach with a separately controlled decode/output path before selecting an architecture.

References:
- [Media3 1.6.1 release notes](https://github.com/androidx/media/blob/release/RELEASENOTES.md#161-2025-04-14)
- [ExoPlayer video-effects API](https://developer.android.com/reference/androidx/media3/exoplayer/ExoPlayer)
- [VideoFrameProcessor API](https://developer.android.com/reference/androidx/media3/common/VideoFrameProcessor)
- [MediaCodecVideoRenderer API](https://developer.android.com/reference/androidx/media3/exoplayer/video/MediaCodecVideoRenderer)

## Queue and scheduling constraints

- Bounded capacity and explicit backpressure/drop policy.
- Monotonic output presentation timestamps.
- Prioritize audio/video synchronization and freshness.
- Scene cuts, unsupported formats and backend failures bypass safely.
- Keep decode, GPU and inference work off the UI thread.
- Measure queue depth, processing latency, deadline misses and dropped frames.

## Backend contract

InterpolationBackend defines capability queries, asynchronous submission, cancellation and shutdown. Its result types specify ownership on every path: accepted submissions transfer the pair to the backend and complete exactly once; rejected submissions leave ownership with the caller; success transfers generated-frame leases to the callback; bypass/failure/cancellation returns the original pair for fallback. InterpolationOutput validates the requested frame count and strictly increasing timestamps inside the source interval.

This is only a contract. No production backend, pixel synthesis or GPU/neural implementation exists yet. Do not bind it to Vulkan, OpenGL ES, NCNN or RIFE before comparing platform constraints and license obligations.

## Device strategy

Android 16 on a Pixel/AOSP-derived ROM is the primary compatibility reference. The Poco Pad / Snapdragon 7s Gen 2 / Adreno 710 is an optional additional test target. Query device capabilities at runtime; do not infer useful performance from API or Vulkan availability alone.

## Dependency policy

Keep the core dependency set small. New native libraries, inference runtimes, models and assets require license review and an entry in THIRD_PARTY_NOTICES.md before merge.
