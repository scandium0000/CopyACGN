# Contributing

## Licensing of contributions

Unless a contribution is explicitly marked otherwise and the maintainers agree in writing, new original contributions to this repository are submitted under the Apache License, Version 2.0, consistent with the repository's `LICENSE`.

Contributors retain copyright in their original contributions. By submitting a contribution, you confirm that you have the right to submit it under Apache-2.0.

Do not submit code copied from another project without recording its source, exact revision, and applicable license in `THIRD_PARTY_NOTICES.md`. Preserve all required copyright, license, patent, and attribution notices. Do not remove or overwrite MIT notices from Copycopy-derived files.

## Engineering expectations

- Keep platform SDK dependencies out of `commonMain` and the domain layer.
- Add regression tests for bug fixes.
- Add migration tests for database schema changes.
- Document provider permission and terms review before enabling production content providers.
- State which platforms were built and tested in each pull request.
