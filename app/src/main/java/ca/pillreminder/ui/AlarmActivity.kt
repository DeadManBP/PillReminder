package ca.pillreminder.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import ca.pillreminder.alarm.AlarmScheduler
import ca.pillreminder.alarm.NotificationHelper
import ca.pillreminder.data.AlarmAudioMode
import ca.pillreminder.data.AlarmStyle
import ca.pillreminder.data.DoseEvent
import ca.pillreminder.data.MealInstruction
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
 * Supports selectable visual styles (Calm Pulse, Urgent / Pillo, Large Print) and optional
 * continuous alarm audio/vibration playback on the Alarm stream.
 */
class AlarmActivity : ComponentActivity() {

    private var refreshCounter by mutableStateOf(0)
    private var isTestPreview by mutableStateOf(false)
    private var isMuted by mutableStateOf(false)

    private val handler = Handler(Looper.getMainLooper())
    private var mediaPlayer: MediaPlayer? = null
    private var fallbackRingtone: Ringtone? = null
    private var vibrator: Vibrator? = null
    private var audioStarted = false

    private val startAudioRunnable = Runnable { startAlarmMedia() }
    private val autoStopAudioRunnable = Runnable { stopAlarmMedia() }

    private val pendingReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            refreshCounter++
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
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
                    isMuted = isMuted,
                    launchMedId = intent?.getStringExtra(AlarmScheduler.EXTRA_MED_ID),
                    launchTimeIndex = intent?.getIntExtra(AlarmScheduler.EXTRA_TIME_INDEX, -1) ?: -1,
                    launchScheduledAt = intent?.getLongExtra(AlarmScheduler.EXTRA_SCHEDULED_AT, 0L) ?: 0L,
                    onToggleMute = { toggleMute() },
                    onTakeItems = { items -> handleTake(items) },
                    onSnoozeItems = { items, mins -> handleSnooze(items, mins) },
                    onSkipItems = { items -> handleSkip(items) },
                    onDismiss = {
                        stopAlarmMedia()
                        finish()
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        isTestPreview = intent.getBooleanExtra(EXTRA_TEST_PREVIEW, false)
        isMuted = false
        refreshCounter++
        scheduleAudioIfNeeded()
    }

    override fun onResume() {
        super.onResume()
        refreshCounter++
        scheduleAudioIfNeeded()
    }

    override fun onPause() {
        stopAlarmMedia()
        super.onPause()
    }

    override fun onDestroy() {
        stopAlarmMedia()
        try {
            unregisterReceiver(pendingReceiver)
        } catch (_: IllegalArgumentException) {
        }
        super.onDestroy()
    }

    private fun toggleMute() {
        isMuted = !isMuted
        if (isMuted) {
            stopAlarmMedia()
        } else {
            startAlarmMedia()
        }
    }

    private fun scheduleAudioIfNeeded() {
        handler.removeCallbacks(startAudioRunnable)
        handler.removeCallbacks(autoStopAudioRunnable)
        val store = MedStore(applicationContext)
        val audioMode = store.getAlarmAudioMode()
        if (isTestPreview || isMuted || audioMode != AlarmAudioMode.CONTINUOUS_RING) {
            if (!isTestPreview && audioMode == AlarmAudioMode.VISUAL_VIBRATE && !isMuted && store.isVibrationEnabled()) {
                startVibrationPulse()
            }
            return
        }
        // Wait 1.8s so the initial notification channel chime doesn't double-echo.
        handler.postDelayed(startAudioRunnable, 1800L)
    }

    private fun startAlarmMedia() {
        if (isMuted || isFinishing || isDestroyed) return
        val store = MedStore(applicationContext)
        val audioMode = store.getAlarmAudioMode()
        if (audioMode == AlarmAudioMode.SINGLE_CHIME) return

        stopAlarmMedia()
        audioStarted = true

        if (audioMode == AlarmAudioMode.CONTINUOUS_RING) {
            val soundUriStr = store.getNotifSoundUri()
            val uri = if (soundUriStr != null) Uri.parse(soundUriStr) else NotificationHelper.defaultSoundUri()
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            var started = false
            try {
                val mp = MediaPlayer().apply {
                    setAudioAttributes(attrs)
                    setDataSource(applicationContext, uri)
                    isLooping = true
                    prepare()
                    start()
                }
                mediaPlayer = mp
                started = true
            } catch (_: Exception) {
                mediaPlayer?.release()
                mediaPlayer = null
            }
            if (!started) {
                try {
                    val rt = RingtoneManager.getRingtone(applicationContext, uri)
                    if (rt != null) {
                        rt.audioAttributes = attrs
                        if (Build.VERSION.SDK_INT >= 28) rt.isLooping = true
                        rt.play()
                        fallbackRingtone = rt
                    }
                } catch (_: Exception) {
                }
            }
        }

        if (store.isVibrationEnabled()) {
            startVibrationPulse()
        }

        // Safety stop after 60 seconds if phone is left unattended.
        handler.postDelayed(autoStopAudioRunnable, 60_000L)
    }

    private fun startVibrationPulse() {
        try {
            val vib = if (Build.VERSION.SDK_INT >= 31) {
                val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vm.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            vibrator = vib
            val pattern = longArrayOf(0, 600, 500, 600, 800)
            vib.vibrate(VibrationEffect.createWaveform(pattern, 0))
        } catch (_: Exception) {
        }
    }

    private fun stopAlarmMedia() {
        handler.removeCallbacks(startAudioRunnable)
        handler.removeCallbacks(autoStopAudioRunnable)
        audioStarted = false
        try {
            mediaPlayer?.let {
                if (it.isPlaying) it.stop()
                it.release()
            }
        } catch (_: Exception) {
        }
        mediaPlayer = null
        try {
            fallbackRingtone?.stop()
        } catch (_: Exception) {
        }
        fallbackRingtone = null
        try {
            vibrator?.cancel()
        } catch (_: Exception) {
        }
        vibrator = null
    }

    private fun handleTake(items: List<ActiveAlarmItem>) {
        stopAlarmMedia()
        if (isTestPreview && items.all { it.med.id == TEST_MED_ID }) {
            finish()
            return
        }
        val store = MedStore(applicationContext)
        items.forEach { (med, pending) ->
            val existing = store.findLog(med.id, pending.scheduledAt)
            if (existing == null || existing.status != DoseEvent.TAKEN) {
                if (existing != null) store.removeLogEvent(existing.id)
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
        stopAlarmMedia()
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
        stopAlarmMedia()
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
    isMuted: Boolean,
    launchMedId: String?,
    launchTimeIndex: Int,
    launchScheduledAt: Long,
    onToggleMute: () -> Unit,
    onTakeItems: (List<ActiveAlarmItem>) -> Unit,
    onSnoozeItems: (List<ActiveAlarmItem>, Int) -> Unit,
    onSkipItems: (List<ActiveAlarmItem>) -> Unit,
    onDismiss: () -> Unit
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    var showSnoozeOptions by remember { mutableStateOf(false) }

    val store = remember { MedStore(ctx.applicationContext) }
    val globalStyle = remember(refreshTrigger) { store.getAlarmStyle() }
    val audioMode = remember(refreshTrigger) { store.getAlarmAudioMode() }
    var previewStyle by remember(globalStyle) { mutableStateOf(globalStyle) }

    LaunchedEffect(Unit) {
        while (true) {
            delay(1_000)
            now = System.currentTimeMillis()
        }
    }

    val activeItems = remember(refreshTrigger, isTestPreview, launchMedId, launchTimeIndex, launchScheduledAt) {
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
                        name = "Vitamin D3",
                        dose = "2000 IU",
                        tabletsPerDose = 2,
                        pillsRemaining = 5,
                        refillThreshold = 7,
                        shape = PillShape.CAPSULE,
                        color = PillColor.TEAL,
                        mealInstruction = MealInstruction.WITH_MEAL
                    ),
                    PendingDose("__test_preview__", 0, System.currentTimeMillis(), nagCount = 1)
                )
            )
        }

        realPending.sortedBy { it.pending.scheduledAt }
    }

    LaunchedEffect(activeItems, refreshTrigger) {
        if (activeItems.isEmpty() && !isTestPreview) {
            onDismiss()
        }
    }

    if (activeItems.isEmpty()) return

    // Resolve active visual style: in preview use previewStyle; otherwise med override (or Urgent if any override demands it) -> globalStyle.
    val activeStyle = remember(isTestPreview, previewStyle, activeItems, globalStyle) {
        if (isTestPreview) {
            previewStyle
        } else {
            val overrides = activeItems.mapNotNull { it.med.alarmStyleOverride }
            when {
                overrides.contains(AlarmStyle.ANGRY_PILL) -> AlarmStyle.ANGRY_PILL
                overrides.contains(AlarmStyle.LARGE_PRINT) -> AlarmStyle.LARGE_PRINT
                overrides.isNotEmpty() -> overrides.first()
                else -> globalStyle
            }
        }
    }

    val maxNag = activeItems.maxOf { it.pending.nagCount }
    val earliestScheduled = activeItems.minOf { it.pending.scheduledAt }
    val waitingSeconds = ((now - earliestScheduled) / 1000L).coerceAtLeast(0L)
    val waitingMins = waitingSeconds / 60L
    val remSecs = waitingSeconds % 60L

    val urgencyColor = when (activeStyle) {
        AlarmStyle.CALM_PULSE -> when {
            maxNag >= 3 -> PillPalette.AmberDue
            else -> PillPalette.TealPrimary
        }
        AlarmStyle.ANGRY_PILL -> when {
            maxNag >= 2 || waitingMins >= 5 -> PillPalette.RoseAlert
            else -> PillPalette.AmberDue
        }
        AlarmStyle.LARGE_PRINT -> PillPalette.CyanAccent
    }

    val pulseDuration = if (activeStyle == AlarmStyle.ANGRY_PILL) 550 else 1100
    val pulse = rememberInfiniteTransition(label = "alarm_pulse")
    val pulseScale by pulse.animateFloat(
        initialValue = 1f,
        targetValue = if (activeStyle == AlarmStyle.ANGRY_PILL) 1.14f else 1.07f,
        animationSpec = infiniteRepeatable(
            animation = tween(pulseDuration),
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
                        urgencyColor.copy(alpha = if (activeStyle == AlarmStyle.ANGRY_PILL) 0.28f else 0.18f),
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
            // Top bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = urgencyColor.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, urgencyColor.copy(alpha = 0.45f))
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
                            text = when {
                                isTestPreview -> "PREVIEW · ${activeStyle.label.uppercase()}"
                                activeStyle == AlarmStyle.ANGRY_PILL && maxNag > 0 ->
                                    "STILL WAITING · RING ${maxNag + 1}"
                                activeStyle == AlarmStyle.ANGRY_PILL -> "TAKE YOUR PILLS NOW"
                                maxNag > 0 -> "REMINDER ${maxNag + 1}"
                                else -> "DOSE DUE NOW"
                            },
                            color = urgencyColor,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                if (!isTestPreview && audioMode == AlarmAudioMode.CONTINUOUS_RING) {
                    IconButton(onClick = onToggleMute) {
                        Icon(
                            if (isMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                            contentDescription = if (isMuted) "Unmute alarm" else "Mute alarm",
                            tint = if (isMuted) PillPalette.TextMuted else urgencyColor
                        )
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = "Minimize alarm screen",
                        tint = PillPalette.TextSecondary
                    )
                }
            }

            // Live style switcher in Test Preview mode
            if (isTestPreview) {
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AlarmStyle.entries.forEach { st ->
                        FilterChip(
                            selected = previewStyle == st,
                            onClick = { previewStyle = st },
                            label = { Text(st.label, fontSize = 11.sp, maxLines = 1) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            Spacer(Modifier.height(if (activeStyle == AlarmStyle.LARGE_PRINT) 12.dp else 18.dp))

            // Central pulse header (or compact header in Large Print)
            if (activeStyle != AlarmStyle.LARGE_PRINT) {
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
                        text = when {
                            activeStyle == AlarmStyle.ANGRY_PILL && maxNag >= 2 -> "Don't miss your dose!"
                            activeStyle == AlarmStyle.ANGRY_PILL -> "Stop ignoring — time for pills"
                            activeItems.size == 1 -> "Time to take your pill"
                            else -> "${activeItems.size} pills due now"
                        },
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = PillPalette.TextPrimary,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Due ${timeLabelFromMillis(earliestScheduled)} · waiting %d:%02d".format(waitingMins, remSecs),
                        style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                        color = if (activeStyle == AlarmStyle.ANGRY_PILL) urgencyColor else PillPalette.TextSecondary
                    )
                }
                Spacer(Modifier.height(18.dp))
            } else {
                Text(
                    text = "Due ${timeLabelFromMillis(earliestScheduled)}",
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum"
                    ),
                    color = PillPalette.CyanAccent,
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(12.dp))
            }

            // Dose cards
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(activeItems, key = { "${it.med.id}#${it.pending.timeIndex}" }) { item ->
                    val med = item.med
                    val lowAfterTake = med.pillsRemaining != null && med.refillThreshold != null &&
                        (med.pillsRemaining - med.tabletsPerDose) <= med.refillThreshold

                    if (activeStyle == AlarmStyle.LARGE_PRINT) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(20.dp),
                            color = PillPalette.CardDark,
                            border = BorderStroke(1.5.dp, PillPalette.CyanAccent.copy(alpha = 0.55f))
                        ) {
                            Column(
                                modifier = Modifier.padding(18.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                PillIcon(shape = med.shape, color = med.color, size = 56.dp)
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    text = med.name,
                                    fontSize = 28.sp,
                                    lineHeight = 32.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = PillPalette.TextPrimary,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(Modifier.height(6.dp))
                                val largeSub = listOfNotNull(
                                    med.dose.takeIf { it.isNotBlank() },
                                    if (med.tabletsPerDose > 1) "${med.tabletsPerDose} tablets" else "1 tablet"
                                ).joinToString(" · ")
                                Text(
                                    text = largeSub,
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = PillPalette.TextSecondary,
                                    textAlign = TextAlign.Center
                                )
                                if (med.mealInstruction != MealInstruction.NONE) {
                                    Spacer(Modifier.height(8.dp))
                                    Text(
                                        text = med.mealInstruction.label,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = PillPalette.CyanAccent
                                    )
                                }
                                if (lowAfterTake) {
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        text = "Low stock: ${med.pillsRemaining} left",
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = PillPalette.AmberDue
                                    )
                                }
                            }
                        }
                    } else {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(18.dp),
                            color = PillPalette.CardDark,
                            border = BorderStroke(
                                1.dp,
                                if (activeStyle == AlarmStyle.ANGRY_PILL) urgencyColor.copy(alpha = 0.45f)
                                else PillPalette.BorderSubtle
                            )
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
                                    if (med.mealInstruction != MealInstruction.NONE || lowAfterTake || med.notes.isNotBlank()) {
                                        Spacer(Modifier.height(6.dp))
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            MealBadge(med.mealInstruction)
                                            if (lowAfterTake) {
                                                MetaChip(
                                                    text = "${med.pillsRemaining} pills left",
                                                    tint = PillPalette.AmberDue
                                                )
                                            }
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
                                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 10.dp),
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

            val btnHeight = if (activeStyle == AlarmStyle.LARGE_PRINT) 66.dp else 56.dp
            val secHeight = if (activeStyle == AlarmStyle.LARGE_PRINT) 56.dp else 48.dp

            // Primary Take button
            Button(
                onClick = { onTakeItems(activeItems) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(btnHeight),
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
                    fontSize = if (activeStyle == AlarmStyle.LARGE_PRINT) 20.sp else 17.sp,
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
                        .height(secHeight),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, PillPalette.AmberDue.copy(alpha = 0.55f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = PillPalette.AmberDue)
                ) {
                    Icon(Icons.Filled.Snooze, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "Snooze",
                        fontSize = if (activeStyle == AlarmStyle.LARGE_PRINT) 17.sp else 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                OutlinedButton(
                    onClick = { onSkipItems(activeItems) },
                    modifier = Modifier
                        .weight(1f)
                        .height(secHeight),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, PillPalette.BorderBright),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = PillPalette.TextSecondary)
                ) {
                    Text(
                        if (activeItems.size > 1) "Skip All" else "Skip",
                        fontSize = if (activeStyle == AlarmStyle.LARGE_PRINT) 17.sp else 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}
