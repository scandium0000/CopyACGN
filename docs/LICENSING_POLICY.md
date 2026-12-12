<!-- Modified by CopyACGN V1-A (2026-12-09): record the Media3 Apache-2.0 dependency policy. -->
# Licensing policy

## Project license

Original source code and documentation authored for this project are released under the Apache License, Version 2.0 (`Apache-2.0`). The full text is in the repository-root `LICENSE` file.

Apache-2.0 is selected because it is permissive, includes an express patent license, and sets clear redistribution and modification-notice conditions. See the Apache Software Foundation's official license text and guidance:

- https://www.apache.org/licenses/LICENSE-2.0.txt
- https://www.apache.org/legal/apply-license

## Third-party code

This repository may include or adapt files originally licensed under other terms. Those files retain their original copyright and license notices. The project-level Apache-2.0 license does not erase third-party terms.

For Copycopy-derived material, preserve the upstream MIT notice and include `licenses/Copycopy-MIT.txt` in distributions containing such material. Track every reused file in `THIRD_PARTY_NOTICES.md`.

## File headers

New original source files should use the Apache-2.0 SPDX identifier in their headers where practical:

`SPDX-License-Identifier: Apache-2.0`

Do not add that identifier to a copied MIT file as a replacement for its original license. If a file contains substantial material under multiple licenses, document the exact provenance and seek a file-level licensing review before distribution.

## Contributions

Contributions to original project files are accepted under Apache-2.0 unless a contribution is expressly identified and agreed as differently licensed. Contributors retain copyright in their own work.

## V1-A Android playback dependency

- AndroidX Media3 `1.11.1` is used through `androidx.media3:media3-exoplayer`, `androidx.media3:media3-exoplayer-hls`, `androidx.media3:media3-ui`, `androidx.media3:media3-transformer`, and `androidx.media3:media3-effect`. The upstream project is distributed under Apache License 2.0.
- No LGPL/GPL media framework or decoder extension is introduced by V1-A. Do not replace or supplement this dependency with a differently licensed media runtime without a separate licensing decision and explicit approval.
- Keep the exact dependency versions pinned and update `THIRD_PARTY_NOTICES.md` when they change. Before releasing binaries, inspect the complete resolved runtime dependency graph and include all required third-party license/NOTICE texts.
- The root Apache-2.0 license applies to original CopyACGN material; third-party components remain under their own license terms. Apache-2.0 software licensing does not grant rights to video works or clear every media codec/container patent.
