# 0013: Choices in the workout screen, the summary and the rest timer

## Context

PRD 4.3, 4.5 and 4.8 leave details open. These were decided while building and reviewing SAN-186 (workout screen fields), SAN-170 (summary) and SAN-187 (rest timer).

## Decision

Workout screen:

- Cell text size is chosen from the space actually available, by measuring the widest value and header for three sizes (16, 14 and 12 sp for values) and taking the largest that fits with a little slack. On a Pixel 6 width: up to four columns use 16 sp at 100% font scale; five columns use 14 sp; at 130% four and five columns use 12 sp. Headers are two lines (name over unit). The set-number column is 28 dp and the done checkbox 48 dp.
- A note field is filled once, from the first snapshot that includes every write made before the field appeared, and never follows the stored note afterwards, so an older stored note cannot replace newer typed text. Notes are capped at 2,000 characters.
- A placeholder that stands for a value calculated last time is shown greyed and upright; italics are only for a calculated value in today's row.
- A row with no value and no placeholder cannot be ticked; its checkbox says "enter a value first".
- Drag reorder: a second finger on another handle is ignored; a tap on a handle changes nothing.

Summary (PRD 4.8):

- The summary replaces the workout screen after Finish. Done and Back go to Home.
- It may still be on screen when he leaves the app on it and returns, or when the system restores the app; it is never shown again on a fresh start.
- Totals: completed sets only; volume is weight times reps; distance counts only for exercises that show a Distance column. Thousands are grouped ("12,345.5 kg"). A best-speed record reads as pace for Pace-only exercises.

Rest timer (PRD 4.3):

- The countdown is stored as an end time (`rest_ends_at`, `rest_total_seconds`), so it is right after the app is killed. The two keys are phone-specific and never travel in a backup.
- In the foreground the screen's own ticker ends the rest; in the background an exact alarm does (inexact when exact alarms are not allowed). Whichever comes first clears the stored countdown, so the end is signalled once.
- The vibration uses alarm usage, because Android ignores ordinary vibrations from an app that is not in the foreground. The "Rest over" notification is silent, so the phone does not buzz twice. It is posted only when no activity of the app is resumed, and removed when the app returns, when a new rest starts and when the workout ends.
- An alarm that arrives more than 30 seconds late ends the rest silently. A rest that ended while the app was dead is simply gone.
- −15 s reaching zero ends the rest as if it had run out. Remaining time is capped at 59:59.
- Changing an exercise's rest time does not change a countdown that is already running. The countdown follows the wall clock.
- The per-exercise setting is in the exercise card's menu: Default, Off, or 0:15 to 10:00 in 15-second steps.

## Alternatives rejected

- A fixed small text size for wide exercises: needlessly small at normal font scale.
- Letting the high-importance notification channel do the vibrating: no vibration without the notification permission, which the PRD allows him to decline.
- A foreground service for the countdown: decision 0007 already rules it out; an exact alarm does the job.
