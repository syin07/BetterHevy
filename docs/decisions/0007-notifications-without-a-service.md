# 0007: Notifications without a foreground service

Date: 2026-11-28

## Context

PRD 4.3 asks for an ongoing notification with the workout name and elapsed time while a workout is active, and for the app to ask for notification permission once, at the first workout start.

## Decision

- The workout notification is a plain ongoing, silent notification on the `workout` channel. The system draws the elapsed time itself (a chronometer counting from the stored start time), so nothing has to keep running to update it.
- `WorkoutNotifier` follows the active workout and posts, updates or cancels the notification. It is started when the app process starts, re-evaluated when the app comes to the front, and started again after a phone restart by `BootReceiver`.
- The permission is asked through `NotificationPermissionGate` when a new workout is started, never on Resume. The "asked" flag is stored in settings and is set before the dialog opens. If he declines, nothing asks again and everything else works.
- Every notification's `PendingIntent` uses its notification id as request code, so one notification can never overwrite another's target.
- Channel ids: `workout`, `rest_timer`, `reminders`. Notification ids: 1 workout, 2 rest timer, 3 skip-day.

## Alternatives rejected

- **A foreground service.** It would keep the process alive, which this feature does not need, and on current Android it needs a declared service type with extra permissions and justification. The cost is that on Android 14 and later the notification can be swiped away; it comes back when the app is next opened or the workout changes.
- **Updating the notification text every second from the app.** Needs a live process and wakes the phone for nothing.
