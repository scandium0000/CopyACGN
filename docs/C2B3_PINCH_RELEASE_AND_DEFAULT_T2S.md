# C2-B.3.3 — Default global T2S and pinch-release stability

- Global Traditional-to-Simplified conversion is enabled by default for fresh installs.
- Existing installs receive a one-time migration that enables conversion. A migration marker is
  persisted, so a later user choice to disable conversion remains disabled after restart.
- Manga and image-preview gestures track pointer-count changes. A transition between two and one
  active pointers resets the centroid/span baseline instead of turning the changed centroid into
  an image-pan delta.
- Pointer events remain consumed for the rest of a transform gesture, including the pointer-up
  transition, preventing the parent LazyColumn from taking over the remaining finger as a scroll.
- Shared tests cover the pointer-count handoff and the one-time preferences migration/opt-out path.

Physical-device acceptance remains required for long-strip manga: pinch, release one finger,
release the second finger, and repeat at the top, middle, and bottom of a tall page. Also check
single-page manga and image preview.
