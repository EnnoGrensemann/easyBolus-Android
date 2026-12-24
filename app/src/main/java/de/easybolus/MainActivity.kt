package de.easybolus

import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import de.easybolus.domain.CsvExporter
import de.easybolus.ui.MainViewModel
import de.easybolus.ui.bolus.BolusAndEntrySheet
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.core.util.Consumer
import de.easybolus.data.update.AppUpdateInstaller
import de.easybolus.notification.BackupReminderScheduler
import de.easybolus.notification.BasalReminderScheduler
import de.easybolus.notification.PendingSplitBolus
import de.easybolus.notification.PendingSplitStore
import de.easybolus.notification.SplitBolusScheduler
import de.easybolus.ui.bolus.BasalReminderConfirmDialog
import de.easybolus.ui.bolus.BolusReminderData
import de.easybolus.ui.bolus.BolusReminderDialog
import de.easybolus.ui.bolus.PendingSplitConfirmDialog
import de.easybolus.ui.components.UpdateDialog
import de.easybolus.ui.diary.DiaryScreen
import de.easybolus.ui.home.HomeScreen
import de.easybolus.ui.reports.ReportsScreen
import de.easybolus.ui.settings.SettingsCategory
import de.easybolus.ui.settings.SettingsScreen
import de.easybolus.ui.theme.EasyBolusTheme
import de.easybolus.ui.theme.isEasyBolusDarkTheme

private enum class AppScreen {
    HOME, DIARY, REPORTS, SETTINGS
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            EasyBolusRoot(activity = this)
        }
    }

    override fun onResume() {
        super.onResume()
        de.easybolus.notification.EasyBolusNotifier.refreshAllAsync(this)
    }
}

@Composable
private fun EasyBolusRoot(
    activity: ComponentActivity,
    viewModel: MainViewModel = viewModel()
) {
    val context = LocalContext.current
    val homeState by viewModel.homeUiState.collectAsState()
    val diaryEntries by viewModel.allDiaryEntries.collectAsState()
    val reportReadings by viewModel.reportReadings90d.collectAsState()
    val settings by viewModel.settingsFlow.collectAsState()
    val pendingSplits by viewModel.pendingSplits.collectAsState()
    val updateUiState by viewModel.updateUiState.collectAsState()
    val jugglucoRawLog by viewModel.jugglucoRawLog.collectAsState()

    val unknownSourcesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        if (AppUpdateInstaller.canRequestPackageInstalls(context)) {
            viewModel.downloadAndInstallUpdate(
                onNeedPermission = {},
                onLaunchInstall = { installIntent ->
                    runCatching { context.startActivity(installIntent) }
                }
            )
        }
    }

    LaunchedEffect(Unit) {
        viewModel.checkForUpdates(manual = false)
    }

    val openBackupInitial = activity.intent?.getBooleanExtra(
        BackupReminderScheduler.EXTRA_OPEN_BACKUP_SETTINGS,
        false
    ) == true
    var currentScreen by remember {
        mutableStateOf(if (openBackupInitial) AppScreen.SETTINGS else AppScreen.HOME)
    }
    var initialSettingsCategory by remember {
        mutableStateOf(if (openBackupInitial) SettingsCategory.BACKUP else null)
    }
    var showBolusSheet by remember { mutableStateOf(false) }
    var bolusReminder by remember { mutableStateOf<BolusReminderData?>(null) }
    var activePendingSplit by remember {
        val initialId = activity.intent?.getIntExtra(SplitBolusScheduler.EXTRA_OPEN_SPLIT_ID, -1) ?: -1
        mutableStateOf(if (initialId > 0) PendingSplitStore.getById(context, initialId) else null)
    }
    var showBasalReminderDialog by remember {
        mutableStateOf(
            activity.intent?.getBooleanExtra(BasalReminderScheduler.EXTRA_OPEN_BASAL_REMINDER, false) == true
        )
    }

    DisposableEffect(activity) {
        val listener = Consumer<Intent> { newIntent ->
            val id = newIntent.getIntExtra(SplitBolusScheduler.EXTRA_OPEN_SPLIT_ID, -1)
            if (id > 0) {
                activePendingSplit = PendingSplitStore.getById(context, id)
            }
            if (newIntent.getBooleanExtra(BasalReminderScheduler.EXTRA_OPEN_BASAL_REMINDER, false)) {
                showBasalReminderDialog = true
            }
            if (newIntent.getBooleanExtra(BackupReminderScheduler.EXTRA_OPEN_BACKUP_SETTINGS, false)) {
                initialSettingsCategory = SettingsCategory.BACKUP
                currentScreen = AppScreen.SETTINGS
            }
        }
        val lifecycleObserver = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                viewModel.refreshHealthConnect()
                de.easybolus.notification.EasyBolusNotifier.cleanupOrphanedSummaries(context)
            }
        }
        activity.addOnNewIntentListener(listener)
        activity.lifecycle.addObserver(lifecycleObserver)
        onDispose {
            activity.removeOnNewIntentListener(listener)
            activity.lifecycle.removeObserver(lifecycleObserver)
        }
    }

    val isDark = isEasyBolusDarkTheme(settings.themeMode)

    DisposableEffect(isDark) {
        activity.enableEdgeToEdge(
            statusBarStyle = if (isDark) {
                SystemBarStyle.dark(AndroidColor.TRANSPARENT)
            } else {
                SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
            },
            navigationBarStyle = if (isDark) {
                SystemBarStyle.dark(AndroidColor.TRANSPARENT)
            } else {
                SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
            }
        )
        onDispose {}
    }

    EasyBolusTheme(
        themeMode = settings.themeMode,
        accentColor = settings.accentColor
    ) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.BottomCenter
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                        shadowElevation = 0.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .height(56.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val activeTint = MaterialTheme.colorScheme.onSurface
                            val inactiveTint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)

                            IconButton(
                                onClick = { currentScreen = AppScreen.HOME },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Home,
                                    contentDescription = stringResource(R.string.nav_home),
                                    tint = if (currentScreen == AppScreen.HOME) activeTint else inactiveTint,
                                    modifier = Modifier.size(25.dp)
                                )
                            }
                            IconButton(
                                onClick = { currentScreen = AppScreen.DIARY },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.MenuBook,
                                    contentDescription = stringResource(R.string.nav_diary),
                                    tint = if (currentScreen == AppScreen.DIARY) activeTint else inactiveTint,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                            Spacer(modifier = Modifier.weight(1f))
                            IconButton(
                                onClick = { currentScreen = AppScreen.REPORTS },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.BarChart,
                                    contentDescription = stringResource(R.string.reports_title),
                                    tint = if (currentScreen == AppScreen.REPORTS) activeTint else inactiveTint,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                            IconButton(
                                onClick = { currentScreen = AppScreen.SETTINGS },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Settings,
                                    contentDescription = stringResource(R.string.nav_settings),
                                    tint = if (currentScreen == AppScreen.SETTINGS) activeTint else inactiveTint,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                    }

                    Surface(
                        onClick = { showBolusSheet = true },
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        shadowElevation = 4.dp,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(bottom = 16.dp)
                            .size(54.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = stringResource(R.string.fab_entry_cd),
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            val contentBottomPadding = (innerPadding.calculateBottomPadding() - 16.dp).coerceAtLeast(0.dp)
            val bottomModifier = Modifier.padding(bottom = contentBottomPadding)
            when (currentScreen) {
                AppScreen.HOME -> HomeScreen(
                    uiState = homeState,
                    onSaveManualGlucose = { mgDl -> viewModel.saveManualGlucose(mgDl) },
                    onOpenSettings = { currentScreen = AppScreen.SETTINGS },
                    modifier = bottomModifier
                )
                AppScreen.REPORTS -> ReportsScreen(
                    readings = reportReadings,
                    entries = diaryEntries,
                    settings = settings,
                    modifier = bottomModifier
                )
                AppScreen.DIARY -> DiaryScreen(
                    entries = diaryEntries,
                    glucoseUnit = settings.glucoseUnit,
                    pendingSplits = pendingSplits,
                    onOpenPendingSplit = { activePendingSplit = it },
                    onDismissPendingSplit = { viewModel.dismissPendingSplit(it.id) },
                    onExportCsv = { CsvExporter.shareCsv(context, diaryEntries) },
                    onUpdateEntry = { viewModel.updateDiaryEntry(it) },
                    onDeleteEntry = { viewModel.deleteDiaryEntry(it) },
                    modifier = bottomModifier
                )
                AppScreen.SETTINGS -> SettingsScreen(
                    settings = settings,
                    hasJugglucoData = homeState.hasJugglucoData,
                    jugglucoRawLog = jugglucoRawLog,
                    updateUiState = updateUiState,
                    initialCategory = initialSettingsCategory,
                    onBack = {
                        initialSettingsCategory = null
                        currentScreen = AppScreen.HOME
                    },
                    onSaveSettings = { viewModel.updateSettings(it) },
                    onInsertDemoData = { viewModel.insertDemoData() },
                    onClearDemoData = { viewModel.clearDemoData() },
                    onExportFullCsv = {
                        viewModel.exportAllDataCsv { readings, entries ->
                            CsvExporter.shareFullCsv(context, readings, entries, settings.glucoseUnit)
                        }
                    },
                    onRequestFullBackupJson = { onReady ->
                        viewModel.buildFullBackupJson(onReady)
                    },
                    onRestoreFullBackupJson = { json, onResult ->
                        viewModel.restoreFullBackupJson(json, onResult)
                    },
                    onBackupCompleted = { viewModel.recordBackupCompleted() },
                    onHealthConnectChanged = { viewModel.refreshHealthConnect() },
                    onClearJugglucoRawLog = { viewModel.clearJugglucoRawLog() },
                    onCheckForUpdates = { viewModel.checkForUpdates(manual = true) },
                    onTriggerUpdateInstall = { viewModel.reopenUpdateDialog() },
                    modifier = bottomModifier
                )
            }
        }

        if (updateUiState.availableRelease != null && !updateUiState.isDismissed) {
            UpdateDialog(
                updateState = updateUiState,
                onInstallClick = {
                    viewModel.downloadAndInstallUpdate(
                        onNeedPermission = {
                            Toast.makeText(
                                context,
                                context.getString(R.string.update_permission_needed),
                                Toast.LENGTH_LONG
                            ).show()
                            unknownSourcesLauncher.launch(
                                AppUpdateInstaller.createUnknownSourcesSettingsIntent(context)
                            )
                        },
                        onLaunchInstall = { installIntent ->
                            runCatching { context.startActivity(installIntent) }
                        }
                    )
                },
                onDismiss = { viewModel.dismissUpdateDialog() }
            )
        }

        if (showBolusSheet) {
            BolusAndEntrySheet(
                currentBgMgDl = homeState.latestGlucose?.mgDl,
                currentIob = homeState.currentIob,
                currentCob = homeState.currentCob,
                settings = settings,
                recentActivitySummary = homeState.recentActivitySummary,
                onDismiss = { showBolusSheet = false },
                onSaveBolusAndCarbs = { bolus, carbs, note, bg, timestampMillis, carbSpeed ->
                    viewModel.saveBolusAndCarbs(bolus, carbs, note, bg, timestampMillis, carbSpeed)
                    if (bolus > 0.0) {
                        bolusReminder = BolusReminderData(
                            bolusUnits = bolus,
                            carbsGrams = carbs.takeIf { it > 0.0 }
                        )
                    }
                },
                onSaveSplitBolus = { part1, part2, delayMinutes, carbs, note, bg, timestampMillis, carbSpeed ->
                    viewModel.saveSplitBolus(part1, part2, delayMinutes, carbs, note, bg, timestampMillis, carbSpeed)
                    if (part1 > 0.0) {
                        bolusReminder = BolusReminderData(
                            bolusUnits = part1,
                            carbsGrams = carbs.takeIf { it > 0.0 }
                        )
                    }
                },
                onAddQuickEntry = { type, bolus, carbs, basal, note, timestampMillis, carbSpeed ->
                    viewModel.addQuickEntry(type, bolus, carbs, basal, note, timestampMillis, carbSpeed)
                    if (bolus != null && bolus > 0.0) {
                        bolusReminder = BolusReminderData(
                            bolusUnits = bolus,
                            carbsGrams = carbs?.takeIf { it > 0.0 }
                        )
                    }
                },
                onSaveManualGlucose = { mgDl, timestampMillis ->
                    viewModel.saveManualGlucose(mgDl, timestampMillis)
                }
            )
        }

        activePendingSplit?.let { pendingSplit ->
            PendingSplitConfirmDialog(
                split = pendingSplit,
                penStepSize = settings.penStepSize,
                onConfirm = { adjusted ->
                    viewModel.confirmPendingSplit(pendingSplit.id, adjusted)
                    activePendingSplit = null
                },
                onSnooze30Min = { adjusted ->
                    viewModel.snoozePendingSplit(pendingSplit.id, adjusted)
                    activePendingSplit = null
                },
                onDismissSplit = {
                    viewModel.dismissPendingSplit(pendingSplit.id)
                    activePendingSplit = null
                },
                onCloseDialog = { activePendingSplit = null }
            )
        }

        if (showBasalReminderDialog) {
            BasalReminderConfirmDialog(
                defaultBasalUnits = settings.defaultBasalUnits,
                penStepSize = settings.penStepSize,
                onConfirm = { adjusted ->
                    viewModel.confirmBasalReminder(adjusted)
                    showBasalReminderDialog = false
                },
                onSnooze30Min = {
                    viewModel.snoozeBasalReminder()
                    showBasalReminderDialog = false
                },
                onDismissToday = {
                    viewModel.dismissBasalReminder()
                    showBasalReminderDialog = false
                },
                onCloseDialog = { showBasalReminderDialog = false }
            )
        }

        bolusReminder?.let { reminder ->
            BolusReminderDialog(
                reminder = reminder,
                onDismiss = { bolusReminder = null }
            )
        }
    }
}
