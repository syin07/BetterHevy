#!/usr/bin/env python3
"""Writes a Setlist backup file holding a large history, for the performance check
(PRD 5: 500 finished workouts and 20,000 sets).

    scripts/make-large-backup.py base.json out.json [workouts] [sets-per-workout]

`base.json` is a backup exported by the app (Settings, Export backup) from a fresh
install, so the exercise ids and columns are the app's own. The result has the base's
format version (1 from release 1.0, 2 since planned values in routines). The result keeps the
base's exercises, routines and settings and replaces its workouts with generated
ones: one every 36 hours ending yesterday, four exercises each (three lifts and a
run), values that drift upwards so graphs have a shape. Import it with Settings,
Import backup.
"""

import json
import random
import sys
import time

LIFTS = ["Bench Press", "Squat", "Deadlift", "Overhead Press", "Barbell Row", "Lat Pulldown"]
RUN = "Running"
PLAN_COLUMNS = [
    "planWeightKg", "planReps", "planDistanceM", "planDurationS", "planSpeedMps", "planInclinePct", "planRpe",
]


def main():
    if len(sys.argv) < 3:
        sys.exit(__doc__)
    base = json.load(open(sys.argv[1]))
    workouts_wanted = int(sys.argv[3]) if len(sys.argv) > 3 else 500
    sets_per_workout = int(sys.argv[4]) if len(sys.argv) > 4 else 40
    per_exercise = sets_per_workout // 4

    version = base.get("version")
    if version not in (1, 2):
        sys.exit(f"The base backup is format version {version}; this script writes versions 1 and 2.")
    tables = base["tables"]
    ids = {row["name"]: row["id"] for row in tables["exercises"]}
    missing = [name for name in LIFTS + [RUN] if name not in ids]
    if missing:
        sys.exit(f"The base backup has no exercise named {missing}; export it from a fresh install.")

    rng = random.Random(1)
    now = int(time.time() * 1000)
    hour = 3_600_000
    workouts, cards, sets = [], [], []
    for index in range(workouts_wanted):
        age = workouts_wanted - index                     # the last one is the newest
        started = now - age * 36 * hour
        finished = started + rng.randint(35, 80) * 60_000
        workout_id = index + 1
        names = ["Morning workout", "Afternoon workout", "Evening workout"]
        workouts.append({
            "id": workout_id, "name": names[index % 3], "startedAt": started,
            "finishedAt": finished, "note": "", "routineId": None,
        })
        progress = index / workouts_wanted                # 0 to 1 over the history
        chosen = rng.sample(LIFTS, 3) + [RUN]
        for position, name in enumerate(chosen):
            card_id = len(cards) + 1
            cards.append({
                "id": card_id, "workoutId": workout_id, "exerciseId": ids[name],
                "position": position, "note": "",
            })
            for set_position in range(per_exercise):
                row = {
                    "id": len(sets) + 1, "workoutExerciseId": card_id, "position": set_position,
                    "done": True, "completedAt": started + (position * per_exercise + set_position + 1) * 90_000,
                    "weightKg": None, "reps": None, "distanceM": None, "durationS": None,
                    "speedMps": None, "inclinePct": None, "rpe": None, "autoMask": 0, "prType": None,
                }
                if version >= 2:
                    # Format version 2: a set carries the plan it was started with. These have none.
                    row.update({column: None for column in PLAN_COLUMNS}, planAutoMask=0)
                if name == RUN:
                    distance = round(rng.uniform(400, 1600), 0)
                    duration = round(distance / (2.4 + progress * 0.8 + rng.uniform(-0.1, 0.1)), 0)
                    row.update(distanceM=distance, durationS=duration, speedMps=distance / duration)
                else:
                    weight = 40 + progress * 40 + rng.choice([-5, -2.5, 0, 0, 2.5, 5])
                    row.update(weightKg=weight, reps=rng.randint(5, 12))
                sets.append(row)

    tables["workouts"] = workouts
    tables["workout_exercises"] = cards
    tables["sets"] = sets
    base["exportedAt"] = now
    with open(sys.argv[2], "w") as out:
        json.dump(base, out, separators=(",", ":"))
    print(f"{sys.argv[2]}: {len(workouts)} workouts, {len(cards)} exercise cards, {len(sets)} sets")


if __name__ == "__main__":
    main()
