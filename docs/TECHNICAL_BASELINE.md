# Technical Baseline

**Document:** A0-TECH  
**Version:** 0.1  
**Date:** 2026-12-05  
**Status:** Proposed baseline; dependency lock is deferred to A1 build validation

## 1. Toolchain baseline

| Component | Proposed version | Rationale |
|---|---:|---|
| Kotlin / KMP Gradle plugin | 2.5.0 | Current stable release on 2026-12-05 |
| Compose Multiplatform | 1.13.0 | Current stable CMP release; Android/iOS/Desktop are Stable, Web is Beta |
| Ktor Client | 3.6.2 | Current patch release; client engines cover JVM, Android, Native, JS and Wasm targets |
| Android Gradle Plugin | 9.4.1 | Within KGP 2.5.0's documented fully-supported AGP range |
| Gradle Wrapper | 9.8.1 | Within KGP 2.5.0's documented fully-supported Gradle range |
| Xcode | 27.0 | Minimum Xcode version listed for KGP 2.5.0 compatibility |
| JDK | 21 | Selected LTS baseline for development and desktop packaging; confirm against the pinned Gradle/AGP matrix in A1 |

Kotlin 2.5.0's compatibility table lists Gradle 8.14–9.8.1 and AGP 8.8.2–9.4.1 as fully supported, with Xcode 27.0. Do not silently jump to a newer AGP/Gradle/Xcode outside this matrix. Re-check the official matrix before upgrading any of these versions.

## 2. Platform support boundary

Compose Multiplatform 1.13.0 documents these minimum platform baselines:
- Android 5.0 / API 21 at framework level. Product proposal remains minSdk 26 until requirements justify otherwise.
- iOS 14.
- macOS 13 arm64.
- Windows 10 x86-64 and arm64.
- Linux Ubuntu 20.04 x86-64 and arm64.
- Web browsers with WasmGC support.

All CMP 1.13.0 targets are 64-bit. Product distribution may set higher minimum OS versions after device and CI testing.

Important distinction: Kotlin/Wasm becoming Stable in Kotlin 2.5.0 does not make the entire Compose Multiplatform Web UI target Stable. CMP Web is still Beta in 1.13.0. Web remains a gated delivery target.

## 3. Core technology choices

| Concern | Initial choice | Boundary |
|---|---|---|
| UI | Compose Multiplatform | Shared screens/components in `commonMain`; platform integrations outside shared UI when required |
| Navigation | Multiplatform navigation library compatible with CMP 1.13.0 | Keep route contracts in app/UI layer, not domain layer |
| Networking | Ktor Client 3.6.2 | Provider API clients behind interfaces; engine selected per target |
| Serialization | kotlinx.serialization | DTOs at data boundary; avoid serializing domain objects as a storage shortcut |
| Async/state | kotlinx.coroutines + Flow | Shared use cases and state holders; structured concurrency |
| Persistence | SQLDelight is the leading candidate | Validate Android/iOS/JVM/Desktop/JS browser drivers and migrations in A1 before final lock |
| Images | Coil 3 candidate | Validate the selected CMP targets and caching behavior before adoption |
| Dependency injection | Start with explicit constructor injection/manual composition | Add Koin only if dependency graph complexity justifies it |
| Testing | Kotlin test + coroutine test libraries; platform smoke tests | Common tests for domain/data, platform tests for adapters |
| CI | GitHub Actions | Matrix builds; iOS build jobs require macOS runner |

## 4. Architecture layers

### Presentation
- Compose screens, components, navigation, responsive layouts, design tokens, accessibility semantics.
- Uses application state/use-case contracts; does not know provider endpoints or database tables.

### Application
- Use cases and orchestration: search catalog, load work details, list episodes/chapters, add/remove favorite, update progress, resolve playback.
- Coordinates repositories and platform capabilities through interfaces.

### Domain
- Platform-neutral entities, value objects, invariants, repository contracts, provider contracts.
- No Android/iOS/desktop/browser SDK imports.

### Data
- Repository implementations, database mapping, network DTOs, provider registry, caching and synchronization.
- Converts untrusted provider DTOs into validated domain models.

### Platform adapters
- Media playback, file picker/access, secure storage, notifications, background tasks, system share, network engine, window/keyboard integration.
- Expose narrow interfaces to shared application code.

## 5. Provider model

A provider adapter should expose catalog and playback capabilities separately. A catalog provider is not automatically a playback provider.

Required design properties:
- Stable internal content IDs, independent of provider-specific IDs.
- Provider mapping table for external IDs.
- Capability declarations (search, categories, seasons, episodes, subtitles, playback, etc.).
- Timeouts, cancellation, rate-limit handling, retry policy, health state, and structured errors.
- Source attribution and terms/permission metadata.
- No parsing or playback integration in UI components.

Production provider admission checklist:
1. Confirm ownership, license, or written permission for the relevant content and use.
2. Review terms of service and API/developer conditions.
3. Document allowed territories, playback modes, caching, download, and attribution restrictions.
4. Implement a provider adapter with automated contract tests.
5. Provide an in-app provider status and source attribution where appropriate.

## 6. Persistence model direction

Do not create a single generic `progress: Int` field for every content type. Use a shared progress envelope with typed payloads:
- Manga: chapter identifier + page index + optional scroll offset.
- Novel: volume/chapter identifier + character/paragraph anchor + optional scroll position.
- Anime: season/episode identifier + playback position in milliseconds + completion state.

Keep internal IDs stable. External provider identifiers belong in a mapping table. Schema changes require forward migrations and migration tests. Destructive migrations are prohibited in production.

## 7. Media playback boundary

Define a shared `MediaPlaybackController` contract for high-level operations and observable state. Native implementations may differ:
- Android: Android media playback stack (Media3 is the leading candidate).
- iOS: AVFoundation.
- Desktop: choose a backend only after codec, packaging, DRM, and licensing requirements are clear.
- Web: browser media APIs and browser-supported formats; validate separately.

The shared layer must not assume identical codec, DRM, subtitle, picture-in-picture, casting, or background-playback behavior on all platforms.

## 8. Repository shape

The A1 bootstrap uses the official Kotlin Multiplatform app-template module layout. This is the concrete initial project shape; feature and domain modules will be extracted only when their boundaries justify it.

```text
root/
├── androidApp/             # Android application shell
├── shared/                 # Shared Compose UI and KMP logic
│   └── src/
│       ├── commonMain/
│       ├── commonTest/
│       ├── androidMain/
│       ├── iosMain/
│       ├── jvmMain/
│       ├── jsMain/
│       └── wasmJsMain/
├── iosApp/                 # SwiftUI host and Xcode project
├── desktopApp/             # Windows/macOS/Linux JVM shell
├── webApp/                # Separate beta web target
├── gradle/                 # Version catalog and wrapper
├── docs/
└── .github/workflows/      # Cloud build and validation workflows
```

The initial scaffold is based on `Kotlin/KMP-App-Template` at commit `6b6d09e4f3f5e845116422d59b658791ed6149c6` (Apache-2.0). CopyACGN keeps its own root license and records the upstream template license and source provenance under `licenses/` and `THIRD_PARTY_NOTICES.md`.

The initial committed source directories are `shared/src/commonMain/` and `shared/src/iosMain/`. Android, JVM/Desktop, and Web source sets are declared by the KMP build and can receive platform-specific files when required; empty source directories are not committed merely to mirror a diagram.

## 9. Quality gates

- `commonMain` must not import platform SDKs.
- Every repository and provider adapter has contract tests with deterministic fixtures.
- Every database schema update has an upgrade migration test.
- UI state must expose loading, content, empty, and recoverable error states.
- Long-running work must be cancellable and must not block UI dispatchers.
- All external URLs and media metadata are validated at provider boundaries.
- No provider integration ships without the provider admission checklist.
- Build matrix and known unsupported features are documented per release.
