# 0002: Settings live in the database

Date: 2026-11-28

## Context

Settings (units, default rest time, switches) and small pieces of persistent state (rest timer end time, "notification permission was asked") need a home. Export must write "every piece of app data" to one file (PRD 4.9), and Auto Backup should cover the same data.

## Decision

A key-value table, `settings (key TEXT PRIMARY KEY, value TEXT)`, in the Room database, read through `SettingsRepository`. Keys are constants in `SettingsKeys`.

## Alternatives rejected

- **Jetpack DataStore or SharedPreferences.** A second store means a second thing to back up, export, import and keep consistent with the database inside one transaction. It also adds a dependency.
