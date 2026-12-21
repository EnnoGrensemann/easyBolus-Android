package de.easybolus.notification

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.os.Build
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.IconCompat
import de.easybolus.MainActivity
import de.easybolus.R
import de.easybolus.data.local.EasyBolusDatabase
import de.easybolus.data.local.TrendArrow
import de.easybolus.data.settings.SettingsRepository
import de.easybolus.domain.CorrectionAlertEvaluator
import de.easybolus.domain.CorrectionAlertState
import de.easybolus.domain.GlucoseFormatter
import de.easybolus.domain.IobCobCalculator
import de.easybolus.widget.EasyBolusWidgetProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.Locale

object EasyBolusNotifier {

    private const val LEGACY_CHANNEL_PERSISTENT = "easybolus_persistent_glucose"
    private const val CHANNEL_PERSISTENT = "easybolus_persistent_glucose_v2"
    private const val CHANNEL_CORRECTION = "easybolus_correction_alert"
    const val CHANNEL_SPLIT_REMINDER = "easybolus_split_reminder"
    const val CHANNEL_BASAL_REMINDER = "easybolus_basal_reminder"
    const val CHANNEL_BACKUP_REMINDER = "easybolus_backup_reminder"
    const val CHANNEL_SENSOR_EXPIRY = "easybolus_sensor_expiry"

    const val GROUP_GLUCOSE = "group_glucose"
    const val GROUP_CORRECTION = "group_correction"
    const val GROUP_BOLUS = "group_bolus"
    const val GROUP_BASAL = "group_basal"
    const val GROUP_BACKUP = "group_backup"
    const val GROUP_SENSOR = "group_sensor"

    private const val NOTIF_ID_PERSISTENT = 1001
    private const val NOTIF_ID_PERSISTENT_SUMMARY = 1101
    private const val NOTIF_ID_CORRECTION = 1002
    private const val NOTIF_ID_CORRECTION_SUMMARY = 1102
    const val NOTIF_ID_SPLIT_SUMMARY = 2099
    const val NOTIF_ID_BASAL_SUMMARY = 3150
    const val NOTIF_ID_BACKUP_SUMMARY = 3250
    const val NOTIF_ID_SENSOR_SUMMARY = 3350

    private val ALL_GROUP_SUMMARIES = listOf(
        GROUP_GLUCOSE to NOTIF_ID_PERSISTENT_SUMMARY,
        GROUP_CORRECTION to NOTIF_ID_CORRECTION_SUMMARY,
        GROUP_BOLUS to NOTIF_ID_SPLIT_SUMMARY,
        GROUP_BASAL to NOTIF_ID_BASAL_SUMMARY,
        GROUP_BACKUP to NOTIF_ID_BACKUP_SUMMARY,
        GROUP_SENSOR to NOTIF_ID_SENSOR_SUMMARY
    )

    private const val PREFS_NAME = "easybolus_alert_state"
    private const val KEY_CONDITION_SINCE = "condition_since_ms"
    private const val KEY_LAST_ALERT = "last_alert_ms"

    private const val COLOR_IN_RANGE = 0xFF00A884.toInt()
    private const val COLOR_HIGH = 0xFFFFB300.toInt()
    private const val COLOR_LOW = 0xFFFF1744.toInt()
    private const val COLOR_MUTED = 0xFF9AA0A6.toInt()

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        // Alten IMPORTANCE_LOW-Kanal entfernen (Android blendet Low/Silent-Icons in der Statusleiste aus)
        nm.deleteNotificationChannel(LEGACY_CHANNEL_PERSISTENT)

        // IMPORTANCE_DEFAULT ohne Ton/Vibration -> zeigt den BZ-Wert dauerhaft in der Statusleiste
        val persistentChannel = NotificationChannel(
            CHANNEL_PERSISTENT,
            context.getString(R.string.notif_channel_persistent),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            setShowBadge(false)
            enableVibration(false)
            enableLights(false)
            setSound(null, null)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        val correctionChannel = NotificationChannel(
            CHANNEL_CORRECTION,
            context.getString(R.string.notif_channel_correction),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            enableVibration(true)
        }
        val splitChannel = NotificationChannel(
            CHANNEL_SPLIT_REMINDER,
            context.getString(R.string.notif_channel_split),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            enableVibration(true)
        }
        val basalChannel = NotificationChannel(
            CHANNEL_BASAL_REMINDER,
            context.getString(R.string.notif_channel_basal),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            enableVibration(true)
        }
        val backupChannel = NotificationChannel(
            CHANNEL_BACKUP_REMINDER,
            context.getString(R.string.notif_channel_backup),
            NotificationManager.IMPORTANCE_DEFAULT
        )
        val sensorChannel = NotificationChannel(
            CHANNEL_SENSOR_EXPIRY,
            context.getString(R.string.notif_channel_sensor),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            enableVibration(true)
        }
        nm.createNotificationChannel(persistentChannel)
        nm.createNotificationChannel(correctionChannel)
        nm.createNotificationChannel(splitChannel)
        nm.createNotificationChannel(basalChannel)
        nm.createNotificationChannel(backupChannel)
        nm.createNotificationChannel(sensorChannel)
    }

    fun resetCorrectionTimerOnBolus(context: Context) {
        val now = System.currentTimeMillis()
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putLong(KEY_CONDITION_SINCE, 0L)
            .putLong(KEY_LAST_ALERT, now)
            .apply()
        cancelWithGroupSummary(
            context = context,
            notificationId = NOTIF_ID_CORRECTION,
            groupKey = GROUP_CORRECTION,
            summaryId = NOTIF_ID_CORRECTION_SUMMARY
        )
    }

    fun refreshAllAsync(context: Context, evaluateCorrection: Boolean = false) {
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            refreshAll(context, evaluateCorrection)
        }
    }

    suspend fun refreshAll(context: Context, evaluateCorrection: Boolean = false) {
        ensureChannels(context)
        EasyBolusWidgetProvider.updateWidgetsNow(context)

        val settings = SettingsRepository(context).getCurrentSettings()
        val dao = EasyBolusDatabase.getInstance(context).dao()
        val now = System.currentTimeMillis()
        val latest = dao.getLatestGlucose()
        val recentReadings = dao.getGlucoseSince(now - 2L * 3600_000L)
        val entries = dao.getAllDiaryEntries()

        val iob = IobCobCalculator.calculateExponentialIob(
            entries = entries,
            atTimeMillis = now,
            diaHours = settings.diaHours,
            peakMinutes = settings.insulinType.peakMinutes
        )
        val cob = IobCobCalculator.calculateLinearCob(
            entries = entries,
            atTimeMillis = now,
            absorptionHours = settings.carbAbsorptionHours
        )
        val deltaMgDl = latest?.let { cur ->
            val prev = recentReadings.lastOrNull { it.timestampMillis < cur.timestampMillis }
            if (prev != null && (cur.timestampMillis - prev.timestampMillis) <= 30 * 60_000L) {
                cur.mgDl - prev.mgDl
            } else null
        }

        val nm = NotificationManagerCompat.from(context)
        val hasPerm = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

        // 1. Dauerhafte Benachrichtigung (wie GlucoDataHandler, mit Live-Wert in der Statusleiste)
        if (!settings.persistentNotificationEnabled || !hasPerm) {
            cancelWithGroupSummary(
                context = context,
                notificationId = NOTIF_ID_PERSISTENT,
                groupKey = GROUP_GLUCOSE,
                summaryId = NOTIF_ID_PERSISTENT_SUMMARY
            )
        } else {
            val locale = Locale.getDefault()
            val unit = settings.glucoseUnit
            val ieUnit = context.getString(R.string.unit_ie)
            val minsAgo = latest?.let { ((now - it.timestampMillis) / 60_000L).coerceAtLeast(0L) }
            val isStaleCgm = settings.jugglucoEnabled && (minsAgo ?: 0L) > 15L

            val bgText = when {
                latest == null || isStaleCgm -> "---"
                else -> GlucoseFormatter.formatValue(latest.mgDl, unit, locale)
            }
            val trendText = when {
                latest == null || isStaleCgm || latest.trendArrow == TrendArrow.UNKNOWN -> ""
                else -> latest.trendArrow.symbol
            }
            val bgColor = when {
                latest == null || isStaleCgm -> COLOR_MUTED
                latest.mgDl < settings.targetRangeMin -> COLOR_LOW
                latest.mgDl > settings.targetRangeMax -> COLOR_HIGH
                else -> COLOR_IN_RANGE
            }
            val deltaText = if (!isStaleCgm && deltaMgDl != null) {
                "Δ ${GlucoseFormatter.formatSignedDelta(deltaMgDl, unit, locale)}"
            } else {
                ""
            }
            val iobCobLine = String.format(locale, "IOB %.2f %s · COB %.1f g", iob, ieUnit, cob)

            val views = RemoteViews(context.packageName, R.layout.notification_glucose).apply {
                setTextViewText(R.id.notif_bg_value, bgText)
                setTextColor(R.id.notif_bg_value, bgColor)
                setTextViewText(R.id.notif_trend, trendText)
                setTextColor(R.id.notif_trend, bgColor)
                setTextViewText(R.id.notif_delta, deltaText)
                setTextViewText(R.id.notif_iob_cob, iobCobLine)
            }

            val launchIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pi = PendingIntent.getActivity(
                context,
                1,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val smallIcon = IconCompat.createWithBitmap(renderStatusBarValueBitmap(bgText))

            val notification = NotificationCompat.Builder(context, CHANNEL_PERSISTENT)
                .setSmallIcon(smallIcon)
                .setContentTitle("$bgText $trendText $deltaText".trim())
                .setContentText(iobCobLine)
                .setStyle(NotificationCompat.DecoratedCustomViewStyle())
                .setCustomContentView(views)
                .setCustomBigContentView(views)
                .setGroup(GROUP_GLUCOSE)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setContentIntent(pi)
                .setWhen(latest?.timestampMillis ?: now)
                .setShowWhen(true)
                .build()

            val summaryNotification = buildGroupSummaryNotification(
                context = context,
                channelId = CHANNEL_PERSISTENT,
                groupKey = GROUP_GLUCOSE,
                title = context.getString(R.string.notif_channel_persistent),
                smallIconCompat = smallIcon,
                ongoing = true,
                priority = NotificationCompat.PRIORITY_DEFAULT,
                category = NotificationCompat.CATEGORY_STATUS,
                visibility = NotificationCompat.VISIBILITY_PUBLIC,
                contentIntent = pi
            )

            try {
                nm.notify(NOTIF_ID_PERSISTENT, notification)
                nm.notify(NOTIF_ID_PERSISTENT_SUMMARY, summaryNotification)
            } catch (_: SecurityException) {
            }
        }

        // 2. Korrektur-Benachrichtigung prüfen (wenn Mindest-Korrektur + Wartezeit erreicht)
        if (!settings.correctionAlertEnabled || !hasPerm) {
            cancelWithGroupSummary(
                context = context,
                notificationId = NOTIF_ID_CORRECTION,
                groupKey = GROUP_CORRECTION,
                summaryId = NOTIF_ID_CORRECTION_SUMMARY
            )
        } else if (evaluateCorrection && latest != null) {
            val minsAgo = ((now - latest.timestampMillis) / 60_000L).coerceAtLeast(0L)
            if (minsAgo <= 15L) {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val prevState = CorrectionAlertState(
                    conditionSinceMillis = prefs.getLong(KEY_CONDITION_SINCE, 0L),
                    lastAlertMillis = prefs.getLong(KEY_LAST_ALERT, 0L)
                )
                val decision = CorrectionAlertEvaluator.evaluate(
                    currentBgMgDl = latest.mgDl,
                    activeIob = iob,
                    settings = settings,
                    previousState = prevState,
                    nowMillis = now
                )
                prefs.edit()
                    .putLong(KEY_CONDITION_SINCE, decision.nextState.conditionSinceMillis)
                    .putLong(KEY_LAST_ALERT, decision.nextState.lastAlertMillis)
                    .apply()

                if (decision.shouldNotify) {
                    val locale = Locale.getDefault()
                    val unit = settings.glucoseUnit
                    val ieUnit = context.getString(R.string.unit_ie)
                    val bgStr = "${GlucoseFormatter.formatValue(latest.mgDl, unit, locale)} ${GlucoseFormatter.unitLabel(unit)}"
                    val recStr = String.format(locale, "%.1f %s", decision.recommendedCorrectionUnits, ieUnit)
                    val iobStr = String.format(locale, "%.2f %s", iob, ieUnit)

                    val launchIntent = Intent(context, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    }
                    val pi = PendingIntent.getActivity(
                        context,
                        2,
                        launchIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    val deletePi = createDismissPendingIntent(
                        context = context,
                        groupKey = GROUP_CORRECTION,
                        summaryId = NOTIF_ID_CORRECTION_SUMMARY,
                        notificationId = NOTIF_ID_CORRECTION
                    )

                    val alertNotif = NotificationCompat.Builder(context, CHANNEL_CORRECTION)
                        .setSmallIcon(R.mipmap.ic_launcher_monochrome)
                        .setContentTitle(context.getString(R.string.notif_correction_title, recStr))
                        .setContentText(context.getString(R.string.notif_correction_body, bgStr, iobStr))
                        .setGroup(GROUP_CORRECTION)
                        .setPriority(NotificationCompat.PRIORITY_HIGH)
                        .setAutoCancel(true)
                        .setContentIntent(pi)
                        .setDeleteIntent(deletePi)
                        .build()

                    val summaryNotif = buildGroupSummaryNotification(
                        context = context,
                        channelId = CHANNEL_CORRECTION,
                        groupKey = GROUP_CORRECTION,
                        title = context.getString(R.string.notif_channel_correction),
                        priority = NotificationCompat.PRIORITY_HIGH,
                        autoCancel = true,
                        contentIntent = pi
                    )

                    try {
                        nm.notify(NOTIF_ID_CORRECTION, alertNotif)
                        nm.notify(NOTIF_ID_CORRECTION_SUMMARY, summaryNotif)
                    } catch (_: SecurityException) {
                    }
                }
            }
        }
    }

    fun buildGroupSummaryNotification(
        context: Context,
        channelId: String,
        groupKey: String,
        title: String,
        smallIconRes: Int = R.mipmap.ic_launcher_monochrome,
        smallIconCompat: IconCompat? = null,
        ongoing: Boolean = false,
        priority: Int = NotificationCompat.PRIORITY_DEFAULT,
        category: String? = null,
        visibility: Int? = null,
        autoCancel: Boolean = false,
        contentIntent: PendingIntent? = null
    ): Notification {
        val builder = NotificationCompat.Builder(context, channelId)
            .setContentTitle(title)
            .setGroup(groupKey)
            .setGroupSummary(true)
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
            .setOnlyAlertOnce(true)
            .setOngoing(ongoing)
            .setAutoCancel(autoCancel)
            .setPriority(priority)
        if (smallIconCompat != null) {
            builder.setSmallIcon(smallIconCompat)
        } else {
            builder.setSmallIcon(smallIconRes)
        }
        if (category != null) builder.setCategory(category)
        if (visibility != null) builder.setVisibility(visibility)
        if (contentIntent != null) builder.setContentIntent(contentIntent)
        return builder.build()
    }

    fun createDismissPendingIntent(
        context: Context,
        groupKey: String,
        summaryId: Int,
        notificationId: Int
    ): PendingIntent {
        val intent = Intent(context, NotificationGroupDismissReceiver::class.java).apply {
            action = NotificationGroupDismissReceiver.ACTION_DISMISSED
            putExtra(NotificationGroupDismissReceiver.EXTRA_GROUP_KEY, groupKey)
            putExtra(NotificationGroupDismissReceiver.EXTRA_SUMMARY_ID, summaryId)
            putExtra(NotificationGroupDismissReceiver.EXTRA_NOTIFICATION_ID, notificationId)
        }
        return PendingIntent.getBroadcast(
            context,
            notificationId + 50_000,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun cancelWithGroupSummary(
        context: Context,
        notificationId: Int,
        groupKey: String,
        summaryId: Int
    ) {
        val appContext = context.applicationContext
        NotificationManagerCompat.from(appContext).cancel(notificationId)
        cancelSummaryIfEmpty(appContext, groupKey, summaryId, excludingId = notificationId)
    }

    fun cancelSummaryIfEmpty(
        context: Context,
        groupKey: String,
        summaryId: Int,
        excludingId: Int = -1
    ) {
        val appContext = context.applicationContext
        val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val hasRemainingChildren = nm.activeNotifications.any { sbn ->
            sbn.id != summaryId &&
                sbn.id != excludingId &&
                sbn.notification.group == groupKey &&
                (sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY) == 0
        }
        if (!hasRemainingChildren) {
            NotificationManagerCompat.from(appContext).cancel(summaryId)
        }
    }

    fun cleanupOrphanedSummaries(context: Context) {
        ALL_GROUP_SUMMARIES.forEach { (groupKey, summaryId) ->
            cancelSummaryIfEmpty(context, groupKey, summaryId)
        }
    }

    private fun renderStatusBarValueBitmap(text: String): Bitmap {
        val size = 96
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint().apply {
            color = Color.WHITE
            isAntiAlias = true
            isSubpixelText = true
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
            textSize = when {
                text.length <= 2 -> 80f
                text.length == 3 -> 68f
                else -> 54f
            }
        }
        val bounds = Rect()
        paint.getTextBounds(text, 0, text.length, bounds)
        val maxWidth = size - 6f
        if (bounds.width() > maxWidth && bounds.width() > 0) {
            paint.textSize = paint.textSize * (maxWidth / bounds.width())
            paint.getTextBounds(text, 0, text.length, bounds)
        }
        val y = size / 2f - bounds.exactCenterY()
        canvas.drawText(text, size / 2f, y, paint)
        return bmp
    }
}

class NotificationGroupDismissReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_DISMISSED = "de.easybolus.ACTION_NOTIFICATION_GROUP_DISMISSED"
        const val EXTRA_GROUP_KEY = "extra_group_key"
        const val EXTRA_SUMMARY_ID = "extra_summary_id"
        const val EXTRA_NOTIFICATION_ID = "extra_notification_id"
    }

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_DISMISSED) return
        val groupKey = intent.getStringExtra(EXTRA_GROUP_KEY) ?: return
        val summaryId = intent.getIntExtra(EXTRA_SUMMARY_ID, -1)
        val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, -1)
        if (summaryId <= 0) return
        EasyBolusNotifier.cancelSummaryIfEmpty(
            context = context,
            groupKey = groupKey,
            summaryId = summaryId,
            excludingId = notificationId
        )
    }
}
