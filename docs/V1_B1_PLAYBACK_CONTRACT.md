# CopyACGN V1-B.1 — Online anime playback contract and episode route

**Project license:** Apache-2.0. Third-party terms remain unchanged.

## Scope

- Add serializable `PlaybackRequest`, `PlaybackSource`, `PlaybackProtocol`, and `PlaybackSubtitleTrack` domain models.
- Add the optional `PlaybackProvider` contract and route playback requests through the built-in anime-provider registry.
- Make each episode cell clickable and carry the exact work, episode, and line IDs into a separate anime playback destination.
- Keep playback URLs and request headers out of catalog/detail UI models.
- Add contract tests for identifiers, HLS/DASH protocol identity, safe HTTP(S) URIs, and header validation.

## Explicit non-goals

- V1-B.2 adds direct-public-URL resolution for source-declared HTML5 media and AGE direct playlist URLs; opaque player data remains unsupported.
- No AGE token decoding, encryption circumvention, login/session bypass, DRM bypass, or access-control bypass is implemented.
- No network playback is claimed. The destination is intentionally an integration placeholder until source adapters are verified in V1-B.2.
- No FFmpeg, VLC/libVLC, mpv, or LGPL/GPL decoder is introduced.

## V1-B.2 integration contract

Each source adapter that supports playback will implement `PlaybackProvider` and declare `ProviderCapability.PLAYBACK`. Its resolver receives only a validated `PlaybackRequest` and returns a `PlaybackSource`. The returned protocol must be explicit (`HLS`, `DASH`, or `PROGRESSIVE`); request headers remain attached to the playback source and must not be exposed in UI or logs. Subtitle tracks are optional and independently typed.

## Validation

The update workflow runs all shared tests, Android Debug packaging, Desktop packaging, and the existing Android API 37 UI smoke suite before committing the patch.
