# Media3 frame acquisition investigation

Status: Investigation in progress. A pass-through VideoSink prototype exists, but decoded pixel acquisition and interpolation are not implemented or selected.

## Current dependency baseline

OpenFrame pins AndroidX Media3 1.6.1. Source inspection of the exact `1.6.1` tag is the authority for this prototype, not APIs from the moving `release` branch or newer documentation.

The 1.6.1 source exposes:
- `MediaCodecVideoRenderer.Builder.setVideoSink(VideoSink)`.
- The public `VideoSink` interface, which receives decoded-frame presentation timestamps and a `VideoFrameHandler` with `render` / `skip` operations.
- `VideoFrameProcessor.Factory` and its input/output surface and listener contracts.

The 1.6.1 source does **not** contain a public `CompositingVideoSinkProvider`. Its `VideoSinkProvider` is package-private. `PlaybackVideoGraphWrapper` exists, but is annotated `@RestrictTo(LIBRARY_GROUP)`; relying on it from the app would couple OpenFrame to a restricted, unstable implementation detail. However, `DefaultRenderersFactory.buildVideoRenderers(...)` is a protected override point, and the `MediaCodecVideoRenderer.Builder` exposes `setVideoSink(VideoSink)`. This is a valid application-level route for a custom sink. It is not a direct injection point for a custom `VideoFrameProcessor.Factory` into the stock renderer. Do not copy newer-version compositing-provider examples into this pinned dependency.


### Exact 1.6.1 VideoSink boundary

The public interface is marked `@UnstableApi` and is not a small frame callback. It includes renderer enable/start/stop/disable notifications, initialization and flush, readiness/end-of-stream queries, input-surface access, stream timestamp adjustment, output-surface set/clear, playback speed, frame-rate strategy, wakeup/listener callbacks, input-stream changes, frame/bitmap submission, and incremental rendering. `handleInputFrame` supplies a `VideoFrameHandler` whose `render(timestampNs)` or `skip()` method decides the fate of each decoded output frame.

The stock `DefaultVideoSink` is package-private. In 1.6.1 it uses `VideoFrameReleaseControl` and `VideoFrameRenderControl` for release scheduling and frame timing, and its input/output surfaces are the same. `MediaCodecVideoRenderer` obtains the decoder target from `VideoSink.getInputSurface()` while separately supplying the display target through `setOutputSurfaceInfo()`. OpenFrame's current pass-through sink deliberately returns that same display surface from `getInputSurface()`. An ImageReader diagnostic path therefore needs a distinct decoder-input surface owned by a dedicated sink, while preserving the display surface as a separate output target; merely attaching an ImageReader listener to the current sink cannot capture decoded pixels. `VideoFrameReleaseControl` is a public `@UnstableApi` class with a public constructor and frame-release decision API; `VideoFrameRenderControl` is package-private. OpenFrame now has an opt-in pass-through prototype that reuses the public release-control component and implements its own bounded handler queue and timestamped stream/size timeline. It deliberately does not reproduce the renderer's decoder-to-keyframe recovery path, and hardware validation is still required. Calling `VideoFrameHandler.render` immediately is not sufficient evidence of correct A/V synchronization, readiness, or frame pacing.

The builder setter is public, and the protected `DefaultRenderersFactory.buildVideoRenderers(...)` method supplies the application-level seam to use it. That still does not make the internal default sink or `VideoFrameRenderControl` public. Keep this distinction explicit in the prototype design.

A closer read of the exact 1.6.1 `DefaultVideoSink` implementation confirmed the queue and timeline responsibilities that the prototype needed to cover. The frame-render callback removes the matching handler and calls `render(renderTimeNs)` or `skip()`. The prototype now preserves handler order, applies stream-start changes before release decisions, defers size events until a render action, handles playback speed and surface changes, and reports first-frame/size/metadata callbacks. It remains a pass-through sink only: no pixel processing or intermediate output is generated, and A/V synchronization has not been validated on hardware.

## Implemented: bounded pending VideoSink handler queue

`PendingVideoFrameQueue` is a bounded, playback-thread-confined FIFO for `VideoSink.VideoFrameHandler` callbacks. It preserves input order, permits equal timestamps, rejects regressions, and ensures accepted handlers are consumed by render/skip/flush/close. Rejected handlers remain caller-owned, matching `VideoSink.handleInputFrame`'s retry contract. The final queue contract, including next-frame metadata and retry ownership, passed [run 52445772685](https://github.com/dhanzwh/OpenFrame/actions/runs/52445772685). Callback-free discard/close behavior and render-callback failure ownership semantics passed [run 52447726281](https://github.com/dhanzwh/OpenFrame/actions/runs/52447726281).

## Experimental pass-through sink and renderer factory

`PassThroughVideoSink` implements a deliberately limited surface-to-surface sink using the public `VideoFrameReleaseControl`. It handles bounded frame-handler retention, release decisions, timestamp adjustment, output-surface lifecycle, video-size notifications only on immediate/scheduled render actions (not on dropped frames), first-frame/metadata callbacks, flush, stream transitions, playback speed and end-of-stream state. It does not implement GPU processing, extra frame insertion, bitmap input, effects, or wakeup-listener support. The custom timing evaluator mirrors Media3's default late-frame threshold and forced-release gap, but does not implement the renderer's decoder-to-keyframe recovery logic.

`OpenFrameRenderersFactory` demonstrates the verified `DefaultRenderersFactory.buildVideoRenderers(...)` extension point. It replaces the primary MediaCodec renderer with one configured through `MediaCodecVideoRenderer.Builder.setVideoSink(...)` and also supplies a matching secondary renderer for pre-warming. It tracks the caller-owned sinks and exposes releaseOwnedSinks(); the owner must call it after releasing ExoPlayer because MediaCodecVideoRenderer does not call release() on an externally supplied sink. The normal app player remains on the default renderer factory. The sink's unit tests, debug APK build and artifact upload passed in [run 52445990121](https://github.com/dhanzwh/OpenFrame/actions/runs/52445990121); later renderer lifecycle, frame-timeline and out-of-order-drop regressions passed in [runs 52448184816](https://github.com/dhanzwh/OpenFrame/actions/runs/52448184816), [52448306045](https://github.com/dhanzwh/OpenFrame/actions/runs/52448306045) and [52448373754](https://github.com/dhanzwh/OpenFrame/actions/runs/52448373754). The renderer factory, explicit sink cleanup and full unit suite passed in [run 52448072153](https://github.com/dhanzwh/OpenFrame/actions/runs/52448072153). Concurrent pair-close coverage passed in [run 52446310249](https://github.com/dhanzwh/OpenFrame/actions/runs/52446310249). The prototype is not device-validated and must not be enabled for normal playback until surface lifecycle, seeking, audio/video sync, decoder fallback and DRM behavior are tested on hardware.

## What VideoFrameProcessor actually exposes

The public `VideoFrameProcessor` API is surface/texture-oriented:

- It owns an input `Surface` suitable for a MediaCodec decoder producer.
- It accepts bitmap and GLES texture inputs through explicit queue methods.
- It writes processed frames to a caller-provided output `SurfaceInfo`.
- It reports input stream registration, output size/frame rate, output-frame presentation timestamps, processing errors and end-of-stream.
- It can automatically render output or let the caller invoke `renderOutputFrame(renderTimeNs)` for each available output frame.

The listener does not expose decoded pixel planes or a generic CPU-readable frame buffer. The public interface also does not provide a generic owned texture callback. A custom factory alone therefore does not prove that a neural model can access frames efficiently, nor that a processor can synthesize extra output frames.

## Implemented: reusable listener observation adapter

`ObservingVideoFrameProcessorFactory` decorates any supplied `VideoFrameProcessor.Factory` and wraps its listener. It forwards every callback to the original listener and emits immutable diagnostic events for stream metadata, output cadence, errors and end-of-stream. Observer exceptions are contained so diagnostics cannot break the Media3 callback path.

The adapter's unit tests, debug APK build and artifact upload passed in [run 52325146775](https://github.com/dhanzwh/OpenFrame/actions/runs/52325146775). This adapter is deliberately **not wired into production playback**. It is a reusable test/prototype component for a future supported sink integration. The earlier experiment attempted a different renderer hook that is unavailable in 1.6.1 and was removed after CI caught the mismatch. Subsequent exact-tag inspection identified the supported `DefaultRenderersFactory.buildVideoRenderers(...)` hook for custom `VideoSink` injection. The standard `ExoPlayer.Builder(context)` and default renderer remain active in the app. The unused `media3-effect` dependency was also removed.

## Decoder-input versus display-output surface boundary

The exact Media3 1.6.1 renderer source confirms two separate calls: the decoder is configured with `videoSink.getInputSurface()`, while the display surface and output resolution are delivered through `videoSink.setOutputSurfaceInfo(...)`. The current `PassThroughVideoSink` intentionally returns its display surface as the decoder input surface, which is why it is a true pass-through and has no pixel access. The next diagnostic sink must instead return an ImageReader-owned input surface and retain the renderer-provided display surface separately. It must also recreate or renegotiate the ImageReader when the input format dimensions change, without destroying a surface still in use by MediaCodec. This is a distinct sink lifecycle, not a small callback added to the existing pass-through implementation.

## Decoded pixel acquisition candidates

The pass-through sink currently schedules original frames to the display surface. It does not expose their pixels. The next decision is whether to use an ImageReader YUV_420_888 diagnostic path or a SurfaceTexture/GLES path. See [PIXEL_ACQUISITION.md](PIXEL_ACQUISITION.md) for the comparison, API constraints and recommended proof sequence.

## Candidate integration paths

### A. Implement a custom VideoSink using public Media3 1.6.1 interfaces

**Strengths**
- `MediaCodecVideoRenderer.Builder.setVideoSink(VideoSink)` is available in the pinned version.
- Keeps ExoPlayer responsible for demuxing, audio, track selection, buffering and most playback lifecycle.
- The sink receives decoded-frame timestamps and controls whether each decoder output frame is rendered or skipped.

**Risks**
- OpenFrame must implement surface ownership, frame scheduling, output-surface changes, flush, stream transitions, playback speed, wakeups and error handling.
- A correct scheduler must preserve audio/video synchronization and Media3 renderer readiness semantics.
- The public sink interface does not hand out decoded pixels. A GPU processor would still require a safe surface/texture route and explicit lifecycle/fence rules.
- The default `VideoSink` implementation is package-private, so it cannot be wrapped directly from the app.

**Assessment:** the pass-through sink and renderer factory now exist as opt-in prototypes. The remaining work is hardware validation of lifecycle, readiness, surface transitions, seeking and A/V synchronization. Do not route the main player through them until ordinary playback is proven.

### B. Upgrade Media3 and use a public compositing sink provider if available

**Strengths**
- A newer version may expose a supported provider abstraction for custom `VideoFrameProcessor.Factory` injection.
- Could avoid reimplementing as much of the sink plumbing.

**Risks**
- API availability and behavior must be verified against the exact chosen artifact version.
- Upgrading Media3 can change renderer, decoder and lifecycle behavior; do not upgrade solely because a moving-branch example exists.
- A compositing processor still does not automatically solve arbitrary frame insertion or DRM constraints.

**Assessment:** evaluate the exact artifact API and release notes before upgrading. Keep 1.6.1 stable until the custom sink path is understood.

### C. Custom renderer or separately controlled decode/output pipeline

**Strengths**
- More control over decoder output routing and presentation scheduling.
- Potentially enables custom timestamp insertion if buffer ownership and release can be proven.

**Risks**
- Renderer lifecycle, decoder reuse, codec fallback, format changes, joining, tunneling, DRM and audio/video synchronization become OpenFrame's responsibility to some degree.
- Highest implementation and maintenance cost.

**Assessment:** fallback option only if a public VideoSink implementation cannot meet the interpolation requirements.

## Next prototype acceptance criteria

1. Exercise the opt-in `OpenFrameRenderersFactory` and `PassThroughVideoSink` on hardware before connecting them to the main player.
2. Test initialize, renderer enable/start/stop/disable, flush, stream change, surface set/clear, end-of-stream and release.
3. Confirm `isReady`, `render` and retry-on-full behavior do not stall ExoPlayer.
4. If pre-warming is enabled, verify the matching `buildSecondaryVideoRenderer(...)` implementation.
5. Integrate the observing listener only when a supported VideoFrameProcessor factory route exists.
6. Measure input-to-output latency and confirm no frame is retained beyond its valid lifetime.
7. Only then test GPU-resident processing and whether the processing graph can produce additional frames with controlled timestamps.

## Acceptance criteria before choosing an architecture

- The decoded-frame source and exact ownership/release point are identified.
- The data representation is known (Surface, GL texture, hardware buffer, Image, or CPU planes).
- Synchronization and fence requirements are documented.
- At least two consecutive pairs can be processed without premature release of the shared middle frame.
- Output presentation timestamps are controllable and remain synchronized with audio.
- Seek, flush, format change, surface destruction and decoder fallback are handled.
- Unsupported formats and DRM content fail closed to ordinary playback.
- CPU/GPU cost and memory retention are measured on a representative Android 16 device.

## References

- [MediaCodecVideoRenderer.Builder API](https://developer.android.com/reference/androidx/media3/exoplayer/video/MediaCodecVideoRenderer.Builder)
- [VideoSink API](https://developer.android.com/reference/androidx/media3/exoplayer/video/VideoSink)
- [VideoFrameProcessor API](https://developer.android.com/reference/androidx/media3/common/VideoFrameProcessor)
- [VideoFrameProcessor.Factory API](https://developer.android.com/reference/androidx/media3/common/VideoFrameProcessor.Factory)
- [Media3 release notes](https://developer.android.com/jetpack/androidx/releases/media3)
- [Media3 1.6.1 source: MediaCodecVideoRenderer](https://github.com/androidx/media/blob/1.6.1/libraries/exoplayer/src/main/java/androidx/media3/exoplayer/video/MediaCodecVideoRenderer.java)
- [Media3 1.6.1 source: VideoSink](https://github.com/androidx/media/blob/1.6.1/libraries/exoplayer/src/main/java/androidx/media3/exoplayer/video/VideoSink.java)
