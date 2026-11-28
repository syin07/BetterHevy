package app.setlist.core

/** Display unit for weights. Stored values are always kilograms. */
enum class WeightUnit(val symbol: String, val kgPerUnit: Double) {
    KG("kg", 1.0),
    LB("lb", 0.45359237),
}

/** Display unit for distances; speed and pace follow it. Stored values are metres. */
enum class DistanceUnit(val symbol: String, val metresPerUnit: Double) {
    KM("km", 1000.0),
    MI("mi", 1609.344),
}

/** The user's display units (PRD 4.9). */
data class UnitPrefs(
    val weight: WeightUnit = WeightUnit.KG,
    val distance: DistanceUnit = DistanceUnit.KM,
) {
    companion object {
        val METRIC = UnitPrefs(WeightUnit.KG, DistanceUnit.KM)
        val IMPERIAL = UnitPrefs(WeightUnit.LB, DistanceUnit.MI)

        /** First-launch default: imperial for United States locales, metric otherwise. */
        fun forCountry(countryCode: String?): UnitPrefs =
            if (countryCode.equals("US", ignoreCase = true)) IMPERIAL else METRIC
    }
}
