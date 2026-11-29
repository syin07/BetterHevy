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

    // Exercise picker, create/edit form and columns editor.
    const val PICKER_SCREEN = "picker_screen"
    const val PICKER_BACK = "picker_back"
    const val PICKER_SEARCH = "picker_search"
    const val PICKER_LIST = "picker_list"
    const val PICKER_CHIPS = "picker_chips"
    const val PICKER_NEW = "picker_new"
    const val PICKER_SHOW_ARCHIVED = "picker_show_archived"
    const val PICKER_EMPTY = "picker_empty"
    const val DELETE_ERROR = "picker_delete_error"
    const val MENU_EDIT = "picker_action_edit"
    const val MENU_ARCHIVE = "picker_action_archive"
    const val MENU_DELETE = "picker_action_delete"
    const val FORM_NAME = "exercise_form_name"
    const val FORM_SAVE = "exercise_form_save"
    const val FORM_CANCEL = "exercise_form_cancel"

    // Progress tab and exercise graph screen.
    const val PROGRESS_LIST = "progress_list"
    const val PROGRESS_EMPTY = "progress_empty"
    const val CHART_WORKOUTS = "chart_workouts_per_week"
    const val CHART_TIME = "chart_time_per_week"
    const val CHART_LINE = "chart_line"
    const val CHART_SELECTED = "chart_selected"
    const val GRAPH_SCREEN = "graph_screen"
    const val GRAPH_BACK = "graph_back"
    const val GRAPH_SINGLE = "graph_single_value"
    const val GRAPH_EMPTY = "graph_empty"
    const val GRAPH_RANGE_EMPTY = "graph_range_empty"
    const val GRAPH_MISSING = "graph_missing"
    const val GRAPH_NO_METRIC = "graph_no_metric"
    const val GRAPH_RANGE_SINGLE = "graph_range_single"
    const val GRAPH_RECENT = "graph_recent_sets"

    /** Prefix of every exercise row on the Progress tab; the full tag ends with the exercise name. */
    const val PROGRESS_ROW_PREFIX = "progress_row_"
    const val METRIC_CHIP_PREFIX = "metric_chip_"
    const val RANGE_CHIP_PREFIX = "range_chip_"
    const val RECORD_ROW_PREFIX = "record_row_"

    fun progressRow(name: String) = PROGRESS_ROW_PREFIX + name
    fun metricChip(metric: String) = METRIC_CHIP_PREFIX + metric
    fun rangeChip(range: String) = RANGE_CHIP_PREFIX + range
    fun recordRow(type: String) = RECORD_ROW_PREFIX + type

    fun pickerChip(category: String) = "picker_chip_$category"
    fun pickerItem(name: String) = "picker_item_$name"
    fun pickerMenu(name: String) = "picker_menu_$name"
    fun formCategory(category: String) = "exercise_form_category_$category"
    fun preset(name: String) = "exercise_form_preset_$name"
    fun columnRow(field: String) = "column_row_$field"
    fun columnUp(field: String) = "column_up_$field"
    fun columnDown(field: String) = "column_down_$field"
    fun columnRemove(field: String) = "column_remove_$field"
    fun columnAdd(field: String) = "column_add_$field"

    // Home: streak line, last workout line, routines.
    const val HOME_STREAK = "home_streak"
    const val HOME_LAST_WORKOUT = "home_last_workout"
    const val ROUTINES_HELP = "routines_help"
    const val ROUTINE_NEW = "routine_new"
    const val ROUTINE_SHEET = "routine_sheet"
    const val ROUTINE_START = "routine_start"
    const val ROUTINE_START_NOTE = "routine_start_note"
    const val ROUTINE_EDIT = "routine_edit"
    const val ROUTINE_SHEET_EMPTY = "routine_sheet_empty"
    fun routineSheetExercise(index: Int) = "routine_sheet_exercise_$index"
    fun routineSheetSet(exerciseIndex: Int, setIndex: Int) = "routine_sheet_set_${exerciseIndex}_$setIndex"
    const val ROUTINE_MENU_EDIT = "routine_menu_edit"
    const val ROUTINE_MENU_DUPLICATE = "routine_menu_duplicate"
    const val ROUTINE_MENU_DELETE = "routine_menu_delete"

    fun routineCard(name: String) = "routine_card_$name"
    fun routineMenu(name: String) = "routine_menu_$name"

    // Routine editor.
    const val EDITOR_SCREEN = "routine_editor_screen"
    const val EDITOR_NAME = "routine_editor_name"
    const val EDITOR_SAVE = "routine_editor_save"
    const val EDITOR_CANCEL = "routine_editor_cancel"
    const val EDITOR_ADD_EXERCISE = "routine_editor_add_exercise"
    const val EDITOR_ERROR = "routine_editor_error"

    fun editorRow(index: Int) = "routine_editor_row_$index"
    fun editorUp(index: Int) = "routine_editor_up_$index"
    fun editorDown(index: Int) = "routine_editor_down_$index"
    fun editorRemove(index: Int) = "routine_editor_remove_$index"

    /** Planned-value table of an exercise: indexes from 0, field is the FieldType name. */
    fun editorSetRow(exerciseIndex: Int, setIndex: Int) = "routine_editor_set_row_${exerciseIndex}_$setIndex"
    fun editorSetField(exerciseIndex: Int, setIndex: Int, field: String) =
        "routine_editor_set_field_${exerciseIndex}_${setIndex}_$field"
    fun editorColumnHeader(exerciseIndex: Int, field: String) = "routine_editor_header_${exerciseIndex}_$field"
    fun editorEditColumns(exerciseIndex: Int) = "routine_editor_edit_columns_$exerciseIndex"
    fun editorAddSet(exerciseIndex: Int) = "routine_editor_add_set_$exerciseIndex"
    fun editorRemoveSet(exerciseIndex: Int, setIndex: Int) = "routine_editor_remove_set_${exerciseIndex}_$setIndex"

    // Editing the active workout (SAN-185).
    const val WORKOUT_TITLE = "workout_title"
    const val WORKOUT_OVERFLOW = "workout_overflow"
    const val MENU_DISCARD_WORKOUT = "menu_discard_workout"
    const val FINISH_DISCARD = "finish_discard"
    const val RENAME_FIELD = "rename_field"
    const val MENU_MOVE_UP = "menu_move_up"
    const val MENU_MOVE_DOWN = "menu_move_down"
    const val MENU_REMOVE_EXERCISE = "menu_remove_exercise"

    // Rest timer (SAN-187).
    const val REST_BAR = "rest_bar"
    const val REST_TIME = "rest_time"
    const val REST_PROGRESS = "rest_progress"
    const val REST_MINUS = "rest_minus"
    const val REST_PLUS = "rest_plus"
    const val REST_SKIP = "rest_skip"
    const val MENU_REST_TIME = "menu_rest_time"
    const val REST_DIALOG = "rest_dialog"
    const val REST_DIALOG_DEFAULT = "rest_dialog_default"
    const val REST_DIALOG_OFF = "rest_dialog_off"
    const val REST_DIALOG_TIME = "rest_dialog_time"
    const val REST_DIALOG_VALUE = "rest_dialog_value"
    const val REST_DIALOG_MINUS = "rest_dialog_minus"
    const val REST_DIALOG_PLUS = "rest_dialog_plus"
    const val REST_DIALOG_SAVE = "rest_dialog_save"
    const val REST_DIALOG_CANCEL = "rest_dialog_cancel"

    fun exerciseTitle(exerciseIndex: Int) = "exercise_title_$exerciseIndex"

    fun exerciseMenu(exerciseIndex: Int) = "exercise_menu_$exerciseIndex"

    fun dragHandle(exerciseIndex: Int) = "drag_handle_$exerciseIndex"

    fun setRow(exerciseIndex: Int, setIndex: Int) = "set_row_${exerciseIndex}_$setIndex"

    // Settings.
    const val SETTINGS_LIST = "settings_list"
    const val SETTINGS_WEIGHT_KG = "settings_weight_kg"
    const val SETTINGS_WEIGHT_LB = "settings_weight_lb"
    const val SETTINGS_DISTANCE_KM = "settings_distance_km"
    const val SETTINGS_DISTANCE_MI = "settings_distance_mi"
    const val SETTINGS_REST_ROW = "settings_rest_row"
    const val SETTINGS_REST_DIALOG = "settings_rest_dialog"
    const val SETTINGS_REST_MINUS = "settings_rest_minus"
    const val SETTINGS_REST_PLUS = "settings_rest_plus"
    const val SETTINGS_REST_DIALOG_VALUE = "settings_rest_dialog_value"
    const val SETTINGS_REST_SAVE = "settings_rest_save"
    const val SETTINGS_REST_CANCEL = "settings_rest_cancel"
    const val SETTINGS_CELEBRATIONS = "settings_celebrations"
    const val SETTINGS_SKIP_DAY = "settings_skip_day"
    const val SETTINGS_EXPORT = "settings_export"
    const val SETTINGS_IMPORT = "settings_import"
    const val SETTINGS_IMPORT_NOTE = "settings_import_note"
    const val SETTINGS_IMPORT_DIALOG = "settings_import_dialog"
    const val SETTINGS_IMPORT_CONFIRM = "settings_import_confirm"
    const val SETTINGS_IMPORT_CANCEL = "settings_import_cancel"
    const val SETTINGS_PROGRESS = "settings_progress"
    const val SETTINGS_VERSION = "settings_version"

    // History: month headers and the workout detail.
    fun historyMonth(label: String) = "history_month_$label"

    const val DETAIL_SCREEN = "detail_screen"
    const val DETAIL_BACK = "detail_back"
    const val DETAIL_MENU = "detail_menu"
    const val DETAIL_MENU_RENAME = "detail_menu_rename"
    const val DETAIL_MENU_TIMES = "detail_menu_times"
    const val DETAIL_MENU_ROUTINE = "detail_menu_routine"
    const val DETAIL_MENU_REPEAT = "detail_menu_repeat"
    const val DETAIL_MENU_DELETE = "detail_menu_delete"
    const val DETAIL_DATE = "detail_date"
    const val DETAIL_START = "detail_start"
    const val DETAIL_END = "detail_end"
    const val DETAIL_DURATION = "detail_duration"
    const val DETAIL_SETS = "detail_total_sets"
    const val DETAIL_VOLUME = "detail_total_volume"
    const val DETAIL_DISTANCE = "detail_total_distance"
    const val DETAIL_TIME = "detail_total_time"
    const val DETAIL_NOTE = "detail_note"
    const val DETAIL_NAME_FIELD = "detail_name_field"
    const val DETAIL_NAME_SAVE = "detail_name_save"
    const val DETAIL_TIMES_SAVE = "detail_times_save"
    const val DETAIL_TIMES_ERROR = "detail_times_error"
    const val DETAIL_TIMES_START_DATE = "detail_times_start_date"
    const val DETAIL_TIMES_START_TIME = "detail_times_start_time"
    const val DETAIL_TIMES_END_DATE = "detail_times_end_date"
    const val DETAIL_TIMES_END_TIME = "detail_times_end_time"
    const val DETAIL_REMOVE_EXERCISE = "detail_remove_exercise"

    fun detailCard(exerciseIndex: Int) = "detail_card_$exerciseIndex"
    fun detailExerciseNote(exerciseIndex: Int) = "detail_exercise_note_$exerciseIndex"
    fun detailExerciseMenu(exerciseIndex: Int) = "detail_exercise_menu_$exerciseIndex"
    fun detailAddSet(exerciseIndex: Int) = "detail_add_set_$exerciseIndex"
    fun detailDeleteSet(exerciseIndex: Int, setIndex: Int) = "detail_delete_set_${exerciseIndex}_$setIndex"
    fun detailPr(exerciseIndex: Int, setIndex: Int) = "detail_pr_${exerciseIndex}_$setIndex"

    // Workout summary.
    const val SUMMARY_SCREEN = "summary_screen"
    const val SUMMARY_DONE = "summary_done"
    const val SUMMARY_NAME = "summary_name"
    const val SUMMARY_DURATION = "summary_duration"
    const val SUMMARY_SETS = "summary_sets"
    const val SUMMARY_VOLUME = "summary_volume"
    const val SUMMARY_DISTANCE = "summary_distance"
    const val SUMMARY_RECORDS = "summary_records"
    const val SUMMARY_RECORD_COUNT = "summary_record_count"
    const val SUMMARY_COMPARISON = "summary_comparison"

    fun summaryRecord(index: Int) = "summary_record_$index"

    // Placeholders, notes and column editing on the workout screen (SAN-186).
    const val WORKOUT_NOTE = "workout_note"
    const val MENU_EDIT_COLUMNS = "menu_edit_columns"

    fun exerciseNote(exerciseIndex: Int) = "exercise_note_$exerciseIndex"

    fun columnHeader(exerciseIndex: Int, field: String) = "column_header_${exerciseIndex}_$field"

    // Records on the workout screen (SAN-168).
    fun prBadge(exerciseIndex: Int, setIndex: Int) = "pr_badge_${exerciseIndex}_$setIndex"

    fun confetti(exerciseIndex: Int, setIndex: Int) = "confetti_${exerciseIndex}_$setIndex"
}
