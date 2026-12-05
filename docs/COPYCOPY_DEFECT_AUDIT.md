# Copycopy Defect Audit — migration guardrail

**Status:** reviewed against public GitHub PR/Issue metadata and available diffs on 2026-12-05. This is a source-risk register, not a claim that every defect has been reproduced independently.

## Confirmed reports and proposed fixes

| Ref | Reported defect | Source evidence | Migration treatment |
|---|---|---|---|
| BUG-001 | Light-novel page text can be clipped/truncated | PR #4 adjusts viewport-height estimates, system insets, font scale, paragraph splitting | Do not transplant heuristic unchanged. Use platform text measurement or a verified layout engine; test mixed glyphs, fallback fonts, accessibility font scaling, illustrations, and narrow viewports. |
| BUG-002 | Light-novel reading position does not reliably restore across SCROLL / SLIDE / COVER modes | PR #4 adds `anchorBlockIndex` and `scrollOffsetPx`, maps paged positions from character offsets | Adopt the logical-anchor concept, but make anchor semantics content-based and independent of Compose lazy-list indices or page numbers. Add restoration tests after content edits and reflow. |
| BUG-004 | Manga progress can desynchronize between WEBTOON and horizontal paging modes | PR #4 restores target position before starting observers and tracks visible page items | Model one canonical chapter/page anchor; treat UI mode as a projection. Test fast mode toggles, chapter changes, background/foreground, process death, and observer races. |
| T2S mapping | Traditional-to-simplified conversion produces widespread wrong characters because parallel mapping strings have unequal lengths | Issue #2 and PR #3 report source arrays of 2154 vs 2156, with index pairing becoming misaligned from index 802 | Do not reuse the original mapping table. Prefer a maintained conversion library or validated mapping data, with corpus-based differential and round-trip tests. |
| Account login | Login may be rejected as modified/unauthorized client and trigger a temporary lockout | Issue #1 reports a one-hour lockout after a server response | Do not rely on third-party consumer-account login. Keep local library and progress independent; only integrate documented, authorized auth flows. |

## PR status at time of review

- PR #3: open, not merged at the time of review. https://github.com/sui1559/Copycopy/pull/3
- PR #4: open, not merged at the time of review. https://github.com/sui1559/Copycopy/pull/4
- Issue #1: open. https://github.com/sui1559/Copycopy/issues/1
- Issue #2: open. https://github.com/sui1559/Copycopy/issues/2

The PR descriptions report Android unit tests, lint, and debug APK build passing for PR #4. That is not equivalent to independent verification on all target platforms. PR #4 itself requests additional real-device testing for manga reading-mode transitions.

## Required migration gates

1. Inspect the exact fork branch and commit used; do not assume the default branch contains open PRs.
2. Reproduce or add regression tests around the defect before migrating related code.
3. Port the underlying invariant, not Android-specific implementation details.
4. Test common logic on JVM and Native where relevant, and run platform UI smoke tests.
5. Record provenance and retain all source license notices for any reused code.
