from pathlib import Path

content = r"""#!/usr/bin/env python3
# CopyACGN A1 scaffold generator — Kotlin/JS and Kotlin/Wasm executable fix.
# Downloads an immutable, previously reviewed generator revision, applies
# the JS/Wasm fixes and validations, then runs the complete generator.

from pathlib import Path
from urllib.request import Request, urlopen

BASE_URL = (
    "https://raw.githubusercontent.com/scandium0000/CopyACGN/"
    "5c5366e90a5bc4a8afff3cb4ec1f1ab3c778a14e/generate_copyacgn.py"
)


def fetch_pinned_generator() -> str:
    request = Request(BASE_URL, headers={"User-Agent": "CopyACGN-A1-Generator/1.0"})
    try:
        with urlopen(request, timeout=30) as response:
            source = response.read().decode("utf-8")
    except Exception as exc:
        raise SystemExit(
            "Could not download the pinned CopyACGN A1 generator source "
            f"from GitHub: {exc}"
        ) from exc
    if "Pinned Kotlin template checkout is missing." not in source:
        raise SystemExit("Downloaded generator source failed its identity check.")
    return source


def patch_generator(source: str) -> str:
    original_write = (
        'shared_build.write_text(shared_build_text, encoding="utf-8")\n\n'
        'app_build = root / "androidApp/build.gradle.kts"'
    )
    patched_write = r'''# Compose UI tests for Kotlin/JS require an executable browser bundle.
js_target = "    js {\n        browser()\n    }"
js_target_fixed = (
    "    js {\n"
    "        browser()\n"
    "        binaries.executable()\n"
    "    }"
)
if shared_build_text.count(js_target) != 1:
    raise SystemExit("Expected exactly one Kotlin/JS browser target.")
shared_build_text = shared_build_text.replace(js_target, js_target_fixed, 1)

# Compose UI tests for Kotlin/Wasm also require an executable browser bundle.
wasm_target = (
    "    @OptIn(ExperimentalWasmDsl::class)\n"
    "    wasmJs {\n"
    "        browser()\n"
    "    }"
)
wasm_target_fixed = (
    "    @OptIn(ExperimentalWasmDsl::class)\n"
    "    wasmJs {\n"
    "        browser()\n"
    "        binaries.executable()\n"
    "    }"
)
if shared_build_text.count(wasm_target) != 1:
    raise SystemExit("Expected exactly one Kotlin/Wasm browser target.")
shared_build_text = shared_build_text.replace(wasm_target, wasm_target_fixed, 1)

shared_build.write_text(shared_build_text, encoding="utf-8")

app_build = root / "androidApp/build.gradle.kts"'''
    if source.count(original_write) != 1:
        raise SystemExit("Could not safely locate the shared Gradle write point.")
    source = source.replace(original_write, patched_write, 1)

    original_validation = (
        'if "androidLibrary {" in (root / "shared/build.gradle.kts").read_text(encoding="utf-8"):\n'
        '    raise SystemExit("Deprecated androidLibrary DSL remains in shared/build.gradle.kts.")\n\n'
        'for forbidden in'
    )
    patched_validation = r'''shared_build_final = (root / "shared/build.gradle.kts").read_text(encoding="utf-8")
if "androidLibrary {" in shared_build_final:
    raise SystemExit("Deprecated androidLibrary DSL remains in shared/build.gradle.kts.")

if "js {\n        browser()\n        binaries.executable()\n    }" not in shared_build_final:
    raise SystemExit("Kotlin/JS browser target is missing binaries.executable().")

if (
    "@OptIn(ExperimentalWasmDsl::class)\n"
    "    wasmJs {\n"
    "        browser()\n"
    "        binaries.executable()\n"
    "    }"
) not in shared_build_final:
    raise SystemExit("Kotlin/Wasm browser target is missing binaries.executable().")

for forbidden in'''
    if source.count(original_validation) != 1:
        raise SystemExit("Could not safely locate the final validation block.")
    return source.replace(original_validation, patched_validation, 1)


def main() -> None:
    source = patch_generator(fetch_pinned_generator())
    generator_path = Path(__file__).resolve()
    namespace = {"__name__": "__main__", "__file__": str(generator_path)}
    exec(compile(source, str(generator_path), "exec"), namespace)


if __name__ == "__main__":
    main()
"""

path = Path("/mnt/data/CopyACGN_A1_generator_fixed.py")
path.write_text(content, encoding="utf-8")
compile(content, str(path), "exec")
print(f"Created and syntax-checked: {path} ({path.stat().st_size} bytes)")
