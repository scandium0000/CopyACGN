<p align="center">
  <img
    src="docs/copyacgn-icon.png"
    alt="CopyACGN Logo"
    width="160"
  />
</p>

<h1 align="center">CopyACGN</h1>

<p align="center">
  A unified cross-platform home for Manga, Light Novels, and Anime.
</p>

<p align="center">
  <strong>Read · Discover · Explore</strong>
</p>

---

CopyACGN is a Kotlin Multiplatform application for manga reading, light-novel reading, and anime discovery/playback across Android, iOS, desktop, and (as a separately gated target) Web.

Development uses a GitHub-first workflow: source changes are managed through GitHub, while GitHub Actions performs cloud builds and tests. GitHub Codespaces is not required.

## Platforms

| Platform | Priority | Delivery boundary |
|---|---:|---|
| Android | P0 | First reference build and device validation |
| iOS | P0 | macOS + Xcode runner; device/signing validation is separate |
| Windows | P1 | Desktop build and packaging validation |
| macOS | P1 | Desktop build and packaging validation |
| Linux | P1 | Linux desktop build; distributions limited to tested packages |
| Web | P2 / gated | Compose Multiplatform Web remains a beta target |

## Architecture principles

- Kotlin Multiplatform for shared domain, application, and data contracts.
- Compose Multiplatform for shared UI where platform behavior permits.
- Native adapters for media playback, file access, background work, secure storage, and other system capabilities.
- Catalog and playback capabilities are separate provider contracts.
- Local library and progress work without requiring a third-party account.
- Content rights and provider terms must be reviewed before production integrations are enabled.

## Repository documents

- `docs/PROJECT_CHARTER.md` — product scope and principles.
- `docs/TECHNICAL_BASELINE.md` — toolchain and architecture baseline.
- `docs/PLATFORM_MATRIX.md` — platform support boundaries.
- `docs/ROADMAP.md` — staged engineering plan.
- `docs/decisions/` — architecture decision records.
- `docs/COPYCOPY_DEFECT_AUDIT.md` — known defects and migration guidance from the Copycopy reference project.
- `THIRD_PARTY_NOTICES.md` — source provenance and attribution rules.

## Build commands

```bash
./gradlew :shared:allTests
./gradlew :androidApp:assembleDebug
./gradlew :desktopApp:assemble
```

## Current status

- A0 architecture and licensing baseline: documented.
- A1 KMP/CMP scaffold: generated from a pinned official Kotlin template.
- A2 shared domain, provider contracts, deterministic offline fixtures, in-memory repositories, and regression tests: implemented.
- A3 shared Compose GUI: implemented for home, category, deterministic local sorting, search, work detail, library, and appearance settings. The GUI uses the A2 repositories rather than hard-coded screen output. Home includes swipeable featured work banners and horizontal recommendations; covers load through Coil with readable offline/error fallbacks. Content-type filters are shared by catalog, search, and library, and chapter/episode ordering is available in details.
- Anime remains an independent `ANIME` branch with season/episode models and an offline fixture. Providers explicitly declare supported content types: the current CopyManga adapter declares only manga and light novels, so selecting Anime never sends a misleading anime search to that service. No anime cloud catalog or playback provider is enabled yet.
- C1 cloud catalog foundation: implemented behind explicit opt-in in `我的 / 数据源`. It includes shared Ktor failover, business-verified endpoint health, manga/light-novel catalog and search, details, manga chapters and novel volumes. Offline fixtures remain the default until the provider rights/terms gate is satisfied.
- C1 automated coverage uses fixtures and MockEngine. Live endpoints are untrusted, changeable dependencies; smoke-test observations are not availability guarantees. Web runtime access additionally depends on CORS/browser restrictions.
- The regular CI workflow runs Shared tests, Android Debug APK packaging, and the Desktop build, and uploads `CopyACGN-Android-debug` when all required steps succeed.
- Library and progress repositories are still in-memory; SQLDelight persistence and migrations are not implemented.
- Local-novel import, chapter content, manga pages, playback, and the actual readers are not implemented. Catalog access does not imply content or playback capability.
- iOS and Web remain separate platform validation gates.

## Licensing

Original CopyACGN code and documentation are intended to be released under Apache License 2.0. Third-party code retains its own license and attribution. Copycopy-derived files, if migrated, must retain their applicable MIT notices; see `licenses/Copycopy-MIT.txt`.
