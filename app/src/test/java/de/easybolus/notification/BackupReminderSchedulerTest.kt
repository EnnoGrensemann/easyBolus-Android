package de.easybolus.notification

import org.junit.Assert.assertEquals
import org.junit.Test

class BackupReminderSchedulerTest {

    private val dayMs = 24L * 3600_000L

    @Test
    fun schedulesIntervalAfterLastBackup() {
        val now = 1_700_000_000_000L
        val lastBackup = now - 2 * dayMs
        val trigger = BackupReminderScheduler.computeNextTriggerMillis(
            lastBackupMillis = lastBackup,
            enabledAtMillis = now - 10 * dayMs,
            intervalDays = 7,
            nowMillis = now
        )
        assertEquals(lastBackup + 7 * dayMs, trigger)
    }

    @Test
    fun schedulesSoonWhenBackupOverdue() {
        val now = 1_700_000_000_000L
        val lastBackup = now - 10 * dayMs
        val trigger = BackupReminderScheduler.computeNextTriggerMillis(
            lastBackupMillis = lastBackup,
            enabledAtMillis = 0L,
            intervalDays = 7,
            nowMillis = now
        )
        assertEquals(now + 60_000L, trigger)
    }

    @Test
    fun usesEnabledAtWhenNoBackupExistsYet() {
        val now = 1_700_000_000_000L
        val enabledAt = now - 1 * dayMs
        val trigger = BackupReminderScheduler.computeNextTriggerMillis(
            lastBackupMillis = 0L,
            enabledAtMillis = enabledAt,
            intervalDays = 7,
            nowMillis = now
        )
        assertEquals(enabledAt + 7 * dayMs, trigger)
    }
}
