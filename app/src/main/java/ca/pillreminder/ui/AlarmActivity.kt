package ca.pillreminder.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Snooze
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import ca.pillreminder.alarm.AlarmScheduler
import ca.pillreminder.alarm.NotificationHelper
import ca.pillreminder.data.DoseEvent
import ca.pillreminder.data.MedStore
import ca.pillreminder.data.Medication
import ca.pillreminder.data.PendingDose
import ca.pillreminder.data.PillColor
import ca.pillreminder.data.PillShape
import ca.pillreminder.widget.PillWidgetProvider
import kotlinx.coroutines.delay

private data class ActiveAlarmItem(
    val med: Medication,
    val pending: PendingDose
)

/**
 * Full-screen persistent Pillo-style alarm screen shown over the lock screen when a dose is due.
 * Displays all currently due doses together so multi-pill time slots can be taken in one tap.
 */
class AlarmActivity : ComponentActivity() {

    private var refreshCounter by mutableStateOf(0)
    private var isTestPreview by mutableStateOf(false)

    private val pendingReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            refreshCounter++
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        isTestPreview = intent?.getBooleanExtra(EXTRA_TEST_PREVIEW, false) == true

        ContextCompat.registerReceiver(
            this,
            pendingReceiver,
            IntentFilter(AlarmScheduler.ACTION_PENDING_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )

        setContent {
            PillReminderTheme {
                AlarmScreenContent(
                    refreshTrigger = refreshCounter,
                    isTestPreview = isTestPreview,
                    launchMedId = intent?.getStringExtra(AlarmScheduler.EXTRA_MED_ID),
                    launchTimeIndex = intent?.getIntExtra(AlarmScheduler.EXTRA_TIME_INDEX, -1) ?: -1,
                    launchScheduledAt = intent?.getLongExtra(AlarmScheduler.EXTRA_SCHEDULED_AT, 0L) ?: 0L,
                    onTakeItems = { items -> handleTake(items) },
                    onSnoozeItems = { items, mins -> handleSnooze(items, mins) },
                    onSkipItems = { items -> handleSkip(items) },
                    onDismiss = { finish() }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        isTestPreview = intent.getBooleanExtra(EXTRA_TEST_PREVIEW, false)
        refreshCounter++
    }

    override fun onResume() {
        super.onResume()
        refreshCounter++
    }

    override fun onDestroy() {
        try {
            unregisterReceiver(pendingReceiver)
        } catch (_: IllegalArgumentException) {
        }
        super.onDestroy()
    }

    private fun handleTake(items: List<ActiveAlarmItem>) {
        if (isTestPreview && items.all { it.med.id == TEST_MED_ID }) {
            finish()
            return
        }
        val store = MedStore(applicationContext)
        items.forEach { (med, pending) ->
            if (store.findLog(med.id, pending.scheduledAt) == null) {
                store.logDose(
                    DoseEvent(
                        medId = med.id,
                        medName = med.name,
                        dose = med.dose,
                        scheduledAt = pending.scheduledAt,
                        status = DoseEvent.TAKEN,
                        tabletsTaken = med.tabletsPerDose
                    )
                )
                val (crossedLow, hitZero) = store.decrementPills(med.id, med.tabletsPerDose)
                if (crossedLow || hitZero) {
                    store.getMed(med.id)?.let { updated ->
                        NotificationHelper.showRefillAlert(this, updated, hitZero)
                    }
                }
            }
            store.removePending(med.id, pending.timeIndex)
            AlarmScheduler.cancelNag(this, med.id, pending.timeIndex)
            AlarmScheduler.cancelSnoozeAlarm(this, med.id, pending.timeIndex)
            NotificationHelper.cancel(this, med.id, pending.timeIndex)
            AlarmScheduler.scheduleNextOccurrence(this, med.id, pending.timeIndex, pending.scheduledAt)
        }
        AlarmScheduler.notifyPendingChanged(this)
        PillWidgetProvider.refreshAll(this)
        refreshCounter++
    }

    private fun handleSnooze(items: List<ActiveAlarmItem>, minutes: Int) {
        if (isTestPreview && items.all { it.med.id == TEST_MED_ID }) {
            finish()
            return
        }
        items.forEach { (med, pending) ->
            NotificationHelper.cancel(this, med.id, pending.timeIndex)
            AlarmScheduler.snooze(this, med.id, pending.timeIndex, pending.scheduledAt, minutes.toLong())
        }
        AlarmScheduler.notifyPendingChanged(this)
        PillWidgetProvider.refreshAll(this)
        refreshCounter++
    }

    private fun handleSkip(items: List<ActiveAlarmItem>) {
        if (isTestPreview && items.all { it.med.id == TEST_MED_ID }) {
            finish()
            return
        }
        val store = MedStore(applicationContext)
        items.forEach { (med, pending) ->
            if (store.findLog(med.id, pending.scheduledAt) == null) {
                store.logDose(
                    DoseEvent(
                        medId = med.id,
                        medName = med.name,
                        dose = med.dose,
                        scheduledAt = pending.scheduledAt,
                        status = DoseEvent.SKIPPED,
                        tabletsTaken = med.tabletsPerDose
                    )
                )
            }
            store.removePending(med.id, pending.timeIndex)
            AlarmScheduler.cancelNag(this, med.id, pending.timeIndex)
            AlarmScheduler.cancelSnoozeAlarm(this, med.id, pending.timeIndex)
            NotificationHelper.cancel(this, med.id, pending.timeIndex)
            AlarmScheduler.scheduleNextOccurrence(this, med.id, pending.timeIndex, pending.scheduledAt)
        }
        AlarmScheduler.notifyPendingChanged(this)
        PillWidgetProvider.refreshAll(this)
        refreshCounter++
    }

    companion object {
        const val EXTRA_TEST_PREVIEW = "test_preview"
        private const val TEST_MED_ID = "__test_preview__"
    }
}

@Composable
private fun AlarmScreenContent(
    refreshTrigger: Int,
    isTestPreview: Boolean,
    launchMedId: String?,
    launchTimeIndex: Int,
    launchScheduledAt: Long,
    onTakeItems: (List<ActiveAlarmItem>) -> Unit,
    onSnoozeItems: (List<ActiveAlarmItem>, Int) -> Unit,
    onSkipItems: (List<ActiveAlarmItem>) -> Unit,
    onDismiss: () -> Unit
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    var showSnoozeOptions by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        while (true) {
            delay(1_000)
            now = System.currentTimeMillis()
        }
    }

    val activeItems = remember(refreshTrigger, isTestPreview, launchMedId, launchTimeIndex, launchScheduledAt) {
        val store = MedStore(ctx.applicationContext)
        val meds = store.loadMeds()
        val realPending = store.getPendingList()
            .filter { it.snoozedUntil == null || it.snoozedUntil <= System.currentTimeMillis() }
            .mapNotNull { p ->
                val med = meds.find { it.id == p.medId } ?: return@mapNotNull null
                if (!med.active || med.isAsNeeded) return@mapNotNull null
                if (store.findLog(med.id, p.scheduledAt) != null) return@mapNotNull null
                ActiveAlarmItem(med, p)
            }
            .toMutableList()

        if (realPending.isEmpty() && launchMedId != null && launchTimeIndex >= 0 && launchScheduledAt > 0L) {
            val med = meds.find { it.id == launchMedId }
            if (med != null && store.findLog(med.id, launchScheduledAt) == null) {
                realPending.add(
                    ActiveAlarmItem(
                        med,
                        PendingDose(med.id, launchTimeIndex, launchScheduledAt, 0, null)
                    )
                )
            }
        }

        if (realPending.isEmpty() && isTestPreview) {
            realPending.add(
                ActiveAlarmItem(
                    Medication(
                        id = "__test_preview__",
                        name = "Sample Medication",
                        dose = "20 mg",
                        tabletsPerDose = 1,
                        shape = PillShape.CAPSULE,
                        color = PillColor.TEAL,
                        mealInstruction = ca.pillreminder.data.MealInstruction.WITH_MEAL
                    ),
                    PendingDose("__test_preview__", 0, System.currentTimeMillis(), nagCount = 1)
                )
            )
        }

        realPending.sortedBy { it.pending.scheduledAt }
    }

    // Automatically close once all real pending doses are handled.
    LaunchedEffect(activeItems, refreshTrigger) {
        if (activeItems.isEmpty() && !isTestPreview) {
            onDismiss()
        }
    }

    if (activeItems.isEmpty()) return

    val maxNag = activeItems.maxOf { it.pending.nagCount }
    val earliestScheduled = activeItems.minOf { it.pending.scheduledAt }
    val waitingSeconds = ((now - earliestScheduled) / 1000L).coerceAtLeast(0L)
    val waitingMins = waitingSeconds / 60L
    val remSecs = waitingSeconds % 60L

    // Pillo-style escalating urgency tone: Teal -> Amber -> Rose as reminder persists.
    val urgencyColor = when {
        maxNag >= 2 || waitingMins >= 15 -> PillPalette.RoseAlert
        maxNag >= 1 || waitingMins >= 3 -> PillPalette.AmberDue
        else -> PillPalette.TealPrimary
    }

    val pulse = rememberInfiniteTransition(label = "alarm_pulse")
    val pulseScale by pulse.animateFloat(
        initialValue = 1f,
        targetValue = 1.09f,
        animationSpec = infiniteRepeatable(
            animation = tween(900),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_scale"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        urgencyColor.copy(alpha = 0.22f),
                        PillPalette.BgObsidian,
                        PillPalette.BgObsidian
                    )
                )
            )
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 16.dp)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top bar with dismiss-screen-only button + urgency pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = urgencyColor.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, urgencyColor.copy(alpha = 0.4f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            Icons.Filled.Alarm,
                            contentDescription = null,
                            tint = urgencyColor,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = if (isTestPreview) "ALARM PREVIEW"
                            else if (maxNag > 0) "STILL WAITING · RING ${maxNag + 1}"
                            else "DOSE DUE NOW",
                            color = urgencyColor,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onDismiss) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = "Minimize alarm screen",
                        tint = PillPalette.TextSecondary
                    )
                }
            }

            Spacer(Modifier.height(18.dp))

            // Central pulse header + live countdown/elapsed timer
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(84.dp)
                        .scale(pulseScale)
                        .background(urgencyColor.copy(alpha = 0.14f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    PillIcon(
                        shape = activeItems.first().med.shape,
                        color = activeItems.first().med.color,
                        size = 58.dp
                    )
                }
                Spacer(Modifier.height(14.dp))
                Text(
                    text = if (activeItems.size == 1) "Time to take your pill"
                    else "${activeItems.size} pills due now",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = PillPalette.TextPrimary
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Scheduled ${timeLabelFromMillis(earliestScheduled)} · waiting %d:%02d".format(waitingMins, remSecs),
                    style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                    color = PillPalette.TextSecondary
                )
            }

            Spacer(Modifier.height(20.dp))

            // Pending dose list
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(activeItems, key = { "${it.med.id}#${it.pending.timeIndex}" }) { item ->
                    val med = item.med
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        color = PillPalette.CardDark,
                        border = BorderStroke(1.dp, PillPalette.BorderSubtle)
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            PillIcon(shape = med.shape, color = med.color, size = 44.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = med.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = PillPalette.TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val detailParts = listOfNotNull(
                                    med.dose.takeIf { it.isNotBlank() },
                                    if (med.tabletsPerDose > 1) "${med.tabletsPerDose} tablets" else "1 tablet",
                                    timeLabelFromMillis(item.pending.scheduledAt)
                                ).joinToString(" · ")
                                Text(
                                    text = detailParts,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = PillPalette.TextSecondary
                                )
                                if (med.mealInstruction != ca.pillreminder.data.MealInstruction.NONE || med.notes.isNotBlank()) {
                                    Spacer(Modifier.height(6.dp))
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        MealBadge(med.mealInstruction)
                                        if (med.notes.isNotBlank()) {
                                            Text(
                                                text = med.notes,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = PillPalette.TextMuted,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                            if (activeItems.size > 1) {
                                IconButton(onClick = { onTakeItems(listOf(item)) }) {
                                    Icon(
                                        Icons.Filled.Check,
                                        contentDescription = "Take ${med.name}",
                                        tint = PillPalette.EmeraldTaken
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            // Expandable quick snooze bar
            AnimatedVisibility(visible = showSnoozeOptions) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp),
                    shape = RoundedCornerShape(16.dp),
                    color = PillPalette.CardElevated,
                    border = BorderStroke(1.dp, PillPalette.BorderBright)
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text(
                            text = "Snooze for...",
                            style = MaterialTheme.typography.labelMedium,
                            color = PillPalette.AmberDue,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(5 to "5m", 10 to "10m", 15 to "15m", 30 to "30m", 60 to "1h").forEach { (mins, label) ->
                                OutlinedButton(
                                    onClick = { onSnoozeItems(activeItems, mins) },
                                    modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                                    border = BorderStroke(1.dp, PillPalette.AmberDue.copy(alpha = 0.45f)),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = PillPalette.AmberDue)
                                ) {
                                    Text(label, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }

            // Primary Take button
            Button(
                onClick = { onTakeItems(activeItems) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = PillPalette.EmeraldTaken,
                    contentColor = Color(0xFF022C22)
                )
            ) {
                Icon(Icons.Filled.Check, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (activeItems.size > 1) "Take All (${activeItems.size})" else "Take Now",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(Modifier.height(10.dp))

            // Secondary Snooze + Skip row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = { showSnoozeOptions = !showSnoozeOptions },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, PillPalette.AmberDue.copy(alpha = 0.55f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = PillPalette.AmberDue)
                ) {
                    Icon(Icons.Filled.Snooze, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Snooze", fontWeight = FontWeight.SemiBold)
                }
                OutlinedButton(
                    onClick = { onSkipItems(activeItems) },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, PillPalette.BorderBright),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = PillPalette.TextSecondary)
                ) {
                    Text(if (activeItems.size > 1) "Skip All" else "Skip", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}
