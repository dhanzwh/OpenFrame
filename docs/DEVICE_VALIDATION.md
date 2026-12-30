# Phase 1 runtime validation

Automated Phase 1 smoke coverage runs on an Android 16 (API 36) emulator in GitHub Actions. This checklist covers additional manual validation with any available Android device; no specific OEM, ROM, AOSP base or tablet is required. Physical-device testing improves confidence in real codecs, audio routing and lifecycle behavior, but a POCO Pad-specific test is not a Phase 1 requirement.

## Install the CI build

1. Open the [Android CI workflow runs](https://github.com/dhanzwh/OpenFrame/actions/workflows/android-ci.yml).
2. Open a successful run for the commit you want to test.
3. Download the `openframe-debug-apk` artifact and extract the APK.
4. Install it on any Android device running API 26 or later. If using ADB:

       adb install -r app-debug.apk

## Optional smoke-test checklist

Use a few locally stored files that you have permission to use. Include at least one ordinary H.264 MP4 and, if available, an HEVC file and a file with multiple audio/subtitle tracks.

- [ ] App launches without crashing.
- [ ] Open video picker displays local storage providers.
- [ ] Selecting a supported video starts playback.
- [ ] Play/pause and seek controls respond correctly.
- [ ] Restart returns playback to the beginning.
- [ ] Selecting another file replaces the current item.
- [ ] Selecting the currently open file again reloads it rather than silently doing nothing.
- [ ] Rotating/recreating the Activity restores the selected URI, playback position and prior play/pause intent.
- [ ] Restart returns to the beginning while preserving whether playback was playing or paused.
- [ ] Video diagnostics reflect the active decoder format rather than an arbitrary format in the video track group.
- [ ] Audio track dialog lists available tracks and switching works.
- [ ] Subtitle dialog lists available tracks; selecting and disabling subtitles works.
- [ ] Playback state and video dimensions appear in diagnostics.
- [ ] Frame rate appears when the decoder reports it.
- [ ] Backgrounding the app pauses playback.
- [ ] Returning to the app resumes playback only if it was playing before backgrounding.
- [ ] Unsupported/corrupt media produces a visible error instead of crashing the app.
- [ ] No unexpected audio continues after leaving the app.
- [ ] After 20–30 minutes of playback, check for severe stutter, crashes or abnormal heating.

## Report results

For each failure, record:
- Android version and build fingerprint.
- File container and codec, if known.
- Exact steps to reproduce.
- Expected versus actual result.
- Screenshot or screen recording, with private media details hidden.

Do not upload copyrighted media samples or personal files to the issue. A short description of the media format is enough.

## Phase 2 ImageReader acquisition validation (not yet performed)

The ImageReader source and `YuvImageFrameIngress` now form a CI-tested component path into `BoundedFrameQueue`, but Media3's decoder is not yet wired to `ImageReaderFrameSource.surface`. When a hardware experiment connects the surface and calls the ingress reservation/callback methods, verify:

- [ ] The decoder accepts the YUV_420_888 ImageReader surface at the tested resolution.
- [ ] Acquired images report expected dimensions, crop rectangle, three planes, row strides and pixel strides.
- [ ] ImageReader timestamps can be paired with VideoFrameHandler PTS without missing, duplicate or reordered frames.
- [ ] ImageFrameTimestampAssociationQueue pairs every acquired Image with the expected frame PTS without unmatched or shifted frames.
- [ ] ImageTimestampMapper reaches a stable affine fit at 1x and at another playback speed, and resets cleanly after rate changes/seek.
- [ ] Every acquired image is closed exactly once or transferred to the frame queue, and acquiredImageCount returns to zero after queue drain/close.
- [ ] Holding maxImages images produces observable backpressure, and closing one image allows acquisition to continue.
- [ ] YuvImageFrameIngress returns the expected accepted/rejected result and transfers/closes each image lease exactly once.
- [ ] Seek, stream change, flush, format change and source close do not leak images or deadlock the decoder.

Do not mark pixel acquisition complete from compilation or synthetic mapper tests alone.

## Phase 2 experimental sink validation (not yet performed)

Do not enable `OpenFrameRenderersFactory` in the normal app until this checklist has been run on a physical Android device. The current CI build validates compilation and pure Kotlin tests only.

- [ ] Start and stop playback repeatedly with the opt-in factory.
- [ ] Change output surfaces, including background/foreground transitions.
- [ ] Seek forward/backward and seek repeatedly while buffering.
- [ ] Verify playback readiness does not stall when the bounded sink queue is full.
- [ ] Verify audio/video synchronization and no persistent frame pacing regression.
- [ ] Test end-of-stream, stream transitions and local files with format changes.
- [ ] Test decoder fallback and at least one unsupported/corrupt input.
- [ ] Confirm DRM-protected content fails safely or remains on the stock renderer.
- [ ] Check that no output buffers remain retained after flush, release or app backgrounding.

Record device model, Android build, Media3 version, codec and reproducible steps with results.

## Validation boundary

CI runs JVM unit tests, Android Lint, debug APK packaging, artifact uploads and an Android 16 (API 36) emulator instrumentation test. The emulator smoke tests verify the initial Compose player screen and its empty-state controls, plus basic YUV ImageReader surface creation/close. They do not yet prove document-picker selection, actual MediaCodec playback, track-selection dialogs, Activity recreation with an active media item, audio-focus interruptions, ImageReader callbacks/backpressure or OEM codec behavior. Manual testing on any Android device is welcome for those areas, but no particular POCO Pad, AOSP build or ROM is required for Phase 1.
