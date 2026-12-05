# Project Charter

**Document:** A0-CHARTER  
**Version:** 0.1  
**Date:** 2026-12-05  
**Status:** Draft baseline

## 1. Purpose

Create a new, maintainable, multi-platform application that brings manga reading, light-novel reading, and anime viewing into one coherent product. The application is inspired by the workflows and features of Copycopy, but it will have its own repository, architecture, identity, and release process.

## 2. Product principles

1. **Cross-platform by design.** Platform support must be considered in data models, service contracts, navigation, persistence, and testing from the start.
2. **Shared core, platform-native capabilities.** Share business rules and most UI where it is reliable; use native adapters when platform behavior, performance, or policy requires it.
3. **No platform-shaped domain model.** Domain code must not depend on Android Context, Activity, Room, WorkManager, AVFoundation, browser DOM APIs, or desktop window classes.
4. **Provider independence.** Catalogs and playback must not be coupled to one website or one API protocol.
5. **Explicit content rights.** A provider is eligible for production only when its authorization, licensing, or user-controlled ownership basis is documented. Public accessibility alone is not proof of redistribution or playback rights.
6. **Preserve user data.** Database migrations must be explicit, tested, and non-destructive by default.
7. **Responsive, accessible UI.** Phone, tablet, desktop, keyboard, pointer, touch, and accessibility behavior are deliberate design targets.

## 3. Target platforms

| Platform | Product target | Initial delivery priority | Notes |
|---|---|---:|---|
| Android | Native app package | P0 | First reference implementation; min SDK initially proposed as API 26 to align with Copycopy's baseline |
| iOS | Native app package | P0 | Requires macOS/Xcode build infrastructure |
| Windows | Desktop app | P1 | 64-bit target; validate packaging and media backend |
| macOS | Desktop app | P1 | Apple Silicon baseline; validate Intel support separately rather than assume it |
| Linux | Desktop app | P1 | Define supported distributions and package formats during platform hardening |
| Web | Browser app | P2 / gated | Kotlin/Wasm is stable in Kotlin 2.5.0; Compose Multiplatform Web remains Beta in the current CMP release |

P0/P1/P2 are delivery priorities, not statements that a platform is unsupported.

## 4. Scope by feature area

### Reading
- Manga catalog, search, categories, work details, chapter lists, reader settings, reading history, and progress.
- Light-novel catalog, search, details, volumes/chapters, typography controls, inline illustrations, reading history, and progress.
- Local library and user-owned files.

### Anime
- Catalog discovery, search, categories, seasons, episodes, work details, favorites, and viewing history.
- Playback through a platform abstraction with native playback adapters as required.
- Subtitle/audio track capabilities only where the provider and platform expose them.
- No production provider integration until rights and technical access have been reviewed.

### Shared product services
- Library/favorites
- Unified progress model with content-specific progress payloads
- Preferences and theme
- Provider registry and health state
- Import/export and backup strategy
- Localization

## 5. Explicit non-goals for the first release

- Building a new content-hosting or content-redistribution service.
- Downloading or proxying media from sources without documented authorization.
- Requiring cloud accounts for basic local reading and progress tracking.
- Treating Web as release-equivalent to Android/iOS before browser, playback, storage, and accessibility validation.
- Splitting every feature into a separate Gradle module before dependency boundaries justify it.

## 6. Success criteria

A1 is complete when:
- A clean repository can be opened and built from a documented toolchain.
- Shared Compose UI launches on Android, iOS, and desktop smoke targets.
- The Web target has a separate compile/run smoke test and its limitations are recorded.
- Common domain code compiles without importing platform-specific APIs.
- CI runs formatting/static checks and the available unit-test/build matrix.

A2 is complete when:
- Core content, chapter/episode, provider, library, and progress contracts are documented and tested.
- At least one mock provider demonstrates catalog-to-detail navigation without relying on a third-party production source.

## 7. Reference implementation

Copycopy is a product and behavior reference only. Useful areas to inspect include its navigation, manga/novel workflows, domain models, `ContentSource` abstraction, network toolbox, and reading-progress persistence. Its Android-specific dependencies and assumptions must be reassessed rather than copied blindly.
