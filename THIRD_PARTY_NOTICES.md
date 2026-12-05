# Third-party notices and source provenance

## Copycopy (reference project; potential source of selected code reuse)

- Upstream repository: https://github.com/sui1559/Copycopy
- User fork: https://github.com/scandium0000/Copycopy
- Upstream license: MIT License
- Upstream copyright notice: `Copyright (c) 2026 CopyCopy Contributors`
- Full MIT text: `licenses/Copycopy-MIT.txt`

### Important status

Copycopy is currently a design, behavior, and code-reference project. **No Copycopy source files are included in this bootstrap package.** Before migrating any code, record the exact repository, branch, commit SHA, original file path, license, and modifications in this file or a generated software bill of materials.

### Known source branches reviewed

- `scandium0000/Copycopy` `main` at the time of review: `65186b8f3e8218a30e6c57afcfe079495295ad77`
- `scandium0000/Copycopy` `pr/reader-progress-and-pagination`: `84e54726a87aaf892519902d174849569517c1e5`
- Upstream PR #3 (T2S character mapping fix): https://github.com/sui1559/Copycopy/pull/3
- Upstream PR #4 (reading progress and pagination fixes): https://github.com/sui1559/Copycopy/pull/4

### Reuse rules

1. Keep the original MIT copyright and permission notice in every copied or substantially derived source file, and ship the complete MIT text with distributions containing that code.
2. Do not replace an MIT file's provenance with an Apache-only header. The new project can be Apache-2.0 overall while identifiable third-party files remain under their original license.
3. For each migrated file, record source URL, exact commit SHA, original path, destination path, whether it was copied or adapted, and a concise change summary.
4. Do not assume a PR is merged or that its code is present in the upstream default branch. Pin and inspect the exact fork/branch/commit used.
5. Re-audit known defects before reuse; see `docs/COPYCOPY_DEFECT_AUDIT.md`.

## Other dependencies

No third-party runtime dependencies have been selected or bundled in this bootstrap package. Add dependency names, versions, license identifiers, and source URLs here as the build is initialized.
