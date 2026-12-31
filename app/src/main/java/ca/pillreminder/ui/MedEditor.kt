package ca.pillreminder.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import ca.pillreminder.data.AlarmStyle
import ca.pillreminder.data.MealInstruction
import ca.pillreminder.data.Medication
import ca.pillreminder.data.PillColor
import ca.pillreminder.data.PillShape
import java.util.Calendar

private val WEEK_DAYS = listOf(
    Calendar.MONDAY, Calendar.TUESDAY, Calendar.WEDNESDAY, Calendar.THURSDAY,
    Calendar.FRIDAY, Calendar.SATURDAY, Calendar.SUNDAY
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MedEditorDialog(
    initial: Medication,
    onDismiss: () -> Unit,
    onSave: (Medication) -> Unit
) {
    var name by remember { mutableStateOf(initial.name) }
    var dose by remember { mutableStateOf(initial.dose) }
    var tabletsPerDose by remember { mutableStateOf(initial.tabletsPerDose.coerceAtLeast(1)) }
    var shape by remember { mutableStateOf(initial.shape) }
    var color by remember { mutableStateOf(initial.color) }
    var mealInstruction by remember { mutableStateOf(initial.mealInstruction) }
    var isAsNeeded by remember { mutableStateOf(initial.isAsNeeded) }
    var times by remember { mutableStateOf(initial.timesMinutes.sorted()) }
    var days by remember { mutableStateOf(initial.daysOfWeek.toSet()) }
    var fullScreenAlarm by remember { mutableStateOf(initial.fullScreenAlarm) }
    var alarmStyleOverride by remember { mutableStateOf(initial.alarmStyleOverride) }
    var prnMinIntervalMin by remember { mutableStateOf(initial.prnMinIntervalMinutes) }
    var prnMaxDailyText by remember { mutableStateOf(initial.prnMaxDailyDoses?.toString() ?: "") }
    var notes by remember { mutableStateOf(initial.notes) }
    var active by remember { mutableStateOf(initial.active) }
    var trackPills by remember { mutableStateOf(initial.pillsRemaining != null) }
    var pillsText by remember { mutableStateOf(initial.pillsRemaining?.toString() ?: "") }
    var thresholdText by remember { mutableStateOf(initial.refillThreshold?.toString() ?: "") }
    // null = hidden, -1 = adding new time, >=0 = editing existing minute value
    var pickerTargetMin by remember { mutableStateOf<Int?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .padding(6.dp),
            shape = RoundedCornerShape(20.dp),
            color = PillPalette.BgObsidian,
            border = BorderStroke(1.dp, PillPalette.BorderSubtle)
        ) {
            Column(
                Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(16.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PillIcon(shape = shape, color = color, size = 40.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(
                        if (initial.name.isBlank()) "Add medication" else "Edit medication",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = PillPalette.TextPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Filled.Close, contentDescription = "Close", tint = PillPalette.TextSecondary)
                    }
                }

                Spacer(Modifier.height(10.dp))

                Column(
                    Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Medication name *") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = dose,
                            onValueChange = { dose = it },
                            label = { Text("Strength (e.g. 20 mg)") },
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = PillPalette.CardDark,
                            border = BorderStroke(1.dp, PillPalette.BorderSubtle)
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text("Tabs / dose", fontSize = 11.sp, color = PillPalette.TextSecondary)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(
                                        onClick = { if (tabletsPerDose > 1) tabletsPerDose-- },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(Icons.Filled.Remove, contentDescription = "Decrease", modifier = Modifier.size(16.dp))
                                    }
                                    Text(
                                        "$tabletsPerDose",
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 6.dp)
                                    )
                                    IconButton(
                                        onClick = { if (tabletsPerDose < 20) tabletsPerDose++ },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(Icons.Filled.Add, contentDescription = "Increase", modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                    }

                    Text("Appearance", fontWeight = FontWeight.Bold, color = PillPalette.TextPrimary)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(PillShape.entries) { s ->
                            val selected = shape == s
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (selected) PillPalette.CardElevated else PillPalette.CardDark,
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) Color(color.hex) else PillPalette.BorderSubtle
                                ),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { shape = s }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    PillIcon(shape = s, color = color, size = 26.dp)
                                    Text(
                                        s.label,
                                        fontSize = 12.sp,
                                        color = if (selected) PillPalette.TextPrimary else PillPalette.TextSecondary
                                    )
                                }
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        PillColor.entries.forEach { c ->
                            val selected = color == c
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(Color(c.hex))
                                    .border(
                                        width = if (selected) 2.5.dp else 1.dp,
                                        color = if (selected) Color.White else PillPalette.BorderSubtle,
                                        shape = CircleShape
                                    )
                                    .clickable { color = c },
                                contentAlignment = Alignment.Center
                            ) {
                                if (selected) {
                                    Icon(
                                        Icons.Filled.Check,
                                        contentDescription = c.label,
                                        tint = PillPalette.BgObsidian,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }

                    Text("Schedule type", fontWeight = FontWeight.Bold, color = PillPalette.TextPrimary)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = !isAsNeeded,
                            onClick = { isAsNeeded = false },
                            label = { Text("Scheduled times") },
                            modifier = Modifier.weight(1f)
                        )
                        FilterChip(
                            selected = isAsNeeded,
                            onClick = { isAsNeeded = true },
                            label = { Text("As needed (PRN)") },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    if (!isAsNeeded) {
                        Text("Dose times *", fontWeight = FontWeight.Bold, color = PillPalette.TextPrimary)
                        if (times.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                times.forEach { t ->
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = PillPalette.CardDark,
                                        border = BorderStroke(1.dp, PillPalette.BorderSubtle),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .clickable { pickerTargetMin = t }
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                                        ) {
                                            Text(
                                                "${minutesLabel(t)} · ${timeOfDayLabel(t)}",
                                                modifier = Modifier.weight(1f),
                                                color = PillPalette.TextPrimary,
                                                fontWeight = FontWeight.Medium
                                            )
                                            IconButton(
                                                onClick = { pickerTargetMin = t },
                                                modifier = Modifier.size(32.dp)
                                            ) {
                                                Icon(
                                                    Icons.Filled.Edit,
                                                    contentDescription = "Edit time",
                                                    tint = PillPalette.TextSecondary,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                            TextButton(onClick = { times = times - t }) {
                                                Text("Remove", color = PillPalette.RoseAlert)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            item {
                                OutlinedButton(onClick = { pickerTargetMin = -1 }) {
                                    Text("+ Pick time")
                                }
                            }
                            val presets = listOf(
                                8 * 60 to "8 AM",
                                12 * 60 to "12 PM",
                                18 * 60 to "6 PM",
                                21 * 60 to "9 PM"
                            ).filter { (m, _) -> m !in times }
                            items(presets) { (presetMin, label) ->
                                AssistChip(
                                    onClick = { times = (times + presetMin).sorted() },
                                    label = { Text(label, fontSize = 11.sp) }
                                )
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "Days (none = every day)",
                                fontWeight = FontWeight.Bold,
                                color = PillPalette.TextPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            if (days.isNotEmpty()) {
                                TextButton(onClick = { days = emptySet() }) {
                                    Text("Every day", fontSize = 12.sp)
                                }
                            }
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(WEEK_DAYS) { d ->
                                FilterChip(
                                    selected = d in days,
                                    onClick = { days = if (d in days) days - d else days + d },
                                    label = { Text(dayShort(d)) }
                                )
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("Full-screen alarm", color = PillPalette.TextPrimary, fontWeight = FontWeight.Medium)
                                Text(
                                    "Show full-screen alarm until taken or snoozed",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = PillPalette.TextSecondary
                                )
                            }
                            Switch(
                                checked = fullScreenAlarm,
                                onCheckedChange = { fullScreenAlarm = it }
                            )
                        }

                        if (fullScreenAlarm) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    "Full-screen alarm style",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = PillPalette.TextSecondary
                                )
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    item {
                                        FilterChip(
                                            selected = alarmStyleOverride == null,
                                            onClick = { alarmStyleOverride = null },
                                            label = { Text("App default") }
                                        )
                                    }
                                    items(AlarmStyle.entries) { st ->
                                        FilterChip(
                                            selected = alarmStyleOverride == st,
                                            onClick = { alarmStyleOverride = st },
                                            label = { Text(st.label) }
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        Text("Minimum time between doses", fontWeight = FontWeight.Bold, color = PillPalette.TextPrimary)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            val intervals = listOf(
                                null to "None",
                                240 to "4h",
                                360 to "6h",
                                480 to "8h",
                                720 to "12h"
                            )
                            items(intervals) { (mins, label) ->
                                FilterChip(
                                    selected = prnMinIntervalMin == mins,
                                    onClick = { prnMinIntervalMin = mins },
                                    label = { Text(label) }
                                )
                            }
                        }
                        OutlinedTextField(
                            value = prnMaxDailyText,
                            onValueChange = { prnMaxDailyText = it.filter { c -> c.isDigit() }.take(2) },
                            label = { Text("Max doses per day (optional)") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                                keyboardType = androidx.compose.ui.text.input.KeyboardType.Number
                            )
                        )
                    }

                    Text("Meal timing", fontWeight = FontWeight.Bold, color = PillPalette.TextPrimary)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(MealInstruction.entries) { m ->
                            FilterChip(
                                selected = mealInstruction == m,
                                onClick = { mealInstruction = m },
                                label = { Text(m.label) }
                            )
                        }
                    }

                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        label = { Text("Notes (optional)") },
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Medication active", modifier = Modifier.weight(1f))
                        Switch(checked = active, onCheckedChange = { active = it })
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Track pill inventory & refills", modifier = Modifier.weight(1f))
                        Switch(checked = trackPills, onCheckedChange = { trackPills = it })
                    }
                    if (trackPills) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedTextField(
                                value = pillsText,
                                onValueChange = { pillsText = it.filter { c -> c.isDigit() }.take(5) },
                                label = { Text("Pills left") },
                                modifier = Modifier.weight(1f),
                                singleLine = true,
                                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                                    keyboardType = androidx.compose.ui.text.input.KeyboardType.Number
                                )
                            )
                            OutlinedTextField(
                                value = thresholdText,
                                onValueChange = { thresholdText = it.filter { c -> c.isDigit() }.take(5) },
                                label = { Text("Warn at or below") },
                                modifier = Modifier.weight(1f),
                                singleLine = true,
                                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                                    keyboardType = androidx.compose.ui.text.input.KeyboardType.Number
                                )
                            )
                        }
                    }

                    error?.let {
                        Text(it, color = PillPalette.RoseAlert, style = MaterialTheme.typography.bodySmall)
                    }
                }

                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = {
                            val pills = if (trackPills) pillsText.toIntOrNull() else null
                            val threshold = if (trackPills) thresholdText.toIntOrNull() else null
                            val maxDaily = if (isAsNeeded) prnMaxDailyText.toIntOrNull()?.takeIf { it > 0 } else null
                            when {
                                name.isBlank() -> error = "Give the medication a name."
                                !isAsNeeded && times.isEmpty() -> error = "Add at least one dose time."
                                trackPills && pills == null -> error = "Enter how many pills are left."
                                else -> onSave(
                                    initial.copy(
                                        name = name.trim(),
                                        dose = dose.trim(),
                                        tabletsPerDose = tabletsPerDose.coerceAtLeast(1),
                                        timesMinutes = if (isAsNeeded) emptyList() else times.sorted(),
                                        daysOfWeek = if (isAsNeeded) emptySet() else days,
                                        active = active,
                                        notes = notes.trim(),
                                        pillsRemaining = pills,
                                        refillThreshold = threshold,
                                        shape = shape,
                                        color = color,
                                        mealInstruction = mealInstruction,
                                        isAsNeeded = isAsNeeded,
                                        prnMinIntervalMinutes = if (isAsNeeded) prnMinIntervalMin else null,
                                        prnMaxDailyDoses = maxDaily,
                                        fullScreenAlarm = fullScreenAlarm,
                                        alarmStyleOverride = if (fullScreenAlarm) alarmStyleOverride else null
                                    )
                                )
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = PillPalette.TealPrimary,
                            contentColor = Color(0xFF042F2E)
                        )
                    ) { Text("Save", fontWeight = FontWeight.Bold) }
                }
            }
        }
    }

    pickerTargetMin?.let { editingMin ->
        val initHour = if (editingMin >= 0) editingMin / 60 else 8
        val initMin = if (editingMin >= 0) editingMin % 60 else 0
        val tpState = rememberTimePickerState(
            initialHour = initHour,
            initialMinute = initMin,
            is24Hour = false
        )
        AlertDialog(
            onDismissRequest = { pickerTargetMin = null },
            containerColor = PillPalette.CardDark,
            title = { Text(if (editingMin >= 0) "Edit dose time" else "Pick a dose time") },
            text = { TimePicker(state = tpState) },
            confirmButton = {
                TextButton(onClick = {
                    val m = tpState.hour * 60 + tpState.minute
                    val updated = if (editingMin >= 0) (times - editingMin) + m else times + m
                    times = updated.distinct().sorted()
                    pickerTargetMin = null
                }) { Text(if (editingMin >= 0) "Update" else "Add", color = PillPalette.TealPrimary) }
            },
            dismissButton = {
                TextButton(onClick = { pickerTargetMin = null }) { Text("Cancel") }
            }
        )
    }
}
