package app.setlist.ui.common

/** Tags used by emulator UI tests to find elements. Add new ones here, never inline. */
object TestTags {
    const val TAB_HOME = "tab_home"
    const val TAB_HISTORY = "tab_history"
    const val TAB_PROGRESS = "tab_progress"
    const val TAB_SETTINGS = "tab_settings"

    const val START_WORKOUT = "start_workout"
    const val ACTIVE_WORKOUT_BAR = "active_workout_bar"

    const val WORKOUT_SCREEN = "workout_screen"
    const val WORKOUT_TIMER = "workout_timer"
    const val WORKOUT_CLOSE = "workout_close"
    const val WORKOUT_FINISH = "workout_finish"
    const val ADD_EXERCISE = "add_exercise"
    const val CONFIRM = "dialog_confirm"
    const val DISMISS = "dialog_dismiss"

    const val HISTORY_LIST = "history_list"
    const val HISTORY_ITEM = "history_item"

    /** Set field of one row: exercise card index, set index (both from 0), field name. */
    fun setField(exerciseIndex: Int, setIndex: Int, field: String) =
        "set_field_${exerciseIndex}_${setIndex}_$field"

    fun setDone(exerciseIndex: Int, setIndex: Int) = "set_done_${exerciseIndex}_$setIndex"

    fun addSet(exerciseIndex: Int) = "add_set_$exerciseIndex"
}
