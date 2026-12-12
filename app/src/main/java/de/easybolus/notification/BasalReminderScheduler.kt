package de.easybolus.notification

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import de.easybolus.MainActivity
import de.easybolus.R
import de.easybolus.data.local.DiaryEntryEntity
import de.easybolus.data.local.DiaryEntryType
import de.easybolus.data.local.EasyBolusDatabase
import de.easybolus.data.settings.BasalDaySchedule
import de.easybolus.data.settings.SettingsRepository
import de.easybolus.data.settings.UserSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale

object BasalReminderScheduler {

    const val ACTION_SHOW_BASAL_REMINDER = "de.easybolus.ACTION_SHOW_BASAL_REMINDER"
    const val ACTION_CONFIRM_BASAL = "de.easybolus.ACTION_CONFIRM_BASAL"
    const val ACTION_SNOOZE_BASAL = "de.easybolus.ACTION_SNOOZE_BASAL"
    const val ACTION_DISMISS_BASAL = "de.easybolus.ACTION_DISMISS_BASAL"
    const val EXTRA_OPEN_BASAL_REMINDER = "extra_open_basal_reminder"
    private const val EXTRA_IS_REPEAT = "extra_is_repeat"

    const val NOTIF_ID_BASAL = 3100
    private const val REQUEST_CODE_ALARM = 3101
    private const val REPEAT_INTERVAL_MS = 15 * 60_000L
    private const val MAX_REPEAT_COUNT = 8 // 8 * 15 Min = max. 2 Stunden
    private const val SNOOZE_MINUTES = 30

    private const val PREFS_NAME = "easybolus_basal_reminder_state"
    private const val KEY_REPEAT_COUNT = "repeat_count"
    private const val KEY_PENDING_TRIGGER_AT = "pending_trigger_at"
    private const val KEY_PENDING_IS_REPEAT = "pending_is_repeat"

    private val bgScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun computeNextTriggerMillis(
        now: ZonedDateTime,
        schedule: Map<Int, BasalDaySchedule>,
        skipToday: Boolean = false
    ): Long? {
        val startOffset = if (skipToday) 1 else 0
        for (dayOffset in startOffset..7) {
            val candidateDate = now.toLocalDate().plusDays(dayOffset.toLong())
            val isoDay = candidateDate.dayOfWeek.value // 1 = Montag .. 7 = Sonntag
            val daySchedule = schedule[isoDay] ?: continue
            if (!daySchedule.enabled) continue

            val candidate = candidateDate
                .atTime(daySchedule.hour.coerceIn(0, 23), daySchedule.minute.coerceIn(0, 59))
                .atZone(now.zone)
            if (candidate.isAfter(now)) {
                return candidate.toInstant().toEpochMilli()
            }
        }
        return null
    }

    fun rescheduleFromSettingsAsync(context: Context) {
        val appContext = context.applicationContext
        bgScope.launch {
            val settings = SettingsRepository(appContext).getCurrentSettings()
            if (!settings.basalReminderEnabled) {
                cancelAlarmAndNotification(appContext)
                return@launch
            }
            val nowMs = System.currentTimeMillis()
            val pendingAt = getPendingTriggerAt(appContext)
            if (pendingAt > nowMs) {
                // Aktiven Snooze (+30 Min) oder 15-Min-Repeat bei Prozess-Neustart NICHT überschreiben!
                scheduleAlarmAt(appContext, pendingAt, isRepeat = getPendingIsRepeat(appContext))
                return@launch
            }
            scheduleNext(appContext, settings, skipToday = false)
        }
    }

    fun scheduleNext(context: Context, settings: UserSettings, skipToday: Boolean = false) {
        val appContext = context.applicationContext
        if (!settings.basalReminderEnabled) {
            cancelAlarmAndNotification(appContext)
            return
        }
        val nextMillis = computeNextTriggerMillis(
            now = ZonedDateTime.now(),
            schedule = settings.basalReminderSchedule,
            skipToday = skipToday
        )
        if (nextMillis == null) {
            cancelAlarmAndNotification(appContext)
            return
        }
        clearPendingTrigger(appContext)
        scheduleAlarmAt(appContext, nextMillis, isRepeat = false)
    }

    fun snooze30Min(context: Context) {
        val appContext = context.applicationContext
        cancelBasalNotification(appContext)
        setRepeatCount(appContext, 0)
        val triggerAt = System.currentTimeMillis() + SNOOZE_MINUTES * 60_000L
        savePendingTrigger(appContext, triggerAt, isRepeat = false)
        scheduleAlarmAt(appContext, triggerAt, isRepeat = false)
    }

    suspend fun confirmBasalNow(context: Context, customUnits: Double? = null) {
        val appContext = context.applicationContext
        cancelBasalNotification(appContext)
        cancelPendingAlarm(appContext)
        clearPendingTrigger(appContext)
        setRepeatCount(appContext, 0)

        val settings = SettingsRepository(appContext).getCurrentSettings()
        val finalUnits = (customUnits ?: settings.defaultBasalUnits).coerceAtLeast(0.0)
        if (finalUnits > 0.0) {
            val dao = EasyBolusDatabase.getInstance(appContext).dao()
            val latestBg = dao.getLatestGlucose()
            dao.insertDiaryEntry(
                DiaryEntryEntity(
                    timestampMillis = System.currentTimeMillis(),
                    type = DiaryEntryType.BASAL,
                    basalUnits = finalUnits,
                    bgAtTimeMgDl = latestBg?.mgDl,
                    trendAtTime = latestBg?.trendArrow
                )
            )
            EasyBolusNotifier.refreshAll(appContext, evaluateCorrection = false)
        }
        scheduleNext(appContext, settings, skipToday = true)
    }

    suspend fun dismissToday(context: Context) {
        val appContext = context.applicationContext
        cancelBasalNotification(appContext)
        cancelPendingAlarm(appContext)
        clearPendingTrigger(appContext)
        setRepeatCount(appContext, 0)
        val settings = SettingsRepository(appContext).getCurrentSettings()
        scheduleNext(appContext, settings, skipToday = true)
    }

    fun cancelTodayIfManualBasalLogged(context: Context) {
        val appContext = context.applicationContext
        cancelBasalNotification(appContext)
        cancelPendingAlarm(appContext)
        clearPendingTrigger(appContext)
        setRepeatCount(appContext, 0)
        bgScope.launch {
            val settings = SettingsRepository(appContext).getCurrentSettings()
            if (settings.basalReminderEnabled) {
                scheduleNext(appContext, settings, skipToday = true)
            }
        }
    }

    internal suspend fun handleAlarmFired(context: Context, isRepeat: Boolean) {
        val appContext = context.applicationContext
        clearPendingTrigger(appContext)
        val settings = SettingsRepository(appContext).getCurrentSettings()
        if (!settings.basalReminderEnabled) {
            cancelAlarmAndNotification(appContext)
            return
        }

        if (hasBasalLoggedToday(appContext)) {
            cancelBasalNotification(appContext)
            setRepeatCount(appContext, 0)
            scheduleNext(appContext, settings, skipToday = true)
            return
        }

        val currentRepeat = if (isRepeat) getRepeatCount(appContext) + 1 else 0
        setRepeatCount(appContext, currentRepeat)

        showReminderNotification(appContext, settings.defaultBasalUnits)

        if (currentRepeat < MAX_REPEAT_COUNT) {
            val nextRepeatMillis = System.currentTimeMillis() + REPEAT_INTERVAL_MS
            savePendingTrigger(appContext, nextRepeatMillis, isRepeat = true)
            scheduleAlarmAt(appContext, nextRepeatMillis, isRepeat = true)
        } else {
            setRepeatCount(appContext, 0)
            scheduleNext(appContext, settings, skipToday = true)
        }
    }

    private suspend fun hasBasalLoggedToday(appContext: Context): Boolean {
        val startOfDayMillis = LocalDate.now()
            .atStartOfDay(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()
        val entries = EasyBolusDatabase.getInstance(appContext).dao().getAllDiaryEntries()
        return entries.any {
            it.timestampMillis >= startOfDayMillis &&
                it.type == DiaryEntryType.BASAL &&
                (it.basalUnits ?: 0.0) > 0.0
        }
    }

    private fun scheduleAlarmAt(appContext: Context, triggerAtMillis: Long, isRepeat: Boolean) {
        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(appContext, BasalReminderReceiver::class.java).apply {
            action = ACTION_SHOW_BASAL_REMINDER
            putExtra(EXTRA_IS_REPEAT, isRepeat)
        }
        val pi = PendingIntent.getBroadcast(
            appContext,
            REQUEST_CODE_ALARM,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()
        if (canExact) {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi)
        } else {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi)
        }
    }

    private fun cancelPendingAlarm(appContext: Context) {
        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(appContext, BasalReminderReceiver::class.java).apply {
            action = ACTION_SHOW_BASAL_REMINDER
        }
        val pi = PendingIntent.getBroadcast(
            appContext,
            REQUEST_CODE_ALARM,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pi != null) {
            alarmManager.cancel(pi)
        }
    }

    private fun cancelAlarmAndNotification(appContext: Context) {
        cancelPendingAlarm(appContext)
        clearPendingTrigger(appContext)
        setRepeatCount(appContext, 0)
        cancelBasalNotification(appContext)
    }

    private fun savePendingTrigger(appContext: Context, triggerAtMillis: Long, isRepeat: Boolean) {
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putLong(KEY_PENDING_TRIGGER_AT, triggerAtMillis)
            .putBoolean(KEY_PENDING_IS_REPEAT, isRepeat)
            .apply()
    }

    private fun clearPendingTrigger(appContext: Context) {
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_PENDING_TRIGGER_AT)
            .remove(KEY_PENDING_IS_REPEAT)
            .apply()
    }

    private fun getPendingTriggerAt(appContext: Context): Long =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getLong(KEY_PENDING_TRIGGER_AT, 0L)

    private fun getPendingIsRepeat(appContext: Context): Boolean =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_PENDING_IS_REPEAT, false)

    private fun getRepeatCount(appContext: Context): Int =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_REPEAT_COUNT, 0)

    private fun setRepeatCount(appContext: Context, count: Int) {
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_REPEAT_COUNT, count)
            .apply()
    }

    private fun cancelBasalNotification(appContext: Context) {
        EasyBolusNotifier.cancelWithGroupSummary(
            context = appContext,
            notificationId = NOTIF_ID_BASAL,
            groupKey = EasyBolusNotifier.GROUP_BASAL,
            summaryId = EasyBolusNotifier.NOTIF_ID_BASAL_SUMMARY
        )
    }

    private fun showReminderNotification(context: Context, defaultBasalUnits: Double) {
        EasyBolusNotifier.ensureChannels(context)
        val hasPerm = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!hasPerm) return

        val locale = Locale.getDefault()
        val ieUnit = context.getString(R.string.unit_ie)
        val doseText = if (defaultBasalUnits > 0.0) {
            String.format(locale, "%.1f %s", defaultBasalUnits, ieUnit)
        } else {
            context.getString(R.string.notif_basal_dose_unset)
        }

        val openAppIntent = PendingIntent.getActivity(
            context,
            NOTIF_ID_BASAL,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_OPEN_BASAL_REMINDER, true)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val confirmIntent = PendingIntent.getBroadcast(
            context,
            NOTIF_ID_BASAL + 10,
            Intent(context, BasalReminderReceiver::class.java).apply {
                action = ACTION_CONFIRM_BASAL
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val snoozeIntent = PendingIntent.getBroadcast(
            context,
            NOTIF_ID_BASAL + 20,
            Intent(context, BasalReminderReceiver::class.java).apply {
                action = ACTION_SNOOZE_BASAL
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val dismissIntent = PendingIntent.getBroadcast(
            context,
            NOTIF_ID_BASAL + 30,
            Intent(context, BasalReminderReceiver::class.java).apply {
                action = ACTION_DISMISS_BASAL
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val deletePi = EasyBolusNotifier.createDismissPendingIntent(
            context = context,
            groupKey = EasyBolusNotifier.GROUP_BASAL,
            summaryId = EasyBolusNotifier.NOTIF_ID_BASAL_SUMMARY,
            notificationId = NOTIF_ID_BASAL
        )

        val title = if (defaultBasalUnits > 0.0) {
            context.getString(R.string.notif_basal_title_fmt, doseText)
        } else {
            context.getString(R.string.notif_basal_title)
        }
        val body = context.getString(R.string.notif_basal_body)

        val notification = NotificationCompat.Builder(context, EasyBolusNotifier.CHANNEL_BASAL_REMINDER)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setGroup(EasyBolusNotifier.GROUP_BASAL)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(false)
            .setContentIntent(openAppIntent)
            .setDeleteIntent(deletePi)
            .addAction(0, context.getString(R.string.notif_split_action_confirm), confirmIntent)
            .addAction(0, context.getString(R.string.notif_split_action_snooze), snoozeIntent)
            .addAction(0, context.getString(R.string.notif_split_action_dismiss), dismissIntent)
            .build()

        val summaryNotification = EasyBolusNotifier.buildGroupSummaryNotification(
            context = context,
            channelId = EasyBolusNotifier.CHANNEL_BASAL_REMINDER,
            groupKey = EasyBolusNotifier.GROUP_BASAL,
            title = context.getString(R.string.notif_channel_basal),
            smallIconRes = R.mipmap.ic_launcher,
            priority = NotificationCompat.PRIORITY_HIGH,
            contentIntent = openAppIntent
        )

        val nm = NotificationManagerCompat.from(context)
        nm.notify(NOTIF_ID_BASAL, notification)
        nm.notify(EasyBolusNotifier.NOTIF_ID_BASAL_SUMMARY, summaryNotification)
    }
}

class BasalReminderReceiver : BroadcastReceiver() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        when (action) {
            Intent.ACTION_BOOT_COMPLETED -> {
                BasalReminderScheduler.rescheduleFromSettingsAsync(context)
            }
            BasalReminderScheduler.ACTION_SHOW_BASAL_REMINDER -> {
                val isRepeat = intent.getBooleanExtra("extra_is_repeat", false)
                val pendingResult = goAsync()
                scope.launch {
                    try {
                        BasalReminderScheduler.handleAlarmFired(context, isRepeat)
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
            BasalReminderScheduler.ACTION_CONFIRM_BASAL -> {
                val pendingResult = goAsync()
                scope.launch {
                    try {
                        BasalReminderScheduler.confirmBasalNow(context)
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
            BasalReminderScheduler.ACTION_SNOOZE_BASAL -> {
                BasalReminderScheduler.snooze30Min(context)
            }
            BasalReminderScheduler.ACTION_DISMISS_BASAL -> {
                val pendingResult = goAsync()
                scope.launch {
                    try {
                        BasalReminderScheduler.dismissToday(context)
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
        }
    }
}
