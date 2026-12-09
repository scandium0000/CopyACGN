# CopyACGN V1-B.2 — Public playback URL resolution

**Project license:** Apache-2.0. Third-party terms remain unchanged.

## Scope

- Implement bounded playback-request identity validation for source, work, playback line, and episode indices.
- Add one shared direct-media URL parser for HTTPS HTML5 `video` / `source` attributes and directly declared AGE playlist URLs.
- Add provider-specific resolution paths:
  - Sakura: `/v/{workId}-{line}-{episode}/`
  - OmoFun: `/vod/play/{workId}/{line}/{episode}.html`
  - AGE: re-read the public detail JSON and select the matching `playlists` entry.
- Return explicit HLS, DASH, or progressive protocol metadata without exposing the media URL or request headers in catalog/detail UI.
- Resolve the selected episode from the playback screen and show protocol/availability status.
- Add parser and MockEngine tests for the three provider routes.

## Strict non-goals

- No decoding of AGE opaque playlist tokens or other non-URL values.
- No inspection of obfuscated player scripts, recursive iframe/embed traversal, cookies, accounts, authentication bypass, DRM bypass, or access-control bypass.
- No standalone `.m4s` segment playback. An `.m4s` fragment must be referenced by a valid HLS/DASH manifest.
- No HTTP cleartext playback. Only public HTTPS media URLs are accepted.
- No Media3 network player is added in this phase; V1-B.3 consumes the returned `PlaybackSource`.

## Resolution behavior

The shared resolver accepts only media URLs explicitly declared through a public HTML5 `video`/`source` element, or a direct URL field in AGE's public playlist response. It classifies `.m3u8` as HLS, `.mpd` as DASH, and known complete media-file extensions as progressive playback. It rejects unsupported/opaque values and iframe-only pages rather than attempting to reconstruct or decode hidden player state.

The media URL and request headers stay in the in-memory `PlaybackSource`. The playback screen shows only source label and protocol; it does not render the URL or headers.

## Validation

The apply workflow runs:
- playback request identity tests;
- direct HTML5 source parsing and URI safety tests;
- AGE, OmoFun, and Sakura MockEngine route tests;
- all shared tests;
- Android Debug and Desktop builds;
- the Android API 37 navigation smoke suite.

Live source availability still needs physical-device validation because the sites may change their public markup or playlist contracts.
