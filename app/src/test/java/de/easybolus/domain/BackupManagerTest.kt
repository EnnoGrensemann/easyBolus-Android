package de.easybolus.domain

import de.easybolus.data.settings.AccentColorOption
import de.easybolus.data.settings.ActivityChartMode
import de.easybolus.data.settings.BasalDaySchedule
import de.easybolus.data.settings.CarbFactorMode
import de.easybolus.data.settings.GlucoseRangeDisplayMode
import de.easybolus.data.settings.GlucoseUnit
import de.easybolus.data.settings.InsulinType
import de.easybolus.data.settings.ThemeMode
import de.easybolus.data.settings.UserSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class BackupManagerTest {

    @Test
    fun `serializeSettings and deserializeSettings preserve all 36 UserSettings fields`() {
        val customSchedule = (1..7).associateWith { day ->
            BasalDaySchedule(enabled = day % 2 == 1, hour = (6 + day) % 24, minute = day * 5)
        }
        val original = UserSettings(
            carbRatio = 12.5,
            carbFactorMode = CarbFactorMode.IE_PER_BE,
            useHourlyCarbRatio = true,
            hourlyCarbRatios = List(24) { h -> 8.0 + h * 0.25 },
            isf = 55.0,
            targetBg = 115,
            targetRangeMin = 75,
            targetRangeMax = 165,
            diaHours = 4.5,
            insulinType = InsulinType.ULTRA_RAPID,
            penStepSize = 1.0,
            defaultBasalUnits = 18.0,
            basalReminderEnabled = true,
            basalReminderSchedule = customSchedule,
            carbAbsorptionHours = 3.5,
            themeMode = ThemeMode.DARK,
            glucoseUnit = GlucoseUnit.MMOL_L,
            jugglucoEnabled = false,
            persistentNotificationEnabled = false,
            correctionAlertEnabled = true,
            correctionAlertMinUnits = 2.0,
            correctionAlertWaitMinutes = 30,
            widgetTransparencyPercent = 45,
            defaultSplitPart1Percent = 70,
            healthConnectEnabled = true,
            activityLightReductionPercent = 20,
            activityIntenseReductionPercent = 35,
            activityChartMode = ActivityChartMode.INTEGRATED,
            glucoseRangeDisplayMode = GlucoseRangeDisplayMode.COLORED_TEXT,
            backupReminderEnabled = true,
            backupReminderIntervalDays = 14,
            lastBackupTimestampMillis = 1_797_800_000_000L,
            sensorDurationDays = 15,
            sensorExpiryWarnHours = 12,
            sensorStartedAtMillis = 1_797_799_387_000L,
            accentColor = AccentColorOption.TEAL
        )

        val json = BackupManager.serializeSettings(original)
        val restored = BackupManager.deserializeSettings(json)
        assertNotNull(restored)
        assertEquals(original, restored)
    }

    @Test
    fun `serializeFullBackup and deserializeFullBackup preserve all settings`() {
        val original = UserSettings(
            basalReminderEnabled = true,
            healthConnectEnabled = true,
            glucoseRangeDisplayMode = GlucoseRangeDisplayMode.NONE,
            backupReminderEnabled = true,
            backupReminderIntervalDays = 30,
            sensorDurationDays = 10,
            sensorExpiryWarnHours = 6,
            sensorStartedAtMillis = 1_797_700_000_000L
        )
        val json = BackupManager.serializeFullBackup(original, emptyList(), emptyList())
        val payload = BackupManager.deserializeFullBackup(json)
        assertNotNull(payload)
        assertEquals(original, payload!!.settings)
    }
}
