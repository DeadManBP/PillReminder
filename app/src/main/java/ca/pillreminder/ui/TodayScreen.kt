package ca.pillreminder.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.shadow
import ca.pillreminder.PillState
import ca.pillreminder.countdownLabel
import ca.pillreminder.data.DoseEvent
import ca.pillreminder.data.Medication
import ca.pillreminder.minutesLabel
import kotlinx.coroutines.delay
import java.util.Calendar

private enum class DoseStatus { DUE, TAKEN, SKIPPED, MISSED, OPEN, UPCOMING }

private data class TodayDose(
    val med: Medication,
    val timeIndex: Int,
    val scheduledAt: Long,
    val status: DoseStatus,
    /** Minutes since midnight if shifted for today, else null. */
    val overrideMinutes: Int? = null,
    /** Original scheduled minutes (before shift). */
    val originalMinutes: Int = 0
)

@Composable
fun TodayScreen(state: PillState) {
    // Tick every minute so countdowns stay fresh.
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000)
            tick++
        }
    }

    val now = remember(tick) { System.currentTimeMillis() }
    val doses = remember(state.meds, state.log, state.pending, now) {
        computeTodayDoses(state, now)
    }

    if (doses.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("\uD83D\uDC8A", style = MaterialTheme.typography.displayMedium)
                Spacer(Modifier.height(8.dp))
                Text("No doses scheduled today.", color = MaterialTheme.colorScheme.secondary)
                Text(
                    "Add your meds on the Meds tab.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary
                )
            }
        }
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(doses, key = { "${it.med.id}#${it.timeIndex}#${it.scheduledAt}" }) { dose ->
            DoseCard(dose, state, now)
        }
    }
}

private fun computeTodayDoses(state: PillState, now: Long): List<TodayDose> {
    val base = Calendar.getInstance()
    val todayDow = base.get(Calendar.DAY_OF_WEEK)
    val out = mutableListOf<TodayDose>()
    for (med in state.meds) {
        if (!med.active) continue
        if (med.daysOfWeek.isNotEmpty() && todayDow !in med.daysOfWeek) continue
        med.timesMinutes.forEachIndexed { idx, t ->
            val overrideMin = state.todayOverride(med, idx)
            val useMin = overrideMin ?: t
            val c = (base.clone() as Calendar).apply {
                set(Calendar.HOUR_OF_DAY, useMin / 60)
                set(Calendar.MINUTE, useMin % 60)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val at = c.timeInMillis
            val pending = state.pending
            val status = when {
                pending != null && pending.medId == med.id && pending.timeIndex == idx -> DoseStatus.DUE
                else -> {
                    val e = state.log.find { it.medId == med.id && it.scheduledAt == at }
                    when {
                        e != null -> when (e.status) {
                            DoseEvent.TAKEN -> DoseStatus.TAKEN
                            DoseEvent.SKIPPED -> DoseStatus.SKIPPED
                            else -> DoseStatus.MISSED
                        }
                        at <= now -> DoseStatus.OPEN
                        else -> DoseStatus.UPCOMING
                    }
                }
            }
            out.add(TodayDose(med, idx, at, status, overrideMin, t))
        }
    }
    return out.sortedWith(compareBy({ it.status != DoseStatus.DUE }, { it.scheduledAt }))
}

@Composable
private fun DoseCard(dose: TodayDose, state: PillState, now: Long) {
    val med = dose.med
    val due = dose.status == DoseStatus.DUE
    var showShift by remember { mutableStateOf(false) }

    Card(
        modifier = Modifier.fillMaxWidth().shadow(8.dp, RoundedCornerShape(18.dp)),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(if (due) 1.8.dp else 1.2.dp, if (due) Color(0xFFFF5148) else Color(0xFF9B777D)),
        colors = CardDefaults.cardColors(
            containerColor = if (due)
                Color(0xD9281317)
            else
                Color(0xC9171318)
        )
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusIcon(dose.status)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(med.name, style = MaterialTheme.typography.titleMedium, color = Color(0xFFF4E9ED), fontWeight = FontWeight.Bold)
                    val timeLabel = if (dose.overrideMinutes != null) {
                        "${minutesLabel(dose.overrideMinutes)} (was ${minutesLabel(dose.originalMinutes)} · today only)"
                    } else {
                        minutesLabel(med.timesMinutes[dose.timeIndex])
                    }
                    val sub = listOfNotNull(
                        med.dose.takeIf { it.isNotBlank() },
                        timeLabel
                    ).joinToString(" · ")
                    Text(sub, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.secondary)
                    med.pillsRemaining?.let { left ->
                        val refillText = when {
                            left == 0 -> "\uD83D\uDEA8 OUT OF STOCK"
                            med.refillThreshold != null && left <= med.refillThreshold ->
                                "$left pills left — refill soon"
                            else -> "$left pills left"
                        }
                        Text(
                            refillText,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (left == 0) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.tertiary
                        )
                    }
                }
                if (dose.status == DoseStatus.UPCOMING) {
                    IconButton(onClick = { showShift = true }) {
                        Icon(Icons.Filled.Schedule, contentDescription = "Shift time for today")
                    }
                }
            }

            Spacer(Modifier.height(6.dp))
            when (dose.status) {
                DoseStatus.DUE -> {
                    Text(
                        "\u23F0 DUE NOW — tap Taken once you've had it",
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { state.markTaken(med, dose.timeIndex, dose.scheduledAt) }) {
                            Text("Taken")
                        }
                        OutlinedButton(onClick = { state.snoozeDose(med, dose.timeIndex, dose.scheduledAt) }) {
                            Text("Snooze 10m")
                        }
                        TextButton(onClick = { state.markSkipped(med, dose.timeIndex, dose.scheduledAt) }) {
                            Text("Skip")
                        }
                    }
                }
                DoseStatus.UPCOMING -> {
                    Text(
                        countdownLabel(dose.scheduledAt, now),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.secondary
                    )
                    Spacer(Modifier.height(4.dp))
                    TextButton(onClick = {
                        state.markTakenEarly(med, dose.timeIndex, dose.scheduledAt)
                    }) {
                        Text("Taken early")
                    }
                }
                DoseStatus.OPEN -> {
                    Text(
                        "Time passed — not logged yet",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color(0xFFFFB74D)
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { state.markTaken(med, dose.timeIndex, dose.scheduledAt) }) {
                            Text("Take now")
                        }
                        TextButton(onClick = { state.markSkipped(med, dose.timeIndex, dose.scheduledAt) }) {
                            Text("Skip")
                        }
                    }
                }
                DoseStatus.TAKEN -> StatusLine("\u2705 Taken", Color(0xFF66BB6A))
                DoseStatus.SKIPPED -> StatusLine("\u23ED\uFE0F Skipped", Color(0xFFB0BEC5))
                DoseStatus.MISSED -> StatusLine("\u274C Missed", Color(0xFFE57373))
            }
        }
    }

    if (showShift) {
        ShiftTimeDialog(
            dose = dose,
            onDismiss = { showShift = false },
            onShift = { newMinutes ->
                state.shiftDoseToday(med, dose.timeIndex, newMinutes)
                showShift = false
            },
            onReset = {
                state.clearDoseShift(med, dose.timeIndex)
                showShift = false
            }
        )
    }
}

@Composable
private fun ShiftTimeDialog(
    dose: TodayDose,
    onDismiss: () -> Unit,
    onShift: (Int) -> Unit,
    onReset: () -> Unit
) {
    val currentMin = dose.overrideMinutes ?: dose.originalMinutes
    var hourText by remember { mutableStateOf((currentMin / 60).toString()) }
    var minuteText by remember { mutableStateOf((currentMin % 60).toString().padStart(2, '0')) }
    var isPm by remember { mutableStateOf(currentMin >= 12 * 60) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Shift dose — today only") },
        text = {
            Column {
                Text(
                    "${dose.med.name} · normally ${minutesLabel(dose.originalMinutes)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary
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
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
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

@Composable
private fun StatusIcon(status: DoseStatus) {
    when (status) {
        DoseStatus.DUE -> Icon(Icons.Filled.Alarm, null, tint = MaterialTheme.colorScheme.primary)
        DoseStatus.TAKEN -> Icon(Icons.Filled.CheckCircle, null, tint = Color(0xFF66BB6A))
        DoseStatus.SKIPPED, DoseStatus.MISSED -> Icon(Icons.Filled.Cancel, null, tint = Color(0xFFE57373))
        DoseStatus.OPEN -> Icon(Icons.Filled.Alarm, null, tint = Color(0xFFFFB74D))
        DoseStatus.UPCOMING -> Icon(Icons.Filled.Schedule, null, tint = MaterialTheme.colorScheme.secondary)
    }
}

@Composable
private fun StatusLine(text: String, color: Color) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = color)
}
