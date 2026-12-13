# Preparing a release

Initialize Git submodules before building with `git submodule update --init --recursive`.

1. Add reviewed English release notes without emoji at `docs/releases/<tag>.md`.
2. Merge the release changes into `main`. Build produces a debug ARM64 artifact on every branch.
3. Create a draft GitHub release targeting the exact `main` commit, then push its
   CalVer tag (`YY.MM.DD`). Release runs Tests, builds one signed ARM64 APK, and uploads
   it and its SHA-256 checksum to the draft with the matching notes. Missing notes fail the release step.
4. Review the draft notes and verify the release build and APK assets before
   publishing. Tag workflows leave releases as drafts; publication is explicit.

Do not publish a draft whose build failed or whose release assets are incomplete.
