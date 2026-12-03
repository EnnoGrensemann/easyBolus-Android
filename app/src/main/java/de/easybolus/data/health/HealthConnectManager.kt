package de.easybolus.data.health

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.request.AggregateGroupByDurationRequest
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import de.easybolus.R
import de.easybolus.domain.ActivityBolusAdvisor
import de.easybolus.domain.ActivityBucket
import de.easybolus.domain.RecentActivitySummary
import de.easybolus.domain.WorkoutMarker
import java.time.Duration
import java.time.Instant

enum class HealthConnectStatus {
    AVAILABLE_GRANTED,
    AVAILABLE_MISSING_PERMISSIONS,
    PROVIDER_UPDATE_REQUIRED,
    UNAVAILABLE
}

data class HealthConnectSnapshot(
    val status: HealthConnectStatus = HealthConnectStatus.UNAVAILABLE,
    val activityBuckets: List<ActivityBucket> = emptyList(),
    val workouts: List<WorkoutMarker> = emptyList(),
    val recentSummary: RecentActivitySummary = RecentActivitySummary()
)

object HealthConnectManager {

    val REQUIRED_PERMISSIONS: Set<String> = setOf(
        HealthPermission.getReadPermission(StepsRecord::class),
        HealthPermission.getReadPermission(ActiveCaloriesBurnedRecord::class),
        HealthPermission.getReadPermission(ExerciseSessionRecord::class)
    )

    fun getSdkStatus(context: Context): Int {
        return runCatching {
            HealthConnectClient.getSdkStatus(context)
        }.getOrDefault(HealthConnectClient.SDK_UNAVAILABLE)
    }

    suspend fun checkStatus(context: Context): HealthConnectStatus {
        return when (getSdkStatus(context)) {
            HealthConnectClient.SDK_UNAVAILABLE -> HealthConnectStatus.UNAVAILABLE
            HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED ->
                HealthConnectStatus.PROVIDER_UPDATE_REQUIRED
            HealthConnectClient.SDK_AVAILABLE -> {
                val client = HealthConnectClient.getOrCreate(context)
                val granted = runCatching {
                    client.permissionController.getGrantedPermissions()
                }.getOrDefault(emptySet())
                if (granted.containsAll(REQUIRED_PERMISSIONS)) {
                    HealthConnectStatus.AVAILABLE_GRANTED
                } else {
                    HealthConnectStatus.AVAILABLE_MISSING_PERMISSIONS
                }
            }
            else -> HealthConnectStatus.UNAVAILABLE
        }
    }

    suspend fun loadLast7DaysSnapshot(context: Context, nowMillis: Long = System.currentTimeMillis()): HealthConnectSnapshot {
        val status = checkStatus(context)
        if (status != HealthConnectStatus.AVAILABLE_GRANTED) {
            return HealthConnectSnapshot(status = status)
        }

        val client = HealthConnectClient.getOrCreate(context)
        val nowInstant = Instant.ofEpochMilli(nowMillis)
        val start7d = nowInstant.minus(Duration.ofDays(7))
        val start90m = nowInstant.minus(Duration.ofMinutes(90))
        val start3h = nowInstant.minus(Duration.ofHours(3))

        // 1. Stündliche Aggregation für den 7-Tage-Graphen
        val buckets = runCatching {
            val response = client.aggregateGroupByDuration(
                AggregateGroupByDurationRequest(
                    metrics = setOf(
                        StepsRecord.COUNT_TOTAL,
                        ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL
                    ),
                    timeRangeFilter = TimeRangeFilter.between(start7d, nowInstant),
                    timeRangeSlicer = Duration.ofHours(1)
                )
            )
            response.mapNotNull { group ->
                val steps = group.result[StepsRecord.COUNT_TOTAL] ?: 0L
                val kcal = group.result[ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL]?.inKilocalories ?: 0.0
                if (steps <= 0L && kcal <= 0.0) {
                    null
                } else {
                    ActivityBucket(
                        startMillis = group.startTime.toEpochMilli(),
                        endMillis = group.endTime.toEpochMilli(),
                        steps = steps,
                        activeKcal = kcal
                    )
                }
            }
        }.getOrDefault(emptyList())

        // 2. Workouts der letzten 7 Tage
        val workouts = runCatching {
            val response = client.readRecords(
                ReadRecordsRequest(
                    recordType = ExerciseSessionRecord::class,
                    timeRangeFilter = TimeRangeFilter.between(start7d, nowInstant)
                )
            )
            response.records.map { record ->
                val customTitle = record.title?.trim()?.takeIf { it.isNotEmpty() }
                val label = customTitle ?: exerciseTypeLabel(context, record.exerciseType)
                WorkoutMarker(
                    startMillis = record.startTime.toEpochMilli(),
                    endMillis = record.endTime.toEpochMilli(),
                    title = label,
                    exerciseType = record.exerciseType
                )
            }.sortedBy { it.startMillis }
        }.getOrDefault(emptyList())

        // 3. Aktuelle Aktivität der letzten 90 Min. für den Bolus-Rechner
        val recentAgg = runCatching {
            client.aggregate(
                AggregateRequest(
                    metrics = setOf(
                        StepsRecord.COUNT_TOTAL,
                        ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL
                    ),
                    timeRangeFilter = TimeRangeFilter.between(start90m, nowInstant)
                )
            )
        }.getOrNull()

        val steps90m = recentAgg?.get(StepsRecord.COUNT_TOTAL) ?: 0L
        val kcal90m = recentAgg?.get(ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL)?.inKilocalories ?: 0.0
        val recentWorkout = workouts.lastOrNull { it.endMillis >= start3h.toEpochMilli() }

        val suggestedLevel = ActivityBolusAdvisor.suggestLevel(
            stepsLast90m = steps90m,
            activeKcalLast90m = kcal90m,
            hasRecentWorkoutIn3h = recentWorkout != null,
            isLightWorkoutOnly = recentWorkout?.exerciseType == ExerciseSessionRecord.EXERCISE_TYPE_WALKING
        )

        return HealthConnectSnapshot(
            status = status,
            activityBuckets = buckets,
            workouts = workouts,
            recentSummary = RecentActivitySummary(
                stepsLast90m = steps90m,
                activeKcalLast90m = kcal90m,
                latestWorkoutIn3h = recentWorkout,
                suggestedLevel = suggestedLevel
            )
        )
    }

    private fun exerciseTypeLabel(context: Context, type: Int): String {
        return when (type) {
            ExerciseSessionRecord.EXERCISE_TYPE_RUNNING,
            ExerciseSessionRecord.EXERCISE_TYPE_RUNNING_TREADMILL -> context.getString(R.string.workout_running)
            ExerciseSessionRecord.EXERCISE_TYPE_WALKING -> context.getString(R.string.workout_walking)
            ExerciseSessionRecord.EXERCISE_TYPE_BIKING,
            ExerciseSessionRecord.EXERCISE_TYPE_BIKING_STATIONARY -> context.getString(R.string.workout_cycling)
            ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_POOL,
            ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_OPEN_WATER -> context.getString(R.string.workout_swimming)
            ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING,
            ExerciseSessionRecord.EXERCISE_TYPE_WEIGHTLIFTING -> context.getString(R.string.workout_strength)
            ExerciseSessionRecord.EXERCISE_TYPE_HIKING -> context.getString(R.string.workout_hiking)
            else -> context.getString(R.string.workout_generic)
        }
    }
}
