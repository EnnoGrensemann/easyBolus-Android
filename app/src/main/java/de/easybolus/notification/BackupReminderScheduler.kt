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
import de.easybolus.data.settings.SettingsRepository
import de.easybolus.data.settings.UserSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

object BackupReminderScheduler {

    const val ACTION_SHOW_BACKUP_REMINDER = "de.easybolus.ACTION_SHOW_BACKUP_REMINDER"
    const val EXTRA_OPEN_BACKUP_SETTINGS = "extra_open_backup_settings"

    const val NOTIF_ID_BACKUP = 3200
    private const val REQUEST_CODE_BACKUP_ALARM = 3201
    private const val DAY_MS = 24L * 3600_000L

    private const val PREFS_NAME = "easybolus_backup_reminder_state"
    private const val KEY_ENABLED_AT = "enabled_at_ms"

    private val bgScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun computeNextTriggerMillis(
        lastBackupMillis: Long,
        enabledAtMillis: Long,
        intervalDays: Int,
        nowMillis: Long
    ): Long {
        val safeDays = intervalDays.coerceIn(1, 90)
        val intervalMs = safeDays * DAY_MS
        val reference = when {
            lastBackupMillis > 0L -> lastBackupMillis
            enabledAtMillis > 0L -> enabledAtMillis
            else -> nowMillis
        }
        val target = reference + intervalMs
        return if (target > nowMillis) target else nowMillis + 60_000L
    }

    fun rescheduleFromSettingsAsync(context: Context) {
        val appContext = context.applicationContext
        bgScope.launch {
            val settings = SettingsRepository(appContext).getCurrentSettings()
            scheduleNext(appContext, settings)
        }
    }

    fun scheduleNext(context: Context, settings: UserSettings) {
        val appContext = context.applicationContext
        if (!settings.backupReminderEnabled) {
            clearEnabledAt(appContext)
            cancelAlarmAndNotification(appContext)
            return
        }
        val now = System.currentTimeMillis()
        var enabledAt = getEnabledAt(appContext)
        if (enabledAt <= 0L) {
            enabledAt = now
            saveEnabledAt(appContext, enabledAt)
        }
        val triggerAt = computeNextTriggerMillis(
            lastBackupMillis = settings.lastBackupTimestampMillis,
            enabledAtMillis = enabledAt,
            intervalDays = settings.backupReminderIntervalDays,
            nowMillis = now
        )
        scheduleAlarmAt(appContext, triggerAt)
    }

    fun onBackupCompleted(context: Context, settings: UserSettings) {
        val appContext = context.applicationContext
        cancelBackupNotification(appContext)
        val now = System.currentTimeMillis()
        saveEnabledAt(appContext, now)
        if (settings.backupReminderEnabled) {
            val updated = settings.copy(lastBackupTimestampMillis = now)
            scheduleNext(appContext, updated)
        }
    }

    internal suspend fun handleAlarmFired(context: Context) {
        val appContext = context.applicationContext
        val settings = SettingsRepository(appContext).getCurrentSettings()
        if (!settings.backupReminderEnabled) {
            cancelAlarmAndNotification(appContext)
            return
        }
        val now = System.currentTimeMillis()
        val intervalMs = settings.backupReminderIntervalDays.coerceIn(1, 90) * DAY_MS
        val ref = if (settings.lastBackupTimestampMillis > 0L) {
            settings.lastBackupTimestampMillis
        } else {
            getEnabledAt(appContext).takeIf { it > 0L } ?: now
        }
        if (now - ref >= intervalMs - 60_000L) {
            showReminderNotification(appContext, settings)
            // Nächste Erinnerung frühestens in 24h, falls noch kein Backup erstellt wurde
            scheduleAlarmAt(appContext, now + DAY_MS)
        } else {
            scheduleNext(appContext, settings)
        }
    }

    private fun scheduleAlarmAt(appContext: Context, triggerAtMillis: Long) {
        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(appContext, BackupReminderReceiver::class.java).apply {
            action = ACTION_SHOW_BACKUP_REMINDER
        }
        val pi = PendingIntent.getBroadcast(
            appContext,
            REQUEST_CODE_BACKUP_ALARM,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi)
    }

    private fun cancelAlarmAndNotification(appContext: Context) {
        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(appContext, BackupReminderReceiver::class.java).apply {
            action = ACTION_SHOW_BACKUP_REMINDER
        }
        val pi = PendingIntent.getBroadcast(
            appContext,
            REQUEST_CODE_BACKUP_ALARM,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pi != null) {
            alarmManager.cancel(pi)
        }
        cancelBackupNotification(appContext)
    }

    private fun getEnabledAt(appContext: Context): Long =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getLong(KEY_ENABLED_AT, 0L)

    private fun saveEnabledAt(appContext: Context, ts: Long) {
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putLong(KEY_ENABLED_AT, ts)
            .apply()
    }

    private fun clearEnabledAt(appContext: Context) {
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_ENABLED_AT)
            .apply()
    }

    private fun cancelBackupNotification(appContext: Context) {
        EasyBolusNotifier.cancelWithGroupSummary(
            context = appContext,
            notificationId = NOTIF_ID_BACKUP,
            groupKey = EasyBolusNotifier.GROUP_BACKUP,
            summaryId = EasyBolusNotifier.NOTIF_ID_BACKUP_SUMMARY
        )
    }

    private fun showReminderNotification(context: Context, settings: UserSettings) {
        EasyBolusNotifier.ensureChannels(context)
        val hasPerm = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!hasPerm) return

        val openBackupIntent = PendingIntent.getActivity(
            context,
            NOTIF_ID_BACKUP,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_OPEN_BACKUP_SETTINGS, true)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val deletePi = EasyBolusNotifier.createDismissPendingIntent(
            context = context,
            groupKey = EasyBolusNotifier.GROUP_BACKUP,
            summaryId = EasyBolusNotifier.NOTIF_ID_BACKUP_SUMMARY,
            notificationId = NOTIF_ID_BACKUP
        )

        val intervalLabel = when (settings.backupReminderIntervalDays) {
            3 -> context.getString(R.string.settings_backup_interval_3d)
            7 -> context.getString(R.string.settings_backup_interval_7d)
            14 -> context.getString(R.string.settings_backup_interval_14d)
            30 -> context.getString(R.string.settings_backup_interval_30d)
            else -> "${settings.backupReminderIntervalDays} Tage"
        }

        val body = if (settings.lastBackupTimestampMillis > 0L) {
            context.getString(R.string.notif_backup_body, intervalLabel)
        } else {
            context.getString(R.string.notif_backup_body_never)
        }

        val notification = NotificationCompat.Builder(context, EasyBolusNotifier.CHANNEL_BACKUP_REMINDER)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(context.getString(R.string.notif_backup_title))
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setGroup(EasyBolusNotifier.GROUP_BACKUP)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(openBackupIntent)
            .setDeleteIntent(deletePi)
            .build()

        val summaryNotification = EasyBolusNotifier.buildGroupSummaryNotification(
            context = context,
            channelId = EasyBolusNotifier.CHANNEL_BACKUP_REMINDER,
            groupKey = EasyBolusNotifier.GROUP_BACKUP,
            title = context.getString(R.string.notif_channel_backup),
            smallIconRes = R.mipmap.ic_launcher,
            priority = NotificationCompat.PRIORITY_DEFAULT,
            autoCancel = true,
            contentIntent = openBackupIntent
        )

        val nm = NotificationManagerCompat.from(context)
        nm.notify(NOTIF_ID_BACKUP, notification)
        nm.notify(EasyBolusNotifier.NOTIF_ID_BACKUP_SUMMARY, summaryNotification)
    }
}

class BackupReminderReceiver : BroadcastReceiver() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        when (action) {
            Intent.ACTION_BOOT_COMPLETED -> {
                BackupReminderScheduler.rescheduleFromSettingsAsync(context)
            }
            BackupReminderScheduler.ACTION_SHOW_BACKUP_REMINDER -> {
                val pendingResult = goAsync()
                scope.launch {
                    try {
                        BackupReminderScheduler.handleAlarmFired(context)
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
        }
    }
}
