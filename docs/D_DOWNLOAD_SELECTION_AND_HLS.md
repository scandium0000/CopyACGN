# CopyACGN D: detail-page download selection and HLS export

## User flow

- A download action is added to the work-detail app bar.
- Manga chapters, light-novel volumes, and anime episodes can be selected in a multi-select mode.
- The app bar provides select-all/cancel, and a fixed bottom action creates one durable task per selected item.
- The Android host routes CBZ/EPUB tasks through the existing `CopyDownloadWorker` and routes HLS MP4 tasks through `CopyHlsDownloadWorker`.
- The existing download center remains the single place for task status, pause/cancel/retry, completed files, and export.

## HLS implementation

- The resolver supplies the public HTTPS HLS manifest URI and ordinary request headers.
- AndroidX Media3 Transformer consumes the HLS source and exports an MP4 file. Media3 HLS support resolves master/media playlists and TS segments; it chooses the highest-bitrate audio/video variants by default.
- Transformer transmuxes compressed samples when the input codecs already match the output container requirements; it may transcode if required for a valid MP4 output. This avoids forcing a re-encode on every download.
- No FFmpeg/VLC/LGPL/GPL runtime is introduced.
- HLS task progress is reported through WorkManager progress data and shown in Download Center.

## Limits

- HLS export currently targets finite-duration VOD playlists. Live HLS streams with unknown duration are not supported by Media3 Transformer.
- HLS export restarts from the beginning after pause, process death, or a failed attempt. Media3 Transformer does not expose a segment-level Range-resume contract through this worker. The UI must not claim segment-level resume.
- HLS manifests with DRM or unavailable authorization are not bypassed. Sources must provide ordinary authorized access; the worker passes only the resolved normal request headers.
- The MP4 export retains the primary audio/video tracks. Separate text subtitle tracks are not embedded by this first implementation.
- Only MP4-compatible output is accepted. If the source codec/container combination cannot be exported by Media3 on the device, the task fails with an explanation rather than renaming TS bytes as MP4.
- The provider URL may expire while queued. An expired manifest fails and must be resolved again from the detail page.
- Progress may be unavailable until Media3 has parsed enough of the stream to estimate export progress.

## Verification

The apply workflow runs shared tests, Android unit tests, Android debug assembly, and the desktop target compile. These checks do not replace testing against real Sakura/AGE/Omofun episodes on a physical Android device.
