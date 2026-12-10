<!-- CopyACGN project overview; status reviewed on 2026-12-10. -->

<p align="center">
  <img src="docs/copyacgn-icon.png" alt="CopyACGN logo" width="156" />
</p>

<h1 align="center">CopyACGN</h1>

<p align="center">
  <strong>Read · Discover · Explore</strong><br />
  A multiplatform home for manga, light novels, and anime.
</p>

<p align="center">
  <a href="https://github.com/scandium0000/CopyACGN/actions/workflows/ci.yml"><img src="https://github.com/scandium0000/CopyACGN/actions/workflows/ci.yml/badge.svg" alt="CI" /></a>
  <a href="https://github.com/scandium0000/CopyACGN/blob/main/LICENSE"><img src="https://img.shields.io/github/license/scandium0000/CopyACGN?label=license" alt="Apache-2.0 license" /></a>
  <img src="https://img.shields.io/badge/Kotlin-Multiplatform-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin Multiplatform" />
  <img src="https://img.shields.io/badge/Android-primary%20target-3DDC84?logo=android&logoColor=white" alt="Android primary target" />
  <img src="https://img.shields.io/badge/Online%20Anime-Sakura%20HLS-7B68EE" alt="Online anime playback: Sakura HLS" />
  <a href="https://github.com/scandium0000/CopyACGN/commits/main"><img src="https://img.shields.io/github/last-commit/scandium0000/CopyACGN?label=last%20commit" alt="Last commit" /></a>
</p>

<p align="center">
  <a href="#project-status">Project status</a> ·
  <a href="#features">Features</a> ·
  <a href="#architecture">Architecture</a> ·
  <a href="#build">Build</a> ·
  <a href="#licensing">Licensing</a>
</p>

---

CopyACGN is an independently developed Kotlin Multiplatform application focused on manga reading, light-novel reading, and anime discovery and playback. The project is designed around shared domain logic and UI, with platform-specific adapters for capabilities such as file access and media playback.

Android is the first delivery target. iOS, desktop, and web are part of the longer-term multiplatform direction; their inclusion in the architecture does not mean that every platform is already production-ready.

> **Development model:** GitHub browser + GitHub Actions. The project can be developed and validated without GitHub Codespaces.

## Project status

**Status reviewed: 2026-12-10**

| Area | Current status | Notes |
|---|---|---|
| Kotlin Multiplatform foundation | Implemented | Shared module, Android app, desktop app, and a separately gated web target are present. |
| Shared catalog and UI | Implemented | Home, categories, search, details, favorites/library, and appearance settings are connected to shared repositories. |
| Manga and light-novel cloud data | Implemented | Catalog, search, details, manga chapter structure, and light-novel volume structure are available through provider contracts. |
| Manga and light-novel reader | Integrated; acceptance ongoing | Shared reader routes, reading modes, progress anchors, and reader preferences are implemented. Full physical-device regression remains necessary. |
| Manga zoom and global Traditional-to-Simplified conversion | Implementation present; device validation ongoing | Gesture handoff and zoom-boundary corrections are in place. OpenCC-based conversion runs locally; global UI coverage and device behavior still require regression checks. |
| Anime metadata and episode navigation | Implemented for registered providers | Sakura, AGE, OmoFun, and Bangumi adapters are represented in the source catalog. Metadata support does not imply online playback support. |
| Sakura Anime online playback | Implemented; Android playback confirmed by project testing | Public episode/player-page resolution, `customHls` recognition, and Android Media3 HLS playback are connected. This is the only online anime source currently treated as playback-supported. |
| AGE / OmoFun online playback | Not yet accepted | Provider-specific parsing/resolution code exists, but working playback has not been confirmed. Do not treat these sources as supported online players yet. |
| Android local video | Implemented | Local document selection, Media3 playback, and resume-position persistence are included. This is separate from online anime playback. |
| Cross-device sync and durable shared persistence | Planned | Current library/progress storage is not yet a complete cross-device persistence system. |
| iOS, desktop, and web release readiness | Validation pending | Platform-specific packaging, lifecycle, storage, and runtime constraints remain. |

The regular CI workflow checks shared tests, Android Debug packaging, desktop packaging, and Android API 37 emulator smoke tests. The Sakura HLS repair workflow also performs focused validation before applying its update. A green CI run is necessary but does not replace manual testing against live provider pages and physical devices.

## Features

### Manga and light novels

- Shared catalog, search, work details, and chapter/volume structure.
- Manga reading modes: vertical continuous reading, left-to-right paging, and right-to-left paging.
- Light-novel reading modes: continuous scrolling, LTR paging, and RTL paging.
- Manga pinch zoom, double-tap zoom/reset, and drag/pan behavior.
- Novel pagination based on actual Compose text measurement rather than estimated characters-per-line.
- Progress based on stable manga page IDs and novel content anchors/character offsets, so layout changes do not rely solely on old screen coordinates.
- Reader preferences for typography, spacing, and reading palettes.
- Local OpenCC dictionary-based Traditional-to-Simplified conversion; runtime conversion does not require a network request.

The reader implementation is shared in the multiplatform UI layer. Some gesture, process-restoration, orientation, and physical-device cases remain part of acceptance testing.

### Anime discovery and metadata

- Anime is modeled as an independent content type, not as manga or novel data.
- Catalog, search, details, season/line grouping, and episode metadata use provider-specific contracts.
- Registered source adapters currently include Sakura Anime, AGE, OmoFun, and Bangumi metadata.
- Provider capabilities are declared explicitly; a provider that only supplies metadata or episode information is not automatically considered a working video source.
- Catalog metadata and episode labels do not imply that a playable media address is available.

### Online anime playback

**Current supported online source: Sakura Anime (Android).**

- Resolves the selected episode using the exact episode-page URL supplied by the Sakura detail page.
- Reads publicly declared HTML5 media sources and supported public player-page configuration.
- Recognizes Sakura's explicit `customHls` player declaration, including manifest URLs without a `.m3u8` suffix.
- Follows at most one clearly identifiable public player iframe; it does not recursively crawl nested frames.
- Passes the public page Referer and validated request headers to the Android player.
- Uses AndroidX Media3 / ExoPlayer with the HLS module to play the HLS manifest and its referenced media segments.

**Current boundary:**

- Online anime playback is currently confirmed only for Sakura Anime on Android.
- AGE and OmoFun are not yet listed as working online playback sources, even though provider parsing/resolution work exists.
- The current Android online player handles HLS and progressive media protocols; DASH playback is not yet wired into this Android playback Activity.
- Subtitle selection, advanced audio-track selection, downloads, background playback service, and online playback on iOS/desktop/web are not part of the currently accepted milestone.
- CI fixtures and mock HTTP tests verify parsing and integration contracts; they do not prove that every live episode or every provider will remain playable.

The Sakura HLS implementation deliberately uses bounded public-page parsing. It does not evaluate JavaScript, de-obfuscate player scripts, reconstruct opaque signatures, use account credentials, or bypass DRM or other access controls. See [V1-B.2.2 Sakura HLS implementation notes](docs/V1_B2_2_SAKURA_HLS.md).

### Android local video

- A dedicated local-video library is available from the profile area.
- Videos are selected through Android's system document picker.
- The app retains the necessary document read permission rather than requesting broad storage access.
- Local files are played with AndroidX Media3 / ExoPlayer.
- Playback position is saved and restored.
- Removing an item removes its library entry and permission grant; it does not delete the original file.

Local-file playback and Sakura online playback are separate paths, even though both use Media3 on Android.

The standalone media-engine project is maintained separately: [CopyACGN-Media-Engine](https://github.com/scandium0000/CopyACGN-Media-Engine). It is not yet integrated into this app.

## Architecture

- **Kotlin Multiplatform** for shared domain models, provider contracts, repositories, and application logic.
- **Compose Multiplatform** for shared UI where platform behavior permits.
- **Ktor** for bounded HTTPS networking and provider communication.
- **Ksoup** for parsing already-fetched public HTML in provider adapters.
- **Coil** for image loading with offline and error fallbacks.
- **AndroidX Media3** for Android local-file playback and Sakura HLS online playback.
- Platform adapters for native file access, media playback, lifecycle, and other system capabilities.

The project separates three concerns:

1. **Catalog:** work metadata, search, details, and content structure.
2. **Reading:** manga pages, novel text blocks, reader preferences, and reading progress.
3. **Playback:** episode playback contracts, provider-specific public media resolution, and platform playback implementations.

This separation prevents the presence of a catalog entry from being mistaken for a complete reader or player implementation.

## Platforms

| Platform | Priority | Current boundary |
|---|---:|---|
| Android | P0 | Primary implementation and device-validation target; local video and Sakura online HLS playback are Android-specific. |
| iOS | P0 | Host/scaffold direction exists; Xcode, signing, lifecycle, media playback, and device validation remain. |
| Windows | P1 | Desktop target; packaging and runtime validation remain. |
| macOS | P1 | Desktop target; packaging and runtime validation remain. |
| Linux | P1 | Desktop build target; distribution packaging remains. |
| Web | P2 / gated | Experimental target; browser/CORS and runtime limitations apply. |

## Build

### Requirements

- JDK 21
- Android SDK for Android builds and emulator tests
- Gradle Wrapper included in the repository

### Common commands

Run from the repository root:

```bash
# Shared multiplatform tests
./gradlew :shared:allTests

# Android debug APK
./gradlew :androidApp:assembleDebug

# Desktop application
./gradlew :desktopApp:assemble
```

### Continuous integration

The [CI workflow](.github/workflows/ci.yml) runs on pushes to `main`, pull requests, and manual dispatch. It performs:

1. Shared multiplatform tests.
2. Android Debug APK assembly.
3. Desktop application assembly.
4. Android API 37 emulator UI smoke tests.
5. Upload of Android instrumentation diagnostics and the debug APK as workflow artifacts.

The [Sakura HLS repair workflow](.github/workflows/apply-v1b2_2-sakura-hls.yml) validates and applies the focused online-playback integration update. A successful build verifies the tested CI tasks only. It does not certify every provider endpoint, every media codec, every live episode, or every target platform.

## Repository map

| Path | Purpose |
|---|---|
| `shared/` | Shared domain, data, provider, state, and Compose UI. |
| `androidApp/` | Android application and Android-specific capabilities, including Media3 playback hosts. |
| `desktopApp/` | Desktop application target. |
| `webApp/` | Gated web target. |
| `docs/PROJECT_CHARTER.md` | Product scope and project principles. |
| `docs/TECHNICAL_BASELINE.md` | Toolchain and architecture baseline. |
| `docs/PLATFORM_MATRIX.md` | Platform capability and validation boundaries. |
| `docs/ROADMAP.md` | Engineering milestones and deferred work. |
| `docs/C2_READING_DATA_PIPELINE.md` | Manga and light-novel reading data path. |
| `docs/C2B_READER_DESIGN.md` | Shared reader design and progress model. |
| `docs/ANDROID_LOCAL_VIDEO_V1A.md` | Android local-video implementation boundary. |
| `docs/V1_B1_PLAYBACK_CONTRACT.md` | Online anime playback contract and episode route. |
| `docs/V1_B2_PUBLIC_PLAYBACK_RESOLUTION.md` | Provider playback URL resolution rules and limitations. |
| `docs/V1_B2_2_SAKURA_HLS.md` | Sakura `customHls` parsing and Android HLS playback. |
| `THIRD_PARTY_NOTICES.md` | Third-party provenance and attribution. |
| `licenses/` | Copies of applicable third-party license texts. |

## Legal and content-use notice

CopyACGN is an independent software project. It is not affiliated with, sponsored by, or endorsed by any third-party content provider unless a separate written agreement explicitly says otherwise.

- Third-party names, trademarks, artwork, covers, descriptions, and works remain the property of their respective rights holders.
- Public page availability does not establish permission to copy, distribute, stream, or commercially use the referenced content.
- Provider adapters are subject to applicable law, provider terms, robots rules, and content rights. They must not bypass authentication, paywalls, DRM, geographic restrictions, CAPTCHAs, or other access controls.
- The project does not claim that a provider endpoint will remain available or that metadata is always accurate.
- Before a production release, provider terms, privacy implications, content rights, and the complete dependency/license inventory must be reviewed. Development configuration is not production approval.

This notice is a project boundary statement, not legal advice or a substitute for rights clearance.

## Licensing

Original CopyACGN code and documentation are licensed under the **Apache License 2.0**. See [LICENSE](LICENSE).

Third-party components retain their own licenses and notices:

- **Copycopy-derived/adapted sources:** MIT. Applicable copyright and license notices are preserved; see [licenses/Copycopy-MIT.txt](licenses/Copycopy-MIT.txt) and [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
- **Ksoup:** MIT. See [licenses/Ksoup-MIT.txt](licenses/Ksoup-MIT.txt).
- **AndroidX Media3:** Apache License 2.0, with upstream attribution retained.
- **Kotlin Multiplatform application template:** Apache License 2.0; source provenance is documented in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

The repository's Apache-2.0 license does not relicense third-party dependencies or grant rights to third-party content. A complete transitive dependency and SBOM review is still required before distributing release binaries.

## Contributing

Contributions are welcome. Please:

1. Keep shared logic platform-neutral unless a native adapter is required.
2. Add or update tests when changing provider contracts, parsing, reading progress, or playback behavior.
3. Preserve third-party source provenance and license notices.
4. Do not introduce access-control bypasses or unreviewed content providers.
5. Describe what was actually tested; distinguish CI success from physical-device acceptance.

Unless explicitly agreed otherwise in writing, new original contributions are submitted under Apache-2.0, consistent with the repository license.

---

<p align="center">
  <sub>Built independently, with an emphasis on clear boundaries, reproducible builds, and maintainable multiplatform engineering.</sub>
</p>
