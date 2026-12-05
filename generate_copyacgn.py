
#!/usr/bin/env python3
"""
CopyACGN A1 KMP scaffold generator entrypoint.

This script downloads a pinned, known generator revision, executes it,
and applies the JS/Wasm executable target fix required by the current
Kotlin Multiplatform template.

Run from the repository root:

    python3 generate_copyacgn.py
"""

from __future__ import annotations

import re
import sys
import urllib.request
from pathlib import Path


ROOT = Path(__file__).resolve().parent

PINNED_GENERATOR_URL = (
    "https://raw.githubusercontent.com/"
    "scandium0000/CopyACGN/"
    "5c5366e90a5bc4a8afff3cb4ec1f1ab3c778a14e/"
    "generate_copyacgn.py"
)

GENERATOR_TIMEOUT_SECONDS = 60


def fail(message: str) -> None:
    raise SystemExit(f"[CopyACGN A1] ERROR: {message}")


def log(message: str) -> None:
    print(f"[CopyACGN A1] {message}", flush=True)


def download_pinned_generator() -> str:
    """Download the original generator from a fixed Git commit."""

    log("Downloading pinned A1 generator...")

    request = urllib.request.Request(
        PINNED_GENERATOR_URL,
        headers={
            "User-Agent": "CopyACGN-A1-Generator/1.0",
        },
    )

    try:
        with urllib.request.urlopen(
            request,
            timeout=GENERATOR_TIMEOUT_SECONDS,
        ) as response:
            if response.status != 200:
                fail(
                    "Pinned generator download returned "
                    f"HTTP {response.status}."
                )

            source = response.read().decode("utf-8")

    except Exception as exc:
        fail(f"Unable to download pinned generator: {exc}")

    if not source.strip():
        fail("Downloaded generator is empty.")

    required_markers = (
        "Pinned Kotlin template checkout is missing.",
        "shared_build.write_text(shared_build_text, encoding=\"utf-8\")",
        "Deprecated androidLibrary DSL remains",
    )

    for marker in required_markers:
        if marker not in source:
            fail(
                "Downloaded generator does not match the expected "
                f"pinned source. Missing marker: {marker!r}"
            )

    log("Pinned generator downloaded and checked.")

    return source


def execute_original_generator(source: str) -> None:
    """Execute the original generator in the repository root."""

    log("Compiling original generator...")

    try:
        code = compile(
            source,
            str(ROOT / "generate_copyacgn.py"),
            "exec",
        )
    except SyntaxError as exc:
        fail(f"Original generator contains invalid Python: {exc}")

    log("Running original A1 generator...")

    namespace = {
        "__name__": "__main__",
        "__file__": str(ROOT / "generate_copyacgn.py"),
        "__package__": None,
        "__cached__": None,
    }

    try:
        exec(code, namespace, namespace)
    except SystemExit:
        raise
    except Exception as exc:
        fail(f"Original generator failed: {exc}")

    log("Original scaffold generation completed.")


def add_executable_to_target(
    build_text: str,
    target_name: str,
) -> str:
    """
    Add binaries.executable() to exactly one browser target.

    The target must contain browser(). Existing executable declarations
    are preserved without duplication.
    """

    pattern = re.compile(
        rf"(?m)^([ \t]*){re.escape(target_name)}[ \t]*\{{"
        rf"[ \t]*\n"
        rf"(?:(?!^[ \t]*\}}).*\n)*?"
        rf"^[ \t]*\}}",
    )

    matches = list(pattern.finditer(build_text))

    if len(matches) != 1:
        fail(
            f"Expected exactly one {target_name} target, "
            f"found {len(matches)}."
        )

    match = matches[0]
    block = match.group(0)

    if "browser()" not in block:
        fail(
            f"The {target_name} target does not contain browser(). "
            "Refusing to modify an unexpected Gradle configuration."
        )

    if "binaries.executable()" in block:
        log(f"{target_name}: executable declaration already exists.")
        return build_text

    browser_pattern = re.compile(
        r"(?m)^([ \t]*)browser\(\)[ \t]*$"
    )

    browser_matches = list(browser_pattern.finditer(block))

    if len(browser_matches) != 1:
        fail(
            f"Expected exactly one browser() call inside "
            f"{target_name}, found {len(browser_matches)}."
        )

    browser_match = browser_matches[0]

    indent = browser_match.group(1)

    insertion = (
        browser_match.group(0)
        + "\n"
        + indent
        + "binaries.executable()"
    )

    patched_block = (
        block[:browser_match.start()]
        + insertion
        + block[browser_match.end():]
    )

    return (
        build_text[:match.start()]
        + patched_block
        + build_text[match.end():]
    )


def patch_shared_build_gradle() -> None:
    """Patch and validate JS/Wasm executable declarations."""

    build_file = ROOT / "shared" / "build.gradle.kts"

    if not build_file.is_file():
        fail(
            "Generated shared/build.gradle.kts was not found. "
            "The original generator may not have completed."
        )

    log("Patching shared/build.gradle.kts...")

    try:
        build_text = build_file.read_text(encoding="utf-8")
    except OSError as exc:
        fail(f"Unable to read shared build file: {exc}")

    if "androidLibrary {" in build_text:
        fail(
            "Deprecated androidLibrary DSL remains in "
            "shared/build.gradle.kts."
        )

    build_text = add_executable_to_target(
        build_text,
        "js",
    )

    build_text = add_executable_to_target(
        build_text,
        "wasmJs",
    )

    try:
        build_file.write_text(
            build_text,
            encoding="utf-8",
        )
    except OSError as exc:
        fail(f"Unable to write shared build file: {exc}")

    log("JS/Wasm executable declarations written.")

    validate_shared_build_gradle()


def validate_shared_build_gradle() -> None:
    """Verify the generated Gradle configuration."""

    build_file = ROOT / "shared" / "build.gradle.kts"

    if not build_file.is_file():
        fail("shared/build.gradle.kts disappeared after patching.")

    build_text = build_file.read_text(encoding="utf-8")

    if "androidLibrary {" in build_text:
        fail("Deprecated androidLibrary DSL remains.")

    for target_name in ("js", "wasmJs"):
        pattern = re.compile(
            rf"(?m)^[ \t]*{re.escape(target_name)}[ \t]*\{{"
            rf"[ \t]*\n"
            rf"(?:(?!^[ \t]*\}}).*\n)*?"
            rf"^[ \t]*\}}"
        )

        matches = list(pattern.finditer(build_text))

        if len(matches) != 1:
            fail(
                f"Validation failed: expected exactly one "
                f"{target_name} target."
            )

        block = matches[0].group(0)

        if "browser()" not in block:
            fail(
                f"Validation failed: {target_name} "
                "does not contain browser()."
            )

        if "binaries.executable()" not in block:
            fail(
                f"Validation failed: {target_name} "
                "does not contain binaries.executable()."
            )

    log("Gradle configuration validation passed.")


def main() -> None:
    if ROOT != Path.cwd().resolve():
        log(f"Repository root: {ROOT}")

    template_dir = ROOT / ".kmp-template"

    if not template_dir.is_dir():
        fail(
            "Pinned Kotlin template checkout is missing. "
            "Expected .kmp-template in the repository root."
        )

    log("Kotlin template checkout found.")

    source = download_pinned_generator()

    execute_original_generator(source)

    patch_shared_build_gradle()

    log("A1 scaffold generation and configuration patch completed.")


if __name__ == "__main__":
    main()
