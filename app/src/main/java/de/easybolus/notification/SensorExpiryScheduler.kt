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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class SensorExpirySchedule(
    val expiryAtMillis: Long,
    val warnAtMillis: Long?
)

object SensorExpiryScheduler {

    const val ACTION_SENSOR_WARN = "de.easybolus.ACTION_SENSOR_EXPIRY_WARN"
    const val ACTION_SENSOR_EXPIRED = "de.easybolus.ACTION_SENSOR_EXPIRED"

    const val NOTIF_ID_SENSOR_WARN = 3301
    const val NOTIF_ID_SENSOR_EXPIRED = 3302
    private const val REQUEST_CODE_WARN = 3311
    private const val REQUEST_CODE_EXPIRED = 3312

    private const val DAY_MS = 24L * 3600_000L
    private const val HOUR_MS = 3600_000L
    private const val PREFS_NAME = "easybolus_sensor_expiry_state"
    private const val KEY_LAST_WARNED = "last_warned_key"
    private const val KEY_LAST_EXPIRED_SENSOR = "last_expired_sensor_ms"

    private val bgScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun computeSchedule(
        sensorStartedAtMillis: Long,
        durationDays: Int,
        warnHours: Int
    ): SensorExpirySchedule? {
        if (sensorStartedAtMillis <= 0L) return null
        val safeDays = durationDays.coerceIn(1, 30)
        val expiryAt = sensorStartedAtMillis + safeDays * DAY_MS
        val warnAt = if (warnHours > 0) {
            val candidate = expiryAt - warnHours.coerceIn(1, 72) * HOUR_MS
            candidate.takeIf { it > sensorStartedAtMillis }
        } else {
            null
        }
        return SensorExpirySchedule(expiryAtMillis = expiryAt, warnAtMillis = warnAt)
    }

    fun rescheduleFromSettingsAsync(context: Context) {
        val appContext = context.applicationContext
        bgScope.launch {
            val settings = SettingsRepository(appContext).getCurrentSettings()
            scheduleNext(appContext, settings)
        }
    }

    fun scheduleNext(context: Context, settings: UserSettings, nowMillis: Long = System.currentTimeMillis()) {
        val appContext = context.applicationContext
        if (!settings.jugglucoEnabled || settings.sensorStartedAtMillis <= 0L) {
            cancelAll(appContext)
            return
        }
        val schedule = computeSchedule(
            sensorStartedAtMillis = settings.sensorStartedAtMillis,
            durationDays = settings.sensorDurationDays,
            warnHours = settings.sensorExpiryWarnHours
        ) ?: run {
            cancelAll(appContext)
            return
        }

        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        // 1. Ablauf-Alarm (immer aktiv, sobald Sensor-Startzeit bekannt ist)
        val lastExpiredSensor = prefs.getLong(KEY_LAST_EXPIRED_SENSOR, 0L)
        if (schedule.expiryAtMillis <= nowMillis) {
            cancelAlarm(appContext, ACTION_SENSOR_EXPIRED, REQUEST_CODE_EXPIRED)
            if (lastExpiredSensor != settings.sensorStartedAtMillis) {
                prefs.edit().putLong(KEY_LAST_EXPIRED_SENSOR, settings.sensorStartedAtMillis).apply()
                showSensorNotification(appContext, isExpired = true, settings = settings, expiryAtMillis = schedule.expiryAtMillis)
            }
        } else {
            if (lastExpiredSensor == settings.sensorStartedAtMillis) {
                // Laufzeit wurde ggf. verlängert -> Benachrichtigungs-Sperre zurücksetzen
                prefs.edit().remove(KEY_LAST_EXPIRED_SENSOR).apply()
            }
            EasyBolusNotifier.cancelWithGroupSummary(
                context = appContext,
                notificationId = NOTIF_ID_SENSOR_EXPIRED,
                groupKey = EasyBolusNotifier.GROUP_SENSOR,
                summaryId = EasyBolusNotifier.NOTIF_ID_SENSOR_SUMMARY
            )
            scheduleAlarmAt(appContext, ACTION_SENSOR_EXPIRED, REQUEST_CODE_EXPIRED, schedule.expiryAtMillis)
        }

        // 2. Vorwarn-Alarm
        val warnAt = schedule.warnAtMillis
        val warnKey = "${settings.sensorStartedAtMillis}_${settings.sensorExpiryWarnHours}"
        val lastWarnedKey = prefs.getString(KEY_LAST_WARNED, null)
        if (warnAt == null || schedule.expiryAtMillis <= nowMillis) {
            cancelAlarm(appContext, ACTION_SENSOR_WARN, REQUEST_CODE_WARN)
            EasyBolusNotifier.cancelWithGroupSummary(
                context = appContext,
                notificationId = NOTIF_ID_SENSOR_WARN,
                groupKey = EasyBolusNotifier.GROUP_SENSOR,
                summaryId = EasyBolusNotifier.NOTIF_ID_SENSOR_SUMMARY
            )
        } else if (warnAt <= nowMillis) {
            cancelAlarm(appContext, ACTION_SENSOR_WARN, REQUEST_CODE_WARN)
            if (lastWarnedKey != warnKey) {
                prefs.edit().putString(KEY_LAST_WARNED, warnKey).apply()
                showSensorNotification(appContext, isExpired = false, settings = settings, expiryAtMillis = schedule.expiryAtMillis)
            }
        } else {
            if (lastWarnedKey == warnKey) {
                prefs.edit().remove(KEY_LAST_WARNED).apply()
            }
            EasyBolusNotifier.cancelWithGroupSummary(
                context = appContext,
                notificationId = NOTIF_ID_SENSOR_WARN,
                groupKey = EasyBolusNotifier.GROUP_SENSOR,
                summaryId = EasyBolusNotifier.NOTIF_ID_SENSOR_SUMMARY
            )
            scheduleAlarmAt(appContext, ACTION_SENSOR_WARN, REQUEST_CODE_WARN, warnAt)
        }
    }

    internal suspend fun handleAlarmFired(context: Context, action: String) {
        val appContext = context.applicationContext
        val settings = SettingsRepository(appContext).getCurrentSettings()
        if (!settings.jugglucoEnabled || settings.sensorStartedAtMillis <= 0L) {
            cancelAll(appContext)
            return
        }
        val schedule = computeSchedule(
            sensorStartedAtMillis = settings.sensorStartedAtMillis,
            durationDays = settings.sensorDurationDays,
            warnHours = settings.sensorExpiryWarnHours
        ) ?: return

        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        when (action) {
            ACTION_SENSOR_WARN -> {
                if (settings.sensorExpiryWarnHours > 0) {
                    val warnKey = "${settings.sensorStartedAtMillis}_${settings.sensorExpiryWarnHours}"
                    prefs.edit().putString(KEY_LAST_WARNED, warnKey).apply()
                    showSensorNotification(appContext, isExpired = false, settings = settings, expiryAtMillis = schedule.expiryAtMillis)
                }
            }
            ACTION_SENSOR_EXPIRED -> {
                prefs.edit().putLong(KEY_LAST_EXPIRED_SENSOR, settings.sensorStartedAtMillis).apply()
                EasyBolusNotifier.cancelWithGroupSummary(
                    context = appContext,
                    notificationId = NOTIF_ID_SENSOR_WARN,
                    groupKey = EasyBolusNotifier.GROUP_SENSOR,
                    summaryId = EasyBolusNotifier.NOTIF_ID_SENSOR_SUMMARY
                )
                showSensorNotification(appContext, isExpired = true, settings = settings, expiryAtMillis = schedule.expiryAtMillis)
            }
        }
    }

    private fun cancelAll(appContext: Context) {
        cancelAlarm(appContext, ACTION_SENSOR_WARN, REQUEST_CODE_WARN)
        cancelAlarm(appContext, ACTION_SENSOR_EXPIRED, REQUEST_CODE_EXPIRED)
        EasyBolusNotifier.cancelWithGroupSummary(
            context = appContext,
            notificationId = NOTIF_ID_SENSOR_WARN,
            groupKey = EasyBolusNotifier.GROUP_SENSOR,
            summaryId = EasyBolusNotifier.NOTIF_ID_SENSOR_SUMMARY
        )
        EasyBolusNotifier.cancelWithGroupSummary(
            context = appContext,
            notificationId = NOTIF_ID_SENSOR_EXPIRED,
            groupKey = EasyBolusNotifier.GROUP_SENSOR,
            summaryId = EasyBolusNotifier.NOTIF_ID_SENSOR_SUMMARY
        )
    }

    private fun scheduleAlarmAt(
        appContext: Context,
        action: String,
        requestCode: Int,
        triggerAtMillis: Long
    ) {
        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(appContext, SensorExpiryReceiver::class.java).apply {
            this.action = action
        }
        val pi = PendingIntent.getBroadcast(
            appContext,
            requestCode,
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

    private fun cancelAlarm(appContext: Context, action: String, requestCode: Int) {
        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(appContext, SensorExpiryReceiver::class.java).apply {
            this.action = action
        }
        val pi = PendingIntent.getBroadcast(
            appContext,
            requestCode,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pi != null) {
            alarmManager.cancel(pi)
        }
    }

    private fun showSensorNotification(
        context: Context,
        isExpired: Boolean,
        settings: UserSettings,
        expiryAtMillis: Long
    ) {
        EasyBolusNotifier.ensureChannels(context)
        val hasPerm = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!hasPerm) return

        val notifId = if (isExpired) NOTIF_ID_SENSOR_EXPIRED else NOTIF_ID_SENSOR_WARN
        val fmt = SimpleDateFormat("dd.MM., HH:mm", Locale.getDefault())
        val expiryStr = fmt.format(Date(expiryAtMillis))

        val title = if (isExpired) {
            context.getString(R.string.notif_sensor_expired_title)
        } else {
            context.getString(R.string.notif_sensor_warn_title)
        }
        val body = if (isExpired) {
            context.getString(R.string.notif_sensor_expired_body, expiryStr)
        } else {
            context.getString(R.string.notif_sensor_warn_body, settings.sensorExpiryWarnHours, expiryStr)
        }

        val openAppIntent = PendingIntent.getActivity(
            context,
            notifId,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val deletePi = EasyBolusNotifier.createDismissPendingIntent(
            context = context,
            groupKey = EasyBolusNotifier.GROUP_SENSOR,
            summaryId = EasyBolusNotifier.NOTIF_ID_SENSOR_SUMMARY,
            notificationId = notifId
        )

        val notification = NotificationCompat.Builder(context, EasyBolusNotifier.CHANNEL_SENSOR_EXPIRY)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setGroup(EasyBolusNotifier.GROUP_SENSOR)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent)
            .setDeleteIntent(deletePi)
            .build()

        val summaryNotification = EasyBolusNotifier.buildGroupSummaryNotification(
            context = context,
            channelId = EasyBolusNotifier.CHANNEL_SENSOR_EXPIRY,
            groupKey = EasyBolusNotifier.GROUP_SENSOR,
            title = context.getString(R.string.notif_channel_sensor),
            smallIconRes = R.mipmap.ic_launcher,
            priority = NotificationCompat.PRIORITY_HIGH,
            autoCancel = true,
            contentIntent = openAppIntent
        )

        val nm = NotificationManagerCompat.from(context)
        nm.notify(notifId, notification)
        nm.notify(EasyBolusNotifier.NOTIF_ID_SENSOR_SUMMARY, summaryNotification)
    }
}

class SensorExpiryReceiver : BroadcastReceiver() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        when (action) {
            Intent.ACTION_BOOT_COMPLETED -> {
                SensorExpiryScheduler.rescheduleFromSettingsAsync(context)
            }
            SensorExpiryScheduler.ACTION_SENSOR_WARN,
            SensorExpiryScheduler.ACTION_SENSOR_EXPIRED -> {
                val pendingResult = goAsync()
                scope.launch {
                    try {
                        SensorExpiryScheduler.handleAlarmFired(context, action)
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
        }
    }
}
