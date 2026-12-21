package de.easybolus.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Grain
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Vaccines
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.easybolus.R
import de.easybolus.data.local.TrendArrow
import de.easybolus.data.settings.ActivityChartMode
import de.easybolus.data.settings.GlucoseRangeDisplayMode
import de.easybolus.data.settings.GlucoseUnit
import de.easybolus.domain.GlucoseFormatter
import de.easybolus.domain.PredictionKind
import de.easybolus.domain.PredictionStatus
import de.easybolus.domain.TargetRangePrediction
import de.easybolus.ui.HomeUiState
import de.easybolus.ui.PeriodStats
import de.easybolus.ui.StatsPeriod
import de.easybolus.ui.theme.BgHighOrange
import de.easybolus.ui.theme.BgInRangeGreen
import de.easybolus.ui.theme.BgLowRed
import de.easybolus.ui.theme.CobPillBg
import de.easybolus.ui.theme.IobPillBg
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun HomeScreen(
    uiState: HomeUiState,
    onSaveManualGlucose: (mgDl: Int) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = MaterialTheme.colorScheme.background.red < 0.2f
    val locale = Locale.getDefault()
    val unit = uiState.settings.glucoseUnit
    val unitText = GlucoseFormatter.unitLabel(unit)
    val ieUnit = stringResource(R.string.unit_ie)

    var selectedPeriod by remember { mutableStateOf(StatsPeriod.TODAY) }
    var showManualBgDialog by remember { mutableStateOf(false) }
    val currentStats = uiState.statsByPeriod[selectedPeriod] ?: PeriodStats()

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
    ) {
        // 0. Dezentes Einstellungen-Icon oben rechts (nur auf dem Dashboard)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 6.dp, top = 2.dp, bottom = 2.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onOpenSettings,
                modifier = Modifier.size(40.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Settings,
                    contentDescription = stringResource(R.string.nav_settings),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(24.dp)
                )
            }
        }

        // 1. Live-Werte-Karte
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(horizontalAlignment = Alignment.Start) {
                    val isStaleCgm = uiState.settings.jugglucoEnabled && (uiState.minutesAgo ?: 0L) > 15L
                    val latestBg = uiState.latestGlucose?.mgDl
                    val bgText = when {
                        latestBg == null || isStaleCgm -> "---"
                        else -> GlucoseFormatter.formatValue(latestBg, unit, locale)
                    }
                    val trend = uiState.latestGlucose?.trendArrow
                    val arrowText = if (isStaleCgm || trend == null || trend == TrendArrow.UNKNOWN) "" else trend.symbol
                    val rangeDisplayMode = uiState.settings.glucoseRangeDisplayMode
                    val statusDotColor = when {
                        latestBg == null || isStaleCgm -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                        latestBg < uiState.settings.targetRangeMin -> BgLowRed
                        latestBg > uiState.settings.targetRangeMax -> BgHighOrange
                        else -> BgInRangeGreen
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (rangeDisplayMode == GlucoseRangeDisplayMode.COLOR_DOT) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(statusDotColor)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                        Text(
                            text = bgText,
                            color = when {
                                isStaleCgm -> MaterialTheme.colorScheme.onSurfaceVariant
                                rangeDisplayMode == GlucoseRangeDisplayMode.COLORED_TEXT && latestBg != null ->
                                    statusDotColor
                                else -> MaterialTheme.colorScheme.onSurface
                            },
                            style = TextStyle(
                                fontSize = 52.sp,
                                fontWeight = FontWeight.Normal,
                                letterSpacing = (-2).sp,
                                fontFeatureSettings = "tnum"
                            )
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            if (arrowText.isNotEmpty()) {
                                Text(
                                    text = arrowText,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.9f),
                                    fontSize = 32.sp,
                                    fontWeight = FontWeight.Light
                                )
                            }
                            Text(
                                text = unitText,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 11.sp
                            )
                        }
                    }

                    val timeLabel = when (val mins = uiState.minutesAgo) {
                        null -> if (uiState.settings.jugglucoEnabled) {
                            stringResource(R.string.waiting_for_juggluco)
                        } else {
                            stringResource(R.string.no_manual_reading)
                        }
                        0L -> stringResource(R.string.just_now)
                        in 1L..119L -> stringResource(R.string.minutes_ago, mins)
                        else -> stringResource(R.string.hours_ago, mins / 60L)
                    }
                    val deltaText = if (!isStaleCgm && uiState.latestDeltaMgDl != null) {
                        "Δ ${GlucoseFormatter.formatSignedDelta(uiState.latestDeltaMgDl, unit, locale)}"
                    } else {
                        null
                    }
                    val subtitleText = if (deltaText != null) "$deltaText · $timeLabel" else timeLabel

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = subtitleText,
                            color = if (isStaleCgm) {
                                if (isDark) Color(0xFFFDE68A) else Color(0xFFD97706)
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            style = TextStyle(
                                fontSize = 12.sp,
                                fontWeight = if (isStaleCgm) FontWeight.Medium else FontWeight.Normal,
                                fontFeatureSettings = "tnum"
                            )
                        )
                        if (!uiState.settings.jugglucoEnabled) {
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer,
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.clickable { showManualBgDialog = true }
                            ) {
                                Text(
                                    text = stringResource(R.string.manual_bg_short),
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                }

                // Kompakte IOB & COB Pill-Badges übereinander rechts
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    horizontalAlignment = Alignment.End
                ) {
                    StatusPill(
                        icon = Icons.Default.Vaccines,
                        text = String.format(locale, "%.2f %s", uiState.currentIob, ieUnit),
                        backgroundColor = IobPillBg
                    )
                    StatusPill(
                        icon = Icons.Default.Grain,
                        text = String.format(locale, "%.1f g", uiState.currentCob),
                        backgroundColor = CobPillBg
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // 2. Kompakte TIR- & Prognose-Karte (Heute / 24h)
        StatsSummaryCard(
            stats = currentStats,
            prediction = uiState.targetRangePrediction,
            sensorRemainingMillis = uiState.sensorRemainingMillis,
            settings = uiState.settings,
            selectedPeriod = selectedPeriod,
            onSelectPeriod = { selectedPeriod = it },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
        )

        Spacer(modifier = Modifier.height(8.dp))

        // 3. Dual-Axis Chart
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
        ) {
            if (uiState.chartReadings.isEmpty() && uiState.chartEntries.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(
                            if (uiState.settings.jugglucoEnabled) R.string.chart_empty_juggluco
                            else R.string.chart_empty_manual
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 14.sp
                    )
                }
            } else {
                val chartViewport = remember(uiState.chartWindowHours) {
                    ChartViewportState(uiState.chartWindowHours)
                }
                val hasActivityData = uiState.settings.healthConnectEnabled &&
                    (uiState.workouts.isNotEmpty() || uiState.activityBuckets.any { it.steps >= 300L })
                val showSeparate = hasActivityData &&
                    uiState.settings.activityChartMode == ActivityChartMode.SEPARATE

                Column(modifier = Modifier.fillMaxSize()) {
                    GlucoseDualAxisChart(
                        readings = uiState.chartReadings,
                        entries = uiState.chartEntries,
                        settings = uiState.settings,
                        windowHours = uiState.chartWindowHours,
                        activityBuckets = uiState.activityBuckets,
                        workouts = uiState.workouts,
                        showActivityInside = !showSeparate,
                        viewport = chartViewport,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 4.dp)
                    )
                    if (showSeparate) {
                        androidx.compose.material3.HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                            modifier = Modifier.padding(horizontal = 12.dp)
                        )
                        ActivityStripChart(
                            activityBuckets = uiState.activityBuckets,
                            workouts = uiState.workouts,
                            viewport = chartViewport,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(88.dp)
                                .padding(horizontal = 4.dp, vertical = 2.dp)
                        )
                    }
                }
            }
        }

        // Platz für den "+ Eintrag"-FAB rechts unten (Chart endet exakt an derselben Stelle)
        Spacer(modifier = Modifier.height(84.dp))
    }

    if (showManualBgDialog) {
        ManualGlucoseDialog(
            unit = unit,
            onDismiss = { showManualBgDialog = false },
            onSave = { mgDl ->
                onSaveManualGlucose(mgDl)
                showManualBgDialog = false
            }
        )
    }
}

@Composable
private fun ManualGlucoseDialog(
    unit: GlucoseUnit,
    onDismiss: () -> Unit,
    onSave: (mgDl: Int) -> Unit
) {
    var input by remember { mutableStateOf("") }
    val unitLabel = GlucoseFormatter.unitLabel(unit)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.manual_bg_dialog_title)) },
        text = {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                label = { Text(stringResource(R.string.manual_bg_input_label, unitLabel)) },
                keyboardOptions = KeyboardOptions(
                    keyboardType = if (unit == GlucoseUnit.MG_DL) KeyboardType.Number else KeyboardType.Decimal
                ),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val mgDl = GlucoseFormatter.parseToMgDl(input, unit)
                    if (mgDl != null) onSave(mgDl)
                }
            ) {
                Text(stringResource(R.string.action_save))
            }
        }
    )
}

@Composable
private fun StatsSummaryCard(
    stats: PeriodStats,
    prediction: TargetRangePrediction,
    sensorRemainingMillis: Long?,
    settings: de.easybolus.data.settings.UserSettings,
    selectedPeriod: StatsPeriod,
    onSelectPeriod: (StatsPeriod) -> Unit,
    modifier: Modifier = Modifier
) {
    val locale = Locale.getDefault()
    val unit = settings.glucoseUnit

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(18.dp),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Kopfzeile: Sensor-Restlaufzeit links + Umschalter (Heute / 24h) rechts
            val lowPct = stats.timeBelowPercent ?: 0.0
            val inPct = stats.timeInRangePercent ?: 0.0
            val highPct = stats.timeAbovePercent ?: 0.0
            val hasReadings = stats.readingCount > 0

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (sensorRemainingMillis != null) {
                    val isExpired = sensorRemainingMillis <= 0L
                    val isWarnSoon = !isExpired &&
                        settings.sensorExpiryWarnHours > 0 &&
                        sensorRemainingMillis <= settings.sensorExpiryWarnHours * 3600_000L
                    val sensorText = if (isExpired) {
                        stringResource(R.string.home_sensor_expired)
                    } else {
                        val totalMinutes = (sensorRemainingMillis / 60_000L).coerceAtLeast(0L)
                        val days = (totalMinutes / (24 * 60)).toInt()
                        val hours = ((totalMinutes % (24 * 60)) / 60).toInt()
                        val mins = (totalMinutes % 60).toInt()
                        if (days > 0) {
                            stringResource(R.string.home_sensor_remaining_days, days, hours)
                        } else {
                            stringResource(R.string.home_sensor_remaining_hours, hours, mins)
                        }
                    }
                    val sensorColor = when {
                        isExpired -> BgLowRed
                        isWarnSoon -> BgHighOrange
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Sensors,
                            contentDescription = null,
                            tint = sensorColor,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = sensorText,
                            color = sensorColor,
                            fontSize = 12.sp,
                            fontWeight = if (isExpired || isWarnSoon) FontWeight.SemiBold else FontWeight.Medium
                        )
                    }
                } else {
                    Spacer(modifier = Modifier.width(1.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    listOf(StatsPeriod.TODAY, StatsPeriod.HOURS_24).forEach { period ->
                        val active = period == selectedPeriod
                        val label = when (period) {
                            StatsPeriod.TODAY -> stringResource(R.string.period_today)
                            StatsPeriod.HOURS_24 -> stringResource(R.string.period_24h)
                            else -> ""
                        }
                        Surface(
                            color = if (active) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            },
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.clickable { onSelectPeriod(period) }
                        ) {
                            Text(
                                text = label,
                                color = if (active) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                fontSize = 11.sp,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }

            // TIR-Farbbalken mit klaren Trennlinien + Low / Ziel / High Prozentwerte
            val segments = buildList {
                if (hasReadings) {
                    if (lowPct > 0.0) add(lowPct.toFloat().coerceAtLeast(0.01f) to BgLowRed)
                    if (inPct > 0.0) add(inPct.toFloat().coerceAtLeast(0.01f) to BgInRangeGreen)
                    if (highPct > 0.0) add(highPct.toFloat().coerceAtLeast(0.01f) to BgHighOrange)
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    segments.forEachIndexed { index, (weightVal, segColor) ->
                        if (index > 0) {
                            Box(
                                modifier = Modifier
                                    .width(2.dp)
                                    .fillMaxHeight()
                                    .background(MaterialTheme.colorScheme.surface)
                            )
                        }
                        Box(
                            modifier = Modifier
                                .weight(weightVal)
                                .fillMaxHeight()
                                .background(segColor)
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    TirLegendLabel(
                        dotColor = BgLowRed,
                        text = if (hasReadings) stringResource(R.string.stat_low, lowPct.roundToInt())
                        else stringResource(R.string.stat_low_empty),
                        bold = false
                    )
                    TirLegendLabel(
                        dotColor = BgInRangeGreen,
                        text = if (hasReadings) stringResource(R.string.stat_tir, inPct.roundToInt())
                        else stringResource(R.string.stat_tir_empty),
                        bold = true
                    )
                    TirLegendLabel(
                        dotColor = BgHighOrange,
                        text = if (hasReadings) stringResource(R.string.stat_high, highPct.roundToInt())
                        else stringResource(R.string.stat_high_empty),
                        bold = false
                    )
                }
            }

            // Prognose nur anzeigen, wenn Handlungsbedarf/Abweichung vorliegt (nicht bei "alles passt")
            val shouldShowPrediction = prediction.kind != PredictionKind.NO_DATA &&
                prediction.kind != PredictionKind.STABLE_IN_RANGE &&
                prediction.kind != PredictionKind.STAYING_IN_RANGE_RISING &&
                prediction.kind != PredictionKind.STAYING_IN_RANGE_FALLING &&
                !prediction.coveredByActiveTherapy
            if (shouldShowPrediction) {
                PredictionBanner(
                    prediction = prediction,
                    unit = unit,
                    targetMinMgDl = settings.targetRangeMin,
                    targetMaxMgDl = settings.targetRangeMax,
                    locale = locale
                )
            }
        }
    }
}

@Composable
private fun PredictionBanner(
    prediction: TargetRangePrediction,
    unit: GlucoseUnit,
    targetMinMgDl: Int,
    targetMaxMgDl: Int,
    locale: Locale
) {
    val timeStr = prediction.boundaryTimeMillis?.let {
        SimpleDateFormat("HH:mm", locale).format(Date(it))
    } ?: "--:--"
    val boundaryText = prediction.boundaryMgDl?.let {
        GlucoseFormatter.formatValue(it, unit, locale)
    } ?: ""
    val rangeText = "${GlucoseFormatter.formatValue(targetMinMgDl, unit, locale)}–${GlucoseFormatter.formatValue(targetMaxMgDl, unit, locale)}"

    val text = when (prediction.kind) {
        PredictionKind.NO_DATA -> stringResource(R.string.pred_no_data)
        PredictionKind.STABLE_IN_RANGE -> stringResource(R.string.pred_stable_in_range)
        PredictionKind.LEAVING_HIGH -> stringResource(
            if (prediction.coveredByActiveTherapy) R.string.pred_leaving_high_covered
            else R.string.pred_leaving_high,
            boundaryText,
            prediction.minutesToBoundary ?: 0,
            timeStr
        )
        PredictionKind.LEAVING_LOW -> stringResource(
            if (prediction.coveredByActiveTherapy) R.string.pred_leaving_low_covered
            else R.string.pred_leaving_low,
            boundaryText,
            prediction.minutesToBoundary ?: 0,
            timeStr
        )
        PredictionKind.STAYING_IN_RANGE_RISING -> stringResource(R.string.pred_staying_in_range_rising)
        PredictionKind.STAYING_IN_RANGE_FALLING -> stringResource(R.string.pred_staying_in_range_falling)
        PredictionKind.REACHING_FROM_HIGH -> stringResource(
            R.string.pred_reaching_from_high,
            boundaryText,
            prediction.minutesToBoundary ?: 0,
            timeStr
        )
        PredictionKind.STAYING_ABOVE -> stringResource(R.string.pred_staying_above, rangeText)
        PredictionKind.REACHING_FROM_LOW -> stringResource(
            R.string.pred_reaching_from_low,
            boundaryText,
            prediction.minutesToBoundary ?: 0,
            timeStr
        )
        PredictionKind.STAYING_BELOW -> stringResource(R.string.pred_staying_below, rangeText)
    }

    val isImminentLow = prediction.kind == PredictionKind.LEAVING_LOW &&
        !prediction.coveredByActiveTherapy &&
        (prediction.minutesToBoundary ?: Int.MAX_VALUE) <= 15

    val (accentColor, icon) = when (prediction.status) {
        PredictionStatus.OK -> BgInRangeGreen to Icons.Default.CheckCircle
        PredictionStatus.WARNING_HIGH -> BgHighOrange to Icons.Default.Info
        PredictionStatus.WARNING_LOW -> BgLowRed to if (isImminentLow) Icons.Default.Warning else Icons.Default.Info
        PredictionStatus.UNKNOWN -> MaterialTheme.colorScheme.onSurfaceVariant to Icons.Default.Info
    }

    Surface(
        color = accentColor.copy(alpha = 0.09f),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accentColor,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = text,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun TirLegendLabel(
    dotColor: Color,
    text: String,
    bold: Boolean
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(dotColor)
        )
        Text(
            text = text,
            color = MaterialTheme.colorScheme.onSurface,
            style = TextStyle(
                fontSize = 11.sp,
                fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Medium,
                fontFeatureSettings = "tnum"
            )
        )
    }
}

@Composable
private fun StatusPill(
    icon: ImageVector,
    text: String,
    backgroundColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        color = backgroundColor,
        shape = RoundedCornerShape(50),
        modifier = modifier
            .width(114.dp)
            .height(30.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.9f),
                modifier = Modifier.size(14.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = text,
                color = Color.White,
                style = TextStyle(
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    fontFeatureSettings = "tnum"
                )
            )
        }
    }
}
