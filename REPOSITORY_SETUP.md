# Repository and development workflow

- Repository: `scandium0000/CopyACGN`
- Default branch: `main`
- Development model: GitHub browser editing + GitHub Actions cloud builds.
- GitHub Codespaces is optional and is not required for project development.

## Workflows

- `A1 - Generate CopyACGN KMP Scaffold`: one-time generation from the pinned Kotlin Multiplatform app template, followed by shared tests, Android debug APK build, and Linux desktop build.
- `CI`: runs shared tests, Android debug build, and Linux desktop build for later pushes and pull requests.
- `iOS Framework Smoke Test`: manual macOS/Xcode framework compilation.
- `Web Preview Build (Beta)`: manual WebAssembly preview build; Web remains a gated target.

Build versions are pinned in `gradle/libs.versions.toml` and `gradle/wrapper/gradle-wrapper.properties`. Do not change them independently; review the Kotlin/Gradle/AGP/Xcode compatibility matrix first.
