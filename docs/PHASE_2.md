# Phase 2 — Interpolation foundation

## Objective

Define a safe, measurable boundary between ordinary Media3 playback and future frame-processing backends. The normal app player remains on Media3's default renderer. The opt-in pass-through sink prototype does not synthesize pixels or change the normal playback path.

## Pipeline contract

    Media3 decoder / presentation timestamps + VideoFrameHandler
        |
        v
    PendingVideoFrameQueue (bounded handler lifetime; CI passed)
        |
        | diagnostic ImageReader source + YUV ingress bridge implemented
        | decoder-to-reader connection still not implemented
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
    Interpolation backend contract (interface implemented; no production backend)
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

Unknown colour values remain explicitly unspecified. Do not fill missing values with assumed BT.709 or SDR values. `FramePixelLayout` snapshots its plane list and exposes an unmodifiable view, preserving validated plane count and ordering even if the caller later mutates its source collection. Regression tests cover defensive copying, mutation rejection and retained value semantics; run [52329806267](https://github.com/dhanzwh/OpenFrame/actions/runs/52329806267) passed unit tests, debug APK build and artifact upload. Dynamic HDR metadata and format-specific plane geometry remain future extensions once the acquisition path is selected.

FrameBufferLease defines a lifecycle boundary without depending on Android classes. SharedFrameBufferLease adds reference-counted tokens: the resource callback runs once after the final token is released. This allows overlapping frame pairs to share a source frame safely. The current implementation is a pipeline-managed lease primitive; it is not yet connected to a decoder. A future decoder-borrowed implementation must respect the decoder's actual release/fence contract.

## Implemented: bounded decoded-frame queue

BoundedFrameQueue is a thread-safe FIFO with a fixed capacity and two overflow policies:

- DROP_OLDEST keeps the freshest frames and releases the evicted lease.
- REJECT_NEWEST refuses the incoming frame without taking ownership of its lease.

Accepted offers transfer lease responsibility to the queue. Rejected offers remain caller-owned. poll() transfers the oldest frame and its lease back to the caller. If DROP_OLDEST commits the incoming frame but the evicted lease callback throws, FrameQueueEvictionReleaseException reports both timestamps and explicitly signals that the incoming frame is already queue-owned. Regression coverage passed in [run 52447267232](https://github.com/dhanzwh/OpenFrame/actions/runs/52447267232). Frames must have strictly increasing presentation timestamps. clear() releases queued leases; timestamp history is preserved unless resetTimestamp is explicitly requested for a seek/discontinuity. close() is idempotent, releases queued leases and rejects later offers.

Queue clear/close cleanup now attempts every lease release even when an earlier callback throws. The first failure is rethrown and later failures are attached as suppressed exceptions. Queue state is detached/closed before callbacks execute, preventing a failed callback from leaving stale queued entries or reopening a closed queue. Dedicated regression tests cover these cases. The regression tests, full unit-test suite, debug APK build, and artifact upload passed in [run 52328391792](https://github.com/dhanzwh/OpenFrame/actions/runs/52328391792).

## Implemented: bounded Media3 frame-handler queue

`PendingVideoFrameQueue` is a playback-thread-confined FIFO for Media3 `VideoSink.VideoFrameHandler` callbacks. It has a fixed capacity, preserves input order (including equal presentation timestamps), and rejects timestamp regressions. Every accepted handler is consumed by exactly one render, skip, flush or close operation. A handler rejected because the queue is full, closed or out of order remains caller-owned, matching `VideoSink.handleInputFrame`'s retry contract. Flush and close detach pending entries before callbacks and attempt every skip even if an earlier callback throws. Renderer teardown uses discardAll() and closeAndDiscard() to drop stale callback references without invoking them after codec shutdown. Timestamp ordering is preserved across ordinary flushes and can be reset explicitly after a seek/discontinuity. Unit tests cover FIFO rendering/skipping, duplicate timestamps, capacity rejection, timestamp regression, flush/reset, close idempotence and callback failure. The final queue contract and regression suite passed in [run 52445772685](https://github.com/dhanzwh/OpenFrame/actions/runs/52445772685), including caller ownership on rejected offers and peeking the next frame's timestamp/final-frame flag.

This is a sink-lifecycle primitive only. It does not schedule release times, own a Surface, or provide pixel access.

## Implemented: stream metadata timeline

`VideoSinkStreamTimeline` associates stream-start and video-size changes with the first frame they affect. Stream-start changes are applied before release decisions; video-size events are consumed only when a frame receives an immediate or scheduled render action, so a skipped/dropped frame cannot swallow a pending size notification. It preserves pending events across flush/seek by rebasing them to timestamp zero and resets size state across renderer disable/re-enable. Unit tests cover event boundaries, coalesced format changes, skipped frames and lower-timestamp seeks; the initial timeline tests passed in [run 52446848788](https://github.com/dhanzwh/OpenFrame/actions/runs/52446848788), renderer-disable reset tests passed in [run 52448184816](https://github.com/dhanzwh/OpenFrame/actions/runs/52448184816), and render-versus-drop timing tests passed in [run 52448306045](https://github.com/dhanzwh/OpenFrame/actions/runs/52448306045).

## Implemented: diagnostic YUV acquisition components

`ImageReaderFrameSource` exposes a bounded YUV_420_888 reader surface and delivers acquired Images in FIFO order on its own HandlerThread. Each Image is represented by an idempotent decoder-borrowed lease. Plane offsets and strides are snapshotted at acquisition, the configured maxImages limit is enforced, and outstanding images are closed on source shutdown. Consumers must close each frame promptly. A first Android instrumentation smoke test now constructs a 64×64 YUV_420_888 reader, checks that its producer Surface is valid, and verifies close/idempotent-close behavior and lease-count cleanup. It does not produce an Image, so real ImageReader callbacks, driver backpressure, plane metadata and forced close with outstanding images remain untested. The source is not connected to the Media3 renderer yet.

`Yuv420FrameDescriptorFactory` converts an acquired image's observed coded dimensions, crop and three plane layouts into the platform-neutral FrameDescriptor. Display dimensions, rotation and colour metadata remain explicit inputs from the corresponding Media3 Format. Its pure metadata constructor is unit-tested; the Android `fromImage()` adapter still needs a real-image instrumentation test. It does not copy pixel data, so the AcquiredImageFrame lease must remain open while its planes are read.

`ImageFrameTimestampAssociationQueue` reserves Media3 PTS values before the corresponding VideoFrameHandler.render() calls and pairs acquired Images with those reservations in bounded FIFO order. Unmatched Images do not enter calibration. The helper assumes the decoder/driver preserves output order and does not drop frames on this path; hardware validation must prove that assumption before the matched timestamps are treated as ground truth.

`ImageTimestampMapper` fits a bounded affine clock relationship from explicitly matched samples, rather than assuming a fixed offset. This permits a stable playback rate other than 1x. It requires five stable samples by default, bounds the fitted scale and invalidates calibration when residual error or timestamps exceed configured limits. It returns no mapped PTS until a full stable fit exists. The affine mapper tests passed in [run 52451791134](https://github.com/dhanzwh/OpenFrame/actions/runs/52451791134); FIFO association tests passed in [run 52452048228](https://github.com/dhanzwh/OpenFrame/actions/runs/52452048228); thread-safe pairing/reset tests passed in [run 52452272934](https://github.com/dhanzwh/OpenFrame/actions/runs/52452272934). YUV descriptor adapter tests passed in [run 52451060849](https://github.com/dhanzwh/OpenFrame/actions/runs/52451060849).

`YuvImageFrameIngress` now connects the acquisition helpers to `BoundedFrameQueue`. Its `onImage()` path consumes a FIFO PTS reservation, asks a format-metadata provider for observed display geometry/rotation/colour data, builds a `FrameDescriptor`, and offers the leased image to the queue. Unmatched images, missing format metadata, rejected queue offers and pre-acceptance failures close the image. Accepted offers transfer ownership to the queue. PTS reservation, image association, queue insertion and reset are serialized through the same ingress lock, and fatal cleanup errors are propagated after the owned lease is dealt with. If DROP_OLDEST has already accepted the incoming frame but release of the evicted lease fails, the ingress returns an explicit accepted-with-warning result; the incoming lease remains queue-owned. Current JVM tests cover the already-matched queue-offer boundary, not the Android `onImage()` path with a real ImageReader frame. Ingress ownership tests passed in [run 52455068082](https://github.com/dhanzwh/OpenFrame/actions/runs/52455068082), the serialized reservation/reset follow-up passed in [run 52455208526](https://github.com/dhanzwh/OpenFrame/actions/runs/52455208526), and the fatal-release ownership regression plus full suite passed in [run 52497548326](https://github.com/dhanzwh/OpenFrame/actions/runs/52497548326).

These are acquisition/metadata building blocks only. The ImageReader surface is not yet supplied to MediaCodec by the renderer, and the renderer does not yet call `reserveForRenderedFrame()` before its matching `VideoFrameHandler.render()`. Therefore no live playback pixels are currently being fed into `BoundedFrameQueue` or `InterpolationBackend`.

## Implemented: experimental pass-through sink prototype

`PassThroughVideoSink` implements the Media3 1.6.1 `VideoSink` contract for surface input and direct output to the current display surface. It uses the public `VideoFrameReleaseControl`, a bounded `PendingVideoFrameQueue`, Media3 frame-release actions, playback-speed updates, stream timestamp adjustment, output-surface changes, first-frame/video-size callbacks, and frame metadata notifications. Its timing evaluator follows Media3's default late-frame threshold and force-release gap; it deliberately does not attempt the renderer's decoder-to-keyframe recovery path. The sink rejects full-queue input with `false` so Media3 can retry without losing ownership of the codec output buffer. It skips unrecoverable out-of-order input rather than stalling the renderer.

`OpenFrameRenderersFactory` is an opt-in `DefaultRenderersFactory` subclass that replaces the primary `MediaCodecVideoRenderer` with a builder configured with this sink and supplies a matching secondary renderer when pre-warming is enabled. The sink and its timing-policy tests passed unit tests, debug APK build and artifact upload in [run 52445990121](https://github.com/dhanzwh/OpenFrame/actions/runs/52445990121). The renderer factory and its explicit post-player sink cleanup passed unit tests and debug APK build in [run 52448072153](https://github.com/dhanzwh/OpenFrame/actions/runs/52448072153). The factory tracks the caller-owned sink instances and exposes releaseOwnedSinks(), which must be called after the owning ExoPlayer is released because MediaCodecVideoRenderer does not release a caller-supplied sink. The normal app player still uses the stock factory. This is a compile-tested prototype, not a device-validated playback path: do not enable it in the main player until surface lifecycle, seeking, A/V synchronization, dropped-frame behavior, DRM and decoder fallback are exercised on hardware.

## Implemented: adjacent-frame pair assembly

AdjacentFramePairAssembler converts a sequence A, B, C into overlapping pairs (A,B) and (B,C). The assembler retains one lease token for its newest source frame, and each emitted FramePair receives independent retained tokens for both inputs. Closing one pair therefore cannot invalidate the shared middle frame while the next pair is still being processed.

The assembler accepts only retainable leases, rejects non-monotonic timestamps without taking ownership, and releases its held frame on reset/close. Reset clears its internal held-frame reference before invoking the lease callback, so a callback exception cannot leave stale assembler state. FramePair.close uses an atomic closed-state transition, so concurrent close calls release each retained token exactly once. Concurrent pair-close regression coverage passed in [run 52446310249](https://github.com/dhanzwh/OpenFrame/actions/runs/52446310249). It attempts both releases even if the first callback throws, then rethrows the failure (preserving any second failure as suppressed). The exception-path coverage passed in [run 52325924461](https://github.com/dhanzwh/OpenFrame/actions/runs/52325924461); the concurrent-close regression and APK build passed in [run 52446310249](https://github.com/dhanzwh/OpenFrame/actions/runs/52446310249). It is intentionally single-thread confined; callers should run it on one processing thread. A FramePair is caller-owned and must be closed after processing.

This is pair/lifetime infrastructure only. No raw pixel acquisition or pixel processing is connected yet; the VideoSink prototype controls release of original decoder output frames but does not expose their pixels.

## Media3 acquisition investigation

A reusable `ObservingVideoFrameProcessorFactory` and listener adapter are implemented and unit-tested. Unit tests, debug APK build and artifact upload passed in [run 52325146775](https://github.com/dhanzwh/OpenFrame/actions/runs/52325146775). They are not wired into production playback. Exact-tag inspection confirms that Media3 1.6.1 does not expose a public application hook for injecting a custom `VideoFrameProcessor.Factory` into the stock renderer. However, `DefaultRenderersFactory.buildVideoRenderers(...)` is a protected override point, and its `MediaCodecVideoRenderer.Builder` supports `setVideoSink(VideoSink)`. This is the supported route to prototype a custom sink while retaining ExoPlayer's normal renderer lifecycle. If renderer pre-warming is enabled, the matching `buildSecondaryVideoRenderer(...)` override must also be considered. See [MEDIA3_FRAME_ACQUISITION.md](MEDIA3_FRAME_ACQUISITION.md) for the verified API boundary and next prototype.

A dedicated decision record compares the custom VideoFrameProcessor/video-sink route, a custom renderer/video sink, and a separately controlled decode/output pipeline. The public VideoFrameProcessor contract is surface/texture-oriented and does not provide a generic decoded CPU pixel-buffer callback. The pass-through sink and opt-in renderer-factory prototypes now compile, but do not expose raw pixels or insert intermediate frames. See [MEDIA3_FRAME_ACQUISITION.md](MEDIA3_FRAME_ACQUISITION.md) for the candidate paths, risks and hardware proof-of-concept acceptance criteria.

The project currently pins Media3 1.6.1.

There are two distinct integration problems:

1. **Per-frame processing:** Media3's ExoPlayer video-effects path uses the default MediaCodecVideoRenderer and a VideoFrameProcessor pipeline. It is a plausible route for shader-based effects that preserve the existing frame cadence.
2. **Frame insertion:** interpolation must produce additional output presentation times and coordinate them with playback. ExoPlayer's documented video-effects path does not support effects that update frame timestamps, and it is limited to the default renderer and non-DRM playback. Therefore it is not, by itself, a complete frame-interpolation solution.

Media3 1.6.1 exposes `MediaCodecVideoRenderer.Builder.setVideoSink(VideoSink)`, and `DefaultRenderersFactory.buildVideoRenderers(...)` is a protected application override point. The opt-in `OpenFrameRenderersFactory` and `PassThroughVideoSink` now compile and pass CI, but remain unconnected to the main player pending device validation. The public `VideoFrameProcessor.Factory` injection seam is still unavailable in the stock 1.6.1 renderer. See [MEDIA3_FRAME_ACQUISITION.md](MEDIA3_FRAME_ACQUISITION.md) for the remaining integration trade-offs and [PIXEL_ACQUISITION.md](PIXEL_ACQUISITION.md) for the ImageReader versus SurfaceTexture investigation.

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

InterpolationBackend defines capability queries, asynchronous submission, cancellation and shutdown. InterpolationRequest constrains supported factors and carries an optional monotonic-clock deadline. InterpolationOutput validates that exactly factor-minus-one generated frames use the exact integer-microsecond cadence produced by FrameTimingPlanner. It snapshots the supplied frame list into an unmodifiable copy before validation, preventing callers from changing frame count/order after construction. Merely monotonic timestamps are not sufficient: a backend must return the planned presentation times, and intervals too short to represent the requested factor are rejected. Regression coverage verifies both defensive copying and mutation rejection. The unit tests, debug APK build and artifact upload passed in [run 52329243642](https://github.com/dhanzwh/OpenFrame/actions/runs/52329243642). BackendCompletion makes ownership explicit: successful output transfers generated-frame leases to the callback; bypass/failure/cancellation returns the original pair to the callback for safe fallback. A rejected submission leaves the pair with the caller. Accepted submissions must complete exactly once.

This is an interface contract only. There is no production backend, no GPU/neural implementation, and no pixel synthesis. Do not bind the contract to Vulkan, OpenGL ES, NCNN or RIFE before comparing platform constraints and license obligations.

## Implemented: bounded pipeline metrics

FramePipelineMetrics records the current and peak queue depth, terminal backend outcomes (interpolated, bypassed, failed and cancelled), deadline misses, and aggregate processing latency (sample count, total, maximum and average). It is synchronized for calls from multiple pipeline threads and stores only fixed-size aggregates, never per-frame history. Durations must come from a monotonic clock. These are instrumentation primitives; they are not yet wired into a live decoder/backend because those components do not exist.

## Validation boundary

- GitHub Actions run [52318736495](https://github.com/dhanzwh/OpenFrame/actions/runs/52318736495) passed the initial timestamp-planner tests, debug APK build and artifact upload.
- Run [52319925100](https://github.com/dhanzwh/OpenFrame/actions/runs/52319925100) passed frame metadata tests, unit tests, debug APK build and artifact upload.
- Run [52329806267](https://github.com/dhanzwh/OpenFrame/actions/runs/52329806267) passed immutable pixel-layout metadata regression tests, the full unit-test suite, debug APK build and artifact upload.
- Run [52329243642](https://github.com/dhanzwh/OpenFrame/actions/runs/52329243642) passed immutable interpolation-output snapshot tests, the full unit-test suite, debug APK build and artifact upload.
- Run [52320134564](https://github.com/dhanzwh/OpenFrame/actions/runs/52320134564) passed bounded queue tests, unit tests, debug APK build and artifact upload.
- Run [52322201322](https://github.com/dhanzwh/OpenFrame/actions/runs/52322201322) passed shared-lease and adjacent-pair unit tests, the debug APK build, and artifact upload.
- Runs [52322554339](https://github.com/dhanzwh/OpenFrame/actions/runs/52322554339), [52322560405](https://github.com/dhanzwh/OpenFrame/actions/runs/52322560405), [52322591536](https://github.com/dhanzwh/OpenFrame/actions/runs/52322591536), [52322597445](https://github.com/dhanzwh/OpenFrame/actions/runs/52322597445) and [52322603605](https://github.com/dhanzwh/OpenFrame/actions/runs/52322603605) all completed successfully with unit tests and debug APK builds. These runs validate the initial asynchronous backend contract; the stricter exact-cadence checks passed in runs [52323591443](https://github.com/dhanzwh/OpenFrame/actions/runs/52323591443), [52323597986](https://github.com/dhanzwh/OpenFrame/actions/runs/52323597986), [52323605868](https://github.com/dhanzwh/OpenFrame/actions/runs/52323605868) and [52323611040](https://github.com/dhanzwh/OpenFrame/actions/runs/52323611040). The bounded metrics collector's unit-test, debug APK build and artifact-upload steps passed in [run 52323694998](https://github.com/dhanzwh/OpenFrame/actions/runs/52323694998). An initial pair-lifetime assertion was corrected; the final implementation preserves the shared middle frame until both pair consumers release it.

These results validate compilation and pure Kotlin unit tests, not runtime decoder acquisition or actual interpolation.

## Next milestones

1. Hardware-validate the opt-in pass-through Media3 1.6.1 `VideoSink` and renderer-factory prototypes.
2. Validate renderer lifecycle, readiness, flush, output-surface changes, seeks and presentation scheduling.
3. Prove a supported route to GPU-resident frame processing or evaluate a controlled decoder/output pipeline.
4. Compare custom sink, Media3 upgrade and controlled decoder/output strategies for actual intermediate-frame insertion.

## Next integration gate: distinct decoder and display surfaces

The next implementation step is not to swap the current sink's surface blindly. Media3 calls `getInputSurface()` to obtain the decoder target, while `setOutputSurfaceInfo()` supplies the surface used for presentation. The current pass-through prototype aliases these two roles, which is correct for direct playback but cannot also feed an ImageReader.

A diagnostic acquisition sink must own a separate ImageReader producer surface and return that from `getInputSurface()`, while retaining the renderer-provided display surface for presentation. The Media3 1.6.1 source audit confirms that `MediaCodecVideoRenderer.getMediaCodecConfiguration()` obtains the decoder target from `videoSink.getInputSurface()` while configuring the codec. `onOutputFormatChanged()` later calls `changeVideoSinkInputStream()` when a stream change is pending. Therefore, the sink's input-stream callback is not a safe place to create a new size-specific ImageReader and expect the already-configured codec to start writing to it. The renderer's `setOutput()` path also treats the sink's decoder input surface separately from its display surface: with a sink present, display-surface changes are forwarded through `setOutputSurfaceInfo()` / `clearOutputSurfaceInfo()` and do not themselves reconfigure the decoder target. Codec reuse and replacement decisions must be considered separately. Before implementing that sink, design a stable decoder-surface lifetime across initial configuration, codec reuse, input-format changes, output-surface replacement, flush, disable and release. In particular, do not recreate an ImageReader while MediaCodec may still hold its old Surface, and do not assume a new format callback arrives early enough to replace the decoder target safely.

The first integration should remain opt-in and diagnostic. It must fail closed to the ordinary pass-through path when the requested reader size/format cannot be supported, and it must expose explicit ownership for the reader, callback thread and acquired images. It must not silently route the production player through an unvalidated decoder surface.

**Acceptance gate:** prove on a real device that MediaCodec writes decoded frames into the distinct ImageReader surface, the paired VideoFrameHandler callbacks correspond one-to-one with acquired images, and every image is released across normal playback, backpressure, seek, format change, surface replacement and teardown. Until then, Phase 2 remains in progress and no pixel-acquisition or interpolation claim is made.

## Media3 color metadata bridge

The YUV descriptor path now has a small adapter from Media3 `ColorInfo` to OpenFrame's platform-neutral color model. It maps declared BT.601/BT.709/BT.2020 color-space values, limited/full range, and SDR/sRGB/linear/gamma-2.2/PQ/HLG transfer characteristics. Null or unknown values remain explicitly unspecified; the adapter does not invent a default color profile.

Media3's CTA-861.3 static HDR payload is not decoded into mastering/content-light numbers by this adapter. The descriptor records only that static HDR metadata was present, so a future processor can distinguish "no metadata supplied" from "metadata supplied but not decoded." This is deliberately not an HDR conversion implementation and does not prove that ImageReader output preserves HDR precision or dataspace. Unit tests cover known mappings, unknown values, null metadata and HDR-payload presence; device-level dataspace and bit-depth validation remains open.
