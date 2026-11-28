# 0003: Every database commit is synced to disk

Date: 2026-11-28

## Context

PRD 2.3: every typed value is written immediately, and an in-progress workout survives the battery dying. Room's default journal mode is the write-ahead log, where Android sets `synchronous = NORMAL`: a commit returns before it is flushed, so the last few commits can be lost if power is cut. Android re-applies that setting on each pooled connection, so a `PRAGMA synchronous = FULL` issued from a Room callback did not stick (verified on the emulator: it still read back 1).

## Decision

Open the database with `JournalMode.TRUNCATE`. In that mode Android uses `synchronous = FULL`, so each commit is on disk before the write returns. `AppInstallTest.theDatabaseSyncsEveryCommitToDisk` checks both settings on the real database.

The cost is slower commits (two syncs each, a few milliseconds) and no reads during a write. Writes come from one person typing and run off the main thread on the `WriteQueue`, so this is not noticeable. M4's performance test with 500 workouts and 20,000 sets confirms it or reopens this decision.

## Alternatives rejected

- **Keep the write-ahead log with NORMAL.** Faster, and safe against app kills, but not against sudden power loss.
- **Bundled SQLite driver with a custom setting.** Adds a native library, and Room's driver path also hard-codes NORMAL for the write-ahead log.
