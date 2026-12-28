# Phase 1 device validation

This checklist is for the first physical-device validation pass. The initial reference device is the Xiaomi Poco Pad (Snapdragon 7s Gen 2 / Adreno 710).

## Install the CI build

1. Open the [Android CI workflow runs](https://github.com/dhanzwh/OpenFrame/actions/workflows/android-ci.yml).
2. Open a successful run for the commit you want to test.
3. Download the `openframe-debug-apk` artifact and extract the APK.
4. Install it on the tablet. If using ADB:

       adb install -r app-debug.apk

   If Android blocks installation, allow the file manager or browser used to open the APK to install unknown apps. Revoke that permission afterward if desired.

## Test checklist

Use a few locally stored files that you have permission to use. Include at least one ordinary H.264 MP4 and, if available, an HEVC file and a file with multiple audio/subtitle tracks.

- [ ] App launches without crashing.
- [ ] Open video picker displays local storage providers.
- [ ] Selecting a supported video starts playback.
- [ ] Play/pause and seek controls respond correctly.
- [ ] Restart returns playback to the beginning.
- [ ] Selecting another file replaces the current item.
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
- Android version and build fingerprint (Settings → About tablet).
- File container and codec, if known.
- Exact steps to reproduce.
- Expected versus actual result.
- Screenshot or screen recording, with private media details hidden.

Do not upload copyrighted media samples or personal files to the issue. A short description of the media format is enough.

## Current limitation

CI compilation proves that the debug variant builds, not that every codec, track-selection path or lifecycle transition works on the Poco Pad. Phase 1 remains pending until this checklist has been run on physical hardware and results are recorded in the project issue.
