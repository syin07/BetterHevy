package app.setlist.core

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToLong

data class ComparisonItem(val singular: String, val plural: String, val amount: Double)

object Comparison {
    val WEIGHTS: List<ComparisonItem> = listOf(
        ComparisonItem("house cat", "house cats", 4.0),
        ComparisonItem("bowling ball", "bowling balls", 7.0),
        ComparisonItem("car tyre", "car tyres", 10.0),
        ComparisonItem("golden retriever", "golden retrievers", 30.0),
        ComparisonItem("washing machine", "washing machines", 70.0),
        ComparisonItem("refrigerator", "refrigerators", 90.0),
        ComparisonItem("grizzly bear", "grizzly bears", 270.0),
        ComparisonItem("grand piano", "grand pianos", 450.0),
        ComparisonItem("dairy cow", "dairy cows", 650.0),
        ComparisonItem("small car", "small cars", 1200.0),
        ComparisonItem("hippo", "hippos", 1500.0),
        ComparisonItem("white rhino", "white rhinos", 2300.0),
        ComparisonItem("African elephant", "African elephants", 6000.0),
        ComparisonItem("T. rex", "T. rexes", 8000.0),
        ComparisonItem("school bus", "school buses", 11000.0),
        ComparisonItem("humpback whale", "humpback whales", 30000.0),
    )

    val DISTANCES: List<ComparisonItem> = listOf(
        ComparisonItem("blue whale, nose to tail", "blue whales, nose to tail", 30.0),
        ComparisonItem("Olympic pool length", "Olympic pool lengths", 50.0),
        ComparisonItem("football pitch", "football pitches", 105.0),
        ComparisonItem("Eiffel Tower", "Eiffel Towers", 330.0),
        ComparisonItem("lap of a running track", "laps of a running track", 400.0),
        ComparisonItem("Golden Gate Bridge", "Golden Gate Bridges", 2737.0),
        ComparisonItem("length of Central Park", "lengths of Central Park", 4000.0),
        ComparisonItem("Las Vegas Strip", "Las Vegas Strips", 6800.0),
        ComparisonItem("Mount Everest", "Mount Everests", 8849.0),
        ComparisonItem("half marathon", "half marathons", 21097.5),
        ComparisonItem("marathon", "marathons", 42195.0),
        ComparisonItem("Channel Tunnel", "Channel Tunnels", 50450.0),
    )

    /** The playful line for a finished workout, or null when neither total reaches the smallest item. */
    fun line(totalVolumeKg: Double, totalDistanceM: Double): String? {
        val (table, total) = when {
            totalVolumeKg.isFinite() && totalVolumeKg >= WEIGHTS.first().amount -> WEIGHTS to totalVolumeKg
            totalDistanceM.isFinite() && totalDistanceM >= DISTANCES.first().amount -> DISTANCES to totalDistanceM
            else -> return null
        }
        if (!total.isFinite()) return null
        val item = table.last { it.amount <= total }
        val count = roundCount(total / item.amount)
        val text = if (count == floor(count)) count.toLong().toString() else count.toString()
        val noun = if (count == 1.0) item.singular else item.plural
        return "That's about $text $noun"
    }

    private fun roundCount(ratio: Double): Double {
        val rounded = if (ratio < 5.0) floor(ratio * 2 + 0.5) / 2 else ratio.roundToLong().toDouble()
        return max(1.0, rounded)
    }
}
