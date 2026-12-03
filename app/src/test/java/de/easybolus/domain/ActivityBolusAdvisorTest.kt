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
}
