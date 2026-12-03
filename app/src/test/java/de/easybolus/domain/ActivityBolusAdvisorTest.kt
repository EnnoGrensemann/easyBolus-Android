package de.easybolus.domain

import de.easybolus.data.settings.UserSettings
import org.junit.Assert.assertEquals
import org.junit.Test

class ActivityBolusAdvisorTest {

    @Test
    fun suggestsNoneWhenBelowThresholds() {
        val level = ActivityBolusAdvisor.suggestLevel(
            stepsLast90m = 800L,
            activeKcalLast90m = 50.0,
            hasRecentWorkoutIn3h = false
        )
        assertEquals(ActivityLevel.NONE, level)
    }

    @Test
    fun suggestsLightForStepsOrModerateKcal() {
        val bySteps = ActivityBolusAdvisor.suggestLevel(
            stepsLast90m = 1600L,
            activeKcalLast90m = 40.0,
            hasRecentWorkoutIn3h = false
        )
        val byKcal = ActivityBolusAdvisor.suggestLevel(
            stepsLast90m = 500L,
            activeKcalLast90m = 130.0,
            hasRecentWorkoutIn3h = false
        )
        assertEquals(ActivityLevel.LIGHT, bySteps)
        assertEquals(ActivityLevel.LIGHT, byKcal)
    }

    @Test
    fun suggestsIntenseForWorkoutOrHighKcal() {
        val byWorkout = ActivityBolusAdvisor.suggestLevel(
            stepsLast90m = 100L,
            activeKcalLast90m = 20.0,
            hasRecentWorkoutIn3h = true
        )
        val byKcal = ActivityBolusAdvisor.suggestLevel(
            stepsLast90m = 2000L,
            activeKcalLast90m = 320.0,
            hasRecentWorkoutIn3h = false
        )
        assertEquals(ActivityLevel.INTENSE, byWorkout)
        assertEquals(ActivityLevel.INTENSE, byKcal)
    }

    @Test
    fun suggestsLightForWalkingWorkout() {
        val level = ActivityBolusAdvisor.suggestLevel(
            stepsLast90m = 900L,
            activeKcalLast90m = 80.0,
            hasRecentWorkoutIn3h = true,
            isLightWorkoutOnly = true
        )
        assertEquals(ActivityLevel.LIGHT, level)
    }

    @Test
    fun bolusCalculatorAppliesActivityReductionBeforeRounding() {
        val settings = UserSettings(
            carbRatio = 10.0,
            isf = 40.0,
            targetBg = 100,
            penStepSize = 0.5
        )
        // 50g KH -> 5.0 IE, BZ 100 -> 0.0 IE Korr. => 5.0 IE
        // Mit 30 % Reduktion -> 3.5 IE
        val res = BolusCalculator.calculate(
            currentBgMgDl = 100,
            carbsGrams = 50.0,
            activeIob = 0.0,
            settings = settings,
            hourOfDay = 12,
            activityReductionPercent = 30
        )
        assertEquals(3.5, res.rawTotal, 0.001)
        assertEquals(3.5, res.recommendedUnits, 0.001)
        assertEquals(30, res.activityReductionPercent)
    }

    @Test
    fun bucketHourlyStepsIgnores24hSummariesAndDeduplicatesSources() {
        val h10 = 1_700_000_000_000L - (1_700_000_000_000L % 3_600_000L)
        val h02 = h10 - 8 * 3_600_000L
        val intervals = listOf(
            // 24h-Tageszusammenfassung (z. B. Samsung Health) -> muss ignoriert werden!
            ActivityBolusAdvisor.StepInterval(h02, h02 + 24 * 3_600_000L, 7400L, "com.sec.android.app.shealth"),
            // Granularer Spaziergang um 10:15–10:45 (1200 Schritte) aus zwei Quellen
            ActivityBolusAdvisor.StepInterval(h10 + 15 * 60_000L, h10 + 45 * 60_000L, 1200L, "com.google.android.apps.fitness"),
            ActivityBolusAdvisor.StepInterval(h10 + 15 * 60_000L, h10 + 45 * 60_000L, 1150L, "com.sec.android.app.shealth")
        )

        val buckets = ActivityBolusAdvisor.bucketHourlySteps(intervals)
        assertEquals(1, buckets.size)
        assertEquals(h10, buckets[0].startMillis)
        assertEquals(1200L, buckets[0].steps)
        assertEquals(0L, ActivityBolusAdvisor.stepsInWindow(intervals, h02, h02 + 3_600_000L))
    }
}
