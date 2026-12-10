# CopyACGN V1-B.3.2 — Online Player Startup Hotfix

- Keep the online player on the previously working Android `Activity + PlayerView` host path.
- Remove the Compose `ComponentActivity` / `AndroidView` player-host rewrite from the online playback Activity.
- Retain Media3 HLS and progressive playback, request headers, 10-second seek increments, speed selection, immersive mode, landscape playback, and per-episode progress persistence.
- Add an API 37 Android emulator instrumentation test that launches `AnimeOnlinePlaybackActivity` and verifies that the player surface becomes visible.
- The emulator test uses a loopback URL that deliberately has no server. It validates Activity startup and UI construction only; it does not claim that a real HLS media stream was played.

The Sakura resolver and provider code are intentionally unchanged.


## V1-B.3.3 startup lifecycle hardening

- Keeps the previously working native `Activity + PlayerView` host.
- Defers immersive-mode changes through the window `DecorView.post` queue.
- Uses `DecorView.windowInsetsController` after attachment; a missing controller is treated as a no-op.
- Re-applies immersive mode after window focus returns.
- Adds no new media resolver behavior and no danmaku functionality.
