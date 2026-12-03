package de.easybolus.ui.bolus

import android.app.TimePickerDialog
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Icecream
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.LocalPizza
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.filled.DirectionsRun
import de.easybolus.R
import de.easybolus.data.local.CarbSpeed
import de.easybolus.data.local.DiaryEntryType
import de.easybolus.data.settings.CarbFactorMode
import de.easybolus.data.settings.GlucoseUnit
import de.easybolus.data.settings.UserSettings
import de.easybolus.domain.ActivityBolusAdvisor
import de.easybolus.domain.ActivityLevel
import de.easybolus.domain.BolusCalculator
import de.easybolus.domain.CarbFactorFormatter
import de.easybolus.domain.GlucoseFormatter
import de.easybolus.domain.RecentActivitySummary
import de.easybolus.domain.SplitBolusCalculator
import de.easybolus.ui.theme.CobPillBg
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BolusAndEntrySheet(
    currentBgMgDl: Int?,
    currentIob: Double,
    currentCob: Double = 0.0,
    settings: UserSettings,
    recentActivitySummary: RecentActivitySummary = RecentActivitySummary(),
    onDismiss: () -> Unit,
    onSaveBolusAndCarbs: (bolusUnits: Double, carbsGrams: Double, note: String?, bgAtTime: Int?, timestampMillis: Long, carbSpeed: CarbSpeed) -> Unit,
    onSaveSplitBolus: (part1Units: Double, part2Units: Double, delayMinutes: Int, carbsGrams: Double, note: String?, bgAtTime: Int?, timestampMillis: Long, carbSpeed: CarbSpeed) -> Unit,
    onAddQuickEntry: (type: DiaryEntryType, bolus: Double?, carbs: Double?, basal: Double?, note: String?, timestampMillis: Long, carbSpeed: CarbSpeed?) -> Unit,
    onSaveManualGlucose: (mgDl: Int, timestampMillis: Long) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedTab by remember { mutableIntStateOf(0) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 26.dp)
                .verticalScroll(rememberScrollState())
        ) {
            // Moderner Pill-Switcher (Bolus-Rechner | Schnell-Eintrag)
            SegmentedPillSwitcher(
                leftLabel = stringResource(R.string.tab_bolus_calc),
                rightLabel = stringResource(R.string.tab_quick_entry),
                selectedIndex = selectedTab,
                onSelect = { selectedTab = it },
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(16.dp))

            if (selectedTab == 0) {
                BolusCalculatorTab(
                    initialBgMgDl = currentBgMgDl ?: settings.targetBg,
                    currentIob = currentIob,
                    currentCob = currentCob,
                    settings = settings,
                    recentActivitySummary = recentActivitySummary,
                    onSave = { bolus, carbs, note, bg, carbSpeed ->
                        onSaveBolusAndCarbs(bolus, carbs, note, bg, System.currentTimeMillis(), carbSpeed)
                        onDismiss()
                    },
                    onSaveSplit = { part1, part2, delayMinutes, carbs, note, bg, carbSpeed ->
                        onSaveSplitBolus(part1, part2, delayMinutes, carbs, note, bg, System.currentTimeMillis(), carbSpeed)
                        onDismiss()
                    }
                )
            } else {
                QuickEntryTab(
                    glucoseUnit = settings.glucoseUnit,
                    defaultBasalUnits = settings.defaultBasalUnits,
                    onSave = { type, bolus, carbs, basal, note, timestampMillis, carbSpeed ->
                        onAddQuickEntry(type, bolus, carbs, basal, note, timestampMillis, carbSpeed)
                        onDismiss()
                    },
                    onSaveCombo = { bolus, carbs, note, timestampMillis, carbSpeed ->
                        onSaveBolusAndCarbs(bolus, carbs, note, null, timestampMillis, carbSpeed)
                        onDismiss()
                    },
                    onSaveGlucose = { mgDl, timestampMillis ->
                        onSaveManualGlucose(mgDl, timestampMillis)
                        onDismiss()
                    }
                )
            }
        }
    }
}

@Composable
private fun SegmentedPillSwitcher(
    leftLabel: String,
    rightLabel: String,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
        shape = RoundedCornerShape(50),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            listOf(leftLabel, rightLabel).forEachIndexed { idx, label ->
                val selected = selectedIndex == idx
                Surface(
                    color = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                    shape = RoundedCornerShape(50),
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(50))
                        .clickable { onSelect(idx) }
                ) {
                    Text(
                        text = label,
                        color = if (selected) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        fontSize = 14.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(vertical = 10.dp, horizontal = 8.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun SoftFilledTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Text,
    singleLine: Boolean = true
) {
    TextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label, fontSize = 12.sp, maxLines = 1) },
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        singleLine = singleLine,
        shape = RoundedCornerShape(16.dp),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.52f),
            disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            disabledIndicatorColor = Color.Transparent,
            errorIndicatorColor = Color.Transparent
        ),
        textStyle = TextStyle(
            fontSize = 17.sp,
            fontWeight = FontWeight.Medium,
            fontFeatureSettings = "tnum"
        ),
        modifier = modifier
    )
}

@Composable
private fun CarbSpeedSelector(
    selected: CarbSpeed,
    onSelect: (CarbSpeed) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val options = listOf(
            Triple(CarbSpeed.FAST, Icons.Default.Icecream, R.string.carb_speed_fast_cd),
            Triple(CarbSpeed.NORMAL, Icons.Default.Restaurant, R.string.carb_speed_normal_cd),
            Triple(CarbSpeed.SLOW, Icons.Default.LocalPizza, R.string.carb_speed_slow_cd)
        )
        options.forEach { (speed, icon, cdRes) ->
            val isSelected = selected == speed
            Surface(
                onClick = { onSelect(speed) },
                color = if (isSelected) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.52f)
                },
                contentColor = if (isSelected) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.size(38.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = stringResource(cdRes),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun BolusCalculatorTab(
    initialBgMgDl: Int,
    currentIob: Double,
    currentCob: Double,
    settings: UserSettings,
    recentActivitySummary: RecentActivitySummary = RecentActivitySummary(),
    onSave: (bolusUnits: Double, carbsGrams: Double, note: String?, bgAtTime: Int?, carbSpeed: CarbSpeed) -> Unit,
    onSaveSplit: (part1Units: Double, part2Units: Double, delayMinutes: Int, carbsGrams: Double, note: String?, bgAtTime: Int?, carbSpeed: CarbSpeed) -> Unit
) {
    val locale = Locale.getDefault()
    val unit = settings.glucoseUnit
    val unitLabel = GlucoseFormatter.unitLabel(unit)
    val ieUnit = stringResource(R.string.unit_ie)

    var bgInput by remember { mutableStateOf(GlucoseFormatter.formatInputValue(initialBgMgDl, unit)) }
    var carbsInput by remember { mutableStateOf("") }
    var carbSpeed by remember { mutableStateOf(CarbSpeed.NORMAL) }
    var activityLevel by remember(recentActivitySummary.suggestedLevel) {
        mutableStateOf(recentActivitySummary.suggestedLevel)
    }
    var noteInput by remember { mutableStateOf("") }
    var showNoteField by remember { mutableStateOf(false) }
    var showCalcDetails by remember { mutableStateOf(false) }
    var isSplitStep by remember { mutableStateOf(false) }

    val bgValMgDl = GlucoseFormatter.parseToMgDl(bgInput, unit) ?: initialBgMgDl
    val carbsVal = carbsInput.replace(',', '.').toDoubleOrNull() ?: 0.0
    val currentHour = remember { Calendar.getInstance().get(Calendar.HOUR_OF_DAY) }
    val activeCarbRatio = settings.carbRatioForHour(currentHour)
    val factorDisplay = CarbFactorFormatter.formatDisplay(activeCarbRatio, settings.carbFactorMode, locale)
    val factorUnitSuffix = when (settings.carbFactorMode) {
        CarbFactorMode.GRAMS_PER_IE -> stringResource(R.string.factor_mode_g_per_ie)
        CarbFactorMode.IE_PER_10G -> stringResource(R.string.factor_mode_ie_per_10g)
        CarbFactorMode.IE_PER_BE -> stringResource(R.string.factor_mode_ie_per_be)
    }

    val activityReductionPct = ActivityBolusAdvisor.reductionPercentFor(
        level = activityLevel,
        lightPercent = settings.activityLightReductionPercent,
        intensePercent = settings.activityIntenseReductionPercent
    )

    val result = BolusCalculator.calculate(
        currentBgMgDl = bgValMgDl,
        carbsGrams = carbsVal,
        activeIob = currentIob,
        settings = settings,
        hourOfDay = currentHour,
        activeCob = currentCob,
        activityReductionPercent = activityReductionPct
    )

    var manualOverride by remember(result.recommendedUnits) {
        mutableStateOf(String.format(Locale.US, "%.1f", result.recommendedUnits))
    }
    var editingDoseInline by remember { mutableStateOf(false) }
    val activeBolus = manualOverride.replace(',', '.').toDoubleOrNull() ?: result.recommendedUnits
    val isDark = MaterialTheme.colorScheme.background.red < 0.2f
    val cobTextColor = if (isDark) Color(0xFF9AC9A6) else Color(0xFF3E6347)

    if (isSplitStep) {
        SplitBolusStep(
            totalUnits = activeBolus,
            settings = settings,
            onBack = { isSplitStep = false },
            onConfirm = { part1, part2, delayMinutes ->
                onSaveSplit(part1, part2, delayMinutes, carbsVal, noteInput, bgValMgDl, carbSpeed)
            }
        )
        return
    }

    // 1. Kompakte Berechnungskarte OBEN (Details standardmäßig eingeklappt)
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        ),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { showCalcDetails = !showCalcDetails }
                    .padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (settings.useHourlyCarbRatio) {
                        String.format(locale, "%02d:00 · %s %s", currentHour, factorDisplay, factorUnitSuffix)
                    } else {
                        "$factorDisplay $factorUnitSuffix"
                    },
                    color = MaterialTheme.colorScheme.primary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.calc_details_toggle),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 12.sp
                    )
                    Icon(
                        imageVector = if (showCalcDetails) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            AnimatedVisibility(visible = showCalcDetails) {
                Column(modifier = Modifier.padding(top = 8.dp)) {
                    BreakdownRow(
                        label = stringResource(
                            R.string.label_meal_bolus,
                            carbsVal.toInt(),
                            "$factorDisplay $factorUnitSuffix"
                        ),
                        value = result.mealBolus,
                        ieUnit = ieUnit
                    )
                    BreakdownRow(
                        label = stringResource(
                            R.string.label_correction,
                            GlucoseFormatter.formatValue(bgValMgDl, unit, locale),
                            GlucoseFormatter.formatValue(settings.targetBg, unit, locale),
                            unitLabel
                        ),
                        value = result.correctionBolus,
                        ieUnit = ieUnit
                    )
                    BreakdownRow(
                        label = stringResource(R.string.label_active_iob),
                        value = -result.activeIob,
                        ieUnit = ieUnit
                    )
                    if (result.activityReductionPercent > 0) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = stringResource(R.string.bolus_activity_calc_line, result.activityReductionPercent),
                                color = MaterialTheme.colorScheme.primary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "-${result.activityReductionPercent} %",
                                color = MaterialTheme.colorScheme.primary,
                                style = TextStyle(
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFeatureSettings = "tnum"
                                )
                            )
                        }
                    }
                    if (currentCob > 0.0) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = stringResource(R.string.label_active_cob),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 13.sp
                            )
                            Text(
                                text = String.format(locale, "%.1f g", currentCob),
                                color = cobTextColor,
                                style = TextStyle(
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFeatureSettings = "tnum"
                                )
                            )
                        }
                    }
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                        modifier = Modifier.padding(top = 10.dp, bottom = 4.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Integrierter runder − / [Dosis] / + Bereich
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    onClick = {
                        editingDoseInline = false
                        val next = (activeBolus - settings.penStepSize).coerceAtLeast(0.0)
                        manualOverride = String.format(Locale.US, "%.1f", next)
                    },
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    shape = CircleShape,
                    modifier = Modifier.size(44.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.Remove,
                            contentDescription = "−",
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp)
                ) {
                    if (editingDoseInline) {
                        SoftFilledTextField(
                            value = manualOverride,
                            onValueChange = { manualOverride = it },
                            label = stringResource(R.string.label_injected_bolus, ieUnit),
                            keyboardType = KeyboardType.Decimal,
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        Text(
                            text = String.format(locale, "%.1f %s", activeBolus, ieUnit),
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            style = TextStyle(
                                fontSize = 30.sp,
                                fontWeight = FontWeight.Bold,
                                fontFeatureSettings = "tnum"
                            ),
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { editingDoseInline = true }
                                .padding(horizontal = 10.dp, vertical = 2.dp)
                        )
                        Text(
                            text = stringResource(
                                R.string.label_rounded_step,
                                String.format(locale, "%.1f", settings.penStepSize),
                                ieUnit
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 11.sp
                        )
                    }
                }

                Surface(
                    onClick = {
                        editingDoseInline = false
                        val next = activeBolus + settings.penStepSize
                        manualOverride = String.format(Locale.US, "%.1f", next)
                    },
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    shape = CircleShape,
                    modifier = Modifier.size(44.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "+",
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }

            if (result.recommendedCarbsGrams > 0) {
                Spacer(modifier = Modifier.height(12.dp))
                Surface(
                    color = CobPillBg.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                text = stringResource(R.string.bolus_eat_carbs_title, result.recommendedCarbsGrams),
                                color = cobTextColor,
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp
                            )
                            Text(
                                text = stringResource(R.string.bolus_eat_carbs_sub),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 11.sp
                            )
                        }
                        Surface(
                            onClick = {
                                val updated = (carbsVal + result.recommendedCarbsGrams).roundToInt()
                                carbsInput = updated.toString()
                            },
                            color = CobPillBg,
                            contentColor = Color.White,
                            shape = RoundedCornerShape(50)
                        ) {
                            Text(
                                text = stringResource(R.string.bolus_eat_carbs_apply),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    Spacer(modifier = Modifier.height(14.dp))

    // 2. Eingabefelder UNTER dem Berechnungsteil (BZ + KH + 3 KH-Geschwindigkeits-Icons)
    val bgLabel = if (settings.jugglucoEnabled) {
        "${stringResource(R.string.mode_bg)} ($unitLabel)"
    } else {
        stringResource(R.string.label_bg_unit, unitLabel)
    }

    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SoftFilledTextField(
            value = bgInput,
            onValueChange = { bgInput = it },
            label = bgLabel,
            keyboardType = if (unit == GlucoseUnit.MG_DL) KeyboardType.Number else KeyboardType.Decimal,
            modifier = Modifier.width(if (settings.jugglucoEnabled) 88.dp else 104.dp)
        )
        SoftFilledTextField(
            value = carbsInput,
            onValueChange = { carbsInput = it },
            label = stringResource(R.string.label_carbs_g),
            keyboardType = KeyboardType.Decimal,
            modifier = Modifier.weight(1f)
        )
        CarbSpeedSelector(
            selected = carbSpeed,
            onSelect = { carbSpeed = it }
        )
    }

    Spacer(modifier = Modifier.height(10.dp))

    // Aktivität / Sport (Aus | Leicht -15 % | Intensiv -30 %)
    val detectedLabel = when {
        recentActivitySummary.latestWorkoutIn3h != null -> recentActivitySummary.latestWorkoutIn3h.title
        recentActivitySummary.stepsLast90m >= ActivityBolusAdvisor.LIGHT_STEPS_THRESHOLD ->
            stringResource(R.string.bolus_activity_detected_steps, recentActivitySummary.stepsLast90m.toInt())
        else -> null
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.DirectionsRun,
                contentDescription = stringResource(R.string.bolus_activity_label),
                tint = if (activityLevel != ActivityLevel.NONE) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(18.dp)
            )
            listOf(
                ActivityLevel.NONE to stringResource(R.string.bolus_activity_none),
                ActivityLevel.LIGHT to stringResource(R.string.bolus_activity_light, settings.activityLightReductionPercent),
                ActivityLevel.INTENSE to stringResource(R.string.bolus_activity_intense, settings.activityIntenseReductionPercent)
            ).forEach { (level, label) ->
                val selected = activityLevel == level
                Surface(
                    onClick = { activityLevel = level },
                    color = if (selected) {
                        if (level == ActivityLevel.NONE) {
                            MaterialTheme.colorScheme.surfaceVariant
                        } else {
                            MaterialTheme.colorScheme.primaryContainer
                        }
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                    },
                    contentColor = if (selected && level != ActivityLevel.NONE) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = label,
                        fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        modifier = Modifier.padding(vertical = 7.dp, horizontal = 6.dp)
                    )
                }
            }
        }
        if (detectedLabel != null) {
            Text(
                text = detectedLabel,
                color = MaterialTheme.colorScheme.primary,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(start = 24.dp)
            )
        }
    }

    Spacer(modifier = Modifier.height(10.dp))

    if (showNoteField || noteInput.isNotBlank()) {
        SoftFilledTextField(
            value = noteInput,
            onValueChange = { noteInput = it },
            label = stringResource(R.string.label_note_optional_hint),
            modifier = Modifier.fillMaxWidth()
        )
    } else {
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
            shape = RoundedCornerShape(50),
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .clickable { showNoteField = true }
        ) {
            Text(
                text = stringResource(R.string.btn_add_note),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
            )
        }
    }

    Spacer(modifier = Modifier.height(16.dp))

    val canSplit = activeBolus >= settings.penStepSize * 2.0
    val highlightSplit = canSplit && carbSpeed == CarbSpeed.SLOW
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        FilledTonalButton(
            onClick = { isSplitStep = true },
            enabled = canSplit,
            colors = if (highlightSplit) {
                ButtonDefaults.filledTonalButtonColors(
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer
                )
            } else {
                ButtonDefaults.filledTonalButtonColors()
            },
            shape = RoundedCornerShape(28.dp),
            modifier = Modifier.height(52.dp)
        ) {
            Text(stringResource(R.string.btn_split_bolus), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
        Button(
            onClick = {
                val finalBolus = manualOverride.replace(',', '.').toDoubleOrNull() ?: result.recommendedUnits
                onSave(finalBolus, carbsVal, noteInput, bgValMgDl, carbSpeed)
            },
            shape = RoundedCornerShape(28.dp),
            modifier = Modifier
                .weight(1f)
                .height(52.dp)
        ) {
            Text(stringResource(R.string.btn_save_and_log), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SplitBolusStep(
    totalUnits: Double,
    settings: UserSettings,
    onBack: () -> Unit,
    onConfirm: (part1Units: Double, part2Units: Double, delayMinutes: Int) -> Unit
) {
    val locale = Locale.getDefault()
    val ieUnit = stringResource(R.string.unit_ie)
    val stepSize = settings.penStepSize
    val defaultPct1 = settings.defaultSplitPart1Percent

    var allocation by remember(totalUnits, defaultPct1, stepSize) {
        mutableStateOf(
            SplitBolusCalculator.calculateInitialSplit(
                totalUnits = totalUnits,
                part1Percent = defaultPct1,
                stepSize = stepSize
            )
        )
    }
    var delayMinutes by remember { mutableIntStateOf(SplitBolusCalculator.DEFAULT_DELAY_MINUTES) }
    val timeFmt = remember(locale) { SimpleDateFormat("HH:mm", locale) }
    val dueText = timeFmt.format(Date(System.currentTimeMillis() + delayMinutes * 60_000L))
    val delayHoursText = if (delayMinutes % 60 == 0) {
        "${delayMinutes / 60}"
    } else {
        String.format(locale, "%.1f", delayMinutes / 60.0)
    }

    // Header mit Zurück-Button (ohne Vorschlag-Chip)
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack, modifier = Modifier.size(36.dp)) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = stringResource(R.string.reports_back_cd)
            )
        }
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = stringResource(
                R.string.split_step_title,
                String.format(locale, "%.1f", totalUnits),
                ieUnit
            ),
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
    }

    Spacer(modifier = Modifier.height(14.dp))

    // Aufteilungs-Karte (‹ schiebt von Später nach Jetzt, › schiebt von Jetzt nach Später)
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f)
        ),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                onClick = {
                    allocation = SplitBolusCalculator.shiftSplit(
                        currentPart1 = allocation.part1Units,
                        totalUnits = totalUnits,
                        deltaSteps = 1,
                        stepSize = stepSize
                    )
                },
                enabled = allocation.part2Units > 0.0,
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                shape = CircleShape,
                modifier = Modifier.size(42.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.ChevronLeft, contentDescription = "‹", modifier = Modifier.size(24.dp))
                }
            }

            Row(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = stringResource(R.string.split_part1_label, allocation.part1Percent),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = String.format(locale, "%.1f %s", allocation.part1Units, ieUnit),
                        style = TextStyle(
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Bold,
                            fontFeatureSettings = "tnum"
                        ),
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = stringResource(R.string.split_part2_label, allocation.part2Percent),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = String.format(locale, "%.1f %s", allocation.part2Units, ieUnit),
                        style = TextStyle(
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Bold,
                            fontFeatureSettings = "tnum"
                        ),
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            Surface(
                onClick = {
                    allocation = SplitBolusCalculator.shiftSplit(
                        currentPart1 = allocation.part1Units,
                        totalUnits = totalUnits,
                        deltaSteps = -1,
                        stepSize = stepSize
                    )
                },
                enabled = allocation.part1Units > 0.0,
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                shape = CircleShape,
                modifier = Modifier.size(42.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.ChevronRight, contentDescription = "›", modifier = Modifier.size(24.dp))
                }
            }
        }
    }

    Spacer(modifier = Modifier.height(14.dp))

    // Zeitwahl in 0,5h-Schritten (0,5h bis 5,0h) mit − / + Stepper
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        ),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                onClick = {
                    delayMinutes = (delayMinutes - SplitBolusCalculator.STEP_DELAY_MINUTES)
                        .coerceAtLeast(SplitBolusCalculator.MIN_DELAY_MINUTES)
                },
                enabled = delayMinutes > SplitBolusCalculator.MIN_DELAY_MINUTES,
                color = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.onSurface,
                shape = CircleShape,
                modifier = Modifier.size(42.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Remove, contentDescription = "−", modifier = Modifier.size(20.dp))
                }
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = stringResource(R.string.split_delay_title),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = stringResource(R.string.split_delay_value, delayHoursText, dueText),
                    style = TextStyle(
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum"
                    ),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            Surface(
                onClick = {
                    delayMinutes = (delayMinutes + SplitBolusCalculator.STEP_DELAY_MINUTES)
                        .coerceAtMost(SplitBolusCalculator.MAX_DELAY_MINUTES)
                },
                enabled = delayMinutes < SplitBolusCalculator.MAX_DELAY_MINUTES,
                color = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.onSurface,
                shape = CircleShape,
                modifier = Modifier.size(42.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Add, contentDescription = "+", modifier = Modifier.size(20.dp))
                }
            }
        }
    }

    Spacer(modifier = Modifier.height(18.dp))

    Button(
        onClick = { onConfirm(allocation.part1Units, allocation.part2Units, delayMinutes) },
        shape = RoundedCornerShape(28.dp),
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
    ) {
        Text(stringResource(R.string.split_confirm_btn), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun BreakdownRow(label: String, value: Double, ieUnit: String) {
    val locale = Locale.getDefault()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text = label, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
        val sign = if (value > 0) "+" else ""
        Text(
            text = String.format(locale, "%s%.2f %s", sign, value, ieUnit),
            color = MaterialTheme.colorScheme.onSurface,
            style = TextStyle(
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                fontFeatureSettings = "tnum"
            )
        )
    }
}

private enum class QuickEntryMode {
    CARBS_AND_BOLUS,
    GLUCOSE,
    CARBS,
    BOLUS,
    BASAL,
    NOTE
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuickEntryTab(
    glucoseUnit: GlucoseUnit,
    defaultBasalUnits: Double,
    onSave: (type: DiaryEntryType, bolus: Double?, carbs: Double?, basal: Double?, note: String?, timestampMillis: Long, carbSpeed: CarbSpeed?) -> Unit,
    onSaveCombo: (bolus: Double, carbs: Double, note: String?, timestampMillis: Long, carbSpeed: CarbSpeed) -> Unit,
    onSaveGlucose: (mgDl: Int, timestampMillis: Long) -> Unit
) {
    val context = LocalContext.current
    val locale = Locale.getDefault()
    val unitLabel = GlucoseFormatter.unitLabel(glucoseUnit)
    val ieUnit = stringResource(R.string.unit_ie)

    val initialCal = remember { Calendar.getInstance() }
    var selectedHour by remember { mutableIntStateOf(initialCal.get(Calendar.HOUR_OF_DAY)) }
    var selectedMinute by remember { mutableIntStateOf(initialCal.get(Calendar.MINUTE)) }
    var isYesterday by remember { mutableStateOf(false) }

    var selectedMode by remember { mutableStateOf(QuickEntryMode.CARBS_AND_BOLUS) }
    var valueInput by remember { mutableStateOf("") }
    var carbsInput by remember { mutableStateOf("") }
    var bolusInput by remember { mutableStateOf("") }
    var carbSpeed by remember { mutableStateOf(CarbSpeed.NORMAL) }
    var noteInput by remember { mutableStateOf("") }
    var showNoteField by remember { mutableStateOf(false) }

    fun buildTimestampMillis(): Long {
        val cal = Calendar.getInstance().apply {
            if (isYesterday) add(Calendar.DAY_OF_YEAR, -1)
            set(Calendar.HOUR_OF_DAY, selectedHour)
            set(Calendar.MINUTE, selectedMinute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis
    }

    // Tonal Pill-Auswahl für die Eintragsart
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        QuickEntryMode.entries.forEach { mode ->
            val selected = selectedMode == mode
            val modeLabel = when (mode) {
                QuickEntryMode.CARBS_AND_BOLUS -> stringResource(R.string.mode_carbs_and_bolus)
                QuickEntryMode.GLUCOSE -> stringResource(R.string.mode_bg)
                QuickEntryMode.CARBS -> stringResource(R.string.type_carbs)
                QuickEntryMode.BOLUS -> stringResource(R.string.type_bolus)
                QuickEntryMode.BASAL -> stringResource(R.string.type_basal)
                QuickEntryMode.NOTE -> stringResource(R.string.type_note)
            }
            Surface(
                color = if (selected) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                },
                shape = RoundedCornerShape(50),
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable {
                        selectedMode = mode
                        valueInput = if (mode == QuickEntryMode.BASAL && defaultBasalUnits > 0.0) {
                            if (defaultBasalUnits % 1.0 == 0.0) defaultBasalUnits.toInt().toString()
                            else String.format(Locale.US, "%.1f", defaultBasalUnits)
                        } else {
                            ""
                        }
                        carbsInput = ""
                        bolusInput = ""
                    }
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    if (selected) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                    }
                    Text(
                        text = modeLabel,
                        color = if (selected) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        fontSize = 13.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                    )
                }
            }
        }
    }

    Spacer(modifier = Modifier.height(14.dp))

    // Uhrzeit-Pill links + Heute/Gestern Segmented Pill rechts
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
            shape = RoundedCornerShape(50),
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(50))
                .clickable {
                    TimePickerDialog(
                        context,
                        { _, hour, minute ->
                            selectedHour = hour
                            selectedMinute = minute
                        },
                        selectedHour,
                        selectedMinute,
                        true
                    ).show()
                }
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier.padding(vertical = 11.dp, horizontal = 14.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Schedule,
                    contentDescription = stringResource(R.string.label_time_pick_cd),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = String.format(locale, "%02d:%02d", selectedHour, selectedMinute),
                    color = MaterialTheme.colorScheme.onSurface,
                    style = TextStyle(
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        fontFeatureSettings = "tnum"
                    )
                )
            }
        }

        SegmentedPillSwitcher(
            leftLabel = stringResource(R.string.day_today),
            rightLabel = stringResource(R.string.day_yesterday),
            selectedIndex = if (isYesterday) 1 else 0,
            onSelect = { isYesterday = (it == 1) },
            modifier = Modifier.weight(1.15f)
        )
    }

    Spacer(modifier = Modifier.height(14.dp))

    when (selectedMode) {
        QuickEntryMode.CARBS_AND_BOLUS -> {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SoftFilledTextField(
                    value = carbsInput,
                    onValueChange = { carbsInput = it },
                    label = stringResource(R.string.label_carbs_g),
                    keyboardType = KeyboardType.Decimal,
                    modifier = Modifier.weight(1f)
                )
                CarbSpeedSelector(
                    selected = carbSpeed,
                    onSelect = { carbSpeed = it }
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            SoftFilledTextField(
                value = bolusInput,
                onValueChange = { bolusInput = it },
                label = stringResource(R.string.label_bolus_unit, ieUnit),
                keyboardType = KeyboardType.Decimal,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(12.dp))
        }
        QuickEntryMode.GLUCOSE -> {
            SoftFilledTextField(
                value = valueInput,
                onValueChange = { valueInput = it },
                label = stringResource(R.string.label_bg_unit, unitLabel),
                keyboardType = if (glucoseUnit == GlucoseUnit.MG_DL) KeyboardType.Number else KeyboardType.Decimal,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(12.dp))
        }
        QuickEntryMode.CARBS -> {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SoftFilledTextField(
                    value = valueInput,
                    onValueChange = { valueInput = it },
                    label = stringResource(R.string.label_carbs_g),
                    keyboardType = KeyboardType.Decimal,
                    modifier = Modifier.weight(1f)
                )
                CarbSpeedSelector(
                    selected = carbSpeed,
                    onSelect = { carbSpeed = it }
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
        }
        QuickEntryMode.NOTE -> Unit
        else -> {
            val label = when (selectedMode) {
                QuickEntryMode.BOLUS -> stringResource(R.string.label_bolus_unit, ieUnit)
                QuickEntryMode.BASAL -> stringResource(R.string.label_basal_unit, ieUnit)
                else -> ""
            }
            SoftFilledTextField(
                value = valueInput,
                onValueChange = { valueInput = it },
                label = label,
                keyboardType = KeyboardType.Decimal,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(12.dp))
        }
    }

    if (selectedMode == QuickEntryMode.NOTE || (selectedMode != QuickEntryMode.GLUCOSE && (showNoteField || noteInput.isNotBlank()))) {
        SoftFilledTextField(
            value = noteInput,
            onValueChange = { noteInput = it },
            label = stringResource(
                if (selectedMode == QuickEntryMode.NOTE) R.string.label_note_event
                else R.string.label_note_optional
            ),
            singleLine = selectedMode != QuickEntryMode.NOTE,
            modifier = Modifier.fillMaxWidth()
        )
    } else if (selectedMode != QuickEntryMode.GLUCOSE) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
            shape = RoundedCornerShape(50),
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .clickable { showNoteField = true }
        ) {
            Text(
                text = stringResource(R.string.btn_add_note),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
            )
        }
    }

    Spacer(modifier = Modifier.height(18.dp))

    Button(
        onClick = {
            val ts = buildTimestampMillis()
            when (selectedMode) {
                QuickEntryMode.CARBS_AND_BOLUS -> {
                    val carbs = carbsInput.replace(',', '.').toDoubleOrNull() ?: 0.0
                    val bolus = bolusInput.replace(',', '.').toDoubleOrNull() ?: 0.0
                    if (carbs > 0.0 || bolus > 0.0) {
                        onSaveCombo(bolus, carbs, noteInput, ts, carbSpeed)
                    }
                }
                QuickEntryMode.GLUCOSE -> {
                    val mgDl = GlucoseFormatter.parseToMgDl(valueInput, glucoseUnit)
                    if (mgDl != null) {
                        onSaveGlucose(mgDl, ts)
                    }
                }
                QuickEntryMode.BOLUS -> {
                    val num = valueInput.replace(',', '.').toDoubleOrNull()
                    if ((num ?: 0.0) > 0.0) onSave(DiaryEntryType.BOLUS, num, null, null, noteInput, ts, null)
                }
                QuickEntryMode.CARBS -> {
                    val num = valueInput.replace(',', '.').toDoubleOrNull()
                    if ((num ?: 0.0) > 0.0) onSave(DiaryEntryType.CARBS, null, num, null, noteInput, ts, carbSpeed)
                }
                QuickEntryMode.BASAL -> {
                    val num = valueInput.replace(',', '.').toDoubleOrNull()
                    if ((num ?: 0.0) > 0.0) onSave(DiaryEntryType.BASAL, null, null, num, noteInput, ts, null)
                }
                QuickEntryMode.NOTE -> {
                    if (noteInput.isNotBlank()) onSave(DiaryEntryType.NOTE, null, null, null, noteInput, ts, null)
                }
            }
        },
        shape = RoundedCornerShape(28.dp),
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
    ) {
        Text(stringResource(R.string.btn_save_entry), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}
