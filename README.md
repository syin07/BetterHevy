# Setlist

A personal workout logging app for one Google Pixel phone. It works fully offline: no account, no server, no internet permission. Sets are saved the moment they are typed.

- What it does and why: [`docs/PRD.md`](docs/PRD.md)
- How it is built: [`docs/WORKFLOW.md`](docs/WORKFLOW.md) and [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md)
- Where the build stands: [`docs/STATUS.md`](docs/STATUS.md)

## What works today

Start a workout from Home, add an exercise, type weight and reps, tick the set, finish, and see the workout in History. The workout and its timer survive the app being closed. The rest of the product is being built milestone by milestone; see `docs/STATUS.md`.

## Build it

Requirements on the Mac (already installed on the owner's machine): JDK 17 from Homebrew (`brew install openjdk@17`) and the Android SDK in `~/Library/Android/sdk`.

```sh
./gw :app:assembleDebug
```

The app file is written to `app/build/outputs/apk/debug/app-debug.apk`.

Installing on a phone, and the signed release build, are described here once milestone M6 is done.

## Test it

```sh
scripts/check.sh
```

This compiles the app, runs the unit tests and lint, and runs the on-device tests on an Android emulator that has no window (nothing appears on screen).
