# CopyACGN V1-B.2.2 — Sakura customHls and Android HLS playback

**Project license:** Apache-2.0. Third-party notices and licenses remain unchanged.

## Scope

- Preserve the exact same-origin episode href parsed from the Sakura detail page and carry it through navigation to playback resolution.
- Stop reconstructing an episode page URL from only work/line/episode indices.
- Accept publicly declared HTML5 media URLs and explicit inline player-configuration URL fields.
- Recognize an explicit `customHls` player-type declaration as HLS even when the manifest endpoint has no `.m3u8` suffix.
- If the episode page contains one clearly identifiable public player iframe, fetch that one page over HTTPS and parse its public HTML/config once. No recursive iframe traversal is performed.
- Permit media URLs to use a different public HTTPS CDN host than the Sakura website.
- Add Android Media3 HLS playback using `media3-exoplayer-hls`, with the public page Referer forwarded as an ordinary request header.

## Strict boundaries

- No JavaScript evaluation, player-script deobfuscation, opaque-token decoding, base64 extraction, or generated-signature reconstruction.
- No cookies, account credentials, login bypass, DRM bypass, or access-control circumvention.
- Only public HTTPS player pages and media URLs are accepted. Private/local IPs, insecure HTTP URLs, and standalone `.m4s` fragments are rejected.
- Only one explicitly identifiable iframe page may be followed. The external HTML fetcher follows at most three validated HTTPS redirects; HTTP downgrade, private/local hosts, and invalid destinations are rejected.
- Media3 HLS reads the m3u8 master/media playlist and its referenced segments. CopyACGN does not manually concatenate TS fragments.

## Validation

The shared test suite adds checks for exact episode href preservation, explicit `customHls` URL parsing, extensionless HLS classification when the page declares `customHls`, and public iframe URL validation. The Android build includes the Media3 HLS module and a dedicated online playback Activity.

CI tests validate the supplied structural fixtures and mock HTTP responses. They do **not** establish that the live Sakura site currently exposes its player configuration in one of the supported public forms. A device run against a real episode is still required for final acceptance.

## Cross-platform test correction (1.0.1)

- Regex patterns are created within the parsing call rather than stored as object fields, avoiding Kotlin/JS object-field initialization issues seen in browser tests.
- Progressive media classification uses explicit extension comparisons rather than an object-held set.
- Mock HTTP assertions compare normalized path values with trailing slashes removed, because Ktor URL builders may normalize the same path differently across targets.
