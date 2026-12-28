# Architecture

## Phase 1 playback shape

OpenFrame starts as a conventional Android player. Playback reliability is a prerequisite for interpolation.

    Compose UI
       |
    Player controller / playback state
       |
    AndroidX Media3 ExoPlayer
       |
    Android MediaCodec (hardware decoder when supported)
       |
    Android audio/video output

## Planned interpolation boundary

    Media3 playback and timestamp source
       |
    Decoded-frame integration boundary
       |
    Frame queue / timestamp and colour metadata
       |
    Interpolation backend interface
       |-- GPU motion-estimation backend
       |-- Neural inference backend
       |-- Bypass backend
       |
    Frame scheduler / renderer
       |
    Display output

This is a target architecture, not a claim that decoded frames are currently exposed or processed by OpenFrame. The standard Media3 playback path remains in use during Phase 1.

## Design constraints

- Keep the UI thread free of decode, inference and blocking I/O.
- Preserve presentation timestamps and audio/video synchronization.
- Make buffer ownership explicit before adding native processing.
- Prefer bounded queues and backpressure to unbounded frame accumulation.
- Make interpolation optional and fail open to ordinary playback.
- Treat colour space, bit depth, HDR metadata and rotation as frame properties.
- Do not assume Vulkan or OpenCL availability guarantees useful performance.
- Measure sustained thermal behaviour, not only short benchmark bursts.

## Device strategy

The Poco Pad / Snapdragon 7s Gen 2 / Adreno 710 is the initial reference target, not a hard-coded hardware requirement. Query device capabilities at runtime. Other Android devices should retain baseline playback when a GPU backend is unavailable.

## Dependency policy

Keep the core dependency set small. New native libraries, inference runtimes, models and assets require license review and an entry in THIRD_PARTY_NOTICES.md before merge.
