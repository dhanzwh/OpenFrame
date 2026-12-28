# Contributing

Thanks for considering a contribution to OpenFrame.

## Before starting

- Read the README, roadmap and architecture notes.
- Search existing issues before opening a new one.
- Discuss substantial work in an issue before implementation.
- Keep changes focused and explain the engineering motivation.

## Development expectations

- Use Kotlin for application and UI code.
- Keep UI, playback and future interpolation responsibilities separated.
- Do not add dependencies without documenting version, upstream and license in THIRD_PARTY_NOTICES.md.
- Do not bundle model weights, media or assets without verifying redistribution rights.
- Keep decoding, file I/O and frame processing off the main thread.
- Do not claim performance improvements without reproducible device measurements.
- Preserve graceful fallback to ordinary playback.

## Pull requests

Include a summary, motivation, testing performed, relevant device/Android version, screenshots for UI changes, reproducible measurements for performance work, and license/attribution updates for added dependencies or assets.

## Commit messages

Use concise imperative messages, for example:
- Add local media playback screen
- Handle playback errors in player state
- Document frame pipeline boundaries

Be respectful and constructive in all project discussions.
