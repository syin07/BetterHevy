# Setlist

A personal workout logging app for one Google Pixel phone. It works fully offline: no account, no server, no internet permission. Sets are saved the moment they are typed.

- What it does and why: [`docs/PRD.md`](docs/PRD.md)
- How it is built: [`docs/WORKFLOW.md`](docs/WORKFLOW.md) and [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md)
- Where the build stands: [`docs/STATUS.md`](docs/STATUS.md)

## Get the app onto the phone

You need this Mac (it already has everything installed) and the Pixel. No programming is involved: you run one command, then move one file to the phone.

### 1. Build the app file

Open the Terminal app, go to this folder and run the release command:

```sh
cd ~/projects/BetterHevy
scripts/release.sh
```

After a few minutes it prints `release: OK` and the location of the app file:

```
~/setlist-release/Setlist-1.0.0.apk
```

The first time you run it, it also creates the app's signing key in `~/setlist-release/` (`setlist.jks` and `keystore.properties`). **Copy the whole `~/setlist-release/` folder to a safe place** (an external drive or a password manager). Every future version must be signed with this same key. Without it a new version cannot replace the installed app, and the only way to move the data is Export backup, uninstall, install, Import backup.

### 2a. Install by sending the file to the phone

1. Send `Setlist-1.0.0.apk` to the phone any way you like: AirDrop does not work with Android, so use Google Drive, an email to yourself, or a USB cable and the Files app.
2. On the Pixel, open the file (from Drive, the email, or the Files app under Downloads).
3. Android asks whether this app (Drive, Gmail or Files) may install unknown apps. Tap **Settings**, switch on **Allow from this source**, and go back.
4. Tap **Install**. If Play Protect asks, choose **Install anyway**: it only says so because the app does not come from the Play Store.
5. Open **Setlist** from the app list.

### 2b. Install with a USB cable

1. On the Pixel: Settings, About phone, tap **Build number** seven times. Then Settings, System, Developer options, switch on **USB debugging**.
2. Connect the phone to the Mac with a USB cable and tap **Allow** on the phone when it asks about USB debugging.
3. In Terminal:

```sh
~/Library/Android/sdk/platform-tools/adb install -r ~/setlist-release/Setlist-1.0.0.apk
```

It prints `Success`. Open **Setlist** from the app list.

### Updating later

Run `scripts/release.sh` again and install the new file the same way, over the app that is already on the phone. Do not uninstall first: uninstalling deletes the workouts. Installing over the old version keeps everything.

Before any update, and every now and then anyway, make a backup on the phone: Setlist, Settings, **Export backup**. It saves everything to one file that **Import backup** can restore, on this phone or a new one.

### First start

- When you start your first workout, Android asks whether Setlist may send notifications. Allow it: the running-workout notification, the rest timer and the evening reminder need it.
- Units (kg or lb, km or mi), the default rest time and the switches for celebrations and the evening reminder are in Settings.

## For developers

Requirements on the Mac: JDK 17 from Homebrew (`brew install openjdk@17`) and the Android SDK in `~/Library/Android/sdk`. `./gw` is `./gradlew` with both set.

| Task | Command |
| --- | --- |
| Debug build | `./gw :app:assembleDebug` |
| Every check (compile, unit tests, lint, no-internet check, tests on a headless emulator) | `scripts/check.sh` |
| Signed release build | `scripts/release.sh` |
| Check that an update keeps the data | `scripts/verify-upgrade.py` |
| Check that typed values survive the app being killed | `scripts/verify-force-stop.py` |

The emulator used by the tests has no window; nothing appears on screen. More commands are in [`CLAUDE.md`](CLAUDE.md).
