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

    private const val MAX_GRANULAR_INTERVAL_MS = 2L * 3600_000L
    private const val HOUR_MS = 3600_000L

    data class StepInterval(
        val startMillis: Long,
        val endMillis: Long,
        val count: Long,
        val sourcePackage: String = ""
    )

    /**
     * Aggregiert nur granulare Schritt-Intervalle (<= 2 Std.) in lokale Stunden-Buckets,
     * damit 24h-Tageszusammenfassungen nicht gleichmäßig auf die Nacht verteilt werden.
     * Bei mehreren Quellen pro Stunde wird das Maximum genommen (kein Doppelzählen).
     */
    fun bucketHourlySteps(intervals: List<StepInterval>): List<ActivityBucket> {
        val granular = intervals.filter {
            it.count > 0L && (it.endMillis - it.startMillis) in 1L..MAX_GRANULAR_INTERVAL_MS
        }
        if (granular.isEmpty()) return emptyList()

        val perSourceHour = mutableMapOf<String, MutableMap<Long, Double>>()
        for (item in granular) {
            val totalDuration = (item.endMillis - item.startMillis).toDouble()
            val hourMap = perSourceHour.getOrPut(item.sourcePackage) { mutableMapOf() }
            var hourStart = (item.startMillis / HOUR_MS) * HOUR_MS
            while (hourStart < item.endMillis) {
                val hourEnd = hourStart + HOUR_MS
                val overlapStart = maxOf(item.startMillis, hourStart)
                val overlapEnd = minOf(item.endMillis, hourEnd)
                if (overlapEnd > overlapStart) {
                    val fraction = (overlapEnd - overlapStart) / totalDuration
                    hourMap[hourStart] = (hourMap[hourStart] ?: 0.0) + item.count * fraction
                }
                hourStart = hourEnd
            }
        }

        val allHours = perSourceHour.values.flatMap { it.keys }.toSortedSet()
        return allHours.mapNotNull { hourStart ->
            val maxSteps = perSourceHour.values.maxOfOrNull { it[hourStart] ?: 0.0 }?.toLong() ?: 0L
            if (maxSteps <= 0L) null
            else ActivityBucket(
                startMillis = hourStart,
                endMillis = hourStart + HOUR_MS,
                steps = maxSteps,
                activeKcal = 0.0
            )
        }
    }

    fun stepsInWindow(intervals: List<StepInterval>, fromMillis: Long, toMillis: Long): Long {
        val granular = intervals.filter {
            it.count > 0L && (it.endMillis - it.startMillis) in 1L..MAX_GRANULAR_INTERVAL_MS
        }
        if (granular.isEmpty()) return 0L
        val perSource = mutableMapOf<String, Double>()
        for (item in granular) {
            val overlapStart = maxOf(item.startMillis, fromMillis)
            val overlapEnd = minOf(item.endMillis, toMillis)
            if (overlapEnd > overlapStart) {
                val fraction = (overlapEnd - overlapStart).toDouble() / (item.endMillis - item.startMillis)
                perSource[item.sourcePackage] = (perSource[item.sourcePackage] ?: 0.0) + item.count * fraction
            }
        }
        return perSource.values.maxOfOrNull { it }?.toLong() ?: 0L
    }
}
