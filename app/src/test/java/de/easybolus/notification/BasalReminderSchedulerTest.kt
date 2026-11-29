package de.easybolus.notification

import de.easybolus.data.settings.BasalDaySchedule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class BasalReminderSchedulerTest {

    private val zone = ZoneId.of("Europe/Berlin")

    @Test
    fun schedulesSameDayWhenTimeIsInFuture() {
        val now = ZonedDateTime.of(2026, 11, 30, 6, 30, 0, 0, zone) // Montag 06:30
        val schedule = (1..7).associateWith { BasalDaySchedule(enabled = true, hour = 7, minute = 0) }

        val next = BasalReminderScheduler.computeNextTriggerMillis(now, schedule, skipToday = false)
        val expected = ZonedDateTime.of(2026, 11, 30, 7, 0, 0, 0, zone).toInstant().toEpochMilli()

        assertEquals(expected, next)
    }

    @Test
    fun skipsToNextEnabledWeekdayWhenTimePassedOrDayDisabled() {
        val now = ZonedDateTime.of(2026, 11, 30, 8, 0, 0, 0, zone) // Montag 08:00
        val schedule = mapOf(
            1 to BasalDaySchedule(enabled = true, hour = 7, minute = 0),
            2 to BasalDaySchedule(enabled = false, hour = 7, minute = 0), // Dienstag aus
            3 to BasalDaySchedule(enabled = true, hour = 8, minute = 15), // Mittwoch 08:15
            4 to BasalDaySchedule(enabled = true, hour = 7, minute = 0),
            5 to BasalDaySchedule(enabled = true, hour = 7, minute = 0),
            6 to BasalDaySchedule(enabled = true, hour = 9, minute = 0),
            7 to BasalDaySchedule(enabled = true, hour = 9, minute = 0)
        )

        val next = BasalReminderScheduler.computeNextTriggerMillis(now, schedule, skipToday = false)
        val expected = ZonedDateTime.of(2026, 12, 2, 8, 15, 0, 0, zone).toInstant().toEpochMilli()

        assertEquals(expected, next)
    }

    @Test
    fun skipTodayIgnoresFutureTimeToday() {
        val now = ZonedDateTime.of(2026, 11, 30, 6, 30, 0, 0, zone) // Montag 06:30
        val schedule = (1..7).associateWith { BasalDaySchedule(enabled = true, hour = 7, minute = 0) }

        val next = BasalReminderScheduler.computeNextTriggerMillis(now, schedule, skipToday = true)
        val expected = ZonedDateTime.of(2026, 12, 1, 7, 0, 0, 0, zone).toInstant().toEpochMilli()

        assertEquals(expected, next)
    }

    @Test
    fun returnsNullWhenAllDaysDisabled() {
        val now = ZonedDateTime.of(2026, 11, 30, 6, 30, 0, 0, zone)
        val schedule = (1..7).associateWith { BasalDaySchedule(enabled = false, hour = 7, minute = 0) }

        assertNull(BasalReminderScheduler.computeNextTriggerMillis(now, schedule, skipToday = false))
    }
}
