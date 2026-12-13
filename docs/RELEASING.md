# Preparing a release

Initialize Git submodules before building with `git submodule update --init --recursive`.

1. Add reviewed English release notes without emoji at `docs/releases/<tag>.md`.
2. Merge the release changes into `main`. Build Release produces a release-signed `Droidulator.apk` on every branch and uploads the `Droidulator` artifact. Build Debug is manual and uploads `Droidulator-debug.apk` under the same artifact name in its own run.
3. Create a draft GitHub release targeting the exact `main` commit, then push its
   CalVer tag (`YY.MM.DD`). Release runs Tests, calls Build Release, and uploads
   it and its SHA-256 checksum to the draft with the matching notes. Missing notes fail the release step.
4. Review the draft notes and verify the release build and APK assets before
   publishing. Tag workflows leave releases as drafts; publication is explicit.

Do not publish a draft whose build failed or whose release assets are incomplete.
