# 0011: Release build: one key outside the repo, no code shrinking, version code from the commit count

## Context

PRD M6 asks for a signed release APK built with one command, a key kept in `~/setlist-release/`, updates that install over the previous version with data intact, and an automated check that the merged manifest has no `INTERNET` permission.

## Decision

- `scripts/release.sh` is the one command. It creates the key on first use (`scripts/make-keystore.sh`: RSA 4096, valid 100 years, random 32-character password, files readable by the owner only), runs the manifest check, builds `:app:assembleRelease`, verifies the signature with `apksigner`, checks the APK's permissions with `aapt2`, and copies the result to `~/setlist-release/Setlist-<version>.apk`.
- `app/build.gradle.kts` reads `~/setlist-release/keystore.properties` (or `SETLIST_RELEASE_DIR`). Without the key, debug builds and tests work as before and `packageRelease` fails with a message that names `scripts/make-keystore.sh`. The key is never created anew when only one of its two files is present.
- The version code is the number of commits (`git rev-list --count HEAD`), passed as `-Psetlist.versionCode`. It only grows, so a newer build always installs over an older one with no number to maintain by hand. The version name is set in `app/build.gradle.kts`.
- No R8 shrinking or obfuscation. The APK is about 28 MB instead of a few; in exchange the release build is the same code the tests ran against, with no keep-rule risks for Room, Compose or the JSON backup.
- `scripts/check-manifest.sh` builds the merged manifests of the debug and release variants and fails if either contains a `uses-permission` element for `android.permission.INTERNET`. It is part of `scripts/check.sh`. `AppInstallTest` checks the installed debug app as well, and `scripts/release.sh` checks the release APK itself.
- `scripts/verify-upgrade.py` builds the release APK as version codes 1 and 2, installs 2 over 1 on the lead emulator, and checks that a finished workout, a routine and a workout in progress with typed values are intact.
- Android's own cloud backup stays as configured since M0 (the database is included); it is a second safety net beside Export backup and needs nothing from the app at run time.

## Alternatives rejected

- Keeping the key or its password in the repo, even encrypted: the PRD forbids it.
- A hand-maintained version code: one more thing for a non-developer to forget; a forgotten bump makes the update fail to install.
- R8: smaller and somewhat faster to start, but it adds a failure mode that only shows in the release build.
