package app.setlist.ui

import android.util.Log
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.geometry.Offset
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.setlist.LargeDataset
import app.setlist.MainActivity
import app.setlist.TestSupport
import app.setlist.core.Category
import app.setlist.core.FieldType
import app.setlist.core.Metrics
import app.setlist.core.SetValues
import app.setlist.core.WeightUnit
import app.setlist.ui.common.TestTags
import app.setlist.ui.progress.ChartValues
import app.setlist.waitForTag
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/** The Progress tab: overview charts, the exercise list and the exercise graph screen (PRD 4.7). */
@RunWith(AndroidJUnit4::class)
class ProgressTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val container get() = TestSupport.app.container
    private val dayMs = 86_400_000L
    private val zone = ZoneId.systemDefault()

    @Before
    fun setUp() = TestSupport.resetApp()

    private fun exercise(name: String, vararg columns: FieldType): Long = runBlocking {
        container.writes.run { container.exercises.create(name, Category.OTHER, columns.toList())!! }
    }

    private fun startOf(daysAgo: Int) = System.currentTimeMillis() - daysAgo * dayMs - 2 * 3_600_000L

    private fun lift(kg: Double, reps: Int) = SetValues(weightKg = kg, reps = reps)

    /**
     * A finished workout that started [daysAgo] days (and two hours) before now and lasted
     * [minutes], with the given cards (exercise id and its completed sets).
     */
    private fun workout(daysAgo: Int, minutes: Int, vararg cards: Pair<Long, List<SetValues>>): Long = runBlocking {
        val start = startOf(daysAgo)
        container.writes.run {
            val w = container.workouts.startWorkout()
            for ((exerciseId, sets) in cards) {
                val card = container.workouts.addExercise(w, exerciseId, emptySets = 0)
                for (values in sets) {
                    val setId = container.workouts.addSet(card)
                    for (f in FieldType.entries) {
                        val v = values[f] ?: continue
                        // Speed and pace are derived from distance and time by the metrics.
                        if (f == FieldType.PACE || f == FieldType.SPEED) continue
                        container.workouts.setField(setId, f, v)
                    }
                    container.workouts.setDone(setId, true)
                }
            }
            container.workouts.finishWorkout(w)
            check(container.workouts.setWorkoutTimes(w, start, start + minutes * 60_000L))
            w
        }
    }

    private fun launchAndOpenProgress(block: () -> Unit) {
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.waitForTag(TestTags.TAB_PROGRESS)
            compose.onNodeWithTag(TestTags.TAB_PROGRESS).performClick()
            block()
        }
    }

    private fun values(tag: String): List<Double>? =
        compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().firstOrNull()?.config?.getOrNull(ChartValues)

    private fun waitForValues(tag: String, expected: Int) =
        compose.waitUntil(10_000) { values(tag)?.size == expected }

    private fun tagStartsWith(prefix: String) = SemanticsMatcher("tag starts with $prefix") {
        it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith(prefix) == true
    }

    private fun rowNames(): List<String> =
        compose.onAllNodes(tagStartsWith(TestTags.PROGRESS_ROW_PREFIX)).fetchSemanticsNodes()
            .map { it.config[SemanticsProperties.TestTag].removePrefix(TestTags.PROGRESS_ROW_PREFIX) }

    private fun openGraph(name: String) {
        compose.waitForTag(TestTags.PROGRESS_LIST)
        compose.onNodeWithTag(TestTags.PROGRESS_LIST).performScrollToNode(hasTestTag(TestTags.progressRow(name)))
        compose.onNodeWithTag(TestTags.progressRow(name)).performClick()
        compose.waitForTag(TestTags.GRAPH_SCREEN)
    }

    private fun chip(tag: String) = compose.onNodeWithTag(tag)

    private fun graphPoints(): Int? = values(TestTags.CHART_LINE)?.size

    @Test
    fun emptyStateWhenNothingIsLogged() {
        launchAndOpenProgress {
            compose.waitForTag(TestTags.PROGRESS_EMPTY)
            compose.onNodeWithText("No progress to show yet").assertIsDisplayed()
        }
    }

    @Test
    fun overviewShowsTwelveWeeksAndTheRightCounts() {
        val bench = exercise("Test Bench", FieldType.WEIGHT, FieldType.REPS)
        workout(0, 45, bench to listOf(lift(60.0, 5)))
        workout(0, 30, bench to listOf(lift(62.5, 5)))
        workout(70, 60, bench to listOf(lift(55.0, 5)))
        launchAndOpenProgress {
            compose.waitForTag(TestTags.CHART_WORKOUTS)
            compose.onNodeWithText("Workouts per week").assertIsDisplayed()
            compose.onNodeWithText("Time per week").assertIsDisplayed()
            compose.onNodeWithText("Exercises").assertIsDisplayed()
            waitForValues(TestTags.CHART_WORKOUTS, 12)
            waitForValues(TestTags.CHART_TIME, 12)

            fun monday(d: LocalDate) = d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            fun weekIndex(daysAgo: Int): Int {
                val day = Instant.ofEpochMilli(startOf(daysAgo)).atZone(zone).toLocalDate()
                return 11 - ChronoUnit.WEEKS.between(monday(day), monday(LocalDate.now(zone))).toInt()
            }
            val expectedCounts = DoubleArray(12).also { it[weekIndex(0)] += 2.0; it[weekIndex(70)] += 1.0 }.toList()
            val expectedSeconds =
                DoubleArray(12).also { it[weekIndex(0)] += 75 * 60.0; it[weekIndex(70)] += 60 * 60.0 }.toList()
            assertEquals(expectedCounts, values(TestTags.CHART_WORKOUTS))
            assertEquals(expectedSeconds, values(TestTags.CHART_TIME))
        }
    }

    @Test
    fun exerciseListIsMostRecentFirstWithLatestValue() {
        val bench = exercise("Test Bench", FieldType.WEIGHT, FieldType.REPS)
        val squat = exercise("Test Squat", FieldType.WEIGHT, FieldType.REPS)
        val row = exercise("Test Row", FieldType.REPS)
        workout(30, 40, bench to listOf(lift(60.0, 5)))
        workout(10, 40, bench to listOf(lift(100.0, 1)), row to listOf(SetValues(reps = 12)))
        workout(2, 40, squat to listOf(lift(120.0, 5)))
        launchAndOpenProgress {
            compose.waitForTag(TestTags.PROGRESS_LIST)
            compose.waitUntil(10_000) { rowNames().isNotEmpty() }
            val expected = listOf("Test Squat", "Test Bench", "Test Row")
            // Only the rows that fit on screen exist: check the top one, then scroll to the bottom one.
            assertEquals("Test Squat", rowNames().first())
            compose.onNodeWithTag(TestTags.PROGRESS_LIST).performScrollToNode(hasTestTag(TestTags.progressRow("Test Row")))
            assertEquals("Test Row", rowNames().last())
            assertEquals(expected.filter { it in rowNames() }, rowNames())
            compose.onNodeWithTag(TestTags.PROGRESS_LIST).performScrollToNode(hasTestTag(TestTags.progressRow("Test Squat")))
            // Default metric for a strength exercise: estimated 1RM. Squat 120 x 5 = 140 kg.
            compose.onNodeWithTag(TestTags.progressRow("Test Squat"))
                .assertTextContains("Estimated one-rep max: 140 kg", substring = true)
            compose.onNodeWithTag(TestTags.progressRow("Test Row"))
                .assertTextContains("Most reps in a set: 12", substring = true)
        }
    }

    @Test
    fun graphShowsNameDefaultMetricAndTheMetricChipsMatchWhatIsAvailable() {
        val bench = exercise("Test Bench", FieldType.WEIGHT, FieldType.REPS)
        val run = exercise("Test Run", FieldType.DISTANCE, FieldType.DURATION)
        val benchSets = listOf(listOf(lift(100.0, 5)), listOf(lift(110.0, 3)))
        workout(20, 40, bench to benchSets[0])
        workout(5, 40, bench to benchSets[1])
        val runSets = listOf(SetValues(distanceM = 5000.0, durationS = 1500.0), SetValues(distanceM = 6000.0, durationS = 1800.0))
        workout(15, 40, run to listOf(runSets[0]))
        workout(3, 40, run to listOf(runSets[1]))
        launchAndOpenProgress {
            openGraph("Test Bench")
            compose.onNodeWithText("Test Bench").assertIsDisplayed()
            val expected = Metrics.available(benchSets.flatten())
            compose.waitForTag(TestTags.metricChip(expected.first().name))
            chip(TestTags.metricChip(expected.first().name)).assertIsSelected()
            val shown = compose.onAllNodes(tagStartsWith(TestTags.METRIC_CHIP_PREFIX)).fetchSemanticsNodes()
                .map { it.config[SemanticsProperties.TestTag].removePrefix(TestTags.METRIC_CHIP_PREFIX) }
            assertEquals(expected.map { it.name }, shown)
            compose.onNodeWithTag(TestTags.GRAPH_BACK).performClick()

            compose.waitForTag(TestTags.PROGRESS_LIST)
            openGraph("Test Run")
            val expectedRun = Metrics.available(listOf(runSets[0], runSets[1]))
            compose.waitForTag(TestTags.metricChip(expectedRun.first().name))
            val shownRun = compose.onAllNodes(tagStartsWith(TestTags.METRIC_CHIP_PREFIX)).fetchSemanticsNodes()
                .map { it.config[SemanticsProperties.TestTag].removePrefix(TestTags.METRIC_CHIP_PREFIX) }
            assertEquals(expectedRun.map { it.name }, shownRun)
            chip(TestTags.metricChip(expectedRun.first().name)).assertIsSelected()
        }
    }

    @Test
    fun switchingMetricChangesThePlottedValues() {
        val bench = exercise("Test Bench", FieldType.WEIGHT, FieldType.REPS)
        workout(20, 40, bench to listOf(lift(100.0, 5)))
        workout(5, 40, bench to listOf(lift(110.0, 3)))
        launchAndOpenProgress {
            openGraph("Test Bench")
            waitForValues(TestTags.CHART_LINE, 2)
            val first = values(TestTags.CHART_LINE)!!
            assertEquals(100.0 * (1 + 5 / 30.0), first[0], 1e-6)
            assertEquals(110.0 * (1 + 3 / 30.0), first[1], 1e-6)
            chip(TestTags.metricChip("HEAVIEST_WEIGHT")).performClick()
            compose.waitUntil(10_000) { values(TestTags.CHART_LINE) == listOf(100.0, 110.0) }
            chip(TestTags.metricChip("HEAVIEST_WEIGHT")).assertIsSelected()
            chip(TestTags.metricChip("VOLUME")).performClick()
            compose.waitUntil(10_000) { values(TestTags.CHART_LINE) == listOf(500.0, 330.0) }
        }
    }

    @Test
    fun eachRangeChipChangesTheNumberOfPoints() {
        val bench = exercise("Test Bench", FieldType.WEIGHT, FieldType.REPS)
        listOf(700, 400, 200, 100, 40, 10).forEachIndexed { i, ago ->
            workout(ago, 40, bench to listOf(lift(50.0 + i, 5)))
        }
        launchAndOpenProgress {
            openGraph("Test Bench")
            // Default 3M: the 40 and 10 days ago workouts.
            chip(TestTags.rangeChip("THREE_MONTHS")).assertIsSelected()
            waitForValues(TestTags.CHART_LINE, 2)
            fun expect(range: String, count: Int) {
                chip(TestTags.rangeChip(range)).performClick()
                chip(TestTags.rangeChip(range)).assertIsSelected()
                if (count == 1) {
                    compose.waitForTag(TestTags.GRAPH_RANGE_SINGLE)
                    compose.onNodeWithText("Only one workout in this range.").assertIsDisplayed()
                } else if (count == 0) {
                    compose.waitForTag(TestTags.GRAPH_RANGE_EMPTY)
                    compose.onNodeWithText("No workouts in this range.").assertIsDisplayed()
                } else {
                    compose.waitUntil(10_000) { graphPoints() == count }
                }
            }
            expect("SIX_MONTHS", 3)
            expect("ONE_YEAR", 4)
            expect("ALL", 6)
            expect("ONE_MONTH", 1)
            // The selectors stay usable after the empty range.
            expect("THREE_MONTHS", 2)
        }
    }

    @Test
    fun tappingAPointShowsItsDateAndValue() {
        val bench = exercise("Test Bench", FieldType.WEIGHT, FieldType.REPS)
        workout(20, 40, bench to listOf(lift(100.0, 1)))
        workout(5, 40, bench to listOf(lift(110.0, 1)))
        launchAndOpenProgress {
            openGraph("Test Bench")
            waitForValues(TestTags.CHART_LINE, 2)
            chip(TestTags.metricChip("HEAVIEST_WEIGHT")).performClick()
            compose.waitUntil(10_000) { values(TestTags.CHART_LINE) == listOf(100.0, 110.0) }
            compose.onNodeWithTag(TestTags.CHART_SELECTED).assertTextContains("Tap a point", substring = true)
            val fmt = DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.ENGLISH)
            fun dateOf(daysAgo: Int) =
                fmt.format(Instant.ofEpochMilli(System.currentTimeMillis() - daysAgo * dayMs - 2 * 3_600_000L).atZone(zone))
            compose.onNodeWithTag(TestTags.CHART_LINE).performTouchInput { click(Offset(width - 4f, height / 2f)) }
            compose.onNodeWithTag(TestTags.CHART_SELECTED).assertTextEquals("${dateOf(5)}: 110 kg")
            compose.onNodeWithTag(TestTags.CHART_LINE).performTouchInput { click(Offset(4f, height / 2f)) }
            compose.onNodeWithTag(TestTags.CHART_SELECTED).assertTextEquals("${dateOf(20)}: 100 kg")
        }
    }

    @Test
    fun anExerciseLoggedOnceShowsItsValueAndTheHint() {
        val bench = exercise("Test Bench", FieldType.WEIGHT, FieldType.REPS)
        workout(3, 40, bench to listOf(lift(100.0, 1)))
        launchAndOpenProgress {
            openGraph("Test Bench")
            compose.waitForTag(TestTags.GRAPH_SINGLE)
            compose.onNodeWithText("Log this exercise again to see a trend.").assertIsDisplayed()
            compose.onNode(hasText("100 kg") and hasAnyAncestor(hasTestTag(TestTags.GRAPH_SINGLE))).assertIsDisplayed()
            assertTrue(compose.onAllNodes(hasTestTag(TestTags.CHART_LINE)).fetchSemanticsNodes().isEmpty())
            // Records and recent sets are still there.
            compose.onNodeWithText("Personal records").assertIsDisplayed()
            compose.onNodeWithText("Recent sets").assertIsDisplayed()
        }
    }

    @Test
    fun aPaceOnlyExerciseShowsPaceAndRecordsAndRecentSets() {
        val run = exercise("Test Run", FieldType.DISTANCE, FieldType.DURATION, FieldType.PACE)
        // 5 km in 25:00 is a 5:00 pace; 6 km in 27:00 is 4:30.
        workout(10, 40, run to listOf(SetValues(distanceM = 5000.0, durationS = 1500.0, speedMps = 5000.0 / 1500.0)))
        workout(3, 40, run to listOf(SetValues(distanceM = 6000.0, durationS = 1620.0, speedMps = 6000.0 / 1620.0)))
        launchAndOpenProgress {
            compose.waitForTag(TestTags.PROGRESS_LIST)
            compose.onNodeWithTag(TestTags.progressRow("Test Run")).assertTextContains("Best pace: 4:30 min/km", substring = true)
            openGraph("Test Run")
            compose.waitForTag(TestTags.recordRow("BEST_SPEED"))
            waitForValues(TestTags.CHART_LINE, 2)
            val plotted = values(TestTags.CHART_LINE)!!
            assertEquals(5000.0 / 1500.0, plotted[0], 1e-6)
            assertEquals(6000.0 / 1620.0, plotted[1], 1e-6)
            compose.onNodeWithTag(TestTags.recordRow("BEST_SPEED")).assertTextContains("4:30 min/km", substring = true)
            compose.onNodeWithTag(TestTags.recordRow("BEST_SPEED")).assertTextContains("Best pace", substring = true)
            compose.onNodeWithTag(TestTags.GRAPH_RECENT).performScrollTo()
            compose.onNode(hasText("6.00 km", substring = true) and hasAnyAncestor(hasTestTag(TestTags.GRAPH_RECENT))).assertIsDisplayed()
        }
    }

    @Test
    fun valuesFollowTheUnitSetting() {
        val bench = exercise("Test Bench", FieldType.WEIGHT, FieldType.REPS)
        workout(20, 40, bench to listOf(lift(100.0, 1)))
        workout(5, 40, bench to listOf(lift(100.0, 1)))
        runBlocking { container.writes.run { container.settings.setWeightUnit(WeightUnit.LB) } }
        launchAndOpenProgress {
            compose.waitForTag(TestTags.PROGRESS_LIST)
            compose.onNodeWithTag(TestTags.progressRow("Test Bench")).assertTextContains("220.46 lb", substring = true)
            openGraph("Test Bench")
            compose.waitForTag(TestTags.recordRow("HEAVIEST_WEIGHT"))
            compose.onNodeWithTag(TestTags.recordRow("HEAVIEST_WEIGHT")).assertTextContains("220.46 lb", substring = true)
        }
    }

    @Test
    fun deletingAWorkoutRemovesItsPointWhileTheGraphIsOpen() {
        val bench = exercise("Test Bench", FieldType.WEIGHT, FieldType.REPS)
        workout(20, 40, bench to listOf(lift(100.0, 5)))
        workout(10, 40, bench to listOf(lift(105.0, 5)))
        val newest = workout(2, 40, bench to listOf(lift(110.0, 5)))
        launchAndOpenProgress {
            openGraph("Test Bench")
            waitForValues(TestTags.CHART_LINE, 3)
            runBlocking { container.writes.run { container.workouts.deleteWorkout(newest) } }
            waitForValues(TestTags.CHART_LINE, 2)
            assertEquals(listOf(100.0 * (1 + 5 / 30.0), 105.0 * (1 + 5 / 30.0)), values(TestTags.CHART_LINE))
        }
    }

    @Test
    fun overviewUpdatesWhenAWorkoutIsDeleted() {
        val bench = exercise("Test Bench", FieldType.WEIGHT, FieldType.REPS)
        workout(1, 40, bench to listOf(lift(100.0, 5)))
        val other = workout(0, 40, bench to listOf(lift(105.0, 5)))
        launchAndOpenProgress {
            compose.waitUntil(10_000) { values(TestTags.CHART_WORKOUTS)?.sum() == 2.0 }
            runBlocking { container.writes.run { container.workouts.deleteWorkout(other) } }
            compose.waitUntil(10_000) { values(TestTags.CHART_WORKOUTS)?.sum() == 1.0 }
        }
    }

    @Test
    fun rangeBoundaryIsThirtyDays() {
        val bench = exercise("Test Bench", FieldType.WEIGHT, FieldType.REPS)
        workout(31, 40, bench to listOf(lift(50.0, 5)))
        workout(29, 40, bench to listOf(lift(55.0, 5)))
        workout(5, 40, bench to listOf(lift(60.0, 5)))
        launchAndOpenProgress {
            openGraph("Test Bench")
            waitForValues(TestTags.CHART_LINE, 3)
            chip(TestTags.rangeChip("ONE_MONTH")).performClick()
            // 31 days ago is out, 29 days ago is in.
            compose.waitUntil(10_000) { graphPoints() == 2 }
            chip(TestTags.rangeChip("ALL")).performClick()
            compose.waitUntil(10_000) { graphPoints() == 3 }
        }
    }

    @Test
    fun oneWorkoutInRangeShowsItsValueAndDate() {
        val bench = exercise("Test Bench", FieldType.WEIGHT, FieldType.REPS)
        workout(100, 40, bench to listOf(lift(100.0, 1)))
        workout(40, 40, bench to listOf(lift(110.0, 1)))
        launchAndOpenProgress {
            openGraph("Test Bench")
            compose.waitForTag(TestTags.GRAPH_RANGE_SINGLE)
            compose.onNodeWithText("Only one workout in this range.").assertIsDisplayed()
            compose.onNode(hasText("110 kg") and hasAnyAncestor(hasTestTag(TestTags.GRAPH_RANGE_SINGLE))).assertIsDisplayed()
            val fmt = DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.ENGLISH)
            val date = fmt.format(Instant.ofEpochMilli(startOf(40)).atZone(zone))
            compose.onNode(hasText(date) and hasAnyAncestor(hasTestTag(TestTags.GRAPH_RANGE_SINGLE))).assertIsDisplayed()
            // The chips still work: All shows both workouts.
            chip(TestTags.rangeChip("ALL")).performClick()
            compose.waitUntil(10_000) { graphPoints() == 2 }
        }
    }

    @Test
    fun anEmptyRangeSaysSoAndKeepsTheChips() {
        val bench = exercise("Test Bench", FieldType.WEIGHT, FieldType.REPS)
        workout(200, 40, bench to listOf(lift(100.0, 1)))
        workout(100, 40, bench to listOf(lift(110.0, 1)))
        launchAndOpenProgress {
            openGraph("Test Bench")
            compose.waitForTag(TestTags.GRAPH_RANGE_EMPTY)
            compose.onNodeWithText("No workouts in this range.").assertIsDisplayed()
            chip(TestTags.rangeChip("ONE_YEAR")).performClick()
            compose.waitUntil(10_000) { graphPoints() == 2 }
        }
    }

    @Test
    fun exercisesWithNothingToChartSaySo() {
        val rpe = exercise("Test Effort", FieldType.RPE)
        workout(20, 40, rpe to listOf(SetValues(rpe = 8.0)))
        workout(5, 40, rpe to listOf(SetValues(rpe = 9.0)))
        launchAndOpenProgress {
            openGraph("Test Effort")
            compose.waitForTag(TestTags.GRAPH_NO_METRIC)
            compose.onNodeWithText("Nothing to chart for this exercise yet.").assertIsDisplayed()
            assertTrue(compose.onAllNodes(hasText("Log this exercise again to see a trend.")).fetchSemanticsNodes().isEmpty())
            assertTrue(compose.onAllNodes(tagStartsWith(TestTags.METRIC_CHIP_PREFIX)).fetchSemanticsNodes().isEmpty())
        }
    }

    @Test
    fun editingAPastWorkoutUpdatesThePlottedValue() {
        val bench = exercise("Test Bench", FieldType.WEIGHT, FieldType.REPS)
        workout(20, 40, bench to listOf(lift(100.0, 5)))
        val newest = workout(5, 40, bench to listOf(lift(110.0, 5)))
        launchAndOpenProgress {
            openGraph("Test Bench")
            waitForValues(TestTags.CHART_LINE, 2)
            chip(TestTags.metricChip("HEAVIEST_WEIGHT")).performClick()
            compose.waitUntil(10_000) { values(TestTags.CHART_LINE) == listOf(100.0, 110.0) }
            runBlocking {
                container.writes.run {
                    val setId = container.workouts.getWorkout(newest)!!.exercises.single().sets.single().id
                    container.workouts.setField(setId, FieldType.WEIGHT, 120.0)
                }
            }
            compose.waitUntil(10_000) { values(TestTags.CHART_LINE) == listOf(100.0, 120.0) }
        }
    }

    /** 500 workouts and 20,000 sets in the real database: both screens become ready within 3 s. */
    @Test
    fun bigHistoryOpensQuickly() {
        val data = runBlocking { LargeDataset.generate(container.database) }
        val counts = HashMap<Long, Int>()
        container.database.openHelper.readableDatabase.query(
            "SELECT exerciseId, COUNT(*) FROM workout_exercises GROUP BY exerciseId",
        ).use { c -> while (c.moveToNext()) counts[c.getLong(0)] = c.getInt(1) }
        val mostUsedId = data.exerciseIds.maxByOrNull { counts[it] ?: 0 }!!
        val mostUsedName = runBlocking { container.exercises.get(mostUsedId)!!.name }
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.waitForTag(TestTags.TAB_PROGRESS)
            val t0 = System.nanoTime()
            compose.onNodeWithTag(TestTags.TAB_PROGRESS).performClick()
            compose.waitUntil(3_000) {
                compose.onAllNodes(tagStartsWith(TestTags.PROGRESS_ROW_PREFIX)).fetchSemanticsNodes().isNotEmpty() &&
                    values(TestTags.CHART_WORKOUTS)?.size == 12
            }
            val overviewMs = (System.nanoTime() - t0) / 1_000_000
            compose.onNodeWithTag(TestTags.PROGRESS_LIST).performScrollToNode(hasTestTag(TestTags.progressRow(mostUsedName)))
            val t1 = System.nanoTime()
            compose.onNodeWithTag(TestTags.progressRow(mostUsedName)).performClick()
            compose.waitUntil(3_000) {
                compose.onAllNodes(hasTestTag(TestTags.CHART_LINE)).fetchSemanticsNodes().isNotEmpty() ||
                    compose.onAllNodes(hasTestTag(TestTags.GRAPH_RANGE_EMPTY)).fetchSemanticsNodes().isNotEmpty()
            }
            val graphMs = (System.nanoTime() - t1) / 1_000_000
            // The data ends in mid 2025, so open "All" to plot the whole history.
            val t2 = System.nanoTime()
            chip(TestTags.rangeChip("ALL")).performClick()
            compose.waitUntil(3_000) { (graphPoints() ?: 0) > 100 }
            val allMs = (System.nanoTime() - t2) / 1_000_000
            Log.i("ProgressTest", "PERF overview=${overviewMs}ms graph=${graphMs}ms graphAllRange=${allMs}ms points=${graphPoints()}")
            assertTrue("overview $overviewMs ms", overviewMs < 3_000)
            assertTrue("graph $graphMs ms", graphMs < 3_000)
        }
    }
}
