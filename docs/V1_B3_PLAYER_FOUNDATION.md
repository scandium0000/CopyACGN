# CopyACGN V1-B.3 — Online player foundation

**Project license:** Apache-2.0. Existing third-party notices and licenses are unchanged.

## Scope

- Keep the existing AndroidX Media3 ExoPlayer and Sakura HLS source-resolution path.
- Launch online playback in sensor-landscape immersive mode.
- Keep Media3's standard playback timeline/controller and configure seek-back/seek-forward to 10 seconds.
- Add playback-speed choices: 0.75x, 1.0x, 1.25x, 1.5x, 1.75x and 2.0x.
- Persist online playback position locally, keyed by the exact provider content and episode identity.
- Restore saved position after the media becomes ready; clear progress when playback finishes or is near the end.
- Save progress periodically and during Activity lifecycle transitions.
- Replace toast-only player failures with readable error categories and a retry action.
- Preserve the existing request headers and HLS/Progressive Media3 source setup.

## Out of scope

- Danmaku, subtitle UI, DASH playback, picture-in-picture, episode auto-play, and provider-specific AGE/OmoFun resolver work.
- This update does not modify Sakura HTML parsing or HLS source resolution.

## Validation

The update workflow runs shared tests and Android/Desktop builds, uploads the Android debug APK, and commits only after validation succeeds. The repository's normal push-triggered CI then performs the Android emulator smoke tests.

A device check is still required for orientation behavior, saved-position restoration, playback speed, and network error presentation with live Sakura episodes.
