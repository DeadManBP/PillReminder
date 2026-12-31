package ca.pillreminder.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ca.pillreminder.PillState
import ca.pillreminder.alarm.AlarmScheduler
import ca.pillreminder.data.Medication
import ca.pillreminder.data.PillColor
import ca.pillreminder.data.PillShape

private enum class MedFilter(val label: String) {
    ALL("All"),
    SCHEDULED("Scheduled"),
    AS_NEEDED("As Needed"),
    LOW_STOCK("Low Stock")
}

@Composable
fun MedsScreen(
    state: PillState,
    onEdit: (Medication) -> Unit,
    onAddMed: () -> Unit
) {
    var deleteTarget by remember { mutableStateOf<Medication?>(null) }
    var refillTarget by remember { mutableStateOf<Medication?>(null) }
    var filter by remember { mutableStateOf(MedFilter.ALL) }
    var query by remember { mutableStateOf("") }

    if (state.meds.isEmpty()) {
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
                    "Your pill cabinet is empty",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = PillPalette.TextPrimary
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "Add daily pills, vitamins, or as-needed meds.",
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

    val filteredMeds = remember(state.meds, filter, query) {
        val byTab = when (filter) {
            MedFilter.ALL -> state.meds
            MedFilter.SCHEDULED -> state.meds.filter { !it.isAsNeeded }
            MedFilter.AS_NEEDED -> state.meds.filter { it.isAsNeeded }
            MedFilter.LOW_STOCK -> state.meds.filter { m ->
                val left = m.pillsRemaining
                left != null && (left == 0 || (m.refillThreshold != null && left <= m.refillThreshold))
            }
        }
        val q = query.trim()
        if (q.isEmpty()) byTab
        else byTab.filter {
            it.name.contains(q, ignoreCase = true) ||
                it.dose.contains(q, ignoreCase = true) ||
                it.notes.contains(q, ignoreCase = true)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        if (state.meds.size >= 5) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search medications...") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Filled.Close, contentDescription = "Clear search")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp)
            )
        }

        LazyRow(
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(MedFilter.entries) { f ->
                FilterChip(
                    selected = filter == f,
                    onClick = { filter = f },
                    label = { Text(f.label) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = PillPalette.TealPrimary.copy(alpha = 0.16f),
                        selectedLabelColor = PillPalette.TealPrimary
                    )
                )
            }
        }

        if (filteredMeds.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    "No matching medications.",
                    color = PillPalette.TextSecondary
                )
            }
        } else {
            val now = remember(state.meds, state.log) { System.currentTimeMillis() }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 84.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(filteredMeds, key = { it.id }) { med ->
                    MedCabinetCard(
                        med = med,
                        now = now,
                        onToggleActive = { state.toggleActive(med, it) },
                        onTakePrn = { state.logPrnDose(med) },
                        onRefill = { refillTarget = med },
                        onEdit = { onEdit(med) },
                        onDelete = { deleteTarget = med }
                    )
                }
            }
        }
    }

    deleteTarget?.let { med ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            containerColor = PillPalette.CardDark,
            title = { Text("Delete ${med.name}?") },
            text = {
                Text(
                    "Its reminders and scheduled alarms stop, while past dose history stays in your log.",
                    color = PillPalette.TextSecondary
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    state.deleteMed(med)
                    deleteTarget = null
                }) { Text("Delete", color = PillPalette.RoseAlert) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("Keep") }
            }
        )
    }

    refillTarget?.let { med ->
        var countText by remember(med.id) { mutableStateOf(med.pillsRemaining?.toString() ?: "") }
        AlertDialog(
            onDismissRequest = { refillTarget = null },
            containerColor = PillPalette.CardDark,
            title = { Text("Refill ${med.name}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = countText,
                        onValueChange = { countText = it.filter { c -> c.isDigit() }.take(5) },
                        label = { Text("New total pill count") },
                        singleLine = true,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            keyboardType = androidx.compose.ui.text.input.KeyboardType.Number
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val base = med.pillsRemaining ?: 0
                        listOf(30, 60, 90).forEach { addAmt ->
                            OutlinedButton(
                                onClick = { countText = (base + addAmt).toString() },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                                border = BorderStroke(1.dp, PillPalette.BorderBright)
                            ) {
                                Text("+$addAmt (${base + addAmt})", fontSize = 11.sp, maxLines = 1)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    countText.toIntOrNull()?.let { n -> state.refillMed(med, n) }
                    refillTarget = null
                }) { Text("Save", color = PillPalette.TealPrimary) }
            },
            dismissButton = {
                TextButton(onClick = { refillTarget = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun MedCabinetCard(
    med: Medication,
    now: Long,
    onToggleActive: (Boolean) -> Unit,
    onTakePrn: () -> Unit,
    onRefill: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val nextDoseMillis = remember(med, now) {
        if (!med.active || med.isAsNeeded || med.timesMinutes.isEmpty()) null
        else med.timesMinutes.minOfOrNull { AlarmScheduler.nextTrigger(med, it, now) }
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = PillPalette.CardDark,
        border = BorderStroke(1.dp, PillPalette.BorderSubtle)
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PillIcon(shape = med.shape, color = med.color, size = 44.dp, dimmed = !med.active)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        med.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (med.active) PillPalette.TextPrimary else PillPalette.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val doseSummary = listOfNotNull(
                        med.dose.takeIf { it.isNotBlank() },
                        if (med.tabletsPerDose > 1) "${med.tabletsPerDose} tablets/dose" else "1 tablet/dose"
                    ).joinToString(" · ")
                    Text(
                        doseSummary,
                        style = MaterialTheme.typography.bodySmall,
                        color = PillPalette.TextSecondary
                    )
                }
                Switch(
                    checked = med.active,
                    onCheckedChange = onToggleActive
                )
            }

            Spacer(Modifier.height(10.dp))

            if (med.isAsNeeded) {
                val prnInfo = buildList {
                    add("As needed (PRN)")
                    med.prnMinIntervalMinutes?.let { add("min ${formatIntervalLabel(it)} apart") }
                    med.prnMaxDailyDoses?.let { add("max $it/day") }
                }.joinToString(" · ")
                Text(
                    prnInfo,
                    style = MaterialTheme.typography.bodyMedium,
                    color = PillPalette.CyanAccent
                )
            } else {
                Text(
                    med.timesMinutes.joinToString(" · ") { minutesLabel(it) },
                    style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.SemiBold,
                    color = PillPalette.TextPrimary
                )
                Spacer(Modifier.height(2.dp))
                val daysText = if (med.daysOfWeek.isEmpty()) "Every day"
                else med.daysOfWeek.sortedBy { (it + 5) % 7 }.joinToString(" · ") { dayShort(it) }
                val nextText = nextDoseMillis?.let { " · Next: ${dateTimeLabel(it)}" } ?: ""
                Text(
                    daysText + nextText,
                    style = MaterialTheme.typography.bodySmall,
                    color = PillPalette.TextSecondary
                )
            }

            Spacer(Modifier.height(8.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                MealBadge(med.mealInstruction)
                if (!med.isAsNeeded) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = PillPalette.CardElevated,
                        border = BorderStroke(1.dp, PillPalette.BorderSubtle)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                if (med.fullScreenAlarm) Icons.Filled.Alarm else Icons.Filled.Notifications,
                                contentDescription = null,
                                tint = PillPalette.TextSecondary,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = when {
                                    !med.fullScreenAlarm -> "Notification"
                                    med.alarmStyleOverride != null -> "Alarm: ${med.alarmStyleOverride.label}"
                                    else -> "Full-screen alarm"
                                },
                                fontSize = 11.sp,
                                color = PillPalette.TextSecondary
                            )
                        }
                    }
                }
            }

            if (med.notes.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    med.notes,
                    style = MaterialTheme.typography.bodySmall,
                    color = PillPalette.TextMuted
                )
            }

            med.pillsRemaining?.let { left ->
                Spacer(Modifier.height(10.dp))
                val threshold = med.refillThreshold
                val low = threshold != null && left <= threshold
                val daysLeft = med.estimatedDaysRemaining()
                val stockColor = when {
                    left == 0 -> PillPalette.RoseAlert
                    low -> PillPalette.AmberDue
                    else -> PillPalette.TealPrimary
                }
                val denominator = maxOf(
                    left,
                    (threshold ?: 10) * 3,
                    30
                ).toFloat()
                val ratio = (left / denominator).coerceIn(0f, 1f)

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = PillPalette.SurfaceDark,
                    border = BorderStroke(1.dp, PillPalette.BorderSubtle),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = when {
                                    left == 0 -> "Out of pills — refill needed"
                                    low -> "$left pills left — refill soon"
                                    else -> "$left pills remaining"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Bold,
                                color = stockColor,
                                modifier = Modifier.weight(1f)
                            )
                            if (daysLeft != null) {
                                Text(
                                    text = if (daysLeft == 0 && left > 0) "<1 day left" else "~${daysLeft}d supply",
                                    fontSize = 11.sp,
                                    color = PillPalette.TextSecondary
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { ratio },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp),
                            color = stockColor,
                            trackColor = PillPalette.BorderSubtle
                        )
                    }
                }
            }

            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (med.isAsNeeded && med.active) {
                    TextButton(onClick = onTakePrn) {
                        Text("Log dose", color = PillPalette.EmeraldTaken, fontWeight = FontWeight.Bold)
                    }
                }
                if (med.pillsRemaining != null) {
                    TextButton(onClick = onRefill) {
                        Text("Refill", color = PillPalette.TealPrimary)
                    }
                }
                TextButton(onClick = onEdit) {
                    Icon(Icons.Filled.Edit, contentDescription = "Edit", modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Edit")
                }
                TextButton(onClick = onDelete) {
                    Icon(
                        Icons.Filled.Delete,
                        contentDescription = "Delete",
                        modifier = Modifier.size(16.dp),
                        tint = PillPalette.RoseAlert
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("Delete", color = PillPalette.RoseAlert)
                }
            }
        }
    }
}
