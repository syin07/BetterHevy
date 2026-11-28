# 0014: How performance was checked, and what the numbers say

## Context

PRD 5 asks for a cold start to a usable Home screen in under 2 seconds on a Pixel 6 class device or emulator, and for lists and charts that stay smooth with 500 finished workouts and 20,000 sets. The only device available to the build is a headless emulator that draws in software.

## Decision

The check has three parts.

1. Timed emulator tests with the generated dataset (`LargeDataset.generate`, 500 workouts and 20,000 sets), run on every merge: the data flows behind Progress and History (logged exercises 161 ms cold, exercise history 15 ms, weekly totals 4 ms, History list 6 ms), the History list showing its first rows (160 ms) and a workout detail opening (0.5 s), and the Progress tab and an exercise graph becoming ready (each within the 3-second limit the tests assert). A tick with the record recompute takes about 14 ms.
2. `scripts/perf-check.py` on the release build installed on the lead emulator, with a backup made by `scripts/make-large-backup.py` imported through Settings. Measured on 2026-11-28:
   - Import of 500 workouts and 20,000 sets: about 5 seconds.
   - Cold start (`am start -W`, to the first frame): 0.31 to 0.58 s with an empty database, 0.27 to 0.57 s with 20 workouts, 0.27 to 0.68 s with 500 workouts (fifteen runs with the large history). The 2-second bar is met with room to spare, and the size of the history makes no visible difference.
   - History, a workout's detail, Progress and an exercise graph show their content within one screen read of the tap (the script's resolution is about 2 seconds), the same for 20 and for 500 workouts.
3. Frame times while scrolling (`dumpsys gfxinfo`). These are **inconclusive** on this emulator: medians ranged from 20 to 80 ms between runs of the same build, depending on what else the Mac was doing, because the emulator renders in software. No difference between the small and the large history could be established either way.

Why data size should not matter for scrolling, from the code: History and the Progress exercise list are lazy lists with stable keys; each History row shows a precomputed summary; each Progress trend line draws at most the latest 20 values (`ProgressRepository.TREND_POINTS`); series for charts are computed in view models off the main thread.

Smooth scrolling on a real Pixel is therefore an item for the owner's on-device pass: scroll History and Progress after importing or logging real data.

## Alternatives rejected

- Claiming smoothness from the emulator's frame statistics: they are not reproducible there.
- Thinning the trend lines further: tried and dropped in review, because the data layer already limits them to 20 points; the change did nothing.
- Macrobenchmark with a baseline profile: needs a physical device or a hardware-accelerated emulator and new dependencies, for an app whose cold start is already a quarter of the limit.
