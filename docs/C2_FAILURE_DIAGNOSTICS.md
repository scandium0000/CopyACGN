# C2 Reading Data — CI Failure Diagnostics

This note records both CI incidents encountered while applying C2-A and the corrections made for the next run.

## Incident 1 — multiplatform charset import

| Field | Value |
|---|---|
| Date | 2026-12-08 |
| Workflow run | `48086875039` |
| Baseline | `6f5377cc54ba523c8a4a204422038ca6f47d546a` |
| Result | ZIP validation and patch application passed; Gradle compilation failed |

The first C2 run failed during Kotlin Multiplatform compilation:

```text
CloudNetwork.kt:337:30 Unresolved reference 'forName'.
:shared:compileKotlinJs FAILED
:shared:compileKotlinIosSimulatorArm64 FAILED
```

`io.ktor.utils.io.charsets.Charsets.forName(name)` is exposed by Ktor as a package-level extension on `Charsets`. Importing the `Charsets` object under an alias does not automatically import that extension. The source therefore needs both imports:

```kotlin
import io.ktor.utils.io.charsets.Charsets as KtorCharsets
import io.ktor.utils.io.charsets.forName
```

The call remains `KtorCharsets.forName(charsetName)`. This is a shared-code compile issue, not an Android emulator issue. The Ktor API reference documents `forName` as a common/JS/JVM/Native multiplatform declaration: https://api.ktor.io/ktor-io/io.ktor.utils.io.charsets/for-name.html

## Incident 2 — whitespace check blocked the commit

| Field | Value |
|---|---|
| Date | 2026-12-08 |
| Workflow run | `48089591147` (Run #3) |
| Result | Gradle verification and Android emulator smoke tests passed; commit step failed |

The second run completed all build and test gates successfully:

- `:shared:allTests` passed.
- `:androidApp:assembleDebug` passed.
- `:desktopApp:assemble` passed.
- Android API 37 emulator UI smoke tests passed.
- Build, emulator diagnostics and Android Debug APK artifacts uploaded successfully.

The final commit step failed at `git diff --cached --check`. The check reported trailing whitespace on lines 3–5 of this diagnostic Markdown file. Those spaces had been added to force Markdown line breaks. The workflow correctly stopped before `git commit` and `git push`; no unverified source changes were pushed.

The correction is to use ordinary Markdown structure without trailing spaces. The whitespace check remains enabled as a repository quality gate.

## CI diagnostic collection

The companion workflow captures Gradle verification output in:

```text
ci-artifacts/gradle-verification.log
```

It also collects Gradle problem reports, shared test reports/results, emulator diagnostics and a concise compiler-error excerpt in the GitHub Actions job summary. The diagnostic artifact is uploaded with `if: always()` even when compilation or emulator testing fails.

Useful log filter:

```bash
grep -nE 'e: file://|error:|FAILURE:|What went wrong:|Execution failed for task|Unresolved reference|Type mismatch|Overload resolution ambiguity' ci-artifacts/gradle-verification.log
```

To reproduce the original compilation failure locally or in a CI debug run:

```bash
./gradlew --no-daemon --stacktrace \
  :shared:compileKotlinJs \
  :shared:compileKotlinIosSimulatorArm64
```

Then run the full build gate:

```bash
./gradlew --no-daemon --stacktrace --warning-mode all \
  :shared:allTests \
  :androidApp:assembleDebug \
  :desktopApp:assemble
```

## Future failure-triage convention

Every code-update workflow should:

1. Preserve the full build output as a named artifact.
2. Enable `--stacktrace` for Gradle verification.
3. Extract compiler/task failure lines into `$GITHUB_STEP_SUMMARY`.
4. Upload reports and diagnostics using `if: always()`.
5. Keep commit/push after all required validation steps so failed work never reaches `main`.
6. Run `git diff --cached --check` before committing and keep shipped text files free of trailing whitespace.
7. Ship a short diagnostic note that records the actual error, root cause, fix and reproduction command.

This document records the concrete C2 incidents and the diagnostic format to use in subsequent update packages.
