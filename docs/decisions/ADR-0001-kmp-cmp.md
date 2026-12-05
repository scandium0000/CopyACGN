# ADR-0001: Kotlin Multiplatform + Compose Multiplatform

- **Status:** Accepted
- **Date:** 2026-12-05

## Context

The product is intended for Android, iOS, Windows, macOS, Linux, and Web. The team has an existing Kotlin/Compose reference project but does not want the new product constrained by an Android-only application structure.

## Decision

Use Kotlin Multiplatform for shared domain, data, and application logic. Use Compose Multiplatform for the shared UI on Android, iOS, and desktop. Include a Web target, but keep it behind a separate validation/release gate while CMP Web remains Beta.

## Consequences

- Kotlin remains the primary language.
- Swift, C/C++, Rust, and TypeScript/JavaScript are permitted for platform-specific or specialized needs.
- Android and iOS launchers remain platform-specific.
- Platform-specific capabilities must be exposed through narrow interfaces.
- Web support is not assumed to be feature-equivalent until validated.
