from pathlib import Path
from shutil import copy2, copytree
import re
import textwrap

root = Path.cwd()
template = root / ".kmp-template"
if not template.is_dir():
    raise SystemExit("Pinned Kotlin template checkout is missing.")

# Preserve project-owned policy/docs/workflows. Copy the executable
# project structure from the pinned upstream template only.
excluded = {
    ".git", ".github", "README.md", "LICENSE", "NOTICE",
    "images", "list.json",
}

upstream_license = template / "LICENSE"
if not upstream_license.is_file():
    raise SystemExit("Upstream Apache-2.0 license file is missing.")
license_dir = root / "licenses"
license_dir.mkdir(parents=True, exist_ok=True)
copy2(upstream_license, license_dir / "KMP-App-Template-APACHE-2.0.txt")

for source in template.iterdir():
    if source.name in excluded:
        continue
    target = root / source.name
    if source.name == ".gitignore":
        existing = target.read_text(encoding="utf-8") if target.exists() else ""
        incoming = source.read_text(encoding="utf-8")
        merged = existing.rstrip() + "\n\n# Additional Kotlin Multiplatform template ignores\n" + incoming
        target.write_text(merged.lstrip(), encoding="utf-8")
    elif source.is_dir():
        copytree(source, target, dirs_exist_ok=True)
    else:
        copy2(source, target)

# Pin the project to the agreed A1 toolchain baseline.
catalog = root / "gradle/libs.versions.toml"
if not catalog.is_file():
    raise SystemExit("Version catalog was not generated.")
catalog_text = catalog.read_text(encoding="utf-8")

def set_version(text: str, key: str, value: str) -> str:
    pattern = re.compile(rf'(?m)^({re.escape(key)}\s*=\s*")[^"]*(")$')
    updated, count = pattern.subn(lambda m: m.group(1) + value + m.group(2), text)
    if count != 1:
        raise SystemExit(f"Expected exactly one version entry for {key}; found {count}.")
    return updated

for key, value in {
    "agp": "9.4.1",
    "android-minSdk": "26",
    "compose-multiplatform": "1.13.0",
    "kotlin": "2.5.0",
    "ktor": "3.6.2",
}.items():
    catalog_text = set_version(catalog_text, key, value)
catalog.write_text(catalog_text, encoding="utf-8")

# Modernize the KMP Android target DSL and explicitly select API 37.0.
# GitHub's Ubuntu images expose this platform as android-37.0; setting
# minorApiLevel avoids relying on the ambiguous integer-only lookup.
compile_sdk_block = textwrap.dedent('''\
compileSdk {
    version = release(libs.versions.android.compileSdk.get().toInt()) {
        minorApiLevel = 0
    }
}
''').rstrip()

shared_build = root / "shared/build.gradle.kts"
shared_build_text = shared_build.read_text(encoding="utf-8")
shared_build_text, android_block_count = re.subn(
    r'(?m)^    androidLibrary \{$',
    '    android {',
    shared_build_text,
    count=1,
)
shared_build_text, shared_sdk_count = re.subn(
    r'(?m)^        compileSdk = libs\.versions\.android\.compileSdk\.get\(\)\.toInt\(\)$',
    textwrap.indent(compile_sdk_block, "        "),
    shared_build_text,
    count=1,
)
if android_block_count != 1 or shared_sdk_count != 1:
    raise SystemExit("Could not modernize the shared KMP Android target DSL.")

# Compose UI tests for Kotlin/JS require an executable browser bundle.
# The upstream template declares browser() but omits binaries.executable(),
# causing :shared:checkComposeUiTestConfigurationForJs to fail in CI.
js_target = "    js {\n        browser()\n    }"
js_target_fixed = "    js {\n        browser()\n        binaries.executable()\n    }"
if shared_build_text.count(js_target) != 1:
    raise SystemExit(
        "Expected exactly one Kotlin/JS browser target before enabling its executable binary."
    )
shared_build_text = shared_build_text.replace(js_target, js_target_fixed, 1)
shared_build.write_text(shared_build_text, encoding="utf-8")

app_build = root / "androidApp/build.gradle.kts"
app_build_text = app_build.read_text(encoding="utf-8")
app_build_text, app_sdk_count = re.subn(
    r'(?m)^    compileSdk = libs\.versions\.android\.compileSdk\.get\(\)\.toInt\(\)$',
    textwrap.indent(compile_sdk_block, "    "),
    app_build_text,
    count=1,
)
if app_sdk_count != 1:
    raise SystemExit("Could not configure Android app compileSdk minor API level.")
app_build.write_text(app_build_text, encoding="utf-8")

wrapper = root / "gradle/wrapper/gradle-wrapper.properties"
wrapper_text = wrapper.read_text(encoding="utf-8")
wrapper_text, url_count = re.subn(
    r'(?m)^distributionUrl=.*$',
    r'distributionUrl=https\://services.gradle.org/distributions/gradle-9.8.1-bin.zip',
    wrapper_text,
)
wrapper_text, sha_count = re.subn(
    r'(?m)^distributionSha256Sum=.*$',
    'distributionSha256Sum=dce76f55f8e251a3a1f130eb120f30b3d271de2b76c9b0729d316b5a1b6dc01f',
    wrapper_text,
)
if url_count != 1 or sha_count != 1:
    raise SystemExit("Could not pin Gradle 9.8.1 wrapper URL and checksum.")
wrapper.write_text(wrapper_text, encoding="utf-8")

# Rename the upstream package and application identifiers.
text_extensions = {
    ".kt", ".kts", ".toml", ".properties", ".xml", ".swift",
    ".pbxproj", ".plist", ".md", ".txt", ".html", ".js",
    ".css", ".json", ".xcconfig", ".entitlements", ".yml", ".yaml",
}
for path in root.rglob("*"):
    if ".kmp-template" in path.parts or ".git" in path.parts:
        continue
    if not path.is_file() or path.suffix.lower() not in text_extensions:
        continue
    try:
        original = path.read_text(encoding="utf-8")
    except UnicodeDecodeError:
        continue
    updated = original.replace("com.jetbrains.kmpapp", "com.copyacgn")
    updated = updated.replace("KMP-App-Template", "CopyACGN")
    updated = updated.replace("KMP App Template", "CopyACGN")
    if updated != original:
        path.write_text(updated, encoding="utf-8")

# Match Kotlin package directory layout to the new package name.
package_dirs = [
    path for path in root.rglob("kmpapp")
    if ".kmp-template" not in path.parts
    and ".git" not in path.parts
    and path.is_dir()
    and path.parent.name == "jetbrains"
    and path.parent.parent.name == "com"
]
for old_dir in sorted(package_dirs, key=lambda p: len(p.parts), reverse=True):
    new_dir = old_dir.parent.parent / "copyacgn"
    if new_dir.exists():
        raise SystemExit(f"Refusing to overwrite package directory: {new_dir}")
    old_dir.rename(new_dir)
    try:
        old_dir.parent.rmdir()
    except OSError:
        pass

# Remove the upstream sample catalogue implementation. Keep the
# platform shells and replace only the shared app entry point.
shared_package = root / "shared/src/commonMain/kotlin/com/copyacgn"
import shutil
for sample_dir in ("data", "di", "screens"):
    sample_path = shared_package / sample_dir
    if sample_path.exists():
        shutil.rmtree(sample_path)

# The product baseline starts with explicit constructor wiring;
# remove Koin sample wiring and its unused dependencies.
shared_build = root / "shared/build.gradle.kts"
shared_build_text = shared_build.read_text(encoding="utf-8")
shared_build_text = re.sub(
    r'(?m)^\s*implementation\(libs\.koin\.(?:core|compose\.viewmodel)\)\s*\n',
    '', shared_build_text,
)
shared_build.write_text(shared_build_text, encoding="utf-8")

catalog_text = re.sub(r'(?m)^koin\s*=\s*"[^"]*"\n', '', catalog_text)
catalog_text = re.sub(r'(?m)^koin-(?:compose-viewmodel|core)\s*=.*\n', '', catalog_text)
catalog.write_text(catalog_text, encoding="utf-8")

swift_app = root / "iosApp/iosApp/iOSApp.swift"
if not swift_app.is_file():
    raise SystemExit("iOS SwiftUI host entry point is missing.")
swift_text = swift_app.read_text(encoding="utf-8")
koin_init = "    init() {\n        KoinKt.doInitKoin()\n    }\n\n"
if koin_init not in swift_text:
    raise SystemExit("Could not locate sample Koin initialization in iOS host.")
swift_app.write_text(swift_text.replace(koin_init, ""), encoding="utf-8")

# Remove Koin bootstrap calls from the platform launchers as well.
platform_entrypoints = [
    root / "desktopApp/src/main/kotlin/com/copyacgn/main.kt",
    root / "webApp/src/webMain/kotlin/com/copyacgn/main.kt",
]
for entrypoint in platform_entrypoints:
    if not entrypoint.is_file():
        raise SystemExit(f"Platform entry point is missing: {entrypoint}")
    entry_text = entrypoint.read_text(encoding="utf-8")
    entry_text = entry_text.replace("import com.copyacgn.di.initKoin\n", "")
    entry_text = entry_text.replace("    initKoin()\n", "")
    if "initKoin" in entry_text or ".di." in entry_text:
        raise SystemExit(f"Koin reference remains in {entrypoint}")
    entrypoint.write_text(entry_text, encoding="utf-8")

# The Android sample Application existed only to start Koin.
museum_app = root / "androidApp/src/main/kotlin/com/copyacgn/MuseumApp.kt"
if museum_app.exists():
    museum_app.unlink()
manifest = root / "androidApp/src/main/AndroidManifest.xml"
manifest_text = manifest.read_text(encoding="utf-8")
manifest_text, app_class_count = re.subn(
    r'\s+android:name="\.MuseumApp"',
    "",
    manifest_text,
    count=1,
)
if app_class_count != 1 or ".MuseumApp" in manifest_text:
    raise SystemExit("Android manifest still refers to the removed MuseumApp class.")
manifest.write_text(manifest_text, encoding="utf-8")

# Replace template placeholder app labels with the product name.
android_strings = root / "androidApp/src/main/res/values/strings.xml"
if android_strings.is_file():
    android_strings.write_text(
        "<resources>\n    <string name=\"app_name\">CopyACGN</string>\n</resources>\n",
        encoding="utf-8",
    )
shared_strings = root / "shared/src/commonMain/composeResources/values/strings.xml"
if shared_strings.is_file():
    shared_strings.write_text(
        "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n<resources>\n    <string name=\"app_name\">CopyACGN</string>\n</resources>\n",
        encoding="utf-8",
    )

# Replace the template's Met API/CORS sample page with a neutral app host.
web_index = root / "webApp/src/webMain/resources/index.html"
if not web_index.is_file():
    raise SystemExit("Web entry HTML is missing.")
web_index.write_text(textwrap.dedent('''\
<!DOCTYPE html>
<html lang="en">
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1.0">
    <title>CopyACGN</title>
    <link type="text/css" rel="stylesheet" href="styles.css">
</head>
<body>
    <div id="composeTarget"></div>
    <script type="application/javascript" src="webApp.js"></script>
</body>
</html>
'''), encoding="utf-8")
web_styles = root / "webApp/src/webMain/resources/styles.css"
if web_styles.is_file():
    web_styles.write_text(textwrap.dedent('''\
    html, body {
        width: 100%;
        height: 100%;
        margin: 0;
        padding: 0;
        overflow: hidden;
    }

    body {
        display: flex;
        flex-direction: column;
        font-family: system-ui, -apple-system, "Segoe UI", Roboto, sans-serif;
    }

    #composeTarget {
        flex: 1;
        min-height: 0;
    }
    '''), encoding="utf-8")

# Replace the template's sample catalogue screen with a small app shell.
app_file = root / "shared/src/commonMain/kotlin/com/copyacgn/App.kt"
if not app_file.parent.is_dir():
    raise SystemExit("Shared Compose source directory was not found after package rename.")
app_file.write_text(textwrap.dedent('''
package com.copyacgn

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
fun App() {
    MaterialTheme {
        Surface(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = "CopyACGN",
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text("Manga · Light Novels · Anime")
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "A1 multiplatform foundation",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
''').lstrip(), encoding="utf-8")

# Refresh the repository entry point and document exact scaffold provenance.
readme = textwrap.dedent('''
# CopyACGN

CopyACGN is a Kotlin Multiplatform application for manga reading, light-novel reading, and anime discovery/playback across Android, iOS, desktop, and (as a separately gated target) Web.

Development uses a GitHub-first workflow: source changes are managed through GitHub, while GitHub Actions performs cloud builds and tests. GitHub Codespaces is not required.

## Platforms

| Platform | Priority | Delivery boundary |
|---|---:|---|
| Android | P0 | First reference build and device validation |
| iOS | P0 | macOS + Xcode runner; device/signing validation is separate |
| Windows | P1 | Desktop build and packaging validation |
| macOS | P1 | Desktop build and packaging validation |
| Linux | P1 | Linux desktop build; distributions limited to tested packages |
| Web | P2 / gated | Compose Multiplatform Web remains a beta target |

## Architecture principles

- Kotlin Multiplatform for shared domain, application, and data contracts.
- Compose Multiplatform for shared UI where platform behavior permits.
- Native adapters for media playback, file access, background work, secure storage, and other system capabilities.
- Catalog and playback capabilities are separate provider contracts.
- Local library and progress work without requiring a third-party account.
- Content rights and provider terms must be reviewed before production integrations are enabled.

## Repository documents

- `docs/PROJECT_CHARTER.md` — product scope and principles.
- `docs/TECHNICAL_BASELINE.md` — toolchain and architecture baseline.
- `docs/PLATFORM_MATRIX.md` — platform support boundaries.
- `docs/ROADMAP.md` — staged engineering plan.
- `docs/decisions/` — architecture decision records.
- `docs/COPYCOPY_DEFECT_AUDIT.md` — known defects and migration guidance from the Copycopy reference project.
- `THIRD_PARTY_NOTICES.md` — source provenance and attribution rules.

## Build commands

```bash
./gradlew :shared:allTests
./gradlew :androidApp:assembleDebug
./gradlew :desktopApp:assemble
```

## Current status

- A0 architecture and licensing baseline: documented.
- A1 KMP/CMP scaffold: generated from a pinned official Kotlin template.
- Android, shared tests, and Linux desktop build validation: see the first A1 GitHub Actions run.
- iOS and Web remain separate platform validation gates.

## Licensing

Original CopyACGN code and documentation are intended to be released under Apache License 2.0. Third-party code retains its own license and attribution. Copycopy-derived files, if migrated, must retain their applicable MIT notices; see `licenses/Copycopy-MIT.txt`.
''').lstrip()
(root / "README.md").write_text(readme, encoding="utf-8")

baseline_path = root / "docs/TECHNICAL_BASELINE.md"
baseline = baseline_path.read_text(encoding="utf-8")
start = baseline.find("## 8. Repository shape proposal")
end = baseline.find("## 9. Quality gates")
if start < 0 or end < 0 or end <= start:
    raise SystemExit("Could not locate repository-shape section in TECHNICAL_BASELINE.md")
replacement = textwrap.dedent('''
## 8. Repository shape

The A1 bootstrap uses the official Kotlin Multiplatform app-template module layout. This is the concrete initial project shape; feature and domain modules will be extracted only when their boundaries justify it.

```text
root/
├── androidApp/             # Android application shell
├── shared/                 # Shared Compose UI and KMP logic
│   └── src/
│       ├── commonMain/
│       ├── commonTest/
│       ├── androidMain/
│       ├── iosMain/
│       ├── jvmMain/
│       ├── jsMain/
│       └── wasmJsMain/
├── iosApp/                 # SwiftUI host and Xcode project
├── desktopApp/             # Windows/macOS/Linux JVM shell
├── webApp/                # Separate beta web target
├── gradle/                 # Version catalog and wrapper
├── docs/
└── .github/workflows/      # Cloud build and validation workflows
```

The initial scaffold is based on `Kotlin/KMP-App-Template` at commit `6b6d09e4f3f5e845116422d59b658791ed6149c6` (Apache-2.0). CopyACGN keeps its own root license and records the upstream template license and source provenance under `licenses/` and `THIRD_PARTY_NOTICES.md`.

The initial committed source directories are `shared/src/commonMain/` and `shared/src/iosMain/`. Android, JVM/Desktop, and Web source sets are declared by the KMP build and can receive platform-specific files when required; empty source directories are not committed merely to mirror a diagram.
''').lstrip()
baseline = baseline[:start] + replacement + "\n" + baseline[end:]
baseline_path.write_text(baseline, encoding="utf-8")

setup_path = root / "REPOSITORY_SETUP.md"
setup_path.write_text(textwrap.dedent('''
# Repository and development workflow

- Repository: `scandium0000/CopyACGN`
- Default branch: `main`
- Development model: GitHub browser editing + GitHub Actions cloud builds.
- GitHub Codespaces is optional and is not required for project development.

## Workflows

- `A1 - Generate CopyACGN KMP Scaffold`: one-time generation from the pinned Kotlin Multiplatform app template, followed by shared tests, Android debug APK build, and Linux desktop build.
- `CI`: runs shared tests, Android debug build, and Linux desktop build for later pushes and pull requests.
- `iOS Framework Smoke Test`: manual macOS/Xcode framework compilation.
- `Web Preview Build (Beta)`: manual WebAssembly preview build; Web remains a gated target.

Build versions are pinned in `gradle/libs.versions.toml` and `gradle/wrapper/gradle-wrapper.properties`. Do not change them independently; review the Kotlin/Gradle/AGP/Xcode compatibility matrix first.
''').lstrip(), encoding="utf-8")

roadmap_path = root / "docs/ROADMAP.md"
roadmap = roadmap_path.read_text(encoding="utf-8")
a1_heading = "## A1 — New repository and multiplatform bootstrap"
if a1_heading not in roadmap:
    raise SystemExit("Could not locate A1 section in ROADMAP.md")
status_line = "\n\n**Status:** KMP/CMP scaffold generation and the first Linux build/test gate are automated in GitHub Actions. Platform validation remains in progress."
if status_line.strip() not in roadmap:
    roadmap = roadmap.replace(a1_heading, a1_heading + status_line, 1)
    roadmap_path.write_text(roadmap, encoding="utf-8")

notices_path = root / "THIRD_PARTY_NOTICES.md"
notices = notices_path.read_text(encoding="utf-8")
if "## Kotlin Multiplatform app template" not in notices:
    notices += textwrap.dedent('''

## Kotlin Multiplatform app template (initial application scaffold)

- Source repository: https://github.com/Kotlin/KMP-App-Template
- Pinned source commit: `6b6d09e4f3f5e845116422d59b658791ed6149c6`
- License: Apache License 2.0
- Upstream license copy: `licenses/KMP-App-Template-APACHE-2.0.txt`
- Adaptations: package and application identifiers changed to `com.copyacgn`; root project name changed to `CopyACGN`; template demo entry screen replaced by the CopyACGN A1 shell; toolchain versions pinned to the A1 baseline.
- The upstream template's module/build configuration and platform host structure are used as the initial scaffold. Review the pinned commit before upgrading or replacing this baseline.
''')
    notices_path.write_text(notices.lstrip(), encoding="utf-8")

# The template contains build dependencies; replace the bootstrap's
# obsolete statement that no runtime dependencies had been selected.
old_dependency_note = "## Other dependencies\n\nNo third-party runtime dependencies have been selected or bundled in this bootstrap package. Add dependency names, versions, license identifiers, and source URLs here as the build is initialized."
dependency_note = textwrap.dedent('''\
## Initial runtime dependency baseline

The generated KMP scaffold declares its direct dependencies and pinned versions in `gradle/libs.versions.toml` and module build files. The initial set includes Kotlin/Compose Multiplatform, AndroidX Activity and Lifecycle, Compose Navigation and Material components, Kotlin Coroutines, Ktor, kotlinx.serialization, and Coil. These are resolved build dependencies, not copied source files.

Before distributing application binaries, generate and review a complete dependency/license inventory, including transitive dependencies, and add exact versions, SPDX identifiers, and attribution requirements here. No dependency is approved for redistribution solely because it appears in the scaffold.
''')
if old_dependency_note in notices:
    notices = notices.replace(old_dependency_note, dependency_note.rstrip())
    notices_path.write_text(notices, encoding="utf-8")

notice_path = root / "NOTICE"
notice = notice_path.read_text(encoding="utf-8")
attribution = "Kotlin/KMP-App-Template scaffold source: Copyright 2023 JetBrains s.r.o. and respective authors and developers."
if attribution not in notice:
    notice = notice.rstrip() + "\n\n" + attribution + "\nSee THIRD_PARTY_NOTICES.md and licenses/KMP-App-Template-APACHE-2.0.txt for source revision and license details.\n"
    notice_path.write_text(notice, encoding="utf-8")

ci_workflow = textwrap.dedent('''
name: CI

on:
  push:
    branches: [main]
  pull_request:
  workflow_dispatch:

permissions:
  contents: read

concurrency:
  group: ci-${{ github.workflow }}-${{ github.ref }}
  cancel-in-progress: true

jobs:
  linux-core:
    name: Shared tests + Android + Desktop
    runs-on: ubuntu-latest
    timeout-minutes: 45
    steps:
      - uses: actions/checkout@v7
      - uses: actions/setup-java@v6
        with:
          distribution: temurin
          java-version: '21'
      - uses: gradle/actions/setup-gradle@v6
      - name: Run shared tests and build targets
        run: ./gradlew --no-daemon :shared:allTests :androidApp:assembleDebug :desktopApp:assemble
      - name: Upload Android debug APK
        uses: actions/upload-artifact@v7
        with:
          name: CopyACGN-Android-debug
          path: androidApp/build/outputs/apk/debug/*.apk
          if-no-files-found: error
          retention-days: 7
''').lstrip()
ci_dir = root / ".github/workflows"
ci_dir.mkdir(parents=True, exist_ok=True)
(ci_dir / "ci.yml").write_text(ci_workflow, encoding="utf-8")

ios_workflow = textwrap.dedent('''
name: iOS Framework Smoke Test

on:
  workflow_dispatch:

permissions:
  contents: read

jobs:
  ios-simulator-framework:
    runs-on: macos-latest
    timeout-minutes: 60
    steps:
      - uses: actions/checkout@v7
      - uses: actions/setup-java@v6
        with:
          distribution: temurin
          java-version: '21'
      - uses: gradle/actions/setup-gradle@v6
      - name: Show Xcode version
        run: xcodebuild -version
      - name: Compile iOS simulator framework
        run: ./gradlew --no-daemon :shared:linkDebugFrameworkIosSimulatorArm64
''').lstrip()
(ci_dir / "ios-smoke.yml").write_text(ios_workflow, encoding="utf-8")

web_workflow = textwrap.dedent('''
name: Web Preview Build (Beta)

on:
  workflow_dispatch:

permissions:
  contents: read

jobs:
  wasm-preview:
    runs-on: ubuntu-latest
    timeout-minutes: 45
    steps:
      - uses: actions/checkout@v7
      - uses: actions/setup-java@v6
        with:
          distribution: temurin
          java-version: '21'
      - uses: gradle/actions/setup-gradle@v6
      - name: Build WebAssembly browser distribution
        run: ./gradlew --no-daemon :webApp:wasmJsBrowserDevelopmentExecutableDistribution
      - name: Upload Web preview
        uses: actions/upload-artifact@v7
        with:
          name: CopyACGN-Web-Wasm-preview
          path: webApp/build/dist/wasmJs/developmentExecutable/
          if-no-files-found: warn
          retention-days: 7
''').lstrip()
(ci_dir / "web-preview.yml").write_text(web_workflow, encoding="utf-8")

# The checkout of the upstream template is a build input, not project source.
import shutil
shutil.rmtree(template)

required = [
    "settings.gradle.kts", "gradlew", "gradle/libs.versions.toml",
    "shared/build.gradle.kts", "androidApp/build.gradle.kts",
    "desktopApp/build.gradle.kts", "webApp/build.gradle.kts",
    "iosApp/iosApp.xcodeproj/project.pbxproj",
    "shared/src/commonMain/kotlin/com/copyacgn/App.kt",
    ".github/workflows/ci.yml", ".github/workflows/ios-smoke.yml",
    ".github/workflows/web-preview.yml",
    "licenses/KMP-App-Template-APACHE-2.0.txt",
    "androidApp/src/main/kotlin/com/copyacgn/MainActivity.kt",
    "androidApp/src/main/AndroidManifest.xml",
    "desktopApp/src/main/kotlin/com/copyacgn/main.kt",
    "webApp/src/webMain/kotlin/com/copyacgn/main.kt",
    "webApp/src/webMain/resources/index.html",
    "webApp/src/webMain/resources/styles.css",
    "iosApp/iosApp/iOSApp.swift",
]
missing = [name for name in required if not (root / name).is_file()]
if missing:
    raise SystemExit("Generated scaffold is incomplete: " + ", ".join(missing))

for path in (root / "shared/build.gradle.kts", root / "androidApp/build.gradle.kts"):
    content = path.read_text(encoding="utf-8")
    if "minorApiLevel = 0" not in content:
        raise SystemExit(f"Android API 37.0 compile SDK was not configured in {path}.")
shared_build_final = (root / "shared/build.gradle.kts").read_text(encoding="utf-8")
if "androidLibrary {" in shared_build_final:
    raise SystemExit("Deprecated androidLibrary DSL remains in shared/build.gradle.kts.")
if "js {\n        browser()\n        binaries.executable()\n    }" not in shared_build_final:
    raise SystemExit("Kotlin/JS browser target is missing binaries.executable().")

for forbidden in ("KoinKt", "initKoin", "MuseumApp", "MuseumObject", "Met Museum", "MET API", "corsNotice"):
    matches = []
    for candidate in root.rglob("*"):
        # The generator contains the forbidden markers as scan rules itself.
        # Exclude this script so the audit checks generated project files,
        # not the detector definitions embedded in the generator.
        if (
            candidate.resolve() == Path(__file__).resolve()
            or ".git" in candidate.parts
            or ".github" in candidate.parts
            or not candidate.is_file()
        ):
            continue
        try:
            content = candidate.read_text(encoding="utf-8")
        except (UnicodeDecodeError, OSError):
            continue
        if forbidden in content:
            matches.append(candidate.relative_to(root).as_posix())
    if matches:
        raise SystemExit(f"Template demo reference '{forbidden}' remains in: {matches}")

print("Generated CopyACGN project from pinned Kotlin/KMP-App-Template revision.")
print("Pinned toolchain: Kotlin 2.5.0, Compose Multiplatform 1.13.0, AGP 9.4.1, Gradle 9.8.1, JDK 21, Ktor 3.6.2.")
print("Generated modules: androidApp, shared, iosApp, desktopApp, webApp.")
