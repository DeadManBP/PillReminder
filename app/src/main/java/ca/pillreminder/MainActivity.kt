package ca.pillreminder

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Medication
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Today
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import ca.pillreminder.alarm.AlarmScheduler
import ca.pillreminder.alarm.NotificationHelper
import ca.pillreminder.data.AdherenceCalculator
import ca.pillreminder.data.AlarmAudioMode
import ca.pillreminder.data.AlarmStyle
import ca.pillreminder.data.DoseEvent
import ca.pillreminder.data.DoseStatus
import ca.pillreminder.data.MedStore
import ca.pillreminder.data.Medication
import ca.pillreminder.data.PendingDose
import ca.pillreminder.data.PillColor
import ca.pillreminder.data.PillShape
import ca.pillreminder.data.ScheduledDoseItem
import ca.pillreminder.ui.AlarmActivity
import ca.pillreminder.ui.HistoryScreen
import ca.pillreminder.ui.MedEditorDialog
import ca.pillreminder.ui.MedsScreen
import ca.pillreminder.ui.PillIcon
import ca.pillreminder.ui.PillPalette
import ca.pillreminder.ui.PillReminderTheme
import ca.pillreminder.ui.TodayScreen
import ca.pillreminder.widget.PillWidgetProvider
import java.util.Locale

/** Shared UI state backed by [MedStore]. */
class PillState(val ctx: Context) {
    private val store = MedStore(ctx)

    var meds by mutableStateOf(listOf<Medication>())
        private set
    var log by mutableStateOf(listOf<DoseEvent>())
        private set
    var pendingList by mutableStateOf(listOf<PendingDose>())
        private set

    fun reload() {
        meds = store.loadMeds().sortedBy { it.name.lowercase(Locale.getDefault()) }
        log = store.loadLog()
        pendingList = store.getPendingList()
    }

    fun saveMed(med: Medication) {
        val clean = med.copy(
            timesMinutes = if (med.isAsNeeded) emptyList() else med.timesMinutes.sorted().distinct(),
            daysOfWeek = if (med.isAsNeeded) emptySet() else med.daysOfWeek
        )
        store.getMed(clean.id)?.timesMinutes?.indices?.forEach { idx ->
            AlarmScheduler.cancelDoseAlarm(ctx, clean.id, idx)
            AlarmScheduler.cancelSnoozeAlarm(ctx, clean.id, idx)
            AlarmScheduler.cancelNag(ctx, clean.id, idx)
            NotificationHelper.cancel(ctx, clean.id, idx)
        }
        store.removeAllPendingForMed(clean.id)
        store.upsertMed(clean)
        AlarmScheduler.scheduleMed(ctx, clean)
        PillWidgetProvider.refreshAll(ctx)
        reload()
    }

    fun deleteMed(med: Medication) {
        med.timesMinutes.indices.forEach { idx ->
            AlarmScheduler.cancelDoseAlarm(ctx, med.id, idx)
            AlarmScheduler.cancelNag(ctx, med.id, idx)
            AlarmScheduler.cancelSnoozeAlarm(ctx, med.id, idx)
            NotificationHelper.cancel(ctx, med.id, idx)
        }
        NotificationHelper.cancelRefillAlert(ctx, med.id)
        store.removeAllPendingForMed(med.id)
        store.deleteMed(med.id)
        PillWidgetProvider.refreshAll(ctx)
        reload()
    }

    fun toggleActive(med: Medication, active: Boolean) {
        val updated = med.copy(active = active)
        store.upsertMed(updated)
        if (active) {
            AlarmScheduler.scheduleMed(ctx, updated)
        } else {
            med.timesMinutes.indices.forEach { idx ->
                AlarmScheduler.cancelDoseAlarm(ctx, med.id, idx)
                AlarmScheduler.cancelNag(ctx, med.id, idx)
                AlarmScheduler.cancelSnoozeAlarm(ctx, med.id, idx)
                NotificationHelper.cancel(ctx, med.id, idx)
            }
            store.removeAllPendingForMed(med.id)
        }
        PillWidgetProvider.refreshAll(ctx)
        reload()
    }

    fun markTaken(med: Medication, timeIndex: Int, scheduledAt: Long) {
        finishDose(med, timeIndex, scheduledAt, DoseEvent.TAKEN)
        PillWidgetProvider.refreshAll(ctx)
        reload()
    }

    fun markTakenEarly(med: Medication, timeIndex: Int, scheduledAt: Long) {
        AlarmScheduler.cancelDoseAlarm(ctx, med.id, timeIndex)
        finishDose(med, timeIndex, scheduledAt, DoseEvent.TAKEN)
        PillWidgetProvider.refreshAll(ctx)
        reload()
    }

    fun markSkipped(med: Medication, timeIndex: Int, scheduledAt: Long) {
        finishDose(med, timeIndex, scheduledAt, DoseEvent.SKIPPED)
        PillWidgetProvider.refreshAll(ctx)
        reload()
    }

    fun takeAllDoses(items: List<ScheduledDoseItem>) {
        items.forEach { item ->
            if (item.status == DoseStatus.UPCOMING) {
                AlarmScheduler.cancelDoseAlarm(ctx, item.med.id, item.timeIndex)
            }
            finishDose(item.med, item.timeIndex, item.scheduledAt, DoseEvent.TAKEN)
        }
        PillWidgetProvider.refreshAll(ctx)
        reload()
    }

    private fun finishDose(med: Medication, timeIndex: Int, scheduledAt: Long, status: String) {
        val existing = store.findLog(med.id, scheduledAt)
        if (existing == null || existing.status != status) {
            if (existing != null) {
                store.removeLogEvent(existing.id)
                if (existing.status == DoseEvent.TAKEN) {
                    store.incrementPills(med.id, existing.tabletsTaken)
                }
            }
            store.logDose(
                DoseEvent(
                    medId = med.id,
                    medName = med.name,
                    dose = med.dose,
                    scheduledAt = scheduledAt,
                    status = status,
                    tabletsTaken = med.tabletsPerDose
                )
            )
            if (status == DoseEvent.TAKEN) {
                val (crossedLow, hitZero) = store.decrementPills(med.id, med.tabletsPerDose)
                if (crossedLow || hitZero) {
                    store.getMed(med.id)?.let { updated ->
                        NotificationHelper.showRefillAlert(ctx, updated, hitZero)
                    }
                }
            }
        }
        val pending = store.findPending(med.id, timeIndex)
        if (pending == null || pending.scheduledAt == scheduledAt) {
            store.removePending(med.id, timeIndex)
            AlarmScheduler.cancelNag(ctx, med.id, timeIndex)
            AlarmScheduler.cancelSnoozeAlarm(ctx, med.id, timeIndex)
            NotificationHelper.cancel(ctx, med.id, timeIndex)
        }
        AlarmScheduler.scheduleNextOccurrence(ctx, med.id, timeIndex, scheduledAt)
    }

    fun snoozeAllDoses(items: List<ScheduledDoseItem>, minutes: Int) {
        items.forEach { item ->
            NotificationHelper.cancel(ctx, item.med.id, item.timeIndex)
            AlarmScheduler.snooze(ctx, item.med.id, item.timeIndex, item.scheduledAt, minutes.toLong())
        }
        PillWidgetProvider.refreshAll(ctx)
        reload()
    }

    fun logPrnDose(med: Medication) {
        val now = System.currentTimeMillis()
        store.logDose(
            DoseEvent(
                medId = med.id,
                medName = med.name,
                dose = med.dose,
                scheduledAt = now,
                status = DoseEvent.TAKEN,
                actedAt = now,
                tabletsTaken = med.tabletsPerDose,
                isAsNeeded = true
            )
        )
        val (crossedLow, hitZero) = store.decrementPills(med.id, med.tabletsPerDose)
        if (crossedLow || hitZero) {
            store.getMed(med.id)?.let { updated ->
                NotificationHelper.showRefillAlert(ctx, updated, hitZero)
            }
        }
        PillWidgetProvider.refreshAll(ctx)
        reload()
    }

    fun undoDoseEvent(event: DoseEvent) {
        val removed = store.removeLogEvent(event.id)
        if (removed != null && removed.status == DoseEvent.TAKEN) {
            store.incrementPills(removed.medId, removed.tabletsTaken)
        }
        if (removed != null && !removed.isAsNeeded && removed.scheduledAt > System.currentTimeMillis()) {
            store.getMed(removed.medId)?.let { AlarmScheduler.scheduleMed(ctx, it) }
        }
        PillWidgetProvider.refreshAll(ctx)
        reload()
    }

    fun shiftDoseToday(med: Medication, timeIndex: Int, newMinutes: Int): Boolean {
        val ok = AlarmScheduler.rescheduleDoseForToday(ctx, med.id, timeIndex, newMinutes)
        if (ok) {
            PillWidgetProvider.refreshAll(ctx)
            reload()
        }
        return ok
    }

    fun clearDoseShift(med: Medication, timeIndex: Int) {
        AlarmScheduler.clearTodayOverride(ctx, med.id, timeIndex)
        PillWidgetProvider.refreshAll(ctx)
        reload()
    }

    fun todayOverridesMap(): Map<Pair<String, Int>, Int> {
        val todayStr = AlarmScheduler.todayString(System.currentTimeMillis())
        return store.getAllOverridesForDate(todayStr)
    }

    fun refillMed(med: Medication, newCount: Int) {
        store.upsertMed(med.copy(pillsRemaining = newCount.coerceAtLeast(0)))
        NotificationHelper.cancelRefillAlert(ctx, med.id)
        PillWidgetProvider.refreshAll(ctx)
        reload()
    }

    fun exportBackup(uri: Uri) {
        val output = ctx.contentResolver.openOutputStream(uri)
            ?: throw IllegalStateException("Could not open the selected backup location.")
        output.use { store.writeBackup(it) }
    }

    fun restoreBackup(uri: Uri) {
        val input = ctx.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("Could not open the selected backup file.")
        input.use { store.restoreBackup(it) }
        store.clearPending()
        NotificationHelper.syncChannel(ctx)
        AlarmScheduler.scheduleAll(ctx)
        PillWidgetProvider.refreshAll(ctx)
        reload()
    }

    // ---------- Notification & alarm settings ----------

    fun notifSoundUri(): String? = store.getNotifSoundUri()

    fun notifSoundName(): String {
        val uriStr = store.getNotifSoundUri() ?: return "Default alarm sound"
        return try {
            val uri = Uri.parse(uriStr)
            val ringtone = android.media.RingtoneManager.getRingtone(ctx, uri)
            ringtone?.getTitle(ctx) ?: "Custom sound"
        } catch (e: Exception) {
            "Custom sound"
        }
    }

    fun setNotifSound(uri: String?) {
        store.setNotifSoundUri(uri)
        NotificationHelper.syncChannel(ctx)
        reload()
    }

    fun vibrationEnabled(): Boolean = store.isVibrationEnabled()

    fun setVibrationEnabled(enabled: Boolean) {
        store.setVibrationEnabled(enabled)
        NotificationHelper.syncChannel(ctx)
        reload()
    }

    fun fullScreenAlertsEnabled(): Boolean = store.isFullScreenAlertsEnabled()

    fun setFullScreenAlertsEnabled(enabled: Boolean) {
        store.setFullScreenAlertsEnabled(enabled)
        reload()
    }

    fun alarmStyle(): AlarmStyle = store.getAlarmStyle()

    fun setAlarmStyle(style: AlarmStyle) {
        store.setAlarmStyle(style)
        reload()
    }

    fun alarmAudioMode(): AlarmAudioMode = store.getAlarmAudioMode()

    fun setAlarmAudioMode(mode: AlarmAudioMode) {
        store.setAlarmAudioMode(mode)
        reload()
    }

    fun defaultSnoozeMinutes(): Int = store.getDefaultSnoozeMinutes()

    fun setDefaultSnoozeMinutes(minutes: Int) {
        store.setDefaultSnoozeMinutes(minutes)
        reload()
    }

    fun isBatteryOptimizationIgnored(): Boolean {
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return true
        return pm.isIgnoringBatteryOptimizations(ctx.packageName)
    }

    fun testNotification() {
        NotificationHelper.showTest(ctx)
    }

    fun testFullScreenAlarm() {
        val intent = Intent(ctx, AlarmActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(AlarmActivity.EXTRA_TEST_PREVIEW, true)
        ctx.startActivity(intent)
    }

    fun openDueAlarmScreen() {
        val intent = Intent(ctx, AlarmActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        ctx.startActivity(intent)
    }
}

private enum class Tab(val label: String, val icon: ImageVector) {
    TODAY("Today", Icons.Filled.Today),
    MEDS("Meds", Icons.Filled.Medication),
    HISTORY("History", Icons.Filled.History)
}

class MainActivity : ComponentActivity() {

    private val notifPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        NotificationHelper.ensureChannel(this)

        // Arm alarms on first launch or after any in-place app version upgrade.
        val prefs = getSharedPreferences("pillreminder", MODE_PRIVATE)
        val currentVersionCode = try {
            val pInfo = packageManager.getPackageInfo(packageName, 0)
            if (Build.VERSION.SDK_INT >= 28) pInfo.longVersionCode else @Suppress("DEPRECATION") pInfo.versionCode.toLong()
        } catch (_: Exception) {
            0L
        }
        val lastVersionCode = prefs.getLong("last_version_code_v1", -1L)
        if (!prefs.getBoolean("alarms_bootstrapped_v1", false) ||
            (currentVersionCode > 0L && currentVersionCode != lastVersionCode)
        ) {
            AlarmScheduler.scheduleAll(this)
            PillWidgetProvider.refreshAll(this)
            prefs.edit()
                .putBoolean("alarms_bootstrapped_v1", true)
                .putLong("last_version_code_v1", currentVersionCode)
                .apply()
        }

        setContent {
            PillReminderTheme {
                PillApp(onRequestNotifPermission = {
                    if (Build.VERSION.SDK_INT >= 33) {
                        notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                })
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PillApp(onRequestNotifPermission: () -> Unit) {
    val ctx = LocalContext.current
    val state = remember { PillState(ctx.applicationContext) }
    var tab by remember { mutableStateOf(Tab.TODAY) }
    var editorTarget by remember { mutableStateOf<Medication?>(null) }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, ctx) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) state.reload()
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                state.reload()
            }
        }
        lifecycle.addObserver(obs)
        ContextCompat.registerReceiver(
            ctx,
            receiver,
            IntentFilter(AlarmScheduler.ACTION_PENDING_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        onDispose {
            lifecycle.removeObserver(obs)
            try {
                ctx.unregisterReceiver(receiver)
            } catch (_: IllegalArgumentException) {
            }
        }
    }

    LaunchedEffect(Unit) {
        state.reload()
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            onRequestNotifPermission()
        }
    }

    var exactOk by remember { mutableStateOf(AlarmScheduler.canScheduleExact(ctx)) }
    var fullScreenOk by remember { mutableStateOf(AlarmScheduler.canUseFullScreenIntent(ctx)) }
    LaunchedEffect(tab, state.meds, state.pendingList) {
        exactOk = AlarmScheduler.canScheduleExact(ctx)
        fullScreenOk = AlarmScheduler.canUseFullScreenIntent(ctx)
    }

    val streakDays = remember(state.meds, state.log) {
        AdherenceCalculator.computeStreakDays(state.meds, state.log)
    }

    var showSettings by remember { mutableStateOf(false) }

    val openNewMedEditor = {
        editorTarget = Medication(
            id = java.util.UUID.randomUUID().toString(),
            name = ""
        )
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = PillPalette.BgObsidian,
            topBar = {
                TopAppBar(
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            PillIcon(shape = PillShape.CAPSULE, color = PillColor.TEAL, size = 32.dp)
                            Text(
                                "Pill Reminder",
                                fontWeight = FontWeight.Bold,
                                color = PillPalette.TextPrimary
                            )
                        }
                    },
                    actions = {
                        if (streakDays > 0) {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = PillPalette.EmeraldTaken.copy(alpha = 0.14f),
                                border = BorderStroke(1.dp, PillPalette.EmeraldTaken.copy(alpha = 0.3f)),
                                modifier = Modifier.padding(end = 4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Icon(
                                        Icons.Filled.LocalFireDepartment,
                                        contentDescription = "Adherence streak",
                                        tint = PillPalette.EmeraldTaken,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        "${streakDays}d",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = PillPalette.EmeraldTaken
                                    )
                                }
                            }
                        }
                        IconButton(onClick = { showSettings = true }) {
                            Icon(
                                Icons.Filled.Settings,
                                contentDescription = "Settings",
                                tint = PillPalette.TextSecondary
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = PillPalette.SurfaceDark
                    )
                )
            },
            bottomBar = {
                Column {
                    HorizontalDivider(color = PillPalette.BorderSubtle, thickness = 1.dp)
                    NavigationBar(containerColor = PillPalette.SurfaceDark) {
                        Tab.entries.forEach { t ->
                            NavigationBarItem(
                                selected = tab == t,
                                onClick = { tab = t },
                                icon = { Icon(t.icon, contentDescription = t.label) },
                                label = { Text(t.label) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = PillPalette.TealPrimary,
                                    selectedTextColor = PillPalette.TealPrimary,
                                    indicatorColor = PillPalette.TealPrimary.copy(alpha = 0.14f),
                                    unselectedIconColor = PillPalette.TextMuted,
                                    unselectedTextColor = PillPalette.TextMuted
                                )
                            )
                        }
                    }
                }
            },
            floatingActionButton = {
                if (tab == Tab.MEDS && editorTarget == null && !showSettings) {
                    FloatingActionButton(
                        onClick = openNewMedEditor,
                        containerColor = PillPalette.TealPrimary,
                        contentColor = Color(0xFF042F2E)
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = "Add medication")
                    }
                }
            }
        ) { pad ->
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(pad)
            ) {
                if (!exactOk) {
                    PermissionWarningBanner(
                        message = "Exact alarms are off — dose reminders may arrive late.",
                        buttonLabel = "Allow exact alarms",
                        onClick = {
                            ctx.startActivity(
                                Intent(
                                    Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                                    Uri.parse("package:${ctx.packageName}")
                                )
                            )
                        }
                    )
                }
                if (!fullScreenOk && state.fullScreenAlertsEnabled() && Build.VERSION.SDK_INT >= 34) {
                    PermissionWarningBanner(
                        message = "Full-screen alarms are blocked by Android settings.",
                        buttonLabel = "Allow full-screen alarms",
                        onClick = {
                            ctx.startActivity(
                                Intent(
                                    Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                                    Uri.parse("package:${ctx.packageName}")
                                )
                            )
                        }
                    )
                }
                when (tab) {
                    Tab.TODAY -> TodayScreen(state = state, onAddMed = openNewMedEditor)
                    Tab.MEDS -> MedsScreen(state = state, onEdit = { editorTarget = it }, onAddMed = openNewMedEditor)
                    Tab.HISTORY -> HistoryScreen(state = state)
                }
            }
        }

        if (showSettings) {
            NotificationSettingsDialog(
                state = state,
                onDismiss = { showSettings = false }
            )
        }

        editorTarget?.let { med ->
            MedEditorDialog(
                initial = med,
                onDismiss = { editorTarget = null },
                onSave = {
                    state.saveMed(it)
                    editorTarget = null
                }
            )
        }
    }
}

@Composable
private fun PermissionWarningBanner(
    message: String,
    buttonLabel: String,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        shape = RoundedCornerShape(14.dp),
        color = PillPalette.AmberSurface.copy(alpha = 0.7f),
        border = BorderStroke(1.dp, PillPalette.AmberDue.copy(alpha = 0.45f))
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(message, style = MaterialTheme.typography.bodySmall, color = PillPalette.TextPrimary)
            Spacer(Modifier.height(6.dp))
            OutlinedButton(
                onClick = onClick,
                border = BorderStroke(1.dp, PillPalette.AmberDue),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = PillPalette.AmberDue)
            ) {
                Text(buttonLabel, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NotificationSettingsDialog(
    state: PillState,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    var vibrationOn by remember { mutableStateOf(state.vibrationEnabled()) }
    var fullScreenOn by remember { mutableStateOf(state.fullScreenAlertsEnabled()) }
    var alarmStyle by remember { mutableStateOf(state.alarmStyle()) }
    var audioMode by remember { mutableStateOf(state.alarmAudioMode()) }
    var snoozeMins by remember { mutableStateOf(state.defaultSnoozeMinutes()) }
    var soundName by remember { mutableStateOf(state.notifSoundName()) }
    val batteryOk = remember { state.isBatteryOptimizationIgnored() }

    var backupMessage by remember { mutableStateOf<String?>(null) }
    var restoreUri by remember { mutableStateOf<Uri?>(null) }

    val exportBackupLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            backupMessage = try {
                state.exportBackup(uri)
                "Backup saved successfully."
            } catch (e: Exception) {
                "Backup failed: ${e.message ?: "unknown error"}"
            }
        }
    }

    val importBackupLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) restoreUri = uri
    }

    val pickerLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            @Suppress("DEPRECATION")
            val uri = result.data?.getParcelableExtra(
                android.media.RingtoneManager.EXTRA_RINGTONE_PICKED_URI
            ) as? Uri
            state.setNotifSound(uri?.toString())
            soundName = state.notifSoundName()
        }
    }

    BackHandler(onBack = onDismiss)

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = PillPalette.BgObsidian,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Text(
                            "Alarm & backup settings",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = PillPalette.TextPrimary
                        )
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = PillPalette.SurfaceDark
                    )
                )
                HorizontalDivider(color = PillPalette.BorderSubtle, thickness = 1.dp)
            }
        },
        bottomBar = {
            Surface(color = PillPalette.SurfaceDark) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .windowInsetsPadding(
                            WindowInsets.navigationBars.union(WindowInsets.ime)
                                .only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
                        )
                ) {
                    HorizontalDivider(color = PillPalette.BorderSubtle, thickness = 1.dp)
                    Button(
                        onClick = onDismiss,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                            .height(48.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = PillPalette.TealPrimary,
                            contentColor = Color(0xFF042F2E)
                        )
                    ) {
                        Text("Done", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Full-screen pill alarm", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Show persistent alarm screen over lock screen",
                        style = MaterialTheme.typography.bodySmall,
                        color = PillPalette.TextSecondary
                    )
                }
                Switch(
                    checked = fullScreenOn,
                    onCheckedChange = {
                        fullScreenOn = it
                        state.setFullScreenAlertsEnabled(it)
                    }
                )
            }

            if (fullScreenOn) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Full-screen alarm style", style = MaterialTheme.typography.titleSmall)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        AlarmStyle.entries.forEach { st ->
                            FilterChip(
                                selected = alarmStyle == st,
                                onClick = {
                                    alarmStyle = st
                                    state.setAlarmStyle(st)
                                },
                                label = { Text(st.label, fontSize = 11.sp, maxLines = 1) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    Text(
                        alarmStyle.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = PillPalette.TextSecondary
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Alarm sound behavior", style = MaterialTheme.typography.titleSmall)
                    AlarmAudioMode.entries.forEach { mode ->
                        val selected = audioMode == mode
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) PillPalette.TealPrimary.copy(alpha = 0.14f) else PillPalette.SurfaceDark,
                            border = BorderStroke(
                                1.dp,
                                if (selected) PillPalette.TealPrimary else PillPalette.BorderSubtle
                            ),
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                audioMode = mode
                                state.setAlarmAudioMode(mode)
                            }
                        ) {
                            Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                                Text(
                                    mode.label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (selected) PillPalette.TealPrimary else PillPalette.TextPrimary
                                )
                                Text(
                                    mode.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = PillPalette.TextSecondary
                                )
                            }
                        }
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { state.testFullScreenAlarm() },
                    modifier = Modifier.weight(1f)
                ) { Text("Test alarm UI", fontSize = 12.sp) }
                OutlinedButton(
                    onClick = { state.testNotification() },
                    modifier = Modifier.weight(1f)
                ) { Text("Test ring", fontSize = 12.sp) }
            }

            HorizontalDivider(color = PillPalette.BorderSubtle)

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Notification snooze button", style = MaterialTheme.typography.titleSmall)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(5, 10, 15, 30).forEach { mins ->
                        FilterChip(
                            selected = snoozeMins == mins,
                            onClick = {
                                snoozeMins = mins
                                state.setDefaultSnoozeMinutes(mins)
                            },
                            label = { Text("${mins}m") },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Alarm sound", style = MaterialTheme.typography.titleSmall)
                    Text(
                        soundName,
                        style = MaterialTheme.typography.bodySmall,
                        color = PillPalette.TextSecondary
                    )
                }
                TextButton(onClick = {
                    val intent = Intent(
                        android.media.RingtoneManager.ACTION_RINGTONE_PICKER
                    ).apply {
                        putExtra(
                            android.media.RingtoneManager.EXTRA_RINGTONE_TYPE,
                            android.media.RingtoneManager.TYPE_ALARM
                        )
                        putExtra(
                            android.media.RingtoneManager.EXTRA_RINGTONE_TITLE,
                            "Choose alarm sound"
                        )
                        val current = state.notifSoundUri()?.let { Uri.parse(it) }
                        putExtra(
                            android.media.RingtoneManager.EXTRA_RINGTONE_EXISTING_URI,
                            current
                        )
                        putExtra(
                            android.media.RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT,
                            false
                        )
                    }
                    pickerLauncher.launch(intent)
                }) { Text("Change", color = PillPalette.TealPrimary) }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Vibration", modifier = Modifier.weight(1f))
                Switch(
                    checked = vibrationOn,
                    onCheckedChange = {
                        vibrationOn = it
                        state.setVibrationEnabled(it)
                    }
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Battery optimization", style = MaterialTheme.typography.titleSmall)
                    Text(
                        if (batteryOk) "Unrestricted (recommended)" else "May delay alarms in sleep",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (batteryOk) PillPalette.EmeraldTaken else PillPalette.AmberDue
                    )
                }
                TextButton(onClick = {
                    ctx.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                }) {
                    Text(if (batteryOk) "Open" else "Fix", color = PillPalette.TealPrimary)
                }
            }

            HorizontalDivider(color = PillPalette.BorderSubtle)
            Text("Backup & restore", style = MaterialTheme.typography.titleSmall)
            Text(
                "Export a JSON backup anytime to move devices or keep a copy. Normal app updates keep your data automatically.",
                style = MaterialTheme.typography.bodySmall,
                color = PillPalette.TextSecondary
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        exportBackupLauncher.launch("PillReminder-backup.json")
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("Export") }
                OutlinedButton(
                    onClick = {
                        importBackupLauncher.launch(arrayOf("application/json", "text/plain"))
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("Restore") }
            }
            backupMessage?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (it.startsWith("Backup failed") || it.startsWith("Restore failed"))
                        PillPalette.RoseAlert
                    else
                        PillPalette.EmeraldTaken
                )
            }
        }
    }

    restoreUri?.let { uri ->
        AlertDialog(
            onDismissRequest = { restoreUri = null },
            containerColor = PillPalette.CardDark,
            title = { Text("Restore backup?") },
            text = {
                Text(
                    "This replaces the medications, pill counts, reminder settings and dose history currently on this device. This cannot be undone.",
                    color = PillPalette.TextSecondary
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    backupMessage = try {
                        state.restoreBackup(uri)
                        "Backup restored successfully. Your reminders have been rescheduled."
                    } catch (e: Exception) {
                        "Restore failed: ${e.message ?: "unknown error"}"
                    }
                    restoreUri = null
                }) { Text("Restore", color = PillPalette.TealPrimary) }
            },
            dismissButton = {
                TextButton(onClick = { restoreUri = null }) { Text("Cancel") }
            }
        )
    }
}
