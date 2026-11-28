# 0001: Stack and project structure

Date: 2026-11-28

## Context

The PRD recommends Kotlin, Jetpack Compose, Material 3, Room, coroutines, manual dependency injection and Gradle with a version catalog on JDK 17. The lead has to fix versions, module layout and the permanent application id before any worker starts.

## Decision

- Follow the PRD's recommended stack unchanged.
- Two Gradle modules:
  - `:core` is pure Kotlin (no Android). It holds everything that can be tested on the JVM in seconds: field types, units, parsing and formatting, and later auto-calculation, metrics, personal records and the streak.
  - `:app` is the Android app. Inside it, packages act as modules: `data` (Room and repositories), `ui.<feature>` (one package per screen), `platform` (notifications, alarms, receivers). The root package (`SetlistApp`, `AppContainer`, `MainActivity`, navigation in `ui/SetlistRoot.kt`) is the lead's.
- Application id and namespace: `app.setlist`. It is permanent; changing it would stop updates installing over the existing app.
- Versions current on 2026-11-28: Gradle 9.9.3, Android Gradle Plugin 9.5.3 (with its built-in Kotlin support), Kotlin 2.4.21, KSP 2.3.14, Compose BOM 2026.11.01, Room 2.8.5, Navigation Compose 2.10.2. `minSdk` 29, `targetSdk` 37 (Android 17, the current stable release), `compileSdk` 37.2 (the Compose libraries require at least 37.1).
- `./gw` wraps `./gradlew` and sets `JAVA_HOME` (Homebrew `openjdk@17`) and `ANDROID_HOME` (`~/Library/Android/sdk`), so no shell profile or `local.properties` is needed, including in fresh git worktrees.
- Icons are vector drawables in `res/drawable` with Material icon paths, instead of the `material-icons` library.
- UI text is written inline in Kotlin, not in string resources. The app is English only (PRD 2.4).
- No static analysis beyond Android Lint and the Kotlin compiler.

## Alternatives rejected

- **One Gradle module.** Simpler, but logic tests would need the Android toolchain and workers could not run them quickly.
- **More modules (`:data`, one per feature).** More build wiring than a one-person app needs; packages give the same ownership boundaries.
- **Hilt or Koin.** The PRD asks for manual injection unless needed. One container class is enough.
- **Navigation 3.** Newer; `navigation-compose` 2.x is the boring, well-documented choice.
