package de.easybolus.notification

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SensorExpirySchedulerTest {

    private val dayMs = 24L * 3600_000L
    private val hourMs = 3600_000L

    @Test
    fun `computes expiry and 24h warning for 14-day sensor`() {
        val start = 1_797_799_387_000L
        val schedule = SensorExpiryScheduler.computeSchedule(
            sensorStartedAtMillis = start,
            durationDays = 14,
            warnHours = 24
        )
        assertNotNull(schedule)
        assertEquals(start + 14 * dayMs, schedule!!.expiryAtMillis)
        assertEquals(start + 14 * dayMs - 24 * hourMs, schedule.warnAtMillis)
    }

    @Test
    fun `warnHours zero disables pre-warning while keeping expiry`() {
        val start = 1_797_799_387_000L
        val schedule = SensorExpiryScheduler.computeSchedule(
            sensorStartedAtMillis = start,
            durationDays = 10,
            warnHours = 0
        )
        assertNotNull(schedule)
        assertEquals(start + 10 * dayMs, schedule!!.expiryAtMillis)
        assertNull(schedule.warnAtMillis)
    }

    @Test
    fun `missing sensor start returns null`() {
        assertNull(SensorExpiryScheduler.computeSchedule(0L, 14, 24))
    }
}
