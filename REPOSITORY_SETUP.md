# GitHub repository setup

1. Create a new **empty** GitHub repository under the intended owner/account.
2. Choose the final repository name and visibility (private during early development is fine; Apache-2.0 still remains the project license).
3. Do not ask GitHub to add a README, `.gitignore`, or license during creation; those files are already in this bootstrap package.
4. Extract this archive and push its contents to the new repository's default branch.
5. Before enabling code reuse, inspect and pin the exact Copycopy source commit and add file-level provenance records.
6. Before the first A1 code commit, re-check the proposed toolchain versions and run the first Gradle build; the A0 version table is a proposed baseline, not a successful-build claim.

The connected GitHub integration used for this review currently exposes repository read and existing-repository file/branch operations, but not a create-repository action. Remote repository creation must therefore be performed in GitHub's New repository flow.
