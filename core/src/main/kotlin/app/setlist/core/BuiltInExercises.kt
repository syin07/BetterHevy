package app.setlist.core

import app.setlist.core.Category.ARMS
import app.setlist.core.Category.BACK
import app.setlist.core.Category.CARDIO
import app.setlist.core.Category.CHEST
import app.setlist.core.Category.CORE
import app.setlist.core.Category.LEGS
import app.setlist.core.Category.OTHER
import app.setlist.core.Category.SHOULDERS
import app.setlist.core.FieldType.DISTANCE
import app.setlist.core.FieldType.DURATION
import app.setlist.core.FieldType.REPS
import app.setlist.core.FieldType.SPEED
import app.setlist.core.FieldType.WEIGHT

/** One entry of the library the app ships with (PRD 4.4). */
data class BuiltInExercise(
    val name: String,
    val category: Category,
    val columns: List<FieldType>,
)

/**
 * The built-in exercise library and the default columns per exercise type (PRD 4.5):
 * strength = Weight, Reps; bodyweight = Reps; Running, Treadmill run and Walking =
 * Distance, Duration, Speed; Cycling and Rowing machine = Distance, Duration; timed
 * holds = Duration.
 */
object BuiltInExercises {
    val STRENGTH = listOf(WEIGHT, REPS)
    val BODYWEIGHT = listOf(REPS)
    val RUN = listOf(DISTANCE, DURATION, SPEED)
    val DISTANCE_TIME = listOf(DISTANCE, DURATION)
    val TIMED_HOLD = listOf(DURATION)

    private fun strength(name: String, category: Category) = BuiltInExercise(name, category, STRENGTH)
    private fun bodyweight(name: String, category: Category) = BuiltInExercise(name, category, BODYWEIGHT)
    private fun hold(name: String, category: Category) = BuiltInExercise(name, category, TIMED_HOLD)

    val ALL: List<BuiltInExercise> = listOf(
        // Chest
        strength("Bench Press", CHEST),
        strength("Incline Bench Press", CHEST),
        strength("Dumbbell Bench Press", CHEST),
        strength("Incline Dumbbell Press", CHEST),
        strength("Chest Fly", CHEST),
        strength("Cable Crossover", CHEST),
        strength("Machine Chest Press", CHEST),
        bodyweight("Push-up", CHEST),
        bodyweight("Dip", CHEST),
        // Back
        strength("Deadlift", BACK),
        strength("Barbell Row", BACK),
        strength("Dumbbell Row", BACK),
        strength("Lat Pulldown", BACK),
        strength("Seated Cable Row", BACK),
        strength("T-Bar Row", BACK),
        strength("Face Pull", BACK),
        bodyweight("Pull-up", BACK),
        bodyweight("Chin-up", BACK),
        bodyweight("Back Extension", BACK),
        // Shoulders
        strength("Overhead Press", SHOULDERS),
        strength("Dumbbell Shoulder Press", SHOULDERS),
        strength("Arnold Press", SHOULDERS),
        strength("Lateral Raise", SHOULDERS),
        strength("Front Raise", SHOULDERS),
        strength("Rear Delt Fly", SHOULDERS),
        strength("Shrug", SHOULDERS),
        strength("Upright Row", SHOULDERS),
        // Arms
        strength("Barbell Curl", ARMS),
        strength("Dumbbell Curl", ARMS),
        strength("Hammer Curl", ARMS),
        strength("Preacher Curl", ARMS),
        strength("Cable Curl", ARMS),
        strength("Triceps Pushdown", ARMS),
        strength("Skull Crusher", ARMS),
        strength("Overhead Triceps Extension", ARMS),
        strength("Close-Grip Bench Press", ARMS),
        strength("Wrist Curl", ARMS),
        // Legs
        strength("Squat", LEGS),
        strength("Front Squat", LEGS),
        strength("Leg Press", LEGS),
        strength("Romanian Deadlift", LEGS),
        strength("Lunge", LEGS),
        strength("Bulgarian Split Squat", LEGS),
        strength("Leg Extension", LEGS),
        strength("Leg Curl", LEGS),
        strength("Hip Thrust", LEGS),
        strength("Calf Raise", LEGS),
        strength("Goblet Squat", LEGS),
        // Core
        hold("Plank", CORE),
        hold("Side Plank", CORE),
        bodyweight("Crunch", CORE),
        bodyweight("Sit-up", CORE),
        bodyweight("Hanging Leg Raise", CORE),
        bodyweight("Russian Twist", CORE),
        bodyweight("Ab Wheel Rollout", CORE),
        strength("Cable Crunch", CORE),
        // Cardio
        BuiltInExercise("Running", CARDIO, RUN),
        BuiltInExercise("Treadmill run", CARDIO, RUN),
        BuiltInExercise("Walking", CARDIO, RUN),
        BuiltInExercise("Cycling", CARDIO, DISTANCE_TIME),
        BuiltInExercise("Rowing machine", CARDIO, DISTANCE_TIME),
        // Other
        strength("Farmer's Walk", OTHER),
        strength("Kettlebell Swing", OTHER),
        bodyweight("Burpee", OTHER),
        hold("Dead Hang", OTHER),
    )
}
