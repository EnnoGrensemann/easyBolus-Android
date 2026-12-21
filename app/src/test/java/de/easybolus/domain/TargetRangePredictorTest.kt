package de.easybolus.domain

import de.easybolus.data.local.GlucoseReadingEntity
import de.easybolus.data.local.TrendArrow
import org.junit.Assert.assertEquals
import org.junit.Test

class TargetRangePredictorTest {

    private fun reading(minsAgo: Long, mgDl: Int, now: Long): GlucoseReadingEntity =
        GlucoseReadingEntity(
            timestampMillis = now - minsAgo * 60_000L,
            mgDl = mgDl,
            trendArrow = TrendArrow.FLAT,
            source = "Juggluco"
        )

    @Test
    fun `in range and rising predicts leaving high boundary`() {
        val now = 1_700_000_000_000L
        val readings = listOf(
            reading(15, 130, now),
            reading(10, 140, now),
            reading(5, 150, now),
            reading(0, 160, now) // +2 mg/dl per min -> 180 in 10 min
        )
        val pred = TargetRangePredictor.predict(readings, 70, 180, now)
        assertEquals(PredictionStatus.WARNING_HIGH, pred.status)
        assertEquals(PredictionKind.LEAVING_HIGH, pred.kind)
        assertEquals(10, pred.minutesToBoundary)
        assertEquals(180, pred.boundaryMgDl)
    }

    @Test
    fun `in range and falling predicts leaving low boundary`() {
        val now = 1_700_000_000_000L
        val readings = listOf(
            reading(15, 120, now),
            reading(10, 110, now),
            reading(5, 100, now),
            reading(0, 90, now) // -2 mg/dl per min -> 70 in 10 min
        )
        val pred = TargetRangePredictor.predict(readings, 70, 180, now)
        assertEquals(PredictionStatus.WARNING_LOW, pred.status)
        assertEquals(PredictionKind.LEAVING_LOW, pred.kind)
        assertEquals(10, pred.minutesToBoundary)
        assertEquals(70, pred.boundaryMgDl)
    }

    @Test
    fun `above range and falling predicts reaching target`() {
        val now = 1_700_000_000_000L
        val readings = listOf(
            reading(15, 240, now),
            reading(10, 230, now),
            reading(5, 220, now),
            reading(0, 210, now) // -2 mg/dl per min -> 180 in 15 min
        )
        val pred = TargetRangePredictor.predict(readings, 70, 180, now)
        assertEquals(PredictionStatus.OK, pred.status)
        assertEquals(PredictionKind.REACHING_FROM_HIGH, pred.kind)
        assertEquals(15, pred.minutesToBoundary)
    }

    @Test
    fun `flat in range reports stable ok`() {
        val now = 1_700_000_000_000L
        val readings = listOf(
            reading(15, 115, now),
            reading(10, 116, now),
            reading(5, 115, now),
            reading(0, 116, now)
        )
        val pred = TargetRangePredictor.predict(readings, 70, 180, now)
        assertEquals(PredictionStatus.OK, pred.status)
        assertEquals(PredictionKind.STABLE_IN_RANGE, pred.kind)
    }

    @Test
    fun `stale readings return unknown`() {
        val now = 1_700_000_000_000L
        val readings = listOf(reading(30, 120, now))
        val pred = TargetRangePredictor.predict(readings, 70, 180, now)
        assertEquals(PredictionStatus.UNKNOWN, pred.status)
        assertEquals(PredictionKind.NO_DATA, pred.kind)
    }

    @Test
    fun `falling trend covered by active carbs returns OK with covered flag`() {
        val now = 1_700_000_000_000L
        val readings = listOf(
            reading(15, 130, now),
            reading(10, 124, now),
            reading(5, 117, now),
            reading(0, 111, now)
        )
        val pred = TargetRangePredictor.predict(
            readings = readings,
            targetMinMgDl = 70,
            targetMaxMgDl = 180,
            nowMillis = now,
            currentIob = 2.0,
            currentCob = 29.4,
            isf = 40.0,
            carbRatio = 10.0
        )
        assertEquals(PredictionStatus.OK, pred.status)
        assertEquals(PredictionKind.LEAVING_LOW, pred.kind)
        assertEquals(true, pred.coveredByActiveTherapy)
    }

    @Test
    fun `leaving beyond 60 minutes is suppressed as stable in range`() {
        val now = 1_700_000_000_000L
        val readings = listOf(
            reading(15, 118, now),
            reading(10, 121, now),
            reading(5, 124, now),
            reading(0, 127, now) // +0.6 mg/dl per min -> 180 in 88 min (> 60 min)
        )
        val pred = TargetRangePredictor.predict(readings, 70, 180, now)
        assertEquals(PredictionStatus.OK, pred.status)
        assertEquals(PredictionKind.STABLE_IN_RANGE, pred.kind)
    }

    @Test
    fun `earlier rise that flattened in last 8 minutes returns stable in range`() {
        val now = 1_700_000_000_000L
        val readings = listOf(
            reading(15, 120, now),
            reading(10, 130, now),
            reading(5, 131, now),
            reading(0, 130, now)
        )
        val pred = TargetRangePredictor.predict(readings, 70, 180, now)
        assertEquals(PredictionStatus.OK, pred.status)
        assertEquals(PredictionKind.STABLE_IN_RANGE, pred.kind)
    }
}
