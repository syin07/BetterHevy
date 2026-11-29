package app.setlist.core

/**
 * The greyed placeholder of a set row (PRD 4.3, 4.10): the row's planned values where it
 * has them, otherwise the same-numbered set of the last finished workout. One function
 * for what a row shows and what a tick fills, so the two cannot disagree. Pure logic.
 */
object Placeholders {
    private val trio = listOf(FieldType.DISTANCE, FieldType.DURATION, FieldType.SPEED)
    private val trioMask: Int = trio.fold(0) { acc, f -> acc or (1 shl f.ordinal) }

    /**
     * [plan] is the row's stored plan (values and mask), [last] the previous row (values
     * and mask) or null, [columns] the exercise's current columns. Null when there is
     * neither a plan nor a previous row.
     *
     * The plan is first restricted to [columns]. Weight, reps, incline and RPE take the
     * plan's value, else last time's. Distance, duration and speed come together: all from
     * the plan when it has any of them, otherwise all from last time. With no plan, the
     * result is last time's row as it is.
     */
    fun merge(plan: AutoCalc.Result, last: AutoCalc.Result?, columns: List<FieldType>): AutoCalc.Result? {
        val p = AutoCalc.restrictTo(plan.values, plan.autoMask, columns)
        if (p.values.isEmpty) return last
        var v = SetValues.EMPTY
        for (f in listOf(FieldType.WEIGHT, FieldType.REPS, FieldType.INCLINE, FieldType.RPE)) {
            v = v.with(f, p.values[f] ?: last?.values?.get(f))
        }
        val trioSource = if (trio.any { p.values[it] != null }) p else last
        var mask = 0
        if (trioSource != null) {
            for (f in trio) {
                v = v.with(f, trioSource.values[f])
            }
            mask = trioSource.autoMask and trioMask
        }
        return AutoCalc.Result(v, mask)
    }
}
