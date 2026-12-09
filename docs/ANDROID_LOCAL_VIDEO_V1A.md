# CopyACGN V1-A — Android local video library and playback

**Status:** implementation package for CI and physical-device validation
**Original CopyACGN code:** Apache License 2.0 (`Apache-2.0`)

## Scope

- Adds an Android-only `本地视频` destination from the `我的` profile hub.
- Uses Android's system document picker (`ACTION_OPEN_DOCUMENT` through `OpenMultipleDocuments`) with the `video/*` MIME filter.
- Requests persistable read permission for each selected `content://` URI. It does not request `READ_MEDIA_VIDEO`, `READ_EXTERNAL_STORAGE`, or broad filesystem access.
- Stores file URI, display name, MIME type, optional size, add/last-played timestamps, last position, duration, and completion state in private app preferences.
- Plays selected local documents through AndroidX Media3 ExoPlayer and its standard `PlayerView` controls.
- Periodically saves position and saves again on player disposal/backgrounding. Completed items restart from the beginning.
- Removing a row removes only the app's record and persisted URI grant. It never deletes the original media file.
- Adds an Android emulator smoke test for opening the local video library from `我的`.

## Explicit non-goals

- No online/site playback URL extraction, scraping, login, cookies, DRM, encryption bypass, or network streaming provider is added.
- CME is not linked or modified in this milestone.
- No codec is promised solely by file extension. Actual playback depends on the media container, track formats, and decoders available on the Android device. An unsupported/corrupt file produces a recoverable message.
- This milestone does not implement subtitle selection, external subtitle import, casting, picture-in-picture, background playback service, or a desktop/iOS player.
- Selecting a document does not copy or upload its bytes. A document provider may expose cloud-backed URIs; availability then depends on that provider.

## Dependency and license policy

- AndroidX Media3 is pinned to `1.11.1`, the stable version listed in the official AndroidX release notes on 2026-12-09.
- Added artifacts are `androidx.media3:media3-exoplayer` and `androidx.media3:media3-ui`.
- Upstream Media3 is licensed under Apache License 2.0. No FFmpeg, VLC/libVLC, mpv, or LGPL/GPL decoder extension is added.
- Original CopyACGN changes in this package are Apache-2.0 and use SPDX headers in new Kotlin/Python files where practical.
- Third-party license terms are not relicensed by CopyACGN's root license. `THIRD_PARTY_NOTICES.md` records Media3 separately. The build copies the root Apache-2.0 license, `NOTICE`, the third-party inventory, and existing `licenses/` texts into APK assets. A full transitive dependency/SBOM review remains mandatory before distributing a release APK.
- Apache-2.0 covers software copyright and its express patent grant subject to the license. It does not grant rights to third-party video content or automatically clear every codec/container patent in every jurisdiction.

## Validation

The apply workflow runs shared tests, Android Debug packaging, Desktop packaging, and Android emulator instrumentation tests before committing. Emulator smoke coverage confirms navigation into the library; the user must still test selection and playback with their own supported local sample files on a physical device.
