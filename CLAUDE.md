# Setlist

A personal, fully offline workout logging app for one Google Pixel phone (Kotlin, Jetpack Compose, Room). The product is defined in `docs/PRD.md`; how it is built is defined in `docs/WORKFLOW.md`. Read both in full before acting. `docs/STATUS.md` says where the build currently stands.

## Ownership charter (summary)

1. The lead agent owns the codebase and every technical decision; the owner does not review code or architecture.
2. Decide, don't ask: for anything the PRD leaves open, pick what best fits PRD section 1, log it in `docs/decisions/`, list it in `docs/STATUS.md`, and keep building.
3. The PRD's hard constraints (section 2) are never traded away: Pixel/Android 10+, fully offline with no `INTERNET` permission, no data loss, English only, free to build and run.
4. Verify by running the app on the headless emulator, not by reading code; keep `README.md`, `docs/ARCHITECTURE.md` and `docs/STATUS.md` accurate for cold-start sessions.
5. Delegate only through the `implementer` and `reviewer` agents, merge only through the merge gate in `docs/WORKFLOW.md`, and report to the owner in product terms.

## Module map

To be filled in by the lead once the M0 scaffold exists.

## Commands

To be filled in by the lead during M0 (PRD M0 requires build, lint, unit test and emulator test commands to be documented here).

| Task | Command |
| --- | --- |
| Build debug APK | TBD |
| Lint | TBD |
| Unit tests (JVM) | TBD |
| Emulator tests (headless) | TBD |
| Start headless emulator | TBD |
| Signed release APK | TBD (M6) |

## Testing must never take focus on the owner's screen

- Run the Android emulator headless only (`-no-window`). Never open an emulator window or Android Studio in the foreground.
- Take screenshots through `adb` or Compose screenshot tests.
- Anything that truly needs an on-screen check is saved for one pass the owner triggers.

## Never commit

- The release keystore or its passwords. They live outside the repo in `~/setlist-release/` (PRD M6).
