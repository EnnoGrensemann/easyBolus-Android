package de.easybolus.data.health

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.Record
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

    private suspend inline fun <reified T : Record> readAllRecords(
        client: HealthConnectClient,
        timeRangeFilter: TimeRangeFilter,
        maxPages: Int = 25
    ): List<T> {
        val result = mutableListOf<T>()
        var pageToken: String? = null
        var page = 0
        do {
            val response = client.readRecords(
                ReadRecordsRequest(
                    recordType = T::class,
                    timeRangeFilter = timeRangeFilter,
                    ascendingOrder = false,
                    pageSize = 1000,
                    pageToken = pageToken
                )
            )
            result.addAll(response.records)
            pageToken = response.pageToken
            page++
        } while (pageToken != null && page < maxPages)
        return result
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
        val range7d = TimeRangeFilter.between(start7d, nowInstant)

        // 1. Granulare Schritte der letzten 7 Tage vollständig über alle Seiten (pageToken) lesen
        val stepIntervals = runCatching {
            readAllRecords<StepsRecord>(client, range7d).map { record ->
                ActivityBolusAdvisor.StepInterval(
                    startMillis = record.startTime.toEpochMilli(),
                    endMillis = record.endTime.toEpochMilli(),
                    count = record.count,
                    sourcePackage = record.metadata.dataOrigin.packageName
                )
            }
        }.getOrDefault(emptyList())

        val buckets = ActivityBolusAdvisor.bucketHourlySteps(stepIntervals)

        // 2. Workouts der letzten 7 Tage vollständig über alle Seiten lesen
        val workouts = runCatching {
            readAllRecords<ExerciseSessionRecord>(client, range7d).map { record ->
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
                    metrics = setOf(ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL),
                    timeRangeFilter = TimeRangeFilter.between(start90m, nowInstant)
                )
            )
        }.getOrNull()

        val steps90m = ActivityBolusAdvisor.stepsInWindow(
            intervals = stepIntervals,
            fromMillis = start90m.toEpochMilli(),
            toMillis = nowMillis
        )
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
