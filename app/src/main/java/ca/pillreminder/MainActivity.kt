package ca.pillreminder

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Medication
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Today
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.Font
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import ca.pillreminder.alarm.AlarmScheduler
import ca.pillreminder.alarm.NotificationHelper
import ca.pillreminder.data.DoseEvent
import ca.pillreminder.data.MedStore
import ca.pillreminder.data.Medication
import ca.pillreminder.data.PendingDose
import ca.pillreminder.ui.HistoryScreen
import ca.pillreminder.ui.MedEditorDialog
import ca.pillreminder.ui.MedsScreen
import ca.pillreminder.ui.TodayScreen
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private val PillColors = darkColorScheme(
    primary = Color(0xFFFF3B30),
    onPrimary = Color(0xFFFFFFFF),
    secondary = Color(0xFFB8AEB8),
    tertiary = Color(0xFFFFC857),
    background = Color(0xFF080709),
    surface = Color(0xFF120F13),
    surfaceVariant = Color(0xFF1B171D),
    onBackground = Color(0xFFF2F2F2),
    onSurface = Color(0xFFF2EDF0),
    error = Color(0xFFFF453A),
    errorContainer = Color(0xFF351316),
    outline = Color(0xFF65535B)
)

private val PillTypography = Typography().let { base ->
    base.copy(
        headlineLarge = base.headlineLarge.copy(fontFamily = FontFamily(Font(R.font.gothic_display))),
        headlineMedium = base.headlineMedium.copy(fontFamily = FontFamily(Font(R.font.gothic_display))),
        titleLarge = base.titleLarge.copy(fontFamily = FontFamily(Font(R.font.gothic_display))),
        titleMedium = base.titleMedium.copy(fontFamily = FontFamily(Font(R.font.gothic_display)))
    )
}

@Composable
private fun GothicBackground() {
    Image(
        painter = painterResource(id = R.drawable.gothic_background),
        contentDescription = null,
        modifier = Modifier.fillMaxSize(),
        contentScale = ContentScale.Crop
    )
}

/** Shared UI state backed by [MedStore]. */
class PillState(val ctx: Context) {
    private val store = MedStore(ctx)

    var meds by mutableStateOf(listOf<Medication>())
        private set
    var log by mutableStateOf(listOf<DoseEvent>())
        private set
    var pending by mutableStateOf<PendingDose?>(null)
        private set

    fun reload() {
        meds = store.loadMeds().sortedBy { it.name.lowercase(Locale.getDefault()) }
        log = store.loadLog(200)
        pending = store.getPending()
    }

    fun saveMed(med: Medication) {
        val clean = med.copy(timesMinutes = med.timesMinutes.sorted().distinct())
        store.upsertMed(clean)
        AlarmScheduler.scheduleMed(ctx, clean)
        reload()
    }

    fun deleteMed(med: Medication) {
        med.timesMinutes.indices.forEach { idx ->
            AlarmScheduler.cancelDoseAlarm(ctx, med.id, idx)
            AlarmScheduler.cancelNag(ctx, med.id, idx)
        }
        val p = pending
        if (p != null && p.medId == med.id) {
            store.clearPending()
            NotificationHelper.cancel(ctx, med.id, p.timeIndex)
        }
        store.deleteMed(med.id)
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
            }
            val p = pending
            if (p != null && p.medId == med.id) {
                store.clearPending()
                NotificationHelper.cancel(ctx, med.id, p.timeIndex)
            }
        }
        reload()
    }

    fun markTaken(med: Medication, timeIndex: Int, scheduledAt: Long) =
        finishDose(med, timeIndex, scheduledAt, DoseEvent.TAKEN)

    /** Mark an upcoming dose as taken before its scheduled time. */
    fun markTakenEarly(med: Medication, timeIndex: Int, scheduledAt: Long) {
        // Cancel today's not-yet-fired alarm so it doesn't nag later.
        AlarmScheduler.cancelDoseAlarm(ctx, med.id, timeIndex)
        finishDose(med, timeIndex, scheduledAt, DoseEvent.TAKEN)
    }

    fun markSkipped(med: Medication, timeIndex: Int, scheduledAt: Long) =
        finishDose(med, timeIndex, scheduledAt, DoseEvent.SKIPPED)

    private fun finishDose(med: Medication, timeIndex: Int, scheduledAt: Long, status: String) {
        store.logDose(
            DoseEvent(
                medId = med.id, medName = med.name, dose = med.dose,
                scheduledAt = scheduledAt, status = status
            )
        )
        val p = pending
        if (p != null && p.medId == med.id && p.timeIndex == timeIndex) store.clearPending()
        AlarmScheduler.cancelNag(ctx, med.id, timeIndex)
        NotificationHelper.cancel(ctx, med.id, timeIndex)
        AlarmScheduler.scheduleNextOccurrence(ctx, med.id, timeIndex, scheduledAt)
        if (status == DoseEvent.TAKEN) {
            val (crossedLow, hitZero) = store.decrementPills(med.id)
            if (crossedLow || hitZero) {
                store.getMed(med.id)?.let { updated ->
                    NotificationHelper.showRefillAlert(ctx, updated, hitZero)
                }
            }
        }
        reload()
    }

    fun snoozeDose(med: Medication, timeIndex: Int, scheduledAt: Long) {
        NotificationHelper.cancel(ctx, med.id, timeIndex)
        AlarmScheduler.snooze(ctx, med.id, timeIndex, scheduledAt)
        reload()
    }

    /** Shift one dose to a new time for today only. Returns false if the time passed. */
    fun shiftDoseToday(med: Medication, timeIndex: Int, newMinutes: Int): Boolean {
        val ok = AlarmScheduler.rescheduleDoseForToday(ctx, med.id, timeIndex, newMinutes)
        if (ok) reload()
        return ok
    }

    fun clearDoseShift(med: Medication, timeIndex: Int) {
        AlarmScheduler.clearTodayOverride(ctx, med.id, timeIndex)
        reload()
    }

    /** Today's one-time override in minutes since midnight, or null. */
    fun todayOverride(med: Medication, timeIndex: Int): Int? {
        val todayStr = AlarmScheduler.todayString(System.currentTimeMillis())
        return store.getDoseOverride(med.id, timeIndex, todayStr)
    }

    /** Set a new pill count after refilling; clears any refill alert. */
    fun refillMed(med: Medication, newCount: Int) {
        store.upsertMed(med.copy(pillsRemaining = newCount.coerceAtLeast(0)))
        NotificationHelper.cancelRefillAlert(ctx, med.id)
        reload()
    }

    // ---------- Notification settings ----------

    fun notifSoundUri(): String? = store.getNotifSoundUri()

    fun notifSoundName(): String {
        val uriStr = store.getNotifSoundUri() ?: return "Default alarm sound"
        return try {
            val uri = android.net.Uri.parse(uriStr)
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

    fun testNotification() {
        NotificationHelper.showTest(ctx)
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
        super.onCreate(savedInstanceState)
        NotificationHelper.ensureChannel(this)

        // First launch: arm every active dose.
        val prefs = getSharedPreferences("pillreminder", MODE_PRIVATE)
        if (!prefs.getBoolean("alarms_bootstrapped_v1", false)) {
            AlarmScheduler.scheduleAll(this)
            prefs.edit().putBoolean("alarms_bootstrapped_v1", true).apply()
        }

        setContent {
            MaterialTheme(colorScheme = PillColors, typography = PillTypography) {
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

    // Reload whenever the app comes to the foreground.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) state.reload()
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }

    // Ask for notification permission once.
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
    LaunchedEffect(tab) { exactOk = AlarmScheduler.canScheduleExact(ctx) }

    var showSettings by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("\uD83D\uDC80 Pill Reminder", style = MaterialTheme.typography.titleLarge, color = Color(0xFFF4EDEF)) },
                actions = {
                    IconButton(onClick = { showSettings = true }) {
                        Icon(Icons.Filled.Settings, contentDescription = "Notification settings", tint = Color(0xFFFF5148))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color(0xD9090709),
                    titleContentColor = Color(0xFFF4EDEF)
                )
            )
        },
        bottomBar = {
            NavigationBar(
                containerColor = Color(0xD9171218),
                contentColor = Color(0xFFB8AEB8),
                tonalElevation = 8.dp
            ) {
                Tab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = tab == t,
                        onClick = { tab = t },
                        icon = { Icon(t.icon, contentDescription = t.label) },
                        label = { Text(t.label, fontFamily = FontFamily.Serif) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = Color(0xFFFF5A50),
                            selectedTextColor = Color(0xFFFFD9D6),
                            indicatorColor = Color(0xFF482027),
                            unselectedIconColor = Color(0xFFAAA0AA),
                            unselectedTextColor = Color(0xFFAAA0AA)
                        )
                    )
                }
            }
        },
        floatingActionButton = {
            if (tab == Tab.MEDS) {
                FloatingActionButton(
                    containerColor = Color(0xFFB3262D),
                    contentColor = Color.White,
                    onClick = {
                        editorTarget = Medication(
                            id = java.util.UUID.randomUUID().toString(),
                            name = ""
                        )
                    }
                ) { Icon(Icons.Filled.Add, contentDescription = "Add medication") }
            }
        }
    ) { pad ->
        Box(Modifier.fillMaxSize()) {
            GothicBackground()
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(pad)
            ) {
                if (!exactOk) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer
                    )
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text(
                            "Exact alarms are off — dose reminders may arrive late.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Spacer(Modifier.height(8.dp))
                        Button(onClick = {
                            ctx.startActivity(
                                Intent(
                                    Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                                    Uri.parse("package:${ctx.packageName}")
                                )
                            )
                        }) { Text("Allow exact alarms") }
                    }
                }
            }
                when (tab) {
                    Tab.TODAY -> TodayScreen(state)
                    Tab.MEDS -> MedsScreen(state, onEdit = { editorTarget = it })
                    Tab.HISTORY -> HistoryScreen(state)
                }
            }
        }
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

    if (showSettings) {
        NotificationSettingsDialog(
            state = state,
            onDismiss = { showSettings = false }
        )
    }
}

@Composable
private fun NotificationSettingsDialog(
    state: PillState,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    var vibrationOn by remember { mutableStateOf(state.vibrationEnabled()) }
    var soundName by remember { mutableStateOf(state.notifSoundName()) }

    val pickerLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            val uri = result.data?.getParcelableExtra(
                android.media.RingtoneManager.EXTRA_RINGTONE_PICKED_URI
            ) as? android.net.Uri
            state.setNotifSound(uri?.toString())
            soundName = state.notifSoundName()
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Notification settings") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Sound", style = MaterialTheme.typography.titleSmall)
                        Text(
                            soundName,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                    TextButton(onClick = {
                        val intent = android.content.Intent(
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
                            val current = state.notifSoundUri()?.let { android.net.Uri.parse(it) }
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
                    }) { Text("Change") }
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
                OutlinedButton(
                    onClick = { state.testNotification() },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Test notification") }
                Text(
                    "Changes apply to new notifications. The sound picker shows your alarm sounds.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        }
    )
}

// ---------- formatting helpers ----------

fun minutesLabel(min: Int): String {
    val h = min / 60
    val m = min % 60
    val ampm = if (h < 12) "AM" else "PM"
    val h12 = when {
        h == 0 -> 12
        h > 12 -> h - 12
        else -> h
    }
    return "$h12:${m.toString().padStart(2, '0')} $ampm"
}

fun dayShort(dow: Int): String = when (dow) {
    Calendar.MONDAY -> "Mon"
    Calendar.TUESDAY -> "Tue"
    Calendar.WEDNESDAY -> "Wed"
    Calendar.THURSDAY -> "Thu"
    Calendar.FRIDAY -> "Fri"
    Calendar.SATURDAY -> "Sat"
    Calendar.SUNDAY -> "Sun"
    else -> "?"
}

fun dateTimeLabel(millis: Long): String =
    SimpleDateFormat("EEE, MMM d · h:mm a", Locale.getDefault()).format(Date(millis))

fun countdownLabel(at: Long, now: Long): String {
    val mins = ((at - now) / 60_000L).toInt().coerceAtLeast(0)
    val h = mins / 60
    return when {
        mins < 1 -> "any moment now"
        h > 0 -> "in ${h}h ${mins % 60}m"
        else -> "in ${mins}m"
    }
}
