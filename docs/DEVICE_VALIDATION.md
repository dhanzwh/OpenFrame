# Phase 1 runtime validation (optional)

This checklist is an optional runtime smoke test. It is not a gate for closing Phase 1. The primary compatibility target is Android 16 on a Pixel/AOSP-derived ROM. The Poco Pad is one possible test device, not a mandatory reference device.

## Install the CI build

1. Open the [Android CI workflow runs](https://github.com/dhanzwh/OpenFrame/actions/workflows/android-ci.yml).
2. Open a successful run for the commit you want to test.
3. Download the `openframe-debug-apk` artifact and extract the APK.
4. Install it on an Android 16 Pixel/AOSP device. If using ADB:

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

CI compilation proves that the debug variant builds and packages. It does not prove that every codec, track-selection path or lifecycle transition works at runtime. Runtime testing is recommended for confidence and bug discovery, but a Poco Pad-specific test is not required to complete Phase 1.
