# ADR-0003: Cross-platform persistence candidate

- **Status:** Proposed; subject to A1 spike
- **Date:** 2026-12-05

## Context

The target matrix includes Android, iOS, desktop JVM/Native, and Web. A database choice must support migrations and reliable persistence across these targets.

## Decision

Evaluate SQLDelight as the leading candidate. Room remains an option for Android/iOS-oriented variants but is not assumed to cover the full target matrix. Final selection follows a driver spike for Android, iOS, desktop, and browser persistence.

## Consequences

- The domain layer depends on repository interfaces, not SQLDelight or Room.
- SQL schema and migrations are version-controlled.
- Browser persistence limits and quotas must be explicitly tested.
- Destructive migrations are forbidden for production user data.
