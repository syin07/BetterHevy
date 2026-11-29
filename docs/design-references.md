# Design references

The Mobbin connector is installed but its search requires a paid plan (checked 2026-11-28). The build must be free (PRD 2.5), so no Mobbin references are used. Every screen is designed from the PRD and standard Material 3 patterns, with Setlist's own theme (system light/dark, Material You dynamic color, blue fallback palette).

| Screen | Pattern followed |
| --- | --- |
| Tabs | Material 3 navigation bar with four destinations. |
| Home | One large filled primary button at the top, then a list section for routines. |
| Active workout | Top app bar with a collapse arrow, title plus running timer, and the Finish button; one Material card per exercise holding a set table (set number, one cell per column, done checkbox on the right edge). |
| Routine editor | Mobbin is not available (decision 0006): the workout screen's set table in one Material 3 card per exercise, with a remove button where the workout row has its done checkbox. |
| Active workout bar | A full-width tappable bar above the navigation bar, like a mini player. |
| History | A list of cards, newest first. |
| Progress, Settings | Centered empty state (icon, title, one line) until their milestones. |
| Routine sheet | No Mobbin reference (decision 0006): the workout screen's set table, read-only, in a Material 3 bottom sheet with Edit (tonal) and Start (filled) pinned below the scrolling list. |
