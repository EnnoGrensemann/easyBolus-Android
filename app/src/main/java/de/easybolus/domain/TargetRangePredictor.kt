package de.easybolus.domain

import de.easybolus.data.local.GlucoseReadingEntity
import kotlin.math.abs
import kotlin.math.roundToInt

enum class PredictionStatus {
    OK,
    WARNING_HIGH,
    WARNING_LOW,
    UNKNOWN
}

enum class PredictionKind {
    NO_DATA,
    STABLE_IN_RANGE,
    LEAVING_HIGH,
    LEAVING_LOW,
    STAYING_IN_RANGE_RISING,
    STAYING_IN_RANGE_FALLING,
    REACHING_FROM_HIGH,
    STAYING_ABOVE,
    REACHING_FROM_LOW,
    STAYING_BELOW
}

data class TargetRangePrediction(
    val status: PredictionStatus,
    val kind: PredictionKind,
    val minutesToBoundary: Int? = null,
    val boundaryTimeMillis: Long? = null,
    val boundaryMgDl: Int? = null,
    val ratePerMinMgDl: Double? = null,
    val coveredByActiveTherapy: Boolean = false
)

object TargetRangePredictor {

    private const val WINDOW_MS = 15L * 60_000L
    private const val SHORT_WINDOW_MS = 8L * 60_000L
    private const val MIN_SPAN_MS = 3L * 60_000L
    private const val MAX_STALE_MS = 15L * 60_000L
    private const val RATE_THRESHOLD_MG_DL_PER_MIN = 0.6
    private const val SHORT_CONFIRM_THRESHOLD = 0.35
    const val MAX_FORECAST_MINUTES = 60

    fun predict(
        readings: List<GlucoseReadingEntity>,
        targetMinMgDl: Int,
        targetMaxMgDl: Int,
        nowMillis: Long,
        isStaleCgm: Boolean = false,
        currentIob: Double = 0.0,
        currentCob: Double = 0.0,
        isf: Double = 40.0,
        carbRatio: Double = 10.0
    ): TargetRangePrediction {
        if (isStaleCgm || readings.isEmpty()) {
            return TargetRangePrediction(PredictionStatus.UNKNOWN, PredictionKind.NO_DATA)
        }

        val sorted = readings.sortedBy { it.timestampMillis }
        val latest = sorted.last()
        if (nowMillis - latest.timestampMillis > MAX_STALE_MS) {
            return TargetRangePrediction(PredictionStatus.UNKNOWN, PredictionKind.NO_DATA)
        }

        val recent15m = sorted.filter { it.timestampMillis >= latest.timestampMillis - WINDOW_MS }
        if (recent15m.size < 2 || latest.timestampMillis - recent15m.first().timestampMillis < MIN_SPAN_MS) {
            return when {
                latest.mgDl > targetMaxMgDl -> TargetRangePrediction(
                    status = PredictionStatus.WARNING_HIGH,
                    kind = PredictionKind.STAYING_ABOVE,
                    boundaryMgDl = targetMaxMgDl
                )
                latest.mgDl < targetMinMgDl -> TargetRangePrediction(
                    status = PredictionStatus.WARNING_LOW,
                    kind = PredictionKind.STAYING_BELOW,
                    boundaryMgDl = targetMinMgDl
                )
                else -> TargetRangePrediction(
                    status = PredictionStatus.OK,
                    kind = PredictionKind.STABLE_IN_RANGE
                )
            }
        }

        val slope15m = computeLinearSlopeMgDlPerMin(recent15m)
        val recent8m = sorted.filter { it.timestampMillis >= latest.timestampMillis - SHORT_WINDOW_MS }
        val ratePerMin = if (recent8m.size >= 2 && latest.timestampMillis - recent8m.first().timestampMillis >= MIN_SPAN_MS) {
            val slope8m = computeLinearSlopeMgDlPerMin(recent8m)
            when {
                // Kurzfristiger Trend ist bereits abgeflacht oder hat gedreht -> Geradeausfahrt
                slope15m > 0.0 && slope8m < SHORT_CONFIRM_THRESHOLD -> 0.0
                slope15m < 0.0 && slope8m > -SHORT_CONFIRM_THRESHOLD -> 0.0
                // Starker kurzfristiger Trend oder gleichgerichteter Trend -> stärker gewichten
                else -> 0.65 * slope8m + 0.35 * slope15m
            }
        } else {
            slope15m
        }

        val currentBg = latest.mgDl.toDouble()
        val safeCarbRatio = carbRatio.coerceAtLeast(1.0)
        val projectedNetBg = currentBg - (currentIob * isf) + ((currentCob / safeCarbRatio) * isf)

        return when {
            currentBg > targetMaxMgDl -> {
                if (ratePerMin <= -RATE_THRESHOLD_MG_DL_PER_MIN) {
                    val mins = ((currentBg - targetMaxMgDl) / -ratePerMin).roundToInt().coerceAtLeast(1)
                    if (mins <= MAX_FORECAST_MINUTES) {
                        TargetRangePrediction(
                            status = PredictionStatus.OK,
                            kind = PredictionKind.REACHING_FROM_HIGH,
                            minutesToBoundary = mins,
                            boundaryTimeMillis = latest.timestampMillis + mins * 60_000L,
                            boundaryMgDl = targetMaxMgDl,
                            ratePerMinMgDl = ratePerMin
                        )
                    } else {
                        TargetRangePrediction(
                            status = PredictionStatus.WARNING_HIGH,
                            kind = PredictionKind.STAYING_ABOVE,
                            boundaryMgDl = targetMaxMgDl,
                            ratePerMinMgDl = ratePerMin
                        )
                    }
                } else {
                    TargetRangePrediction(
                        status = PredictionStatus.WARNING_HIGH,
                        kind = PredictionKind.STAYING_ABOVE,
                        boundaryMgDl = targetMaxMgDl,
                        ratePerMinMgDl = ratePerMin
                    )
                }
            }
            currentBg < targetMinMgDl -> {
                if (ratePerMin >= RATE_THRESHOLD_MG_DL_PER_MIN) {
                    val mins = ((targetMinMgDl - currentBg) / ratePerMin).roundToInt().coerceAtLeast(1)
                    if (mins <= MAX_FORECAST_MINUTES) {
                        TargetRangePrediction(
                            status = PredictionStatus.OK,
                            kind = PredictionKind.REACHING_FROM_LOW,
                            minutesToBoundary = mins,
                            boundaryTimeMillis = latest.timestampMillis + mins * 60_000L,
                            boundaryMgDl = targetMinMgDl,
                            ratePerMinMgDl = ratePerMin
                        )
                    } else {
                        TargetRangePrediction(
                            status = PredictionStatus.WARNING_LOW,
                            kind = PredictionKind.STAYING_BELOW,
                            boundaryMgDl = targetMinMgDl,
                            ratePerMinMgDl = ratePerMin
                        )
                    }
                } else {
                    TargetRangePrediction(
                        status = PredictionStatus.WARNING_LOW,
                        kind = PredictionKind.STAYING_BELOW,
                        boundaryMgDl = targetMinMgDl,
                        ratePerMinMgDl = ratePerMin
                    )
                }
            }
            else -> {
                // Aktuell im Zielbereich: Meldung nur, wenn Zielbereich innerhalb der nächsten 60 Min. verlassen wird
                when {
                    ratePerMin >= RATE_THRESHOLD_MG_DL_PER_MIN -> {
                        val mins = ((targetMaxMgDl - currentBg) / ratePerMin).roundToInt().coerceAtLeast(1)
                        if (mins <= MAX_FORECAST_MINUTES) {
                            val covered = currentIob >= 0.3 && projectedNetBg <= targetMaxMgDl
                            TargetRangePrediction(
                                status = if (covered) PredictionStatus.OK else PredictionStatus.WARNING_HIGH,
                                kind = PredictionKind.LEAVING_HIGH,
                                minutesToBoundary = mins,
                                boundaryTimeMillis = latest.timestampMillis + mins * 60_000L,
                                boundaryMgDl = targetMaxMgDl,
                                ratePerMinMgDl = ratePerMin,
                                coveredByActiveTherapy = covered
                            )
                        } else {
                            TargetRangePrediction(
                                status = PredictionStatus.OK,
                                kind = PredictionKind.STABLE_IN_RANGE,
                                ratePerMinMgDl = ratePerMin
                            )
                        }
                    }
                    ratePerMin <= -RATE_THRESHOLD_MG_DL_PER_MIN -> {
                        val mins = ((currentBg - targetMinMgDl) / -ratePerMin).roundToInt().coerceAtLeast(1)
                        if (mins <= MAX_FORECAST_MINUTES) {
                            val covered = currentCob >= 5.0 && projectedNetBg >= targetMinMgDl
                            TargetRangePrediction(
                                status = if (covered) PredictionStatus.OK else PredictionStatus.WARNING_LOW,
                                kind = PredictionKind.LEAVING_LOW,
                                minutesToBoundary = mins,
                                boundaryTimeMillis = latest.timestampMillis + mins * 60_000L,
                                boundaryMgDl = targetMinMgDl,
                                ratePerMinMgDl = ratePerMin,
                                coveredByActiveTherapy = covered
                            )
                        } else {
                            TargetRangePrediction(
                                status = PredictionStatus.OK,
                                kind = PredictionKind.STABLE_IN_RANGE,
                                ratePerMinMgDl = ratePerMin
                            )
                        }
                    }
                    else -> TargetRangePrediction(
                        status = PredictionStatus.OK,
                        kind = PredictionKind.STABLE_IN_RANGE,
                        ratePerMinMgDl = ratePerMin
                    )
                }
            }
        }
    }

    private fun computeLinearSlopeMgDlPerMin(points: List<GlucoseReadingEntity>): Double {
        val t0 = points.first().timestampMillis
        val xs = points.map { (it.timestampMillis - t0) / 60_000.0 }
        val ys = points.map { it.mgDl.toDouble() }
        val xMean = xs.average()
        val yMean = ys.average()
        var num = 0.0
        var den = 0.0
        for (i in xs.indices) {
            val dx = xs[i] - xMean
            num += dx * (ys[i] - yMean)
            den += dx * dx
        }
        return if (abs(den) < 1e-6) 0.0 else num / den
    }
}
