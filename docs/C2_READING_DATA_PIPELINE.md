# C2-A — Manga and Light-Novel Reading Data Pipeline

**Status:** Shared data/domain implementation. Shared Compose reader screens and route wiring are a separate C2-B phase.

## Scope

This change connects the existing CopyManga catalog/detail/structure path to readable chapter and volume content. It does not change anime metadata or implement video playback. It does not add account login, cookies, WebView extraction, DRM/access-control bypass, or locked-content workarounds.

## Shared contracts

- `MangaContentProvider` exposes chapter image pages and chapter navigation metadata.
- `NovelContentProvider` exposes one volume as stable heading, paragraph, and illustration blocks.
- `ReadingContentRepository` is separate from `CatalogRepository`; catalog metadata is not mixed with large reading payloads.
- `ProviderReadingContentRepository` checks the declared `MANGA_PAGES` / `NOVEL_CONTENT` capability before dispatching.

## Manga path

1. The existing detail route supplies a stable `ContentId` (`copymanga:manga:<pathWord>`) and a `ChapterId`.
2. The CopyManga reading adapter validates both path segments.
3. It requests the public chapter metadata from the configured MAPI mirror and falls back to the public API chapter variants only for retryable/not-found/invalid-response cases.
4. The parser applies the provider's `words` ordering when it aligns with the image list, normalizes only HTTPS/protocol-relative image URLs, and returns deterministic page IDs and contiguous indices.
5. Previous/next chapter IDs and long-strip metadata are preserved for the reader.

## Light-novel path

1. The existing detail route supplies a stable `ContentId` (`copymanga:novel:<pathWord>`) and a `VolumeId`.
2. The provider requests public volume metadata. A locked volume is represented as locked and no text URL is fetched.
3. For an unlocked volume, the declared `txt_addr` must be a public HTTPS URL. The shared network client validates the host shape, rejects literal IP/private-style local hostnames and nonstandard ports, rejects cross-origin redirects, and enforces a strict byte limit.
4. Text decoding uses the provider-declared character encoding. Unsupported encodings fail explicitly rather than silently displaying mojibake.
5. The parser turns source sections into stable headings, paragraphs, and illustrations. Paragraph anchors use the volume ID and source character offset; headings and illustrations use deterministic section indices. Character offsets are independent of later display-only text conversion.

## Limits and failure behavior

- Manga pages: maximum 2,000 pages per chapter; no usable HTTPS page list is an explicit invalid-data error.
- Novel metadata entries: maximum 2,000; plain-text file: maximum 20 MB on the network and 8 million decoded characters in the parser.
- Reading payload caches are small and bounded; they are in-memory only.
- Provider errors distinguish unsupported capability, not found, invalid data, and temporary unavailability.
- Network cancellation propagates; it is not converted into a fallback attempt.

## Progress integration

The existing `ProgressRepository` and serializable `ProgressPayload.Manga` / `ProgressPayload.Novel` models remain the persistence contract. Manga page IDs/indices and novel content anchors/character offsets are the stable identifiers that C2-B reader UI can save and restore. This change does not add a competing progress store.

## Remaining work (C2-B)

- Add shared manga and light-novel reader screens and navigation routes.
- Load content through `ReadingContentRepository` and show explicit loading, retry, empty, unsupported, and locked states.
- Autosave/restore `ProgressPayload.Manga` and `ProgressPayload.Novel` with debouncing and lifecycle-safe cancellation.
- Add UI tests for chapter/volume navigation, progress restoration, large chapters, and reader state transitions.

## Rights and provider boundary

Publicly reachable metadata or content URLs are not proof of a redistribution or reading license. Provider enablement for production remains subject to the project's rights/terms review. The adapter only requests the declared public metadata/content endpoints; it does not attempt to reveal locked content or defeat access controls.
