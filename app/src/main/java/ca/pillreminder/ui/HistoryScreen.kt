package ca.pillreminder.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AlarmOff
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.LocalFireDepartment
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
import ca.pillreminder.data.AdherenceSummary
import ca.pillreminder.data.DoseEvent
import ca.pillreminder.data.Medication
import ca.pillreminder.data.PillColor
import ca.pillreminder.data.PillShape
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class HistoryFilter(val label: String) {
    ALL("All"),
    TAKEN("Taken"),
    SKIPPED("Skipped"),
    MISSED("Missed")
}

@Composable
fun HistoryScreen(state: PillState) {
    var filter by remember { mutableStateOf(HistoryFilter.ALL) }
    var selectedMedId by remember { mutableStateOf<String?>(null) }
    var undoTarget by remember { mutableStateOf<DoseEvent?>(null) }

    if (state.log.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                PillIcon(shape = PillShape.ROUND, color = PillColor.CYAN, size = 58.dp)
                Spacer(Modifier.height(12.dp))
                Text(
                    "No pill history yet",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = PillPalette.TextPrimary
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "Your adherence streak and dose log will appear here.",
                    style = MaterialTheme.typography.bodySmall,
                    color = PillPalette.TextSecondary
                )
            }
        }
        return
    }

    val medChoices = remember(state.meds, state.log) {
        val fromMeds = state.meds.map { it.id to it.name }
        val knownIds = fromMeds.map { it.first }.toSet()
        val fromLogs = state.log
            .filter { it.medId !in knownIds }
            .distinctBy { it.medId }
            .map { it.medId to it.medName }
        (fromMeds + fromLogs).sortedBy { it.second.lowercase(Locale.getDefault()) }
    }

    val logForSelectedMed = remember(state.log, selectedMedId) {
        if (selectedMedId == null) state.log else state.log.filter { it.medId == selectedMedId }
    }

    val medsForStats = remember(state.meds, selectedMedId) {
        if (selectedMedId == null) state.meds else state.meds.filter { it.id == selectedMedId }
    }

    val summary = remember(medsForStats, logForSelectedMed) {
        AdherenceCalculator.computeAdherenceSummary(medsForStats, logForSelectedMed)
    }

    val filteredLog = remember(logForSelectedMed, filter) {
        when (filter) {
            HistoryFilter.ALL -> logForSelectedMed
            HistoryFilter.TAKEN -> logForSelectedMed.filter { it.status == DoseEvent.TAKEN }
            HistoryFilter.SKIPPED -> logForSelectedMed.filter { it.status == DoseEvent.SKIPPED }
            HistoryFilter.MISSED -> logForSelectedMed.filter { it.status == DoseEvent.MISSED }
        }
    }

    val medsById = remember(state.meds) { state.meds.associateBy { it.id } }

    val byDay = remember(filteredLog) {
        filteredLog.groupBy { AdherenceCalculator.dayKey(it.actedAt) }
            .toList()
            .sortedByDescending { it.first }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "adherence-card") {
            AdherenceOverviewCard(summary = summary)
        }

        if (medChoices.size >= 2) {
            item(key = "med-filters") {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item {
                        FilterChip(
                            selected = selectedMedId == null,
                            onClick = { selectedMedId = null },
                            label = { Text("All meds", fontSize = 12.sp) }
                        )
                    }
                    items(medChoices, key = { it.first }) { (id, label) ->
                        FilterChip(
                            selected = selectedMedId == id,
                            onClick = { selectedMedId = if (selectedMedId == id) null else id },
                            label = { Text(label, fontSize = 12.sp) }
                        )
                    }
                }
            }
        }

        item(key = "history-filters") {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(HistoryFilter.entries) { f ->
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
        }

        if (byDay.isEmpty()) {
            item(key = "empty-filter") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 28.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "No ${filter.label.lowercase(Locale.getDefault())} doses logged.",
                        color = PillPalette.TextSecondary
                    )
                }
            }
        } else {
            for ((day, entries) in byDay) {
                item(key = "header-$day") {
                    DayHeader(day, entries)
                }
                items(entries, key = { e: DoseEvent -> e.id }) { e ->
                    HistoryEntry(
                        event = e,
                        med = medsById[e.medId],
                        onClick = { undoTarget = e }
                    )
                }
            }
        }
    }

    undoTarget?.let { ev ->
        AlertDialog(
            onDismissRequest = { undoTarget = null },
            containerColor = PillPalette.CardDark,
            title = { Text("Remove history entry?") },
            text = {
                Text(
                    if (ev.status == DoseEvent.TAKEN) {
                        "Delete this ${ev.medName} entry and restore ${ev.tabletsTaken} pill(s) to stock?"
                    } else {
                        "Delete this ${ev.status} entry for ${ev.medName}?"
                    },
                    color = PillPalette.TextSecondary
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    state.undoDoseEvent(ev)
                    undoTarget = null
                }) { Text("Remove", color = PillPalette.RoseAlert) }
            },
            dismissButton = {
                TextButton(onClick = { undoTarget = null }) { Text("Keep") }
            }
        )
    }
}

@Composable
private fun AdherenceOverviewCard(summary: AdherenceSummary) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = PillPalette.CardDark,
        border = BorderStroke(1.dp, PillPalette.BorderSubtle)
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Adherence",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = PillPalette.TextPrimary,
                    modifier = Modifier.weight(1f)
                )
                if (summary.streakDays > 0) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            Icons.Filled.LocalFireDepartment,
                            contentDescription = null,
                            tint = PillPalette.EmeraldTaken,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            "${summary.streakDays} day streak",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = PillPalette.EmeraldTaken
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                StatTile(
                    label = "7-Day Rate",
                    value = summary.sevenDayPercent?.let { "$it%" } ?: "—",
                    tint = PillPalette.TealPrimary,
                    modifier = Modifier.weight(1f)
                )
                StatTile(
                    label = "30-Day Rate",
                    value = summary.thirtyDayPercent?.let { "$it%" } ?: "—",
                    tint = PillPalette.CyanAccent,
                    modifier = Modifier.weight(1f)
                )
                StatTile(
                    label = "Total Taken",
                    value = "${summary.takenCount}",
                    tint = PillPalette.EmeraldTaken,
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(Modifier.height(14.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                summary.dailyRates.forEach { (dayLabel, rate) ->
                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.55f)
                                .height(34.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(PillPalette.SurfaceDark),
                            contentAlignment = Alignment.BottomCenter
                        ) {
                            if (rate != null) {
                                val barColor = when {
                                    rate >= 0.99f -> PillPalette.EmeraldTaken
                                    rate >= 0.5f -> PillPalette.AmberDue
                                    else -> PillPalette.RoseAlert
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .fillMaxHeight(rate.coerceAtLeast(0.12f))
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(barColor)
                                )
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(dayLabel, fontSize = 10.sp, color = PillPalette.TextMuted)
                    }
                }
            }
        }
    }
}

@Composable
private fun StatTile(
    label: String,
    value: String,
    tint: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = PillPalette.SurfaceDark,
        border = BorderStroke(1.dp, PillPalette.BorderSubtle)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.Start
        ) {
            Text(
                value,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum"
                ),
                color = tint
            )
            Spacer(Modifier.height(2.dp))
            Text(label, fontSize = 11.sp, color = PillPalette.TextSecondary)
        }
    }
}

private fun dayLabel(day: String): String {
    val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    val date = fmt.parse(day) ?: return day
    return SimpleDateFormat("EEEE, MMM d", Locale.getDefault()).format(date)
}

@Composable
private fun DayHeader(day: String, entries: List<DoseEvent>) {
    val scheduled = entries.filter { !it.isAsNeeded }
    val taken = scheduled.count { it.status == DoseEvent.TAKEN }
    val total = scheduled.size
    val allTaken = total > 0 && taken == total
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = if (allTaken) PillPalette.EmeraldSurface.copy(alpha = 0.4f) else PillPalette.CardElevated,
        border = BorderStroke(
            1.dp,
            if (allTaken) PillPalette.EmeraldTaken.copy(alpha = 0.35f) else PillPalette.BorderSubtle
        )
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                dayLabel(day),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = PillPalette.TextPrimary,
                modifier = Modifier.weight(1f)
            )
            if (total > 0) {
                Text(
                    text = if (allTaken) "$taken/$total · 100%" else "$taken/$total taken",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (allTaken) PillPalette.EmeraldTaken else PillPalette.TextSecondary
                )
            } else {
                Text(
                    "${entries.size} as-needed",
                    style = MaterialTheme.typography.bodySmall,
                    color = PillPalette.CyanAccent
                )
            }
        }
    }
}

@Composable
private fun HistoryEntry(
    event: DoseEvent,
    med: Medication?,
    onClick: () -> Unit
) {
    val (icon, tint, label) = when (event.status) {
        DoseEvent.TAKEN -> Triple(Icons.Filled.CheckCircle, PillPalette.EmeraldTaken, "Taken")
        DoseEvent.SKIPPED -> Triple(Icons.Filled.Cancel, PillPalette.TextSecondary, "Skipped")
        else -> Triple(Icons.Filled.AlarmOff, PillPalette.RoseAlert, "Missed")
    }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = PillPalette.CardDark,
        border = BorderStroke(1.dp, PillPalette.BorderSubtle)
    ) {
        Row(
            Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (med != null) {
                PillIcon(shape = med.shape, color = med.color, size = 34.dp)
            } else {
                Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(28.dp))
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = event.medName + (event.dose.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""),
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.bodyMedium,
                        color = PillPalette.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (event.isAsNeeded) {
                        Spacer(Modifier.width(6.dp))
                        MetaChip(text = "PRN", tint = PillPalette.CyanAccent)
                    }
                }
                val timeLine = when {
                    event.isAsNeeded -> "Logged ${timeLabelFromMillis(event.actedAt)}"
                    event.status == DoseEvent.TAKEN -> {
                        val acted = timeLabelFromMillis(event.actedAt)
                        val sched = timeLabelFromMillis(event.scheduledAt)
                        if (acted == sched) "Taken at $acted"
                        else "Taken $acted (due $sched)"
                    }
                    else -> "Scheduled ${timeLabelFromMillis(event.scheduledAt)}"
                }
                Text(
                    timeLine,
                    style = MaterialTheme.typography.bodySmall,
                    color = PillPalette.TextSecondary
                )
            }
            Spacer(Modifier.width(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(label, color = tint, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
