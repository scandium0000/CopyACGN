# ADR-0004: Apache License 2.0 for original project work

- **Status:** Accepted
- **Date:** 2026-12-05

## Context

The new repository is independent from Copycopy and is intended to evolve into a multi-platform application. It may selectively reuse Copycopy code where technically and legally appropriate.

## Decision

Original code and documentation authored for this repository use Apache License 2.0. Third-party code keeps its original license and notices. Copycopy-derived files retain the applicable MIT copyright and permission notice, with source revision and file provenance recorded in `THIRD_PARTY_NOTICES.md`.

## Consequences

- The root `LICENSE` contains the complete Apache-2.0 text.
- `NOTICE` and `THIRD_PARTY_NOTICES.md` describe attribution and third-party material.
- `licenses/Copycopy-MIT.txt` is included for planned source reuse; the bootstrap package itself contains no copied Copycopy source files.
- Contributors must ensure they have rights to submit original contributions under Apache-2.0.
- Dependency license metadata must be tracked before release.
