# C2-B.3 — Global T2S and manga long-strip zoom

- Manga long-strip mode keeps the full image as its transform layer and the LazyColumn visible item slice as its clip. The transform origin is fixed at the image top-left; scroll changes only the visible clip and clamp bounds, preventing pivot drift. Gesture focus, pan and clamping all use page-local coordinates. Single-page mode remains fit-to-viewport.
- Global Traditional-to-Simplified conversion is stored in the existing reader preference repository and exposed from Appearance settings. It affects display strings only; source models, provider requests, identifiers and search queries remain unchanged.
- Novel body mappings are length-preserving in UTF-16 so saved character offsets and pagination anchors remain stable.
- OpenCC T2S dictionaries are fetched from a pinned commit during CI, checked against Git blob SHA-1 values, and included in the app at build time. The license, source notice and pinned T2S config are retained under `THIRD_PARTY_NOTICES/`. Runtime conversion is offline.

Physical-device acceptance: test long-strip pinch/pan at the beginning, middle and end of a tall page, and test single-page pinch/pan separately.
