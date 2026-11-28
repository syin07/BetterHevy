# Status

(Write DONE here, or a blocker for the owner, when a stopping condition is met.)

## Current milestone

M0: Skeleton (lead alone). Not started. Orchestration setup is committed; no app code exists yet.

## In flight
| Issue | Branch | Worker | State |
| --- | --- | --- | --- |

## Next up

- Set up the Linear project "BetterHevy" with milestones M0 to M6 (detailed issues for M0, one coarse issue per checklist line for M1 to M6).
- M0 scaffold: Gradle build, Room schema and migration test harness, four-tab shell, thin end-to-end path, debug APK.

Machine state checked on 2026-11-28 (Apple silicon Mac, Homebrew present):

- JDK 17 is not installed (only 11 and 25). Install it without a password prompt, for example the Homebrew `openjdk@17` formula; the `temurin@17` cask runs a system installer that asks for the owner's password.
- No Android SDK is installed and `ANDROID_HOME` is unset. Install the command-line tools, platform, build tools, emulator and an arm64 system image into a user-writable location.
- Git remote `origin` exists (GitHub) and `gh` is signed in, so pushing is possible.

## Blockers

None.

## Decisions and assumptions since last entry

None yet.

## How to run, test and build

To be filled in during M0 (mirrors the Commands table in `CLAUDE.md`).
