# 0010: Skip-day reminder is decided once at the 20:00 alarm; routine editor choices

## Context

PRD 4.8 asks for one notification at 20:00 local time on a day with no finished workout and none in progress, with an exact text, switchable in Settings. It does not say what happens when the phone is off at 20:00, or when the day changes after 20:00 (a workout discarded at 20:30, the switch turned on at 21:00). PRD 4.2 leaves the routine editor's details open.

## Decision

Skip-day reminder:

- The decision is taken once per calendar day, when the 20:00 alarm fires, and never as a catch-up. If the phone is off at 20:00, that day gets no reminder. Opening the app, a restart, an app update, and a clock or time-zone change only schedule the next alarm.
- The first check at or after 20:00 marks the day as evaluated (`skip_day_last_evaluated`), whatever it decides. Nothing later that evening can post for the same day.
- The alarm is exact (`USE_EXACT_ALARM`, or `SCHEDULE_EXACT_ALARM` up to Android 12L), with an inexact fallback when exact alarms are not allowed. Each firing schedules the next day's alarm before it runs the check.
- The notification's title is the PRD sentence and it has no body text. Tapping it opens Home.
- The check writes its two date keys directly, not through the write queue: they are the system's own bookkeeping, not user writes.
- A backup must not carry the two date keys to another phone (only the on/off switch travels).

Routine editor:

- A new exercise in a routine starts with 3 sets; the count goes from 1 to 20.
- The editor is a full-screen route (`routines/edit/{id}`, id -1 for a new routine) with its own exercise picker route (`routines/pick`); the picked exercise comes back through the editor entry's saved state. The draft survives rotation and process death.
- Leaving with unsaved changes asks before discarding.
- A routine is started from its sheet on Home. Start is disabled while another workout is in progress.

## Alternatives rejected

- Catch-up when the app is opened after 20:00: this posted at 21:00 for a workout discarded at 20:30 and right after a fresh install at night, which reads as nagging rather than a once-a-day nudge (review BLOCK on SAN-171).
- WorkManager for the daily check: a new dependency, and its timing is not exact.
- A repeating alarm: repeating alarms are inexact on current Android.
