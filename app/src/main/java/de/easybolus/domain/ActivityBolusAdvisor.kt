package de.easybolus.domain

enum class ActivityLevel {
    NONE,
    LIGHT,
    INTENSE
}

data class ActivityBucket(
    val startMillis: Long,
    val endMillis: Long,
    val steps: Long,
    val activeKcal: Double
)

data class WorkoutMarker(
    val startMillis: Long,
    val endMillis: Long,
    val title: String,
    val exerciseType: Int
)

data class RecentActivitySummary(
    val stepsLast90m: Long = 0L,
    val activeKcalLast90m: Double = 0.0,
    val latestWorkoutIn3h: WorkoutMarker? = null,
    val suggestedLevel: ActivityLevel = ActivityLevel.NONE
)

object ActivityBolusAdvisor {

    const val LIGHT_STEPS_THRESHOLD = 1500L
    const val LIGHT_KCAL_THRESHOLD = 120.0
    const val INTENSE_KCAL_THRESHOLD = 300.0

    fun suggestLevel(
        stepsLast90m: Long,
        activeKcalLast90m: Double,
        hasRecentWorkoutIn3h: Boolean,
        isLightWorkoutOnly: Boolean = false
    ): ActivityLevel {
        return when {
            (hasRecentWorkoutIn3h && !isLightWorkoutOnly) || activeKcalLast90m >= INTENSE_KCAL_THRESHOLD -> ActivityLevel.INTENSE
            hasRecentWorkoutIn3h || stepsLast90m >= LIGHT_STEPS_THRESHOLD || activeKcalLast90m >= LIGHT_KCAL_THRESHOLD -> ActivityLevel.LIGHT
            else -> ActivityLevel.NONE
        }
    }

    fun reductionPercentFor(
        level: ActivityLevel,
        lightPercent: Int,
        intensePercent: Int
    ): Int {
        return when (level) {
            ActivityLevel.NONE -> 0
            ActivityLevel.LIGHT -> lightPercent.coerceIn(0, 60)
            ActivityLevel.INTENSE -> intensePercent.coerceIn(0, 60)
        }
    }
}
