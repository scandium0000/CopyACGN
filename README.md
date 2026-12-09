
￼ 

CopyACGN

Read · Discover · Explore
A multiplatform home for manga, light novels, and anime. 

￼ ￼ ￼ ￼ ￼ 

Project status · Features · Architecture · Build · Licensing 

CopyACGN is an independently developed Kotlin Multiplatform application focused on manga reading, light-novel reading, and anime discovery. The project is designed around shared domain logic and UI, with platform-specific adapters for capabilities such as local media playback and file access.
Android is the first delivery target. iOS, desktop, and web are part of the longer-term multiplatform direction; their inclusion in the architecture does not mean that every platform is already production-ready.
Development model: GitHub browser + GitHub Actions. The project can be developed and validated without GitHub Codespaces.
Project status
Status reviewed: 2026-12-09
Area
Current status
Notes
Kotlin Multiplatform foundation
Implemented
Shared module, Android app, desktop app, and a separately gated web target are present.
Shared catalog and UI
Implemented
Home, categories, search, details, favorites/library, and appearance settings are connected to shared repositories.
Manga and light-novel cloud data
Implemented
Catalog, search, details, manga chapter structure, and light-novel volume structure are available through provider contracts.
Manga and light-novel reader
Integrated; acceptance ongoing
Shared reader routes, reading modes, progress anchors, and reader preferences are implemented. Full physical-device regression remains necessary.
Manga zoom and global Traditional-to-Simplified conversion
Implementation present; device validation ongoing
Gesture handoff and zoom-boundary corrections are in place. OpenCC-based conversion runs locally; global UI coverage and device behavior still require regression checks.
Anime metadata
In development
Catalog/detail/episode metadata is separate from playback. Provider support is capability-declared; metadata availability is not a playback guarantee.
Android local video
Implemented
Local document selection, Media3 playback, and resume-position persistence are included.
Online anime playback
Not yet complete
Playback contracts are being developed separately from catalog metadata.
Cross-device sync and durable shared persistence
Planned
Current library/progress storage is not yet a complete cross-device persistence system.
iOS, desktop, and web release readiness
Validation pending
Platform-specific packaging, lifecycle, storage, and runtime constraints remain.
The regular CI workflow checks shared tests, Android Debug packaging, desktop packaging, and Android API 37 emulator smoke tests. A green CI run is necessary but does not replace manual testing on physical devices.
Features
Manga and light novels
Shared catalog, search, work details, and chapter/volume structure.
Manga reading modes: vertical continuous reading, left-to-right paging, and right-to-left paging.
Light-novel reading modes: continuous scrolling, LTR paging, and RTL paging.
Manga pinch zoom, double-tap zoom/reset, and drag/pan behavior.
Novel pagination based on actual Compose text measurement rather than estimated characters-per-line.
Progress based on stable manga page IDs and novel content anchors/character offsets, so layout changes do not rely solely on old screen coordinates.
Reader preferences for typography, spacing, and reading palettes.
Local OpenCC dictionary-based Traditional-to-Simplified conversion; runtime conversion does not require a network request.
The reader implementation is shared in the multiplatform UI layer. Some gesture, process-restoration, orientation, and physical-device cases remain part of acceptance testing.
Anime discovery
Anime is modeled as an independent content type, not as manga or novel data.
Catalog, search, details, season/line grouping, and episode metadata use provider-specific contracts.
Provider capabilities are declared explicitly; a provider that only supports manga and light novels is not treated as an anime source.
Catalog metadata and episode labels do not imply that a playable media address is available.
Online playback is a separate engineering milestone. The current Android local player must not be confused with a site-streaming implementation.
Android local video
A dedicated local-video library is available from the profile area.
Videos are selected through Android's system document picker.
The app retains the necessary document read permission rather than requesting broad storage access.
Local files are played with AndroidX Media3 / ExoPlayer.
Playback position is saved and restored.
Removing an item removes its library entry and permission grant; it does not delete the original file.
Current boundary: this is local-document playback. Site playback, network stream extraction, subtitles, advanced audio-track selection, background playback service, and non-Android players are not included in this milestone. Actual codec support depends on the media format and decoders available on the device.
The standalone media-engine project is maintained separately: CopyACGN-Media-Engine. It is not yet integrated into this app.
Architecture
Kotlin Multiplatform for shared domain models, provider contracts, repositories, and application logic.
Compose Multiplatform for shared UI where platform behavior permits.
Ktor for bounded HTTPS networking and provider communication.
Ksoup for parsing already-fetched public HTML in provider adapters.
Coil for image loading with offline and error fallbacks.
AndroidX Media3 for Android local-file playback.
Platform adapters for native file access, media playback, lifecycle, and other system capabilities.
The project separates three concerns:
Catalog: work metadata, search, details, and content structure.
Reading: manga pages, novel text blocks, reader preferences, and reading progress.
Playback: episode playback contracts and platform playback implementations.
This separation prevents the presence of a catalog entry from being mistaken for a complete reader or player implementation.
Platforms
Platform
Priority
Current boundary
Android
P0
Primary implementation and device-validation target.
iOS
P0
Host/scaffold direction exists; Xcode, signing, lifecycle, and device validation remain.
Windows
P1
Desktop target; packaging and runtime validation remain.
macOS
P1
Desktop target; packaging and runtime validation remain.
Linux
P1
Desktop build target; distribution packaging remains.
Web
P2 / gated
Experimental target; browser/CORS and runtime limitations apply.
Build
Requirements
JDK 21
Android SDK for Android builds and emulator tests
Gradle Wrapper included in the repository
Common commands
Run from the repository root:
# Shared multiplatform tests
./gradlew :shared:allTests

# Android debug APK
./gradlew :androidApp:assembleDebug

# Desktop application
./gradlew :desktopApp:assemble
Continuous integration
The CI workflow runs on pushes to main, pull requests, and manual dispatch. It performs:
Shared multiplatform tests.
Android Debug APK assembly.
Desktop application assembly.
Android API 37 emulator UI smoke tests.
Upload of Android instrumentation diagnostics and the debug APK as workflow artifacts.
A successful build verifies the tested CI tasks only. It does not certify every provider endpoint, every media codec, or every target platform.
Repository map
Path
Purpose
shared/
Shared domain, data, provider, state, and Compose UI.
androidApp/
Android application and Android-specific capabilities.
desktopApp/
Desktop application target.
webApp/
Gated web target.
docs/PROJECT_CHARTER.md
Product scope and project principles.
docs/TECHNICAL_BASELINE.md
Toolchain and architecture baseline.
docs/PLATFORM_MATRIX.md
Platform capability and validation boundaries.
docs/ROADMAP.md
Engineering milestones and deferred work.
docs/C2_READING_DATA_PIPELINE.md
Manga and light-novel reading data path.
docs/C2B_READER_DESIGN.md
Shared reader design and progress model.
docs/ANDROID_LOCAL_VIDEO_V1A.md
Android local-video implementation boundary.
THIRD_PARTY_NOTICES.md
Third-party provenance and attribution.
licenses/
Copies of applicable third-party license texts.
Legal and content-use notice
CopyACGN is an independent software project. It is not affiliated with, sponsored by, or endorsed by any third-party content provider unless a separate written agreement explicitly says otherwise.
Third-party names, trademarks, artwork, covers, descriptions, and works remain the property of their respective rights holders.
Public page availability does not establish permission to copy, distribute, stream, or commercially use the referenced content.
Provider adapters are subject to applicable law, provider terms, robots rules, and content rights. They must not bypass authentication, paywalls, DRM, geographic restrictions, CAPTCHAs, or other access controls.
The project does not claim that a provider endpoint will remain available or that metadata is always accurate.
Before a production release, provider terms, privacy implications, content rights, and the complete dependency/license inventory must be reviewed. Development configuration is not production approval.
This notice is a project boundary statement, not legal advice or a substitute for rights clearance.
Licensing
Original CopyACGN code and documentation are licensed under the Apache License 2.0. See LICENSE.
Third-party components retain their own licenses and notices:
Copycopy-derived/adapted sources: MIT. Applicable copyright and license notices are preserved; see licenses/Copycopy-MIT.txt and THIRD_PARTY_NOTICES.md.
Ksoup: MIT. See licenses/Ksoup-MIT.txt.
AndroidX Media3: Apache License 2.0, with upstream attribution retained.
Kotlin Multiplatform application template: Apache License 2.0; source provenance is documented in THIRD_PARTY_NOTICES.md.
The repository's Apache-2.0 license does not relicense third-party dependencies or grant rights to third-party content. A complete transitive dependency and SBOM review is still required before distributing release binaries.
Contributing
Contributions are welcome. Please:
Keep shared logic platform-neutral unless a native adapter is required.
Add or update tests when changing provider contracts, parsing, reading progress, or playback behavior.
Preserve third-party source provenance and license notices.
Do not introduce access-control bypasses or unreviewed content providers.
Describe what was actually tested; distinguish CI success from physical-device acceptance.
Unless explicitly agreed otherwise in writing, new original contributions are submitted under Apache-2.0, consistent with the repository license.
Built independently, with an emphasis on clear boundaries, reproducible builds, and maintainable multiplatform engineering. 
