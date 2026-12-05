# ADR-0002: Provider adapters and content-rights gate

- **Status:** Accepted
- **Date:** 2026-12-05

## Context

Catalog and playback sources can differ in data shape, capabilities, availability, access terms, and authorization.

## Decision

All providers are isolated behind adapters. Catalog access and playback access are separate capabilities. Internal content IDs are independent of provider-specific IDs. Production activation requires documented rights/permission and terms review.

## Consequences

- UI and domain code never parse website HTML or know provider URLs.
- Provider data is treated as untrusted and validated at the boundary.
- A publicly reachable website is not automatically an approved content provider.
- Mock providers are used for early development and UI integration.
