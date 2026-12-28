# Third-Party Notices

OpenFrame's Apache-2.0 license applies only to original project contributions. It does not replace third-party licenses, copyrights or terms.

## Direct build and runtime dependencies

The versions below are pinned in the current Gradle build files. AndroidX artifacts are published by Google under the AndroidX project. Verify the exact license and required notices against the resolved artifacts before distributing binaries.

| Component | Version | Upstream / owner | License | Purpose |
|---|---:|---|---|---|
| Android Gradle Plugin | 8.9.2 | [Android Tools](https://developer.android.com/build) / Google | Apache-2.0 | Android build tooling |
| Kotlin Gradle plugins | 2.1.20 | [Kotlin](https://github.com/JetBrains/kotlin) / JetBrains | Apache-2.0 | Kotlin language and compiler |
| Gradle | 8.11.1 | [Gradle](https://github.com/gradle/gradle) / Gradle Inc. and contributors | Apache-2.0 | Build system |
| Compose BOM | 2025.04.01 | [AndroidX](https://github.com/androidx/androidx) / Google and contributors | Apache-2.0 | Aligns Compose library versions |
| Activity Compose | 1.10.1 | [AndroidX](https://github.com/androidx/androidx) / Google and contributors | Apache-2.0 | Compose activity integration |
| Compose UI | BOM-managed | [AndroidX](https://github.com/androidx/androidx) / Google and contributors | Apache-2.0 | UI toolkit |
| Compose Material 3 | BOM-managed | [AndroidX](https://github.com/androidx/androidx) / Google and contributors | Apache-2.0 | Material 3 components and theming |
| Compose Material icons extended | BOM-managed | [AndroidX](https://github.com/androidx/androidx) / Google and contributors | Apache-2.0 | Material icon set |
| Lifecycle Runtime KTX | 2.8.7 | [AndroidX](https://github.com/androidx/androidx) / Google and contributors | Apache-2.0 | Android lifecycle support |
| Media3 ExoPlayer | 1.6.1 | [AndroidX Media3](https://github.com/androidx/media) / Google and contributors | Apache-2.0 | Media playback |
| Media3 UI | 1.6.1 | [AndroidX Media3](https://github.com/androidx/media) / Google and contributors | Apache-2.0 | PlayerView and playback controls |
| Media3 Session | 1.6.1 | [AndroidX Media3](https://github.com/androidx/media) / Google and contributors | Apache-2.0 | Media session integration |

## CI actions

| Action | Reference | Owner | License |
|---|---|---|---|
| Checkout | actions/checkout@v4 | GitHub | See upstream repository |
| Setup Java | actions/setup-java@v4 | GitHub | See upstream repository |
| Setup Gradle | gradle/actions/setup-gradle@v4 | Gradle | See upstream repository |

CI actions are consumed by GitHub Actions and are not vendored into the application package. Their upstream terms remain applicable.

## Bundled assets and models

No third-party source code, model weights, datasets, sample videos, fonts, icons or binary assets are currently vendored in this repository.

## Maintenance requirements

For every dependency, native library, model, dataset, sample video, font, icon or other asset added later:

1. Record exact name and version or revision.
2. Record owner/author and canonical upstream URL.
3. Record exact license identifier and include required license text/notices.
4. Document modifications and local patches.
5. Check redistribution, patent, attribution, model-weight and commercial-use restrictions.
6. Do not assume a model's code license also covers its weights or training data.
7. Generate and review a complete transitive dependency inventory before each public binary release.

This inventory is a maintenance record, not a substitute for upstream license texts.
