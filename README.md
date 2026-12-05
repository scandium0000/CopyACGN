# Cross-platform Reader (working title)

A Kotlin Multiplatform application for manga reading, light-novel reading, and anime discovery/playback, designed for Android, iOS, desktop, and (as a separately gated target) Web.

> **Repository name and product name are pending confirmation.** This archive is a repository bootstrap package, not a completed application build.

## Project principles

- Kotlin Multiplatform for shared business logic and data contracts.
- Compose Multiplatform for shared UI where platform behavior permits.
- Native platform adapters for media playback, file access, background work, secure storage, and other system capabilities.
- Provider-independent catalog and playback contracts.
- Local-first library and progress; cloud sync can be added later without making basic reading account-dependent.
- Explicit validation of content rights, provider terms, and media capabilities before a production integration is enabled.

## Target platforms

| Platform | Initial priority | Delivery note |
|---|---:|---|
| Android | P0 | First reference implementation |
| iOS | P0 | Requires macOS and Xcode CI |
| Windows | P1 | Desktop packaging and media backend validation |
| macOS | P1 | Native integration and packaging validation |
| Linux | P1 | Supported distributions and packages to be specified |
| Web | P2 / gated | Compose Multiplatform Web UI is treated as a beta target in the current baseline |

See `docs/PLATFORM_MATRIX.md` and `docs/TECHNICAL_BASELINE.md`.

## Licensing

- Original project code and documentation are intended to be released under **Apache License 2.0**. See `LICENSE`.
- Third-party code retains its own license and attribution. Copycopy-derived code, when actually migrated, must retain the applicable MIT copyright and license notices. See `THIRD_PARTY_NOTICES.md` and `licenses/Copycopy-MIT.txt`.
- The presence of a third-party license file in this bootstrap package records a planned/possible source of reuse; it does not mean Copycopy source code has already been copied into this repository.

## Architecture and roadmap

- `docs/PROJECT_CHARTER.md` — product scope and principles.
- `docs/TECHNICAL_BASELINE.md` — proposed KMP/CMP technical baseline.
- `docs/PLATFORM_MATRIX.md` — platform support boundaries.
- `docs/decisions/` — architecture decision records.
- `docs/ROADMAP.md` — staged development plan.
- `docs/COPYCOPY_DEFECT_AUDIT.md` — known defects and migration guidance from the Copycopy reference project.

## Current status

A0 architecture baseline and repository licensing policy are prepared. A1 engineering initialization has not yet been built or validated. Toolchain versions remain proposed until the first Gradle build and platform smoke tests pass.
