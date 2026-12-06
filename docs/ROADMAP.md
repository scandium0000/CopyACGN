# Engineering Roadmap

**Version:** 0.1 · **Date:** 2026-12-05

## A0 — Engineering baseline

**Status: Documented.** Product charter, platform matrix, architecture boundaries, toolchain and provider/content-rights admission policy.

## A1 — New repository and multiplatform bootstrap

**Status:** KMP/CMP scaffold and Linux build/test gates are in GitHub Actions. Platform validation remains in progress.

Deliverables: pinned Gradle/Kotlin/CMP/AGP toolchain, Android launcher, iOS host, Desktop and separately gated Web targets, shared Compose shell and CI.

## A2 — Shared domain and data contracts

Content types, internal/provider IDs, work/chapter/volume/progress models, repository/provider contracts, deterministic MockProvider and contract tests. SQLDelight remains a spike.

## A3 — Shared design system and navigation

Shared theme and components; home, search, category, detail, library and settings shells; UI state and accessibility baseline. The catalog UI now includes Coil-backed covers with fallbacks, swipeable featured works, horizontal recommendations, explainable local sorting, shared content-type filters, and chapter/episode ordering. Sorting positions are not presented as live cloud rankings.

## C1 — Cloud catalog foundation

**Status:** Shared implementation and offline contract tests are implemented. The development build starts with a built-in combination of CopyManga manga/light novels and Yinghua public anime metadata, with offline Fixtures available as an explicit alternative. This development default is not a production rights/terms approval; ADR-0002 review remains required before release.

- Shared Ktor runtime with HTTPS-only endpoints, bounded failover, cooldowns and business-validated latency.
- Manga mirror and official API channels without account credentials, device identifiers, insecure TLS or WebView dependencies.
- Manga/light-novel catalog, search, details, manga chapters and light-novel volume structure.
- Stable provider-prefixed IDs, fixtures, malformed-response tests and UI generation guards.
- Runtime selection between deterministic offline fixtures and the built-in cloud metadata provider.
- Ksoup-based public HTML parsing for the confirmed Yinghua site, restricted to anime catalog, search, details, safe HTTPS cover links and episode/line structure. Requests are serialized and rate-limited; scripts, players, media URLs, cookies and access-control bypasses are excluded.
- AEG 天使 is not integrated pending a confirmed exact site entry. AnimeGarden is not part of the current implementation.

Validation boundary:
- Automated tests use deterministic fixtures/MockEngine rather than live services.
- On 2026-12-06, one reviewed manga mirror and the configured novel API returned successful metadata lists with verified TLS and public protocol headers; other nodes were not thereby certified.
- Browser use may be constrained by CORS and forbidden browser-controlled headers.

## C2/C3/C4 — Planned cloud reading sequence

- C2: manga pages, novel content and shared readers with stable progress anchors.
- C3: display-only text conversion with mapping and anchor-invariance tests.
- C4: persistent, streaming, verifiable downloads and offline-first reading.

## A4 — Manga and light-novel features

Catalog/detail workflows, readers, progress, local library and import/export. Local TXT remains deferred, not cancelled.

## A5 — Anime feature

Catalog, search, detail, seasons/episodes, favorites/history and independently evaluated playback adapters after rights/API review. The independent `ANIME` type, offline season/episode fixture, shared filters and provider-supported-type declarations are present. Yinghua public HTML now provides a cloud anime catalog, search, details and episode/line structure; it does not provide playback capability. AEG 天使 remains unintegrated, and no playback adapter is enabled.

## A6 — Platform hardening

Desktop packaging, iOS lifecycle/storage, accessibility/performance/offline/migration testing, and Web feasibility gate.

## A7 — Release engineering

Versioning, release channels, signing/secrets, CI/CD, privacy-minimizing diagnostics and distribution checklists.
