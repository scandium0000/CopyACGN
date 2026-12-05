# Platform Capability Matrix

**Version:** 0.1 · **Date:** 2026-12-05

Legend: `Shared` = common code is expected; `Adapter` = platform implementation required; `Validate` = capability is not assumed until an explicit spike passes.

| Capability | Android | iOS | Windows | macOS | Linux | Web |
|---|---|---|---|---|---|---|
| Shared domain/use cases | Shared | Shared | Shared | Shared | Shared | Shared |
| Main Compose UI | Shared | Shared | Shared | Shared | Shared | Validate (CMP Web Beta) |
| Networking | Ktor engine | Ktor Darwin | Ktor/JVM engine | Ktor/JVM or Native engine | Ktor/JVM or Native engine | Ktor Wasm/JS engine |
| Persistence | SQLDelight driver | SQLDelight driver | SQLDelight driver | SQLDelight driver | SQLDelight driver | SQLDelight browser driver |
| Manga image reader | Shared UI + adapter | Shared UI + adapter | Shared UI + adapter | Shared UI + adapter | Shared UI + adapter | Validate memory/cache behavior |
| Novel typography/layout | Shared UI | Shared UI | Shared UI | Shared UI | Shared UI | Validate fonts and browser text behavior |
| Video playback | Native Media3 candidate | AVFoundation | Backend spike required | Backend spike required | Backend spike required | Browser media APIs |
| File import/export | Platform adapter | Platform adapter | Platform adapter | Platform adapter | Platform adapter | Browser File APIs |
| Background tasks | WorkManager adapter | BackgroundTasks adapter | Desktop scheduler only if required | Desktop scheduler only if required | Desktop scheduler only if required | Service Worker/browser constraints |
| Notifications | Platform adapter | Platform adapter | Platform adapter | Platform adapter | Platform adapter | Browser permission/API constraints |
| Secure storage | Keystore adapter | Keychain adapter | Credential store adapter | Keychain adapter | Secret Service/libsecret adapter | Browser storage/security review |
| Keyboard/pointer | Secondary | Secondary | First-class | First-class | First-class | First-class |

## Release gates

### Android and iOS
- App lifecycle, navigation, file access, storage, playback, accessibility, and offline behavior tested on real devices.
- iOS CI uses macOS runners and a supported Xcode version.

### Desktop
- Package/install/uninstall tested on each supported OS.
- Keyboard, pointer, window resizing, multi-window policy, and media backend tested.
- Linux distribution support is explicitly limited to tested package targets.

### Web
- First pass is an engineering preview, not a feature-parity promise.
- Test WasmGC browser compatibility, initial download size, history/deep links, browser storage quota, file handling, media codecs, and offline behavior.
- Keep an escape hatch for a TypeScript/browser-native surface if a specific browser capability cannot be delivered robustly through CMP Web.
