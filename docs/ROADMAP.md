# Engineering Roadmap

**Version:** 0.1 · **Date:** 2026-12-05

## A0 — Engineering baseline

**Status: Documented in this package.**
- Product charter
- Platform matrix
- Architecture boundaries
- Initial toolchain choice
- Provider/content-rights admission policy

## A1 — New repository and multiplatform bootstrap

**Status:** KMP/CMP scaffold generation and the first Linux build/test gate are automated in GitHub Actions. Platform validation remains in progress.

Deliverables:
- Create a new GitHub repository under the product's chosen name.
- Generate a KMP + CMP project with Android launcher, iOS host, desktop target, and Web target behind a separate validation gate.
- Pin Gradle Wrapper, Kotlin, CMP, AGP, and Xcode-compatible configuration.
- Add a minimal shared Compose shell and platform launchers.
- Add GitHub Actions workflows for common tests and platform build smoke tests.
- Verify Android build; verify iOS on macOS/Xcode; verify desktop; separately report Web status.

Exit criteria:
- Clean checkout builds on documented runners.
- A minimal app opens on Android, iOS, and at least one desktop OS.
- `commonMain` has no platform SDK dependency.

## A2 — Shared domain and data contracts

Deliverables:
- Content types: manga, light novel, anime.
- Internal content IDs and provider ID mapping.
- Work, collection, chapter, volume, season, episode, and progress models.
- Repository and provider interfaces.
- Mock provider with fixture data and contract tests.
- SQLDelight driver and migration spike.

## A3 — Shared design system and navigation

Deliverables:
- Design tokens, theme, typography, spacing, reusable cards and loading/error states.
- Responsive navigation for phone, tablet, and desktop.
- Home, search, category, detail, library, settings shells.
- UI state and accessibility baseline.

## A4 — Manga and light-novel features

Deliverables:
- Catalog workflows, details, chapter/volume lists.
- Manga reader with long-image/page modes, zoom, page/scroll progress.
- Novel reader with typography, themes, inline images, anchors, and progress.
- Local library and import/export.

## A5 — Anime feature

Deliverables:
- Anime catalog, search, detail, seasons, episodes, favorites and watch history.
- Shared playback contract.
- Platform playback adapters, evaluated independently.
- Provider integration only after rights and API/terms review.

## A6 — Platform hardening

Deliverables:
- Desktop UX and packaging.
- iOS background/lifecycle/storage refinements.
- Accessibility, performance, memory, offline, and migration testing.
- Web feasibility and gap report; decide whether Web exits preview.

## A7 — Release engineering

Deliverables:
- Versioning and release channels.
- Signing and secrets strategy.
- CI/CD release workflows.
- Crash/diagnostic policy that minimizes personal data collection.
- Platform-specific store and distribution checklists.
