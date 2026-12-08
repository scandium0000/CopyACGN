# C2-B Reader — CI Failure Diagnostics

## Incident: Run #1

- Workflow: `Apply CopyACGN C2-B Reader Update`
- Run: `48108022874`
- Job: `147625019338`
- Baseline: `8a385b0aa811240f4f34b2ef7234a1ce24ae39e9`
- Result: archive validation and source patch application passed; Kotlin Multiplatform compilation failed before Android/Desktop assembly and emulator tests.

## Root causes

### 1. Compose state delegate operators were not imported

`MangaZoomState.kt` used `by mutableFloatStateOf(...)` and `by mutableStateOf(...)` but did not import `androidx.compose.runtime.getValue` and `androidx.compose.runtime.setValue`.

This caused the compiler to lose the declared types of `scale`, `offset`, `viewport` and `imageSize`, producing many secondary errors involving `width`, `height`, `x`, `y`, arithmetic and comparisons. Those secondary diagnostics were cascades from the missing delegate imports, not separate geometry defects.

Correction: import `getValue` and `setValue` from `androidx.compose.runtime`.

### 2. Incorrect pointer-event import

`ReaderScreen.kt` imported `androidx.compose.ui.input.pointer.awaitPointerEvent`. `awaitPointerEvent` is available as a member of the `AwaitPointerEventScope` receiver established by `awaitEachGesture`; it is not imported as a top-level symbol from that package.

Correction: remove the invalid import and keep calling `awaitPointerEvent(...)` inside the `awaitEachGesture` receiver.

### 3. Smart-cast of a delegated nullable property

The branch passed `state.mangaChapter` directly after checking it for null. Kotlin cannot smart-cast this delegated property because its getter is not guaranteed stable.

Correction: capture `state.mangaChapter` and `state.novelVolume` into local immutable values before the `when` expression, then branch and pass the local value.

### 4. Double-tap callback arity

The illustration preview passed `zoomState::toggleDoubleTap` to a callback whose signature includes a tap position. The method itself takes no arguments.

Correction: use `onDoubleTap = { zoomState.toggleDoubleTap() }`.

## Verification boundary

The original run did not reach `:androidApp:assembleDebug`, `:desktopApp:assemble`, Android emulator smoke tests, staging, commit or push. No C2-B source changes from that run were committed to `main`.

The correction package includes all four source fixes. The next GitHub Actions run must be treated as the authoritative compiler/test verification; local static checks are not a substitute for Gradle compilation.

## Triage note

When Kotlin reports a burst of unresolved geometry properties or operators immediately after delegated-state errors, fix the earliest delegate/type-resolution error first, then re-run compilation before editing the dependent expressions. This avoids papering over cascade diagnostics with unnecessary code changes.


## Incident: Run #2

- Workflow: `Apply CopyACGN C2-B Reader Update`
- Run: `48110649615`
- Job: `147634438048`
- Head commit: `5305cb3e8b94aea56fbf301c5e12dee7581a1f64`
- Result: archive validation and source patch application passed. `:shared:compileKotlinJs` and `:shared:compileKotlinIosSimulatorArm64` completed, then `:shared:compileKotlinJvm` failed with one compiler error.

### Root cause

`MangaZoomState` declared a delegated mutable property named `viewport` and also a method named `setViewport(IntSize)`. The property setter and method compile to the same JVM signature (`setViewport-ozmzZPI(J)V`), so Kotlin/JVM reports `CONFLICTING_JVM_DECLARATIONS`. This is a genuine JVM signature collision, not a Compose dependency or Actions configuration problem.

### Correction

Rename the explicit mutator to `updateViewport(IntSize)` and update both `Modifier.onSizeChanged` method references and all `MangaZoomStateTest` calls. Keep the delegated `viewport` property unchanged; its generated setter no longer collides with the explicit method.

### Verification boundary

Run #2 failed before `:androidApp:assembleDebug`, `:desktopApp:assemble`, emulator tests, staging, commit or push. The workflow uploaded diagnostic artifacts but no Android Debug APK was produced. No C2-B source changes from Run #2 were committed to `main`. The next CI run must verify the rename across all Kotlin targets and proceed through Android/Desktop assembly and emulator smoke tests.


## Incident: Run #3

- Workflow: `Apply CopyACGN C2-B Reader Update`
- Run: `48113104842`
- Job: `147643201326`
- Head commit: `1c73b3531c00b95f0a8404b29480b3d736fd461e`
- Result: archive validation and source patch application passed. `:shared:compileKotlinJvm` failed with one compiler error.

### Root cause

After Run #2 renamed the explicit viewport mutator, the compiler exposed the analogous collision for `imageSize`: the delegated property setter and explicit `setImageSize(Size)` method both compiled to JVM signature `setImageSize-uvyYCjk(J)V`. This is the same category of Kotlin/JVM declaration clash, now on the image-size property.

### Correction

Rename the explicit mutator to `updateImageSize(Size)` and update both image-load callbacks in `ReaderScreen.kt` and all four `MangaZoomStateTest` calls. Keep the delegated `imageSize` property and its private setter unchanged.

### Verification boundary

Run #3 failed before Android/Desktop assembly and emulator tests. No Android Debug APK was generated, and the C2-B source changes were not staged or pushed. Run #4 must verify the image-size rename and continue through all target builds, shared tests, and Android emulator smoke tests.


## Incident: Run #4

- Workflow: `Apply CopyACGN C2-B Reader Update`
- Run: `48115048125`
- Job: `147650080236`
- Head commit: `42eaa774d9bf6ecb299cc8f623f8bf8870f757c3`
- Result: archive validation, patch application, and Kotlin compilation passed. The shared test suite then failed on the same assertion in JVM, JS browser, and WASM browser test executions.

### Root cause

`MangaZoomStateTest.zoomAtAFocusPointKeepsThePanWithinBounds` used an 800×1,200 viewport and a 1,200×1,800 image. At a 3× zoom, the image is rendered at 2,400×3,600 (the image and viewport have the same 2:3 aspect ratio). Therefore the maximum permitted offsets are `(2,400 - 800) / 2 = 800` horizontally and `(3,600 - 1,200) / 2 = 1,200` vertically. The test incorrectly asserted ranges of only ±400 and ±600. The implementation's clamp calculation and the test's expected bounds disagreed; this is a test expectation defect, not evidence that the pan bounds should be reduced.

The same test also did not assert the focus-preserving result produced immediately after zooming. For a zoom focus at `(50, 50)`, viewport center `(400, 600)`, and zoom factor 3, the expected pan is `(700, 1,100)`.

### Correction in Fix 4

- Assert the focus-preserving offset `(700, 1,100)` immediately after zoom.
- Apply an intentionally excessive pan and assert that it clamps to `(-800, 1,200)`.
- Keep the implementation and runtime bounds unchanged; do not weaken or disable the test.

### Verification boundary

Run #4 passed the relevant Kotlin compilation and reached the shared test suite. `:shared:allTests` failed because this one assertion failed across JVM, JS browser, and WASM browser environments. Android emulator smoke tests and the staging/commit/push steps were skipped. An APK artifact was nevertheless uploaded by the workflow; it is not acceptance-verified because the complete test gate and emulator smoke suite did not pass. Fix 4 must rerun the complete suite and emulator checks before C2-B can be merged.

### Additional log note

The JS/WASM logs also contained Webpack resolution diagnostics mentioning Node built-ins `os` and `path`. The test reports identify the repeated assertion above as the failing test in all three environments; these diagnostics should be re-evaluated if they remain after the assertion is corrected, rather than silently treated as resolved.
