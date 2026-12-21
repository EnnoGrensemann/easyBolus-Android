package de.easybolus.ui

import android.app.Application
import android.content.Intent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.easybolus.data.health.HealthConnectManager
import de.easybolus.data.health.HealthConnectSnapshot
import de.easybolus.data.juggluco.JugglucoRawEntry
import de.easybolus.data.juggluco.JugglucoRawLogStore
import de.easybolus.data.local.DiaryEntryEntity
import de.easybolus.data.local.DiaryEntryType
import de.easybolus.data.local.EasyBolusDatabase
import de.easybolus.data.local.GlucoseReadingEntity
import de.easybolus.data.local.TrendArrow
import de.easybolus.data.settings.SettingsRepository
import de.easybolus.data.settings.UserSettings
import de.easybolus.data.update.AppUpdateChecker
import de.easybolus.data.update.AppUpdateInstaller
import de.easybolus.data.update.AppUpdateUiState
import de.easybolus.data.update.UpdateCheckResult
import de.easybolus.domain.ActivityBucket
import de.easybolus.domain.BolusCalculationResult
import de.easybolus.domain.BolusCalculator
import de.easybolus.domain.IobCobCalculator
import de.easybolus.domain.PredictionKind
import de.easybolus.domain.PredictionStatus
import de.easybolus.domain.RecentActivitySummary
import de.easybolus.domain.TargetRangePrediction
import de.easybolus.domain.TargetRangePredictor
import de.easybolus.domain.WorkoutMarker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar
import kotlin.math.sin

enum class StatsPeriod {
    TODAY,
    HOURS_24,
    DAYS_7,
    DAYS_90
}

data class PeriodStats(
    val readingCount: Int = 0,
    val averageBg: Double? = null,
    val gmiPercent: Double? = null,
    val timeInRangePercent: Double? = null,
    val timeBelowPercent: Double? = null,
    val timeAbovePercent: Double? = null,
    val totalBolusUnits: Double = 0.0,
    val avgDailyBolusUnits: Double? = null,
    val totalCarbsGrams: Double = 0.0
)

data class HomeUiState(
    val latestGlucose: GlucoseReadingEntity? = null,
    val latestDeltaMgDl: Int? = null,
    val minutesAgo: Long? = null,
    val chartReadings: List<GlucoseReadingEntity> = emptyList(),
    val chartEntries: List<DiaryEntryEntity> = emptyList(),
    val currentIob: Double = 0.0,
    val currentCob: Double = 0.0,
    val settings: UserSettings = UserSettings(),
    val chartWindowHours: Int = 6,
    val hasJugglucoData: Boolean = false,
    val statsByPeriod: Map<StatsPeriod, PeriodStats> = emptyMap(),
    val targetRangePrediction: TargetRangePrediction = TargetRangePrediction(
        PredictionStatus.UNKNOWN,
        PredictionKind.NO_DATA
    ),
    val sensorRemainingMillis: Long? = null,
    val activityBuckets: List<ActivityBucket> = emptyList(),
    val workouts: List<WorkoutMarker> = emptyList(),
    val recentActivitySummary: RecentActivitySummary = RecentActivitySummary()
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val dao = EasyBolusDatabase.getInstance(application).dao()
    private val settingsRepo = SettingsRepository(application)
    private val healthSnapshotFlow = MutableStateFlow(HealthConnectSnapshot())
    private val _updateUiState = MutableStateFlow(
        AppUpdateUiState(currentVersionName = AppUpdateChecker.getCurrentVersionName(application))
    )
    val updateUiState: StateFlow<AppUpdateUiState> = _updateUiState.asStateFlow()
    private var hasAutoCheckedUpdate = false

    val jugglucoRawLog: StateFlow<List<JugglucoRawEntry>> = JugglucoRawLogStore.entries

    private val tickerFlow = flow {
        while (true) {
            emit(System.currentTimeMillis())
            delay(30_000L)
        }
    }

    private val windowHours = 6
    private val maxChartHistoryDays = 7
    private val statsHistoryDays = 90
    private val sinceMillis = System.currentTimeMillis() - statsHistoryDays * 24L * 3600_000L

    val settingsFlow: StateFlow<UserSettings> = settingsRepo.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserSettings())

    val allDiaryEntries: StateFlow<List<DiaryEntryEntity>> = dao.observeAllDiaryEntries()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val reportReadings90d: StateFlow<List<GlucoseReadingEntity>> = dao.observeGlucoseSince(sinceMillis)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val pendingSplits: StateFlow<List<de.easybolus.notification.PendingSplitBolus>> =
        de.easybolus.notification.PendingSplitStore.changes
            .map { de.easybolus.notification.PendingSplitStore.loadAll(application) }
            .stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(5000),
                de.easybolus.notification.PendingSplitStore.loadAll(application)
            )

    init {
        val rawEntries = JugglucoRawLogStore.ensureLoaded(application)
        viewModelScope.launch {
            val existing = settingsRepo.getCurrentSettings()
            if (existing.sensorStartedAtMillis <= 0L) {
                val rawStart = rawEntries.firstNotNullOfOrNull { entry ->
                    entry.extras["com.eveningoutpost.dexdrip.Extras.SensorStartedAt"]?.toLongOrNull()
                }
                if (rawStart != null && rawStart > 0L) {
                    val normalized = if (rawStart < 10_000_000_000L) rawStart * 1000L else rawStart
                    if (settingsRepo.updateSensorStartedAtIfNewer(normalized)) {
                        de.easybolus.notification.SensorExpiryScheduler.scheduleNext(
                            context = application,
                            settings = settingsRepo.getCurrentSettings()
                        )
                    }
                }
            }
        }
        viewModelScope.launch {
            settingsRepo.settingsFlow
                .map { it.healthConnectEnabled }
                .distinctUntilChanged()
                .collect {
                    refreshHealthConnect()
                }
        }
    }

    fun refreshHealthConnect() {
        viewModelScope.launch {
            val currentSettings = settingsRepo.getCurrentSettings()
            if (!currentSettings.healthConnectEnabled) {
                healthSnapshotFlow.value = HealthConnectSnapshot()
                return@launch
            }
            healthSnapshotFlow.value = HealthConnectManager.loadLast7DaysSnapshot(getApplication())
        }
    }

    val homeUiState: StateFlow<HomeUiState> = combine(
        dao.observeLatestGlucose(),
        reportReadings90d,
        allDiaryEntries,
        settingsRepo.settingsFlow,
        combine(tickerFlow, healthSnapshotFlow) { now, health -> now to health }
    ) { latest, readings, entries, settings, (now, health) ->
        val chartCutoff = now - maxChartHistoryDays * 24L * 3600_000L
        val recentReadings = readings.filter { it.timestampMillis >= chartCutoff }
        val recentEntries = entries.filter { it.timestampMillis >= chartCutoff }.sortedBy { it.timestampMillis }
        val currentIob = IobCobCalculator.calculateExponentialIob(
            entries = entries,
            atTimeMillis = now,
            diaHours = settings.diaHours,
            peakMinutes = settings.insulinType.peakMinutes
        )
        val currentCob = IobCobCalculator.calculateLinearCob(entries, now, settings.carbAbsorptionHours)
        val minsAgo = latest?.let { ((now - it.timestampMillis) / 60_000L).coerceAtLeast(0L) }
        val latestDelta = latest?.let { cur ->
            val prev = readings.lastOrNull { it.timestampMillis < cur.timestampMillis }
            if (prev != null && (cur.timestampMillis - prev.timestampMillis) <= 30 * 60_000L) {
                cur.mgDl - prev.mgDl
            } else {
                null
            }
        }
        val hasJuggluco = readings.any { it.source != "Demo" && it.source != "Manual" } ||
            (latest != null && latest.source != "Demo" && latest.source != "Manual")

        val todayStart = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        val statsMap = mapOf(
            StatsPeriod.TODAY to computePeriodStats(
                readings = readings,
                entries = entries,
                fromMillis = todayStart,
                toMillis = now,
                settings = settings,
                maxDaysForAvg = null
            ),
            StatsPeriod.HOURS_24 to computePeriodStats(
                readings = readings,
                entries = entries,
                fromMillis = now - 24L * 3600_000L,
                toMillis = now,
                settings = settings,
                maxDaysForAvg = 1.0
            ),
            StatsPeriod.DAYS_7 to computePeriodStats(
                readings = readings,
                entries = entries,
                fromMillis = now - 7L * 24L * 3600_000L,
                toMillis = now,
                settings = settings,
                maxDaysForAvg = 7.0
            ),
            StatsPeriod.DAYS_90 to computePeriodStats(
                readings = readings,
                entries = entries,
                fromMillis = now - 90L * 24L * 3600_000L,
                toMillis = now,
                settings = settings,
                maxDaysForAvg = 90.0
            )
        )

        val isStaleCgm = settings.jugglucoEnabled && (minsAgo ?: 0L) > 15L
        val prediction = TargetRangePredictor.predict(
            readings = recentReadings,
            targetMinMgDl = settings.targetRangeMin,
            targetMaxMgDl = settings.targetRangeMax,
            nowMillis = now,
            isStaleCgm = isStaleCgm,
            currentIob = currentIob,
            currentCob = currentCob,
            isf = settings.isf,
            carbRatio = settings.carbRatio
        )

        val sensorRemaining = if (settings.jugglucoEnabled && settings.sensorStartedAtMillis > 0L) {
            (settings.sensorStartedAtMillis + settings.sensorDurationDays * 24L * 3600_000L) - now
        } else {
            null
        }

        HomeUiState(
            latestGlucose = latest,
            latestDeltaMgDl = latestDelta,
            minutesAgo = minsAgo,
            chartReadings = recentReadings,
            chartEntries = recentEntries,
            currentIob = currentIob,
            currentCob = currentCob,
            settings = settings,
            chartWindowHours = windowHours,
            hasJugglucoData = hasJuggluco,
            statsByPeriod = statsMap,
            targetRangePrediction = prediction,
            sensorRemainingMillis = sensorRemaining,
            activityBuckets = if (settings.healthConnectEnabled) health.activityBuckets else emptyList(),
            workouts = if (settings.healthConnectEnabled) health.workouts else emptyList(),
            recentActivitySummary = if (settings.healthConnectEnabled) health.recentSummary else RecentActivitySummary()
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), HomeUiState())

    private fun computePeriodStats(
        readings: List<GlucoseReadingEntity>,
        entries: List<DiaryEntryEntity>,
        fromMillis: Long,
        toMillis: Long,
        settings: UserSettings,
        maxDaysForAvg: Double?
    ): PeriodStats {
        val periodReadings = readings.filter { it.timestampMillis in fromMillis..toMillis }
        val periodEntries = entries.filter { it.timestampMillis in fromMillis..toMillis }

        val count = periodReadings.size
        val avgBg = if (count > 0) periodReadings.map { it.mgDl }.average() else null
        val gmi = avgBg?.let { 3.31 + 0.02392 * it }
        val belowCount = periodReadings.count { it.mgDl < settings.targetRangeMin }
        val aboveCount = periodReadings.count { it.mgDl > settings.targetRangeMax }
        val inRangeCount = count - belowCount - aboveCount

        val totalBolus = periodEntries.sumOf { it.bolusUnits ?: 0.0 }
        val totalCarbs = periodEntries.sumOf { it.carbsGrams ?: 0.0 }

        val avgDailyBolus = maxDaysForAvg?.let { maxDays ->
            val earliestEntry = periodEntries.minOfOrNull { it.timestampMillis }
            val earliestReading = periodReadings.minOfOrNull { it.timestampMillis }
            val earliest = listOfNotNull(earliestEntry, earliestReading).minOrNull()
            val spannedDays = if (earliest != null) {
                (((toMillis - earliest).toDouble() / (24.0 * 3600_000.0)).coerceIn(1.0, maxDays))
            } else {
                maxDays
            }
            totalBolus / spannedDays
        }

        return PeriodStats(
            readingCount = count,
            averageBg = avgBg,
            gmiPercent = gmi,
            timeInRangePercent = if (count > 0) inRangeCount * 100.0 / count else null,
            timeBelowPercent = if (count > 0) belowCount * 100.0 / count else null,
            timeAbovePercent = if (count > 0) aboveCount * 100.0 / count else null,
            totalBolusUnits = totalBolus,
            avgDailyBolusUnits = avgDailyBolus,
            totalCarbsGrams = totalCarbs
        )
    }

    fun calculateBolus(
        bgMgDl: Int,
        carbsGrams: Double,
        activityReductionPercent: Int = 0
    ): BolusCalculationResult {
        val state = homeUiState.value
        return BolusCalculator.calculate(
            currentBgMgDl = bgMgDl,
            carbsGrams = carbsGrams,
            activeIob = state.currentIob,
            settings = state.settings,
            activeCob = state.currentCob,
            activityReductionPercent = activityReductionPercent
        )
    }

    fun saveManualGlucose(mgDl: Int, timestampMillis: Long = System.currentTimeMillis()) {
        if (mgDl <= 0) return
        viewModelScope.launch {
            dao.insertGlucoseReading(
                GlucoseReadingEntity(
                    timestampMillis = timestampMillis,
                    mgDl = mgDl.coerceIn(20, 600),
                    trendArrow = TrendArrow.UNKNOWN,
                    deltaMgDl = 0.0,
                    source = "Manual"
                )
            )
            de.easybolus.notification.EasyBolusNotifier.refreshAll(getApplication(), evaluateCorrection = true)
        }
    }

    fun saveBolusAndCarbs(
        bolusUnits: Double,
        carbsGrams: Double,
        note: String?,
        bgAtTime: Int?,
        timestampMillis: Long = System.currentTimeMillis(),
        carbSpeed: de.easybolus.data.local.CarbSpeed = de.easybolus.data.local.CarbSpeed.NORMAL
    ) {
        viewModelScope.launch {
            val state = homeUiState.value
            val matchedReading = state.chartReadings
                .minByOrNull { kotlin.math.abs(it.timestampMillis - timestampMillis) }
                ?.takeIf { kotlin.math.abs(it.timestampMillis - timestampMillis) <= 15 * 60_000L }
                ?: state.latestGlucose?.takeIf { kotlin.math.abs(it.timestampMillis - timestampMillis) <= 15 * 60_000L }
            val bg = bgAtTime ?: matchedReading?.mgDl
            val trend = if (bgAtTime != null && !state.settings.jugglucoEnabled) {
                TrendArrow.UNKNOWN
            } else {
                matchedReading?.trendArrow
            }

            if (!state.settings.jugglucoEnabled && bgAtTime != null && bgAtTime > 0) {
                dao.insertGlucoseReading(
                    GlucoseReadingEntity(
                        timestampMillis = timestampMillis,
                        mgDl = bgAtTime.coerceIn(20, 600),
                        trendArrow = TrendArrow.UNKNOWN,
                        deltaMgDl = 0.0,
                        source = "Manual"
                    )
                )
            }

            if (bolusUnits > 0.0) {
                dao.insertDiaryEntry(
                    DiaryEntryEntity(
                        timestampMillis = timestampMillis,
                        type = DiaryEntryType.BOLUS,
                        bolusUnits = bolusUnits,
                        note = note?.takeIf { it.isNotBlank() },
                        bgAtTimeMgDl = bg,
                        trendAtTime = trend
                    )
                )
                de.easybolus.notification.EasyBolusNotifier.resetCorrectionTimerOnBolus(getApplication())
            }
            if (carbsGrams > 0.0) {
                dao.insertDiaryEntry(
                    DiaryEntryEntity(
                        timestampMillis = timestampMillis + 1,
                        type = DiaryEntryType.CARBS,
                        carbsGrams = carbsGrams,
                        note = if (bolusUnits <= 0.0) note?.takeIf { it.isNotBlank() } else null,
                        bgAtTimeMgDl = bg,
                        trendAtTime = trend,
                        carbSpeed = carbSpeed
                    )
                )
            }
            de.easybolus.notification.EasyBolusNotifier.refreshAll(getApplication(), evaluateCorrection = false)
        }
    }

    fun saveSplitBolus(
        part1Units: Double,
        part2Units: Double,
        delayMinutes: Int,
        carbsGrams: Double,
        note: String?,
        bgAtTime: Int?,
        timestampMillis: Long = System.currentTimeMillis(),
        carbSpeed: de.easybolus.data.local.CarbSpeed = de.easybolus.data.local.CarbSpeed.NORMAL
    ) {
        viewModelScope.launch {
            val state = homeUiState.value
            val matchedReading = state.chartReadings
                .minByOrNull { kotlin.math.abs(it.timestampMillis - timestampMillis) }
                ?.takeIf { kotlin.math.abs(it.timestampMillis - timestampMillis) <= 15 * 60_000L }
                ?: state.latestGlucose?.takeIf { kotlin.math.abs(it.timestampMillis - timestampMillis) <= 15 * 60_000L }
            val bg = bgAtTime ?: matchedReading?.mgDl
            val trend = if (bgAtTime != null && !state.settings.jugglucoEnabled) {
                TrendArrow.UNKNOWN
            } else {
                matchedReading?.trendArrow
            }

            if (!state.settings.jugglucoEnabled && bgAtTime != null && bgAtTime > 0) {
                dao.insertGlucoseReading(
                    GlucoseReadingEntity(
                        timestampMillis = timestampMillis,
                        mgDl = bgAtTime.coerceIn(20, 600),
                        trendArrow = TrendArrow.UNKNOWN,
                        deltaMgDl = 0.0,
                        source = "Manual"
                    )
                )
            }

            val cleanNote = note?.takeIf { it.isNotBlank() }
            if (part1Units > 0.0) {
                val splitNote = if (cleanNote != null) "$cleanNote [Split 1/2]" else "[Split 1/2]"
                dao.insertDiaryEntry(
                    DiaryEntryEntity(
                        timestampMillis = timestampMillis,
                        type = DiaryEntryType.BOLUS,
                        bolusUnits = part1Units,
                        note = splitNote,
                        bgAtTimeMgDl = bg,
                        trendAtTime = trend
                    )
                )
                de.easybolus.notification.EasyBolusNotifier.resetCorrectionTimerOnBolus(getApplication())
            }
            if (carbsGrams > 0.0) {
                dao.insertDiaryEntry(
                    DiaryEntryEntity(
                        timestampMillis = timestampMillis + 1,
                        type = DiaryEntryType.CARBS,
                        carbsGrams = carbsGrams,
                        note = if (part1Units <= 0.0) cleanNote else null,
                        bgAtTimeMgDl = bg,
                        trendAtTime = trend,
                        carbSpeed = carbSpeed
                    )
                )
            }
            if (part2Units > 0.0) {
                de.easybolus.notification.SplitBolusScheduler.schedule(
                    context = getApplication(),
                    part2Units = part2Units,
                    totalUnits = part1Units + part2Units,
                    delayMinutes = delayMinutes,
                    note = cleanNote,
                    bgAtTimeMgDl = bg
                )
            }
            de.easybolus.notification.EasyBolusNotifier.refreshAll(getApplication(), evaluateCorrection = false)
        }
    }

    fun confirmPendingSplit(splitId: Int, adjustedUnits: Double) {
        viewModelScope.launch {
            de.easybolus.notification.SplitBolusScheduler.confirmSplitNow(
                context = getApplication(),
                splitId = splitId,
                customUnits = adjustedUnits
            )
        }
    }

    fun snoozePendingSplit(splitId: Int, adjustedUnits: Double) {
        de.easybolus.notification.SplitBolusScheduler.snooze30Min(
            context = getApplication(),
            splitId = splitId,
            customUnits = adjustedUnits
        )
    }

    fun dismissPendingSplit(splitId: Int) {
        de.easybolus.notification.SplitBolusScheduler.cancel(getApplication(), splitId)
    }

    fun confirmBasalReminder(adjustedUnits: Double) {
        viewModelScope.launch {
            de.easybolus.notification.BasalReminderScheduler.confirmBasalNow(
                context = getApplication(),
                customUnits = adjustedUnits
            )
        }
    }

    fun snoozeBasalReminder() {
        de.easybolus.notification.BasalReminderScheduler.snooze30Min(getApplication())
    }

    fun dismissBasalReminder() {
        viewModelScope.launch {
            de.easybolus.notification.BasalReminderScheduler.dismissToday(getApplication())
        }
    }

    fun addQuickEntry(
        type: DiaryEntryType,
        bolusUnits: Double? = null,
        carbsGrams: Double? = null,
        basalUnits: Double? = null,
        note: String? = null,
        timestampMillis: Long = System.currentTimeMillis(),
        carbSpeed: de.easybolus.data.local.CarbSpeed? = null
    ) {
        viewModelScope.launch {
            val state = homeUiState.value
            val matchedReading = state.chartReadings
                .minByOrNull { kotlin.math.abs(it.timestampMillis - timestampMillis) }
                ?.takeIf { kotlin.math.abs(it.timestampMillis - timestampMillis) <= 15 * 60_000L }
                ?: state.latestGlucose?.takeIf { kotlin.math.abs(it.timestampMillis - timestampMillis) <= 15 * 60_000L }
            dao.insertDiaryEntry(
                DiaryEntryEntity(
                    timestampMillis = timestampMillis,
                    type = type,
                    bolusUnits = bolusUnits,
                    carbsGrams = carbsGrams,
                    basalUnits = basalUnits,
                    note = note?.takeIf { it.isNotBlank() },
                    bgAtTimeMgDl = matchedReading?.mgDl,
                    trendAtTime = matchedReading?.trendArrow,
                    carbSpeed = carbSpeed
                )
            )
            if ((bolusUnits ?: 0.0) > 0.0) {
                de.easybolus.notification.EasyBolusNotifier.resetCorrectionTimerOnBolus(getApplication())
            }
            if (type == DiaryEntryType.BASAL || (basalUnits ?: 0.0) > 0.0) {
                de.easybolus.notification.BasalReminderScheduler.cancelTodayIfManualBasalLogged(getApplication())
            }
            de.easybolus.notification.EasyBolusNotifier.refreshAll(getApplication(), evaluateCorrection = false)
        }
    }

    fun updateDiaryEntry(entry: DiaryEntryEntity) {
        viewModelScope.launch {
            dao.updateDiaryEntry(entry)
            de.easybolus.notification.EasyBolusNotifier.refreshAll(getApplication(), evaluateCorrection = false)
        }
    }

    fun deleteDiaryEntry(entry: DiaryEntryEntity) {
        viewModelScope.launch {
            dao.deleteDiaryEntry(entry)
            de.easybolus.notification.EasyBolusNotifier.refreshAll(getApplication(), evaluateCorrection = false)
        }
    }

    fun updateSettings(newSettings: UserSettings) {
        viewModelScope.launch {
            settingsRepo.updateSettings(newSettings)
            de.easybolus.notification.BasalReminderScheduler.scheduleNext(
                context = getApplication(),
                settings = newSettings,
                skipToday = false
            )
            de.easybolus.notification.BackupReminderScheduler.scheduleNext(
                context = getApplication(),
                settings = newSettings
            )
            de.easybolus.notification.SensorExpiryScheduler.scheduleNext(
                context = getApplication(),
                settings = newSettings
            )
            de.easybolus.notification.EasyBolusNotifier.refreshAll(getApplication(), evaluateCorrection = false)
        }
    }

    fun recordBackupCompleted() {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            settingsRepo.recordBackupCompleted(now)
            val updated = settingsFlow.value.copy(lastBackupTimestampMillis = now)
            de.easybolus.notification.BackupReminderScheduler.onBackupCompleted(
                context = getApplication(),
                settings = updated
            )
        }
    }

    fun exportAllDataCsv(onReady: (List<GlucoseReadingEntity>, List<DiaryEntryEntity>) -> Unit) {
        viewModelScope.launch {
            val readings = dao.getAllGlucoseReadings()
            val entries = dao.getAllDiaryEntries()
            onReady(readings, entries)
        }
    }

    fun buildFullBackupJson(onReady: (String) -> Unit) {
        viewModelScope.launch {
            val currentSettings = settingsRepo.getCurrentSettings()
            val readings = dao.getAllGlucoseReadings()
            val entries = dao.getAllDiaryEntries()
            val json = de.easybolus.domain.BackupManager.serializeFullBackup(currentSettings, readings, entries)
            onReady(json)
        }
    }

    fun restoreFullBackupJson(json: String, onResult: (Boolean, Int, Int) -> Unit) {
        viewModelScope.launch {
            val payload = de.easybolus.domain.BackupManager.deserializeFullBackup(json)
            if (payload == null) {
                onResult(false, 0, 0)
                return@launch
            }
            payload.settings?.let { importedSettings ->
                settingsRepo.updateSettings(importedSettings)
                de.easybolus.notification.BasalReminderScheduler.scheduleNext(
                    context = getApplication(),
                    settings = importedSettings,
                    skipToday = false
                )
                de.easybolus.notification.BackupReminderScheduler.scheduleNext(
                    context = getApplication(),
                    settings = importedSettings
                )
                de.easybolus.notification.SensorExpiryScheduler.scheduleNext(
                    context = getApplication(),
                    settings = importedSettings
                )
            }
            val diff = de.easybolus.domain.BackupMerger.computeDiff(
                existingReadings = dao.getAllGlucoseReadings(),
                existingEntries = dao.getAllDiaryEntries(),
                incomingReadings = payload.readings,
                incomingEntries = payload.entries
            )
            if (diff.newReadings.isNotEmpty()) {
                dao.insertGlucoseReadings(diff.newReadings)
            }
            if (diff.newEntries.isNotEmpty()) {
                dao.insertDiaryEntries(diff.newEntries)
            }
            de.easybolus.notification.EasyBolusNotifier.refreshAll(getApplication(), evaluateCorrection = false)
            onResult(true, diff.newReadings.size, diff.newEntries.size)
        }
    }

    fun insertDemoData() {
        viewModelScope.launch {
            dao.clearDemoGlucose()
            dao.clearDemoDiary()

            val now = System.currentTimeMillis()
            val readings = (0..72).map { step ->
                val ts = now - (72 - step) * 5 * 60_000L
                val wave = 135.0 + 35.0 * sin(step / 9.0) + (if (step > 60) (step - 60) * 4.0 else 0.0)
                val bg = wave.toInt().coerceIn(70, 235)
                val trend = when {
                    step > 64 -> TrendArrow.UP
                    step % 15 < 5 -> TrendArrow.UP_RIGHT
                    else -> TrendArrow.FLAT
                }
                GlucoseReadingEntity(
                    timestampMillis = ts,
                    mgDl = bg,
                    trendArrow = trend,
                    deltaMgDl = 0.0,
                    source = "Demo"
                )
            }
            dao.insertGlucoseReadings(readings)

            dao.insertDiaryEntry(
                DiaryEntryEntity(
                    timestampMillis = now - 4 * 3600_000L,
                    type = DiaryEntryType.BOLUS,
                    bolusUnits = 1.5,
                    note = "[Demo] Frühstück",
                    bgAtTimeMgDl = 118,
                    trendAtTime = TrendArrow.FLAT
                )
            )
            dao.insertDiaryEntry(
                DiaryEntryEntity(
                    timestampMillis = now - 4 * 3600_000L + 1000,
                    type = DiaryEntryType.CARBS,
                    carbsGrams = 30.0,
                    note = "[Demo] Haferflocken",
                    bgAtTimeMgDl = 118,
                    trendAtTime = TrendArrow.FLAT
                )
            )
            dao.insertDiaryEntry(
                DiaryEntryEntity(
                    timestampMillis = now - 60 * 60_000L,
                    type = DiaryEntryType.BOLUS,
                    bolusUnits = 2.0,
                    note = "[Demo] Mittagessen",
                    bgAtTimeMgDl = 132,
                    trendAtTime = TrendArrow.UP_RIGHT
                )
            )
            dao.insertDiaryEntry(
                DiaryEntryEntity(
                    timestampMillis = now - 60 * 60_000L + 1000,
                    type = DiaryEntryType.CARBS,
                    carbsGrams = 40.0,
                    note = "[Demo] Pasta",
                    bgAtTimeMgDl = 132,
                    trendAtTime = TrendArrow.UP_RIGHT
                )
            )
            de.easybolus.notification.EasyBolusNotifier.refreshAll(getApplication(), evaluateCorrection = false)
        }
    }

    fun clearDemoData() {
        viewModelScope.launch {
            dao.clearDemoGlucose()
            dao.clearDemoDiary()
            de.easybolus.notification.EasyBolusNotifier.refreshAll(getApplication(), evaluateCorrection = false)
        }
    }

    fun clearJugglucoRawLog() {
        JugglucoRawLogStore.clear(getApplication())
    }

    fun checkForUpdates(manual: Boolean = false) {
        if (!manual && hasAutoCheckedUpdate) return
        if (_updateUiState.value.isChecking || _updateUiState.value.isDownloading) return
        if (!manual) hasAutoCheckedUpdate = true

        viewModelScope.launch {
            val currentVer = _updateUiState.value.currentVersionName
            _updateUiState.value = _updateUiState.value.copy(
                isChecking = true,
                lastError = null,
                lastResultUpToDate = false
            )
            val result = withContext(Dispatchers.IO) {
                AppUpdateChecker.checkLatestRelease(currentVer)
            }
            val now = System.currentTimeMillis()
            when (result) {
                is UpdateCheckResult.UpdateAvailable -> {
                    val alreadyDownloaded = withContext(Dispatchers.IO) {
                        AppUpdateChecker.isApkAlreadyDownloaded(getApplication(), result.release)
                    }
                    _updateUiState.value = _updateUiState.value.copy(
                        isChecking = false,
                        availableRelease = result.release,
                        isApkDownloaded = alreadyDownloaded,
                        lastCheckedAtMs = now,
                        lastResultUpToDate = false,
                        lastError = null,
                        isDismissed = false
                    )
                }
                is UpdateCheckResult.UpToDate -> {
                    _updateUiState.value = _updateUiState.value.copy(
                        isChecking = false,
                        availableRelease = null,
                        isApkDownloaded = false,
                        lastCheckedAtMs = now,
                        lastResultUpToDate = true,
                        lastError = null
                    )
                }
                is UpdateCheckResult.Error -> {
                    _updateUiState.value = _updateUiState.value.copy(
                        isChecking = false,
                        lastCheckedAtMs = now,
                        lastResultUpToDate = false,
                        lastError = if (manual) result.message else null
                    )
                }
            }
        }
    }

    fun dismissUpdateDialog() {
        _updateUiState.value = _updateUiState.value.copy(isDismissed = true)
    }

    fun reopenUpdateDialog() {
        if (_updateUiState.value.availableRelease != null) {
            _updateUiState.value = _updateUiState.value.copy(isDismissed = false, lastError = null)
        } else {
            checkForUpdates(manual = true)
        }
    }

    fun downloadAndInstallUpdate(
        onNeedPermission: () -> Unit,
        onLaunchInstall: (Intent) -> Unit
    ) {
        val release = _updateUiState.value.availableRelease ?: return
        val app = getApplication<Application>()

        if (!AppUpdateInstaller.canRequestPackageInstalls(app)) {
            onNeedPermission()
            return
        }

        if (_updateUiState.value.isDownloading) return

        val existingFile = AppUpdateChecker.getDownloadedApkFile(app, release)
        if (AppUpdateChecker.isApkAlreadyDownloaded(app, release)) {
            _updateUiState.value = _updateUiState.value.copy(isApkDownloaded = true, lastError = null)
            onLaunchInstall(AppUpdateInstaller.createInstallApkIntent(app, existingFile))
            return
        }

        viewModelScope.launch {
            _updateUiState.value = _updateUiState.value.copy(
                isDownloading = true,
                downloadProgress = 0f,
                lastError = null
            )
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    AppUpdateChecker.downloadApk(app, release) { progress ->
                        _updateUiState.value = _updateUiState.value.copy(downloadProgress = progress)
                    }
                }
            }
            result.onSuccess { file ->
                _updateUiState.value = _updateUiState.value.copy(
                    isDownloading = false,
                    downloadProgress = 1f,
                    isApkDownloaded = true,
                    lastError = null
                )
                onLaunchInstall(AppUpdateInstaller.createInstallApkIntent(app, file))
            }.onFailure { err ->
                _updateUiState.value = _updateUiState.value.copy(
                    isDownloading = false,
                    downloadProgress = null,
                    lastError = err.localizedMessage ?: "Download fehlgeschlagen"
                )
            }
        }
    }
}
