# Third-party notices and source provenance

## Copycopy (reference project; potential source of selected code reuse)

- Upstream repository: https://github.com/sui1559/Copycopy
- User fork: https://github.com/scandium0000/Copycopy
- Upstream license: MIT License
- Upstream copyright notice: `Copyright (c) 2026 CopyCopy Contributors`
- Full MIT text: `licenses/Copycopy-MIT.txt`

### Important status

Copycopy is currently a design, behavior, and code-reference project. **No Copycopy source files are included in this bootstrap package.** Before migrating any code, record the exact repository, branch, commit SHA, original file path, license, and modifications in this file or a generated software bill of materials.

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

## Initial runtime dependency baseline

The generated KMP scaffold declares its direct dependencies and pinned versions in `gradle/libs.versions.toml` and module build files. The initial set includes Kotlin/Compose Multiplatform, AndroidX Activity and Lifecycle, Compose Navigation and Material components, Kotlin Coroutines, Ktor, kotlinx.serialization, and Coil. These are resolved build dependencies, not copied source files.

Before distributing application binaries, generate and review a complete dependency/license inventory, including transitive dependencies, and add exact versions, SPDX identifiers, and attribution requirements here. No dependency is approved for redistribution solely because it appears in the scaffold.


## Kotlin Multiplatform app template (initial application scaffold)

- Source repository: https://github.com/Kotlin/KMP-App-Template
- Pinned source commit: `6b6d09e4f3f5e845116422d59b658791ed6149c6`
- License: Apache License 2.0
- Upstream license copy: `licenses/KMP-App-Template-APACHE-2.0.txt`
- Adaptations: package and application identifiers changed to `com.copyacgn`; root project name changed to `CopyACGN`; template demo entry screen replaced by the CopyACGN A1 shell; toolchain versions pinned to the A1 baseline.
- The upstream template's module/build configuration and platform host structure are used as the initial scaffold. Review the pinned commit before upgrading or replacing this baseline.
