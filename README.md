My friends wanted a simple workout logging app but they got paywalled by Hevy, so I built a better one with Claude.

# Setlist

A personal workout logging app for one Google Pixel phone. It works fully offline: no account, no server, no internet permission. Sets are saved the moment they are typed.

- What it does and why: [`docs/PRD.md`](docs/PRD.md)
- How it is built: [`docs/WORKFLOW.md`](docs/WORKFLOW.md) and [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md)
- Where the build stands: [`docs/STATUS.md`](docs/STATUS.md)

## What it does

- Log a workout set by set, with each exercise's own columns (weight, reps, distance, duration, speed, pace, incline, RPE). Last time's values are shown greyed and fill in when you tick a set. Distance, duration and speed work each other out.
- A rest timer after each ticked set, with a vibration at zero and a notification when the app is in the background.
- Routines to start from, with every set planned ahead in the exercise's own columns (weight and reps, or distance, time and speed, and so on): tap a routine on Home to see its plan, **Edit** to change it, **Start** to begin. In the routine editor, **Edit columns** on an exercise changes which columns it has (for example adds Speed to a run), without starting a workout first. In the workout the planned values are shown greyed, ahead of last time's, and one tap on a set's checkbox logs it. Repeat on any past workout.
- History by month; every past workout can be opened and corrected.
- Progress: workouts and time per week, and a graph per exercise.
- Personal records with a badge and a bit of confetti, a weekly streak, a summary after each workout, and a reminder at 20:00 on days without one.
- Export everything to one file and import it again, on this phone or a new one.

## Get the app onto the phone

You need this Mac (it already has everything installed) and the Pixel. No programming is involved: you run one command, then move one file to the phone.

### 1. Build the app file

Open the Terminal app, go to this folder and run the release command:

```sh
cd ~/projects/BetterHevy
scripts/release.sh
```

It must be run from the `main` branch with nothing uncommitted. After a few minutes it prints `release: OK` and the location of the app file, for example:

```
Signed app file: /Users/you/setlist-release/Setlist-1.2.170.apk
```

The number at the end grows with every version. Use the file it printed in the steps below.

The first time you run it, it also creates the app's signing key in `~/setlist-release/` (`setlist.jks` and `keystore.properties`). **Copy the whole `~/setlist-release/` folder to a safe place** (an external drive or a password manager). Every future version must be signed with this same key. Without it a new version cannot replace the installed app.

### 2a. Install by sending the file to the phone

1. Upload the app file to Google Drive from the Mac (drive.google.com, New, File upload). Email does not work: Gmail blocks app files.
2. On the Pixel, open the Drive app and tap the file.
3. Android asks whether Drive may install unknown apps. Tap **Settings**, switch on **Allow from this source**, and go back.
4. Tap **Install**. If Play Protect asks, choose **Install anyway**: it only asks because the app does not come from the Play Store.
5. Open **Setlist** from the app list.

### 2b. Install with a USB cable

1. On the Pixel: Settings, About phone, tap **Build number** seven times. Then Settings, System, Developer options, switch on **USB debugging**.
2. Connect the phone to the Mac with a USB cable and tap **Allow** on the phone when it asks about USB debugging.
3. In Terminal:

```sh
~/Library/Android/sdk/platform-tools/adb install -r ~/setlist-release/Setlist-1.2.170.apk
```

Use the file name that `scripts/release.sh` printed. It prints `Success`. Open **Setlist** from the app list.

### Updating later

Run `scripts/release.sh` again and install the new file the same way, over the app that is already on the phone. **Do not uninstall first: uninstalling deletes the workouts.** Installing over the old version keeps everything: workouts, routines and a workout in progress. Versions 1.1 (planned values in routines) and 1.2 (Edit columns in the routine editor) install over the earlier ones this way; routines made in 1.0 keep their exercises and set counts and start with nothing planned, and routines planned in 1.1 keep their planned values.

Before any update, and every now and then anyway, make a backup on the phone: Setlist, Settings, **Export backup**. It saves everything to one file that **Import backup** can restore, on this phone or a new one.

If the phone refuses the update ("App not installed"), still do not uninstall. It means the file was signed with a different key: restore `~/setlist-release/` from your copy and run `scripts/release.sh` again. Only if the key is lost for good: Export backup on the phone first, then uninstall, install the new file, and Import backup (`scripts/make-keystore.sh` prints the steps for making a new key).

### First start

- When you start your first workout, Android (13 and later) asks whether Setlist may send notifications. Allow it: the running-workout notification, the rest timer and the evening reminder need it.
- Units (kg or lb, km or mi), the default rest time and the switches for celebrations and the evening reminder are in Settings.

## For developers

Requirements on the Mac: JDK 17 from Homebrew (`brew install openjdk@17`) and the Android SDK in `~/Library/Android/sdk`. `./gw` is `./gradlew` with both set.

| Task | Command |
| --- | --- |
| Debug build | `./gw :app:assembleDebug` |
| Every check (compile, unit tests, lint, no-internet check, tests on a headless emulator) | `scripts/check.sh` |
| Signed release build | `scripts/release.sh` |
| Check that an update over the released version 1.0 keeps the data | `scripts/verify-upgrade.py` |
| Check that typed values, a routine's planned values and a workout started from it survive the app being killed | `scripts/verify-force-stop.py` |

The emulator used by the tests has no window; nothing appears on screen. More commands are in [`CLAUDE.md`](CLAUDE.md).
