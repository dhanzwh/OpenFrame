# Media3 frame acquisition investigation

Status: Investigation in progress. No decoder integration is selected or implemented.

## Current dependency baseline

OpenFrame currently uses AndroidX Media3 1.6.1. The 1.6.1 release notes state that MediaCodecVideoRenderer can use a custom VideoFrameProcessor.Factory. The release notes also describe constructing a CompositingVideoSinkProvider with that factory and passing the provider to MediaCodecVideoRenderer.

This creates a supported extension point for replacing or customizing the per-frame processing stage without immediately replacing the entire playback stack.

## What VideoFrameProcessor actually exposes

The public VideoFrameProcessor API is surface/texture-oriented:

- It owns an input Surface that a producer such as MediaCodec can render into.
- It accepts bitmap and GLES texture inputs through explicit queue methods.
- It writes processed frames to a caller-provided output SurfaceInfo.
- It exposes asynchronous processing notifications, pending input count and output-frame scheduling callbacks.
- The default implementation applies GlEffect instances with OpenGL on a background thread.

The public API does not expose a generic CPU-readable decoded pixel buffer or a callback handing OpenFrame an independently owned YUV plane set. Its input-surface design is a natural fit for GPU effects but is not proof that a neural model can access decoded pixels efficiently. A GPU path might keep frames as textures, but that needs a custom processing prototype and careful synchronization.

## Candidate integration paths

### A. Media3 video sink + custom VideoFrameProcessor.Factory

**Strengths**
- Retains ExoPlayer's media source, audio, track selection, buffering and much of renderer lifecycle.
- Uses the documented Media3 video sink extension point.
- Likely the lowest-disruption route for cadence-preserving GPU effects.

**Limitations**
- The normal ExoPlayer video-effects API is restricted to the default MediaCodecVideoRenderer, does not support effects that change frame timestamps, and does not support DRM-protected content.
- The custom video sink route is not equivalent to arbitrary frame insertion.
- Public VideoFrameProcessor API is surface/texture oriented, not a generic decoded YUV-buffer callback.

**Assessment:** prototype as a possible GPU effects path, not as the assumed final interpolation architecture.

### B. Custom MediaCodecVideoRenderer / VideoSink

**Strengths**
- More control over decoder output routing and renderer scheduling.
- Potentially permits a custom presentation scheduler if the renderer contract is implemented correctly.

**Risks**
- Renderer lifecycle, decoder reuse, codec fallback, format changes, joining, tunneling, DRM and audio/video synchronization become OpenFrame's responsibility to some degree.
- The public API and implementation are @UnstableApi-sensitive and require version-specific maintenance.
- Must prove a valid route for holding/releasing decoder output while generating and scheduling additional frames.

**Assessment:** keep as a candidate for actual timestamp insertion. Do not implement until a narrow proof-of-concept establishes frame ownership and output scheduling.

### C. Separately controlled decode and output pipeline

**Strengths**
- Maximum control over MediaCodec input/output surfaces, frame retention, GPU textures and presentation timestamps.
- Could be designed around an interpolation engine's actual data needs.

**Risks**
- Duplicates substantial player responsibilities: demuxing, audio, subtitles, seeking, buffering, DRM, codec selection/fallback, surface lifecycle and synchronization.
- Highest implementation and maintenance cost.
- Easy to regress normal playback or power efficiency.

**Assessment:** fallback option only if Media3 renderer/sink extension points cannot support the required frame insertion semantics.

## Implemented prototype: Media3 processor observation seam

OpenFrame now has an isolated Media3 1.6.1 observation adapter:

- `ObservingVideoFrameProcessorFactory` delegates all processor creation to Media3's default `DefaultVideoFrameProcessor.Factory` and wraps only the listener.
- Events capture input stream type/geometry/frame rate, output geometry/frame rate, output presentation timestamps, processing errors and end-of-stream.
- Listener callbacks are forwarded to Media3's original listener. Observer exceptions are contained so diagnostics cannot break the playback callback path.
- `OpenFrameRenderersFactory` replaces the default MediaCodec video renderer with a narrow subclass that injects the observing factory into `PlaybackVideoGraphWrapper.Builder`.
- The processor graph is only created when video effects are configured. Ordinary playback without effects continues through the regular direct renderer path; no no-op effect is enabled automatically.

**Important limitation:** this listener exposes timing and format metadata, not decoded pixel planes or texture handles. The adapter is a lifecycle/timing probe, not a frame-capture API or interpolation backend. The implementation uses Media3's `PlaybackVideoGraphWrapper`, which is marked library-group restricted and unstable. Keep it pinned to Media3 1.6.1 and treat it as an experimental seam, not a stable public integration contract. Revisit the public `VideoSinkProvider` route when upgrading Media3 and verify the exact API for that version.

The custom renderer reproduces the 1.6.1 default renderer configuration used by this app. If renderer defaults or custom settings are added, keep the subclass builder configuration synchronized with `DefaultRenderersFactory`.

## Decision for the next prototype

Do not add a native inference runtime, GPU library, or new Media3 effect dependency yet.

First build a disposable prototype branch/module that:
1. Uses the Media3 1.6.1 documented custom VideoFrameProcessor.Factory injection path.
2. Confirms what is observable from the factory, processor listener, input-surface and output-surface callbacks.
3. Measures input-to-output latency and verifies surface lifecycle / flush / release behavior.
4. Confirms whether frames remain GPU-resident and whether a custom effect can access the required texture data.
5. Explicitly tests whether output timestamps can be changed or additional frames emitted through this route. The documented ExoPlayer video-effects API says timestamp-changing effects are unsupported, so do not infer that a custom factory overrides this limitation without source-level proof.

In parallel, inspect the Media3 renderer/video-sink interfaces for a minimal custom scheduling experiment. The proof-of-concept must demonstrate one decoded input pair and a correctly scheduled output path before any production integration is accepted.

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

- [Media3 1.6.1 release notes](https://github.com/androidx/media/blob/release/RELEASENOTES.md#161-2025-04-14)
- [VideoFrameProcessor API](https://developer.android.com/reference/androidx/media3/common/VideoFrameProcessor)
- [VideoFrameProcessor.Factory API](https://developer.android.com/reference/androidx/media3/common/VideoFrameProcessor.Factory)
- [VideoFrameProcessor.Listener API](https://developer.android.com/reference/androidx/media3/common/VideoFrameProcessor.Listener)
- [ExoPlayer video-effects API and limitations](https://developer.android.com/reference/androidx/media3/exoplayer/ExoPlayer)
