<!-- Modified by CopyACGN V1-A (2026-12-09): attribute AndroidX Media3. -->
# Third-party notices and source provenance

## Copycopy (reference project and selected adapted sources)

- Upstream repository: https://github.com/sui1559/Copycopy
- User fork: https://github.com/scandium0000/Copycopy
- Upstream license: MIT License
- Upstream copyright notice: `Copyright (c) 2026 CopyCopy Contributors`
- Full MIT text: `licenses/Copycopy-MIT.txt`

### C1 adapted sources

- Source: `sui1559/Copycopy` at `cd5e8a0b1c8184055e01b1e72b39af1fa92d2819`, `app/src/main/java/com/purecopy/reader/source/copymanga/CopyMangaParser.kt`.
  Destination: `shared/src/commonMain/kotlin/com/copyacgn/data/provider/copymanga/CopyMangaJsonParser.kt`.
  Adaptation: converted to CopyACGN domain models and stable IDs; added strict validation and provider errors; removed Android dependencies and text conversion.
- Source: the same pinned revision, `core/network/CopyMangaDefaults.kt` and `core/network/NetworkClientManager.kt`.
  Destination: `data/provider/copymanga/CopyMangaEndpoints.kt` and channel configuration in `data/cloud/CloudNetwork.kt`.
  Adaptation: retained endpoint/protocol constants needed for development interoperability; removed device identifiers, account tokens, cookies, optional signatures, insecure TLS, Android DNS/proxy code and WebView behavior.
- `CopyMangaProvider.kt`, `CloudNetwork.kt` and `NodeHealthTracker` are new CopyACGN implementations based on reviewed protocol behavior, not copies of OkHttp/Hilt classes.

The reviewed Copycopy sources remain MIT-licensed; the complete notice is preserved in `licenses/Copycopy-MIT.txt`.

### Important status

Any additional Copycopy migration must record the exact repository, branch, commit SHA, original file path, license, and modifications in this file or a generated software bill of materials.

### Known source branches reviewed

- `scandium0000/Copycopy` `main` at the time of review: `65186b8f3e8218a30e6c57afcfe079495295ad77`
- `scandium0000/Copycopy` `pr/reader-progress-and-pagination`: `84e54726a87aaf892519902d174849569517c1e5`
- Upstream PR #3 (T2S character mapping fix): https://github.com/sui1559/Copycopy/pull/3
- Upstream PR #4 (reading progress and pagination fixes): https://github.com/sui1559/Copycopy/pull/4

### Reuse rules

1. Keep the original MIT copyright and permission notice in every copied or substantially derived source file, and ship the complete MIT text with distributions containing that code.
2. Do not replace an MIT file's provenance with an Apache-only header. The new project can be Apache-2.0 overall while identifiable third-party files remain under their original license.
3. For each migrated file, record source URL, exact commit SHA, original path, destination path, whether it was copied or adapted, and a concise change summary.
4. Do not assume a PR is merged or that its code is present in the upstream default branch. Pin and inspect the exact fork/branch/commit used.
5. Re-audit known defects before reuse; see `docs/COPYCOPY_DEFECT_AUDIT.md`.

## Ksoup (Kotlin Multiplatform HTML parser)

- Dependency: `com.fleeksoft.ksoup:ksoup:0.2.6` (core string-parsing library only; no Ksoup network extension).
- Upstream repository: https://github.com/fleeksoft/ksoup
- License: MIT License.
- Copyright notices: `Copyright (c) 2009-2025 Jonathan Hedley <https://jsoup.org/>` and `Ksoup port Copyright (c) 2023–2025 FLEEK SOFT`.
- Full upstream license copy: `licenses/Ksoup-MIT.txt`.
- Use in CopyACGN: parse already-fetched, untrusted public HTML with DOM/CSS selectors in the Yinghua provider. Network access remains in the shared Ktor boundary; no upstream source files are copied into this repository.

## Initial runtime dependency baseline

The generated KMP scaffold declares its direct dependencies and pinned versions in `gradle/libs.versions.toml` and module build files. The initial set includes Kotlin/Compose Multiplatform, AndroidX Activity and Lifecycle, Compose Navigation and Material components, Kotlin Coroutines, Ktor, kotlinx.serialization, Coil, and Ksoup. These are resolved build dependencies, not copied source files.

Before distributing application binaries, generate and review a complete dependency/license inventory, including transitive dependencies, and add exact versions, SPDX identifiers, and attribution requirements here. No dependency is approved for redistribution solely because it appears in the scaffold.

## Kotlin Multiplatform app template (initial application scaffold)

- Source repository: https://github.com/Kotlin/KMP-App-Template
- Pinned source commit: `6b6d09e4f3f5e845116422d59b658791ed6149c6`
- License: Apache License 2.0
- Upstream license copy: `licenses/KMP-App-Template-APACHE-2.0.txt`
- Adaptations: package and application identifiers changed to `com.copyacgn`; root project name changed to `CopyACGN`; template demo entry screen replaced by the CopyACGN A1 shell; toolchain versions pinned to the A1 baseline.
- The upstream template's module/build configuration and platform host structure are used as the initial scaffold. Review the pinned commit before upgrading or replacing this baseline.

## AndroidX Media3 (ExoPlayer)

- Dependencies: `androidx.media3:media3-exoplayer:1.11.1`, `androidx.media3:media3-exoplayer-hls:1.11.1`, `androidx.media3:media3-ui:1.11.1`, `androidx.media3:media3-transformer:1.11.1`, and `androidx.media3:media3-effect:1.11.1`.
- Upstream repository: https://github.com/androidx/media
- License: Apache License 2.0 (`Apache-2.0`); upstream license and notices remain authoritative.
- Use in CopyACGN: Android-only local-file playback through the public Media3 APIs. No Media3 source files are copied into this repository.
- The project-root `LICENSE` remains the license for original CopyACGN code. Media3 remains a separately attributed third-party dependency under its own Apache-2.0 terms.
- Before distributing binaries, review the complete resolved runtime dependency inventory and preserve all applicable license/NOTICE materials; this entry is not a substitute for a transitive dependency audit.
