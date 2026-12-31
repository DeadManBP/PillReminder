package ca.pillreminder.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Snooze
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ca.pillreminder.PillState
import ca.pillreminder.data.AdherenceCalculator
import ca.pillreminder.data.DayAdherence
import ca.pillreminder.data.DoseEvent
import ca.pillreminder.data.DoseStatus
import ca.pillreminder.data.MealInstruction
import ca.pillreminder.data.PillColor
import ca.pillreminder.data.PillShape
import ca.pillreminder.data.PrnMedStatus
import ca.pillreminder.data.ScheduledDoseItem
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Composable
fun TodayScreen(
    state: PillState,
    onAddMed: () -> Unit
) {
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            tick++
        }
    }

    val now = remember(tick, state.meds, state.log, state.pendingList) { System.currentTimeMillis() }
    val todayStart = remember(now) { AdherenceCalculator.startOfDayMillis(now) }
    val todayKey = remember(now) { AdherenceCalculator.dayKey(now) }

    var lastObservedTodayStart by remember { mutableStateOf(todayStart) }
    var selectedDayStart by remember { mutableStateOf(todayStart) }

    // Auto-advance to the new day across midnight if the user was viewing today.
    LaunchedEffect(todayStart) {
        if (selectedDayStart == lastObservedTodayStart && todayStart != lastObservedTodayStart) {
            selectedDayStart = todayStart
        }
        lastObservedTodayStart = todayStart
    }

    val selectedKey = remember(selectedDayStart) { AdherenceCalculator.dayKey(selectedDayStart) }
    val isToday = selectedKey == todayKey
    val isFuture = selectedKey > todayKey

    val overridesToday = remember(state.meds, state.log, state.pendingList, todayKey) {
        state.todayOverridesMap()
    }

    val weekDays = remember(selectedDayStart) {
        AdherenceCalculator.weekDaysMonToSun(selectedDayStart)
    }

    val dayStatuses = remember(weekDays, state.meds, state.log, state.pendingList, overridesToday, now) {
        weekDays.associateWith { d ->
            AdherenceCalculator.computeDayAdherence(
                meds = state.meds,
                log = state.log,
                pendingList = state.pendingList,
                overridesToday = overridesToday,
                dayMillis = d,
                now = now
            )
        }
    }

    val doses = remember(selectedDayStart, state.meds, state.log, state.pendingList, overridesToday, now) {
        AdherenceCalculator.computeDosesForDate(
            meds = state.meds,
            log = state.log,
            pendingList = state.pendingList,
            overridesForDate = if (isToday) overridesToday else emptyMap(),
            dayMillis = selectedDayStart,
            now = now
        )
    }

    val prnList = remember(state.meds, state.log, now) {
        AdherenceCalculator.computePrnStatuses(state.meds, state.log, now)
    }

    val streakDays = remember(state.meds, state.log, now) {
        AdherenceCalculator.computeStreakDays(state.meds, state.log, now)
    }

    val dueNowItems = remember(doses, isToday) {
        if (isToday) doses.filter { it.status == DoseStatus.DUE } else emptyList()
    }

    val openItems = remember(doses, isToday) {
        if (isToday) doses.filter { it.status == DoseStatus.OPEN } else emptyList()
    }

    val timeGroups = remember(doses) {
        doses.groupBy { it.effectiveMinutes }.toList().sortedBy { it.first }
    }

    var shiftTarget by remember { mutableStateOf<ScheduledDoseItem?>(null) }
    var snoozeTargets by remember { mutableStateOf<List<ScheduledDoseItem>?>(null) }
    var undoTarget by remember { mutableStateOf<DoseEvent?>(null) }
    var prnSafetyConfirm by remember { mutableStateOf<PrnMedStatus?>(null) }

    Column(modifier = Modifier.fillMaxSize()) {
        WeekStripHeader(
            selectedDayStart = selectedDayStart,
            todayStart = todayStart,
            weekDays = weekDays,
            dayStatuses = dayStatuses,
            onSelectDay = { selectedDayStart = it },
            onShiftWeek = { delta ->
                selectedDayStart = AdherenceCalculator.addDays(selectedDayStart, delta * 7)
            },
            onJumpToday = { selectedDayStart = todayStart }
        )

        if (state.meds.none { it.active }) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    PillIcon(shape = PillShape.CAPSULE, color = PillColor.TEAL, size = 64.dp)
                    Spacer(Modifier.height(14.dp))
                    Text(
                        "No active medications",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = PillPalette.TextPrimary
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Add your pills and reminder times to see your daily schedule.",
                        style = MaterialTheme.typography.bodySmall,
                        color = PillPalette.TextSecondary
                    )
                    Spacer(Modifier.height(16.dp))
                    Button(
                        onClick = onAddMed,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = PillPalette.TealPrimary,
                            contentColor = Color(0xFF042F2E)
                        )
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Add medication", fontWeight = FontWeight.Bold)
                    }
                }
            }
            return
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "hero-summary") {
                DailySummaryCard(
                    selectedDayStart = selectedDayStart,
                    isToday = isToday,
                    isFuture = isFuture,
                    doses = doses,
                    streakDays = streakDays
                )
            }

            if (dueNowItems.isNotEmpty()) {
                item(key = "urgent-due") {
                    UrgentDueCard(
                        dueItems = dueNowItems,
                        onOpenAlarm = { state.openDueAlarmScreen() },
                        onTakeAll = { state.takeAllDoses(dueNowItems) },
                        onSnoozeAll = { snoozeTargets = dueNowItems },
                        onSkipAll = {
                            dueNowItems.forEach { d ->
                                state.markSkipped(d.med, d.timeIndex, d.scheduledAt)
                            }
                        }
                    )
                }
            } else if (openItems.size >= 2) {
                item(key = "overdue-batch") {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = PillPalette.AmberSurface.copy(alpha = 0.45f),
                        border = BorderStroke(1.dp, PillPalette.AmberDue.copy(alpha = 0.45f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "${openItems.size} overdue doses waiting",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = PillPalette.AmberDue
                                )
                                Text(
                                    openItems.joinToString(", ") { it.med.name },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = PillPalette.TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Button(
                                onClick = { state.takeAllDoses(openItems) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = PillPalette.TealPrimary,
                                    contentColor = Color(0xFF042F2E)
                                ),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Text("Take all", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }

            if (timeGroups.isEmpty() && (!isToday || prnList.isEmpty())) {
                item(key = "empty-day") {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = PillPalette.CardDark,
                        border = BorderStroke(1.dp, PillPalette.BorderSubtle)
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                "No scheduled doses on this day.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = PillPalette.TextSecondary
                            )
                        }
                    }
                }
            } else {
                items(timeGroups, key = { "slot-${it.first}" }) { (slotMin, slotItems) ->
                    TimeSlotGroupCard(
                        slotMinutes = slotMin,
                        items = slotItems,
                        isToday = isToday,
                        isFuture = isFuture,
                        now = now,
                        onTakeAll = { actionable -> state.takeAllDoses(actionable) },
                        onTake = { item ->
                            if (item.status == DoseStatus.UPCOMING) {
                                state.markTakenEarly(item.med, item.timeIndex, item.scheduledAt)
                            } else {
                                state.markTaken(item.med, item.timeIndex, item.scheduledAt)
                            }
                        },
                        onSnooze = { item -> snoozeTargets = listOf(item) },
                        onSkip = { item -> state.markSkipped(item.med, item.timeIndex, item.scheduledAt) },
                        onShift = { item -> shiftTarget = item },
                        onUndo = { ev -> undoTarget = ev }
                    )
                }
            }

            if (isToday && prnList.isNotEmpty()) {
                item(key = "prn-header") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp, start = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "As Needed (PRN)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = PillPalette.TextSecondary
                        )
                    }
                }
                items(prnList, key = { "prn-${it.med.id}" }) { prn ->
                    PrnDoseCard(
                        status = prn,
                        onTake = {
                            if (prn.tooSoon || prn.atDailyMax) {
                                prnSafetyConfirm = prn
                            } else {
                                state.logPrnDose(prn.med)
                            }
                        }
                    )
                }
            }
        }
    }

    shiftTarget?.let { item ->
        ShiftTimeDialog(
            dose = item,
            onDismiss = { shiftTarget = null },
            onShift = { newMin ->
                state.shiftDoseToday(item.med, item.timeIndex, newMin)
                shiftTarget = null
            },
            onReset = {
                state.clearDoseShift(item.med, item.timeIndex)
                shiftTarget = null
            }
        )
    }

    snoozeTargets?.let { targets ->
        val title = if (targets.size == 1) "Snooze ${targets.first().med.name}"
        else "Snooze ${targets.size} doses"
        SnoozePickerDialog(
            title = title,
            subtitle = "Choose how long to wait before the alarm rings again.",
            onSelectMinutes = { mins ->
                state.snoozeAllDoses(targets, mins)
                snoozeTargets = null
            },
            onDismiss = { snoozeTargets = null }
        )
    }

    undoTarget?.let { ev ->
        AlertDialog(
            onDismissRequest = { undoTarget = null },
            containerColor = PillPalette.CardDark,
            title = { Text("Undo ${ev.status}?") },
            text = {
                Text(
                    if (ev.status == DoseEvent.TAKEN) {
                        "Remove this entry from today's log and restore ${ev.tabletsTaken} pill(s) to inventory?"
                    } else {
                        "Remove this ${ev.status} entry so you can log it again?"
                    },
                    color = PillPalette.TextSecondary
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    state.undoDoseEvent(ev)
                    undoTarget = null
                }) { Text("Undo", color = PillPalette.TealPrimary) }
            },
            dismissButton = {
                TextButton(onClick = { undoTarget = null }) { Text("Keep") }
            }
        )
    }

    prnSafetyConfirm?.let { prn ->
        val reason = buildString {
            if (prn.atDailyMax) {
                append("You've already logged ${prn.takenTodayCount} of ${prn.med.prnMaxDailyDoses} max daily doses today.")
            }
            if (prn.tooSoon && prn.minutesSinceLast != null && prn.med.prnMinIntervalMinutes != null) {
                if (isNotEmpty()) append("\n\n")
                append(
                    "Last dose was ${durationAgoLabel(prn.minutesSinceLast)} " +
                        "(minimum spacing set to ${formatIntervalLabel(prn.med.prnMinIntervalMinutes)})."
                )
            }
        }
        AlertDialog(
            onDismissRequest = { prnSafetyConfirm = null },
            containerColor = PillPalette.CardDark,
            title = { Text("Confirm ${prn.med.name}") },
            text = { Text(reason, color = PillPalette.TextSecondary) },
            confirmButton = {
                TextButton(onClick = {
                    state.logPrnDose(prn.med)
                    prnSafetyConfirm = null
                }) { Text("Log anyway", color = PillPalette.AmberDue) }
            },
            dismissButton = {
                TextButton(onClick = { prnSafetyConfirm = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun WeekStripHeader(
    selectedDayStart: Long,
    todayStart: Long,
    weekDays: List<Long>,
    dayStatuses: Map<Long, DayAdherence>,
    onSelectDay: (Long) -> Unit,
    onShiftWeek: (Int) -> Unit,
    onJumpToday: () -> Unit
) {
    val monthFmt = remember { SimpleDateFormat("MMMM yyyy", Locale.getDefault()) }
    val dayLetterFmt = remember { SimpleDateFormat("EEEEE", Locale.getDefault()) }
    val dayNumFmt = remember { SimpleDateFormat("d", Locale.getDefault()) }
    val selectedKey = AdherenceCalculator.dayKey(selectedDayStart)
    val todayKey = AdherenceCalculator.dayKey(todayStart)

    Surface(
        color = PillPalette.SurfaceDark,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = monthFmt.format(Date(selectedDayStart)),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = PillPalette.TextPrimary,
                    modifier = Modifier.weight(1f)
                )
                if (selectedKey != todayKey) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = PillPalette.TealPrimary.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, PillPalette.TealPrimary.copy(alpha = 0.35f)),
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(onClick = onJumpToday)
                    ) {
                        Text(
                            "Today",
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = PillPalette.TealPrimary
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                }
                IconButton(
                    onClick = { onShiftWeek(-1) },
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(Icons.Filled.ChevronLeft, contentDescription = "Previous week", tint = PillPalette.TextSecondary)
                }
                IconButton(
                    onClick = { onShiftWeek(1) },
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(Icons.Filled.ChevronRight, contentDescription = "Next week", tint = PillPalette.TextSecondary)
                }
            }

            Spacer(Modifier.height(6.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                weekDays.forEach { d ->
                    val dKey = AdherenceCalculator.dayKey(d)
                    val isSelected = dKey == selectedKey
                    val isDayToday = dKey == todayKey
                    val dotStatus = dayStatuses[d] ?: DayAdherence.NONE
                    val dotColor = when (dotStatus) {
                        DayAdherence.COMPLETE -> PillPalette.EmeraldTaken
                        DayAdherence.PARTIAL -> PillPalette.AmberDue
                        DayAdherence.MISSED -> PillPalette.RoseAlert
                        DayAdherence.SCHEDULED -> PillPalette.TextMuted.copy(alpha = 0.55f)
                        DayAdherence.NONE -> Color.Transparent
                    }

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                when {
                                    isSelected -> PillPalette.TealPrimary.copy(alpha = 0.16f)
                                    isDayToday -> PillPalette.CardElevated
                                    else -> Color.Transparent
                                }
                            )
                            .border(
                                width = 1.dp,
                                color = when {
                                    isSelected -> PillPalette.TealPrimary
                                    isDayToday -> PillPalette.BorderBright
                                    else -> Color.Transparent
                                },
                                shape = RoundedCornerShape(12.dp)
                            )
                            .clickable { onSelectDay(d) }
                            .padding(vertical = 7.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = dayLetterFmt.format(Date(d)),
                            fontSize = 11.sp,
                            color = if (isSelected) PillPalette.TealPrimary else PillPalette.TextMuted,
                            fontWeight = FontWeight.Medium
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = dayNumFmt.format(Date(d)),
                            fontSize = 14.sp,
                            fontWeight = if (isSelected || isDayToday) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSelected) PillPalette.TextPrimary else PillPalette.TextSecondary
                        )
                        Spacer(Modifier.height(4.dp))
                        Box(
                            modifier = Modifier
                                .size(5.dp)
                                .clip(CircleShape)
                                .background(dotColor)
                        )
                    }
                }
            }
        }
    }
    HorizontalDivider(color = PillPalette.BorderSubtle, thickness = 1.dp)
}

@Composable
private fun DailySummaryCard(
    selectedDayStart: Long,
    isToday: Boolean,
    isFuture: Boolean,
    doses: List<ScheduledDoseItem>,
    streakDays: Int
) {
    val taken = doses.count { it.status == DoseStatus.TAKEN }
    val total = doses.size
    val dueCount = doses.count { it.status == DoseStatus.DUE }
    val nextUpcoming = doses.firstOrNull { it.status == DoseStatus.UPCOMING }
    val remaining = doses.count {
        it.status == DoseStatus.DUE || it.status == DoseStatus.OPEN ||
            it.status == DoseStatus.SNOOZED || it.status == DoseStatus.UPCOMING
    }

    val title = if (isToday) "Today's Schedule" else {
        SimpleDateFormat("EEEE, MMM d", Locale.getDefault()).format(Date(selectedDayStart))
    }

    val subtitle = when {
        total == 0 -> "No scheduled pills for this day"
        isFuture -> "$total dose${if (total == 1) "" else "s"} scheduled"
        taken == total -> "All $total doses taken"
        dueCount > 0 -> "$dueCount due right now · $remaining left"
        nextUpcoming != null -> "$remaining left · next at ${minutesLabel(nextUpcoming.effectiveMinutes)}"
        else -> "$taken of $total taken"
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = PillPalette.CardDark,
        border = BorderStroke(1.dp, PillPalette.BorderSubtle)
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AdherenceRing(taken = taken, total = total, size = 60.dp)
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = PillPalette.TextPrimary
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (dueCount > 0) PillPalette.AmberDue else PillPalette.TextSecondary
                )
            }
            if (streakDays > 0) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = PillPalette.EmeraldTaken.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, PillPalette.EmeraldTaken.copy(alpha = 0.35f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            Icons.Filled.LocalFireDepartment,
                            contentDescription = null,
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
        }
    }
}

@Composable
private fun UrgentDueCard(
    dueItems: List<ScheduledDoseItem>,
    onOpenAlarm: () -> Unit,
    onTakeAll: () -> Unit,
    onSnoozeAll: () -> Unit,
    onSkipAll: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = PillPalette.RoseAlert.copy(alpha = 0.10f),
        border = BorderStroke(1.5.dp, PillPalette.RoseAlert.copy(alpha = 0.65f))
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.Alarm,
                    contentDescription = null,
                    tint = PillPalette.RoseAlert,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = if (dueItems.size == 1) "${dueItems.first().med.name} is due now"
                        else "${dueItems.size} pills due now",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = PillPalette.TextPrimary
                    )
                    Text(
                        text = dueItems.joinToString(", ") { it.med.name },
                        style = MaterialTheme.typography.bodySmall,
                        color = PillPalette.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onOpenAlarm, modifier = Modifier.size(32.dp)) {
                    Icon(
                        Icons.Filled.OpenInFull,
                        contentDescription = "Open alarm screen",
                        tint = PillPalette.RoseAlert,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onTakeAll,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = PillPalette.EmeraldTaken,
                        contentColor = Color(0xFF022C22)
                    ),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        if (dueItems.size > 1) "Take all (${dueItems.size})" else "Taken",
                        fontWeight = FontWeight.Bold
                    )
                }
                OutlinedButton(
                    onClick = onSnoozeAll,
                    border = BorderStroke(1.dp, PillPalette.AmberDue.copy(alpha = 0.55f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = PillPalette.AmberDue),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Filled.Snooze, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Snooze")
                }
                TextButton(onClick = onSkipAll) {
                    Text("Skip", color = PillPalette.TextSecondary)
                }
            }
        }
    }
}

@Composable
private fun TimeSlotGroupCard(
    slotMinutes: Int,
    items: List<ScheduledDoseItem>,
    isToday: Boolean,
    isFuture: Boolean,
    now: Long,
    onTakeAll: (List<ScheduledDoseItem>) -> Unit,
    onTake: (ScheduledDoseItem) -> Unit,
    onSnooze: (ScheduledDoseItem) -> Unit,
    onSkip: (ScheduledDoseItem) -> Unit,
    onShift: (ScheduledDoseItem) -> Unit,
    onUndo: (DoseEvent) -> Unit
) {
    val hasDue = items.any { it.status == DoseStatus.DUE }
    val allTaken = items.all { it.status == DoseStatus.TAKEN }
    val actionable = items.filter {
        it.status == DoseStatus.DUE || it.status == DoseStatus.OPEN ||
            it.status == DoseStatus.SNOOZED || it.status == DoseStatus.UPCOMING
    }

    val headerTint = when {
        hasDue -> PillPalette.RoseAlert
        allTaken -> PillPalette.EmeraldTaken
        else -> PillPalette.TealPrimary
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = PillPalette.CardDark,
        border = BorderStroke(
            width = if (hasDue) 1.5.dp else 1.dp,
            color = if (hasDue) PillPalette.RoseAlert.copy(alpha = 0.55f) else PillPalette.BorderSubtle
        )
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(PillPalette.CardElevated.copy(alpha = 0.55f))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = minutesLabel(slotMinutes),
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum"
                    ),
                    color = headerTint
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = timeOfDayLabel(slotMinutes),
                    style = MaterialTheme.typography.bodySmall,
                    color = PillPalette.TextMuted
                )
                Spacer(Modifier.weight(1f))
                if (isToday && !isFuture && actionable.size >= 2) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = PillPalette.TealPrimary.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, PillPalette.TealPrimary.copy(alpha = 0.4f)),
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .clickable { onTakeAll(actionable) }
                    ) {
                        Text(
                            text = "Take all (${actionable.size})",
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = PillPalette.TealPrimary
                        )
                    }
                } else if (isToday) {
                    val firstUpcoming = items.firstOrNull { it.status == DoseStatus.UPCOMING }
                    if (allTaken) {
                        Text(
                            "Done",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = PillPalette.EmeraldTaken
                        )
                    } else if (firstUpcoming != null) {
                        Text(
                            countdownLabel(firstUpcoming.scheduledAt, now),
                            fontSize = 12.sp,
                            color = PillPalette.TextSecondary
                        )
                    }
                }
            }

            items.forEachIndexed { idx, item ->
                if (idx > 0) {
                    HorizontalDivider(color = PillPalette.BorderSubtle, thickness = 1.dp)
                }
                DoseRow(
                    item = item,
                    isToday = isToday,
                    isFuture = isFuture,
                    now = now,
                    onTake = { onTake(item) },
                    onSnooze = { onSnooze(item) },
                    onSkip = { onSkip(item) },
                    onShift = { onShift(item) },
                    onUndo = onUndo
                )
            }
        }
    }
}

@Composable
private fun DoseRow(
    item: ScheduledDoseItem,
    isToday: Boolean,
    isFuture: Boolean,
    now: Long,
    onTake: () -> Unit,
    onSnooze: () -> Unit,
    onSkip: () -> Unit,
    onShift: () -> Unit,
    onUndo: (DoseEvent) -> Unit
) {
    val med = item.med
    val completed = item.status == DoseStatus.TAKEN || item.status == DoseStatus.SKIPPED

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .let { mod ->
                if (item.logEvent != null) mod.clickable { onUndo(item.logEvent) } else mod
            }
            .padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PillIcon(shape = med.shape, color = med.color, size = 40.dp, dimmed = completed)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = med.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (completed) PillPalette.TextSecondary else PillPalette.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val infoLine = listOfNotNull(
                    med.dose.takeIf { it.isNotBlank() },
                    if (med.tabletsPerDose > 1) "${med.tabletsPerDose} tablets" else null,
                    if (item.overrideMinutes != null) "shifted from ${minutesLabel(item.originalMinutes)}" else null
                ).joinToString(" · ")
                if (infoLine.isNotBlank()) {
                    Text(
                        text = infoLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = PillPalette.TextSecondary
                    )
                }

                val showLowStock = med.pillsRemaining != null &&
                    (med.pillsRemaining == 0 || (med.refillThreshold != null && med.pillsRemaining <= med.refillThreshold))
                if (med.mealInstruction != MealInstruction.NONE || showLowStock) {
                    Spacer(Modifier.height(6.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        MealBadge(med.mealInstruction)
                        if (showLowStock) {
                            val left = med.pillsRemaining ?: 0
                            MetaChip(
                                text = if (left == 0) "Out of pills" else "$left left — refill",
                                tint = if (left == 0) PillPalette.RoseAlert else PillPalette.AmberDue
                            )
                        }
                    }
                }
            }

            if (isToday && item.status == DoseStatus.UPCOMING) {
                IconButton(onClick = onShift) {
                    Icon(
                        Icons.Filled.Schedule,
                        contentDescription = "Shift time for today",
                        tint = PillPalette.TextSecondary
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        when (item.status) {
            DoseStatus.DUE -> {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = onTake,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = PillPalette.EmeraldTaken,
                            contentColor = Color(0xFF022C22)
                        ),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Taken", fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = onSnooze,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, PillPalette.AmberDue.copy(alpha = 0.5f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = PillPalette.AmberDue),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text("Snooze")
                    }
                    TextButton(onClick = onSkip) {
                        Text("Skip", color = PillPalette.TextSecondary)
                    }
                }
            }
            DoseStatus.SNOOZED -> {
                val until = item.pending?.snoozedUntil
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MetaChip(
                        text = if (until != null) "Snoozed until ${timeLabelFromMillis(until)}" else "Snoozed",
                        tint = PillPalette.AmberDue
                    )
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onTake) {
                        Text("Take now", color = PillPalette.EmeraldTaken, fontWeight = FontWeight.Bold)
                    }
                    TextButton(onClick = onSnooze) {
                        Text("Snooze", color = PillPalette.AmberDue)
                    }
                    TextButton(onClick = onSkip) {
                        Text("Skip", color = PillPalette.TextSecondary)
                    }
                }
            }
            DoseStatus.OPEN -> {
                val overdueMins = ((now - item.scheduledAt) / 60_000L).coerceAtLeast(1L)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onTake,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = PillPalette.TealPrimary,
                            contentColor = Color(0xFF042F2E)
                        ),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Text("Take now", fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = onSnooze,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, PillPalette.BorderBright),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = PillPalette.AmberDue),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text("Snooze")
                    }
                    TextButton(onClick = onSkip) {
                        Text("Skip", color = PillPalette.TextSecondary)
                    }
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = "${formatIntervalLabel(overdueMins.toInt())} late",
                        fontSize = 11.sp,
                        color = PillPalette.AmberDue
                    )
                }
            }
            DoseStatus.UPCOMING -> {
                if (isFuture) {
                    Text(
                        "Scheduled",
                        style = MaterialTheme.typography.bodySmall,
                        color = PillPalette.TextMuted
                    )
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "Upcoming",
                            style = MaterialTheme.typography.bodySmall,
                            color = PillPalette.TextMuted,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = onTake,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text("Take early", color = PillPalette.TealPrimary, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
            DoseStatus.TAKEN -> {
                val acted = item.logEvent?.actedAt
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Filled.CheckCircle,
                        contentDescription = null,
                        tint = PillPalette.EmeraldTaken,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (acted != null) "Taken at ${timeLabelFromMillis(acted)}" else "Taken",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = PillPalette.EmeraldTaken,
                        modifier = Modifier.weight(1f)
                    )
                    if (item.logEvent != null) {
                        Text(
                            "Tap to undo",
                            fontSize = 11.sp,
                            color = PillPalette.TextMuted
                        )
                    }
                }
            }
            DoseStatus.SKIPPED -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Skipped",
                        style = MaterialTheme.typography.bodySmall,
                        color = PillPalette.TextMuted,
                        modifier = Modifier.weight(1f)
                    )
                    if (isToday) {
                        TextButton(
                            onClick = onTake,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text("Take instead", color = PillPalette.TealPrimary)
                        }
                    }
                }
            }
            DoseStatus.MISSED -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Missed",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = PillPalette.RoseAlert,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = onTake,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text("Log taken", color = PillPalette.TealPrimary)
                    }
                }
            }
        }
    }
}

@Composable
private fun PrnDoseCard(
    status: PrnMedStatus,
    onTake: () -> Unit
) {
    val med = status.med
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
            PillIcon(shape = med.shape, color = med.color, size = 40.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    med.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = PillPalette.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val doseMeta = listOfNotNull(
                    med.dose.takeIf { it.isNotBlank() },
                    if (med.tabletsPerDose > 1) "${med.tabletsPerDose} tablets" else null
                ).joinToString(" · ")
                if (doseMeta.isNotBlank()) {
                    Text(doseMeta, style = MaterialTheme.typography.bodySmall, color = PillPalette.TextSecondary)
                }
                Spacer(Modifier.height(4.dp))
                val lastText = status.minutesSinceLast?.let { "Last taken ${durationAgoLabel(it)}" }
                    ?: "Not taken recently"
                val countText = med.prnMaxDailyDoses?.let { " · ${status.takenTodayCount}/$it today" }
                    ?: if (status.takenTodayCount > 0) " · ${status.takenTodayCount} today" else ""
                Text(
                    text = lastText + countText,
                    style = MaterialTheme.typography.bodySmall,
                    color = PillPalette.TextMuted
                )
                if (status.tooSoon || status.atDailyMax) {
                    Spacer(Modifier.height(5.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Filled.Warning,
                            contentDescription = null,
                            tint = if (status.atDailyMax) PillPalette.RoseAlert else PillPalette.AmberDue,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = if (status.atDailyMax) "Daily max reached"
                            else "Min spacing ${formatIntervalLabel(med.prnMinIntervalMinutes ?: 0)}",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (status.atDailyMax) PillPalette.RoseAlert else PillPalette.AmberDue
                        )
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            Button(
                onClick = onTake,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (status.tooSoon || status.atDailyMax)
                        PillPalette.CardElevated
                    else
                        PillPalette.TealPrimary,
                    contentColor = if (status.tooSoon || status.atDailyMax)
                        PillPalette.AmberDue
                    else
                        Color(0xFF042F2E)
                ),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Text("Take", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun ShiftTimeDialog(
    dose: ScheduledDoseItem,
    onDismiss: () -> Unit,
    onShift: (Int) -> Unit,
    onReset: () -> Unit
) {
    val currentMin = dose.overrideMinutes ?: dose.originalMinutes
    val h24Init = currentMin / 60
    val h12Init = when {
        h24Init == 0 -> 12
        h24Init > 12 -> h24Init - 12
        else -> h24Init
    }
    var hourText by remember { mutableStateOf(h12Init.toString()) }
    var minuteText by remember { mutableStateOf((currentMin % 60).toString().padStart(2, '0')) }
    var isPm by remember { mutableStateOf(currentMin >= 12 * 60) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = PillPalette.CardDark,
        title = { Text("Shift dose — today only") },
        text = {
            Column {
                Text(
                    "${dose.med.name} · normally ${minutesLabel(dose.originalMinutes)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = PillPalette.TextSecondary
                )
                Spacer(Modifier.height(12.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = hourText,
                        onValueChange = { hourText = it.filter { c -> c.isDigit() }.take(2) },
                        label = { Text("Hour") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            keyboardType = androidx.compose.ui.text.input.KeyboardType.Number
                        )
                    )
                    Text(":", style = MaterialTheme.typography.titleLarge)
                    OutlinedTextField(
                        value = minuteText,
                        onValueChange = { minuteText = it.filter { c -> c.isDigit() }.take(2) },
                        label = { Text("Min") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            keyboardType = androidx.compose.ui.text.input.KeyboardType.Number
                        )
                    )
                    Row {
                        FilterChip(
                            selected = !isPm,
                            onClick = { isPm = false },
                            label = { Text("AM") }
                        )
                        Spacer(Modifier.width(4.dp))
                        FilterChip(
                            selected = isPm,
                            onClick = { isPm = true },
                            label = { Text("PM") }
                        )
                    }
                }
                error?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, color = PillPalette.RoseAlert, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val h12 = hourText.toIntOrNull()
                val m = minuteText.toIntOrNull()
                if (h12 == null || h12 < 1 || h12 > 12) {
                    error = "Hour must be 1-12."
                    return@TextButton
                }
                if (m == null || m > 59) {
                    error = "Minute must be 0-59."
                    return@TextButton
                }
                val h24 = when {
                    h12 == 12 && !isPm -> 0
                    h12 == 12 && isPm -> 12
                    isPm -> h12 + 12
                    else -> h12
                }
                val totalMin = h24 * 60 + m
                val nowCal = Calendar.getInstance()
                val nowMin = nowCal.get(Calendar.HOUR_OF_DAY) * 60 + nowCal.get(Calendar.MINUTE)
                if (totalMin <= nowMin) {
                    error = "Pick a time later today."
                } else {
                    onShift(totalMin)
                }
            }) { Text("Move") }
        },
        dismissButton = {
            Row {
                if (dose.overrideMinutes != null) {
                    TextButton(onClick = onReset) { Text("Reset") }
                }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        }
    )
}
