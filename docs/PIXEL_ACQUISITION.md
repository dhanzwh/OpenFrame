# Decoded pixel acquisition investigation

Status: The diagnostic ImageReader source, YUV descriptor adapter, PTS/image association queue and ingress bridge into BoundedFrameQueue are implemented and CI-validated. The bridge is not connected to Media3's decoder output, so physical-device pixel acquisition remains unproven.

## Why this is a separate milestone

The custom VideoSink prototype controls when Media3 releases a decoder output buffer, but VideoFrameHandler only exposes render(timestampNs) and skip(). It does not expose decoded pixels. A useful interpolation backend needs a stable representation of at least two adjacent source frames, their timestamps, colour information and a lifetime/fence contract.

The two most plausible Android surface paths are ImageReader for CPU-visible images and SurfaceTexture for GPU-resident textures. Neither should be selected without a device prototype.

## Implemented building block: diagnostic ImageReader source

`ImageReaderFrameSource` creates a YUV_420_888 reader and exposes its producer Surface. It acquires frames with `acquireNextImage()` in FIFO order on a dedicated HandlerThread, wraps each acquired `Image` in an explicit `DECODER_BORROWED` lease, tracks outstanding acquisitions, and reports `maxImages` exhaustion. The default budget is four images. Consumers must close each delivered image promptly; source shutdown closes any remaining leases. The source is not wired to `PassThroughVideoSink` or Media3 yet, so it does not claim that MediaCodec is producing pixels into it. CI compiles this Android-specific component, but there is not yet a dedicated Android instrumentation test for real `ImageReader` callbacks or device backpressure.

`ImageFrameTimestampAssociationQueue` pairs PTS reservations with acquired Images in bounded FIFO order. The caller reserves each PTS before the corresponding VideoFrameHandler.render() call. Unmatched Images are never supplied to the mapper. This association assumes MediaCodec and the reader surface preserve output order without dropping or reordering frames; that assumption must be verified on hardware.

`ImageTimestampMapper` fits an affine relationship, PTS_ns = intercept + scale × imageTimestamp_ns, from explicitly matched samples. This supports a stable playback speed other than 1x. It requires five stable samples by default, bounds the fitted scale, and invalidates the fit when residual error or timestamp regressions exceed configured limits. Until a full stable fit exists, mapping returns null. The default one-millisecond maximum residual is provisional and must be measured on the target device. Affine-fit tests passed in [run 52451791134](https://github.com/dhanzwh/OpenFrame/actions/runs/52451791134), association tests passed in [run 52452048228](https://github.com/dhanzwh/OpenFrame/actions/runs/52452048228), and thread-safe queue/mapper reset tests passed in [run 52452272934](https://github.com/dhanzwh/OpenFrame/actions/runs/52452272934).

`Yuv420FrameDescriptorFactory` turns an acquired YUV_420_888 frame into a `FrameDescriptor`: coded dimensions, crop and plane offsets/strides are snapshotted from the `Image`, while display dimensions, rotation and `FrameColorInfo` are explicit inputs from the corresponding format metadata. It does not copy pixels; the acquired image lease must remain alive while a consumer reads the plane buffers. Its pure metadata-construction tests passed in [run 52451060849](https://github.com/dhanzwh/OpenFrame/actions/runs/52451060849); the Android `fromImage()` adapter still needs a real-image instrumentation test.

`YuvImageFrameIngress` connects matched acquired images to `BoundedFrameQueue`, with explicit ownership on accepted, rejected, unmatched and failure paths. The PTS reservation API, image callback and seek/reset operation are serialized by one lock so a stale callback cannot enqueue behind a reset. A metadata provider must be fast and thread-safe because it runs on the ImageReader callback thread. JVM tests currently exercise the queue-offer ownership paths, serialized PTS reservation/reset entry points and fatal eviction callback behavior; they do not instantiate Android `Image` objects or execute `onImage()` against a real reader. The fatal-eviction ownership regression and complete unit-test, lint, APK-build and artifact-upload pipeline passed in [run 52497548326](https://github.com/dhanzwh/OpenFrame/actions/runs/52497548326).

## Candidate A: ImageReader with YUV_420_888

1. Create an ImageReader for the active video dimensions and ImageFormat.YUV_420_888.
2. Supply ImageReader.surface as the sink's decoder input surface.
3. On the reader's dedicated handler thread, acquire frames with acquireNextImage() rather than acquireLatestImage() when every source frame is required.
4. Read the image timestamp and the three plane buffers, row strides and pixel strides.
5. Wrap the acquired Image in a lease. Close it exactly once after all pair/backend consumers finish.

**Advantages**
- Exposes CPU-readable YUV planes and stride metadata, matching the existing FrameDescriptor / FramePlane model.
- Image.close() provides a concrete resource-lifetime boundary.
- acquireNextImage() preserves queued frames for ordered processing, unlike latest-only acquisition.

**Risks**
- The decoder/driver must support the requested output format and dimensions. Format support depends on the image source and device.
- Acquired images consume a finite maxImages budget. The producer can stall or drop frames if images are not acquired and closed at the production rate.
- YUV-to-RGB conversion and CPU memory traffic may be too expensive for sustained high-resolution interpolation.
- Image.timestamp must be correlated with the Media3 presentation timestamp. Do not assume clock domains or offsets match without measuring them.

This is the best first diagnostic prototype for proving actual decoded pixel access and validating plane metadata. It is not automatically the final high-performance path.

## Candidate B: SurfaceTexture / external GLES texture

1. Create a GL texture and SurfaceTexture on a dedicated GL thread with its EGL context current.
2. Create a Surface from the SurfaceTexture and expose it as the decoder input surface.
3. Handle OnFrameAvailableListener on the GL thread, call updateTexImage() with the owning EGL context current, then read the timestamp and transform matrix.
4. Sample the external texture in a shader and render to the player output surface.

**Advantages**
- Keeps decoded pixels GPU-resident and avoids a mandatory CPU readback.
- A natural foundation for shader-based motion estimation and frame synthesis.
- The transform matrix can account for source crop/orientation details.

**Risks**
- Android documents that updateTexImage() updates to the most recent frame and may skip frames. That is dangerous for an algorithm requiring every adjacent source pair unless the queue/backpressure design proves otherwise.
- The callback thread and EGL context ownership must be explicit. Calling updateTexImage() on the wrong thread/context is invalid.
- Texture lifetime, fences, surface replacement, seek and format changes need careful coordination.
- SurfaceTexture timestamps are nanoseconds from the producer's timebase and may reset on seeks. Correlation with Media3 PTS must be measured.

This is the more promising performance path for GPU interpolation, but it is not yet a proven lossless adjacent-frame source.

## Candidate C: ImageReader PRIVATE / HardwareBuffer

A private-format reader may provide opaque hardware-backed images suitable for GPU import, but it does not expose CPU plane buffers. This could bridge decoder output to GPU processing without a SurfaceTexture latest-frame update path. It introduces API-level, usage-flag, EGL/Vulkan import and device-compatibility requirements. Treat it as a later experiment, not the initial reference implementation.

## Comparison

| Requirement | ImageReader YUV_420_888 | SurfaceTexture |
|---|---|---|
| CPU-readable pixels | Yes, when supported | No direct CPU planes |
| GPU-resident input | Requires upload/import | Native external texture |
| Ordered frame acquisition | acquireNextImage() with bounded maxImages | updateTexImage() selects latest image and may skip |
| Explicit resource release | Image.close() | SurfaceTexture/GL buffer lifecycle and fences |
| Main risk | CPU bandwidth and decoder format support | Frame retention, GL-thread ownership and dropped frames |

## Recommended proof sequence

1. Build a diagnostic-only ImageReader YUV_420_888 sink that receives decoder output but does not replace the main player.
2. Correlate every acquired Image.timestamp with the queued VideoFrameHandler presentation timestamp.
3. Verify two or more adjacent frames arrive in order without gaps at 720p and 1080p on real hardware.
4. Verify plane count, row stride, pixel stride, crop, colour metadata and bit depth against the actual Image.
5. Bound the acquired-image count and prove backpressure does not deadlock ExoPlayer.
6. Prove flush, seek, format change, surface destruction and release close every image exactly once.
7. Measure CPU time, memory bandwidth, latency and sustained thermals.
8. Only after this reference path works, compare a SurfaceTexture / GLES implementation for GPU-resident processing.

Do not connect either candidate to InterpolationBackend until pixel ownership and timestamp correlation are demonstrated. Keep unsupported formats and failed acquisition on the ordinary playback path.

## References

- [Android SurfaceTexture API](https://developer.android.com/reference/android/graphics/SurfaceTexture)
- [Android ImageReader API](https://developer.android.com/reference/android/media/ImageReader)
- [Android Image API](https://developer.android.com/reference/android/media/Image)
- [Media3 VideoSink API](https://developer.android.com/reference/androidx/media3/exoplayer/video/VideoSink)
