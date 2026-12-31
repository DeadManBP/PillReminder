package ca.pillreminder.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ca.pillreminder.data.MealInstruction
import ca.pillreminder.data.PillColor
import ca.pillreminder.data.PillShape
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Composable
fun PillIcon(
    shape: PillShape,
    color: PillColor,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    dimmed: Boolean = false
) {
    val accent = Color(color.hex).let { if (dimmed) it.copy(alpha = 0.45f) else it }
    val bg = accent.copy(alpha = if (dimmed) 0.07f else 0.14f)
    val border = accent.copy(alpha = if (dimmed) 0.16f else 0.34f)

    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(size * 0.58f)) {
            val w = this.size.width
            val h = this.size.height
            val cx = w / 2f
            val cy = h / 2f

            when (shape) {
                PillShape.CAPSULE -> {
                    rotate(-38f, pivot = Offset(cx, cy)) {
                        val capW = w * 0.88f
                        val capH = h * 0.42f
                        val left = cx - capW / 2f
                        val top = cy - capH / 2f
                        val r = capH / 2f
                        // Whole capsule base
                        drawRoundRect(
                            color = accent.copy(alpha = 0.35f),
                            topLeft = Offset(left, top),
                            size = Size(capW, capH),
                            cornerRadius = CornerRadius(r, r)
                        )
                        // Left colored half
                        drawRoundRect(
                            color = accent,
                            topLeft = Offset(left, top),
                            size = Size(capW * 0.54f, capH),
                            cornerRadius = CornerRadius(r, r)
                        )
                        // Subtle seam line
                        drawLine(
                            color = PillPalette.CardDark.copy(alpha = 0.75f),
                            start = Offset(cx, top),
                            end = Offset(cx, top + capH),
                            strokeWidth = w * 0.07f
                        )
                        // Specular highlight
                        drawLine(
                            color = Color.White.copy(alpha = 0.45f),
                            start = Offset(left + r * 0.6f, top + capH * 0.28f),
                            end = Offset(left + capW * 0.45f, top + capH * 0.28f),
                            strokeWidth = capH * 0.14f,
                            cap = StrokeCap.Round
                        )
                    }
                }
                PillShape.ROUND -> {
                    val radius = w * 0.40f
                    drawCircle(color = accent, radius = radius, center = Offset(cx, cy))
                    drawCircle(
                        color = Color.White.copy(alpha = 0.22f),
                        radius = radius,
                        center = Offset(cx, cy),
                        style = Stroke(width = w * 0.07f)
                    )
                    rotate(-30f, pivot = Offset(cx, cy)) {
                        drawLine(
                            color = PillPalette.CardDark.copy(alpha = 0.75f),
                            start = Offset(cx - radius * 0.65f, cy),
                            end = Offset(cx + radius * 0.65f, cy),
                            strokeWidth = w * 0.09f,
                            cap = StrokeCap.Round
                        )
                    }
                }
                PillShape.OVAL -> {
                    val ow = w * 0.90f
                    val oh = h * 0.48f
                    val left = cx - ow / 2f
                    val top = cy - oh / 2f
                    drawRoundRect(
                        color = accent,
                        topLeft = Offset(left, top),
                        size = Size(ow, oh),
                        cornerRadius = CornerRadius(oh / 2f, oh / 2f)
                    )
                    drawLine(
                        color = PillPalette.CardDark.copy(alpha = 0.75f),
                        start = Offset(cx, top + oh * 0.15f),
                        end = Offset(cx, top + oh * 0.85f),
                        strokeWidth = w * 0.08f,
                        cap = StrokeCap.Round
                    )
                }
                PillShape.LIQUID -> {
                    val drop = Path().apply {
                        moveTo(cx, h * 0.08f)
                        cubicTo(w * 0.85f, h * 0.48f, w * 0.82f, h * 0.90f, cx, h * 0.90f)
                        cubicTo(w * 0.18f, h * 0.90f, w * 0.15f, h * 0.48f, cx, h * 0.08f)
                        close()
                    }
                    drawPath(drop, color = accent)
                    drawCircle(
                        color = Color.White.copy(alpha = 0.45f),
                        radius = w * 0.08f,
                        center = Offset(cx - w * 0.11f, cy + h * 0.15f)
                    )
                }
                PillShape.INHALER -> {
                    // Clean L-shaped inhaler silhouette
                    drawRoundRect(
                        color = accent.copy(alpha = 0.45f),
                        topLeft = Offset(w * 0.36f, h * 0.08f),
                        size = Size(w * 0.30f, h * 0.46f),
                        cornerRadius = CornerRadius(w * 0.08f, w * 0.08f)
                    )
                    drawRoundRect(
                        color = accent,
                        topLeft = Offset(w * 0.28f, h * 0.30f),
                        size = Size(w * 0.44f, h * 0.56f),
                        cornerRadius = CornerRadius(w * 0.12f, w * 0.12f)
                    )
                    drawRoundRect(
                        color = accent,
                        topLeft = Offset(w * 0.14f, h * 0.62f),
                        size = Size(w * 0.38f, h * 0.24f),
                        cornerRadius = CornerRadius(w * 0.08f, w * 0.08f)
                    )
                }
                PillShape.PATCH -> {
                    drawRoundRect(
                        color = accent.copy(alpha = 0.35f),
                        topLeft = Offset(w * 0.12f, h * 0.12f),
                        size = Size(w * 0.76f, h * 0.76f),
                        cornerRadius = CornerRadius(w * 0.20f, w * 0.20f)
                    )
                    drawRoundRect(
                        color = accent,
                        topLeft = Offset(w * 0.27f, h * 0.27f),
                        size = Size(w * 0.46f, h * 0.46f),
                        cornerRadius = CornerRadius(w * 0.10f, w * 0.10f)
                    )
                }
            }
        }
    }
}

@Composable
fun AdherenceRing(
    taken: Int,
    total: Int,
    modifier: Modifier = Modifier,
    size: Dp = 64.dp
) {
    val targetFraction = if (total > 0) (taken.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
    val sweep by animateFloatAsState(
        targetValue = targetFraction * 360f,
        animationSpec = tween(durationMillis = 550),
        label = "adherence_ring"
    )
    val ringColor = when {
        total == 0 -> PillPalette.TextMuted
        taken >= total -> PillPalette.EmeraldTaken
        else -> PillPalette.TealPrimary
    }

    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val stroke = 6.dp.toPx()
            val inset = stroke / 2f
            val arcSize = Size(this.size.width - stroke, this.size.height - stroke)
            drawArc(
                color = PillPalette.BorderSubtle,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round)
            )
            if (sweep > 0f) {
                drawArc(
                    color = ringColor,
                    startAngle = -90f,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(width = stroke, cap = StrokeCap.Round)
                )
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = if (total > 0) "$taken/$total" else "—",
                style = MaterialTheme.typography.titleSmall.copy(
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum"
                ),
                color = if (total > 0 && taken >= total) PillPalette.EmeraldTaken else PillPalette.TextPrimary
            )
        }
    }
}

@Composable
fun MetaChip(
    text: String,
    tint: Color = PillPalette.TextSecondary,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = tint.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.25f))
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = tint
        )
    }
}

@Composable
fun MealBadge(meal: MealInstruction, modifier: Modifier = Modifier) {
    if (meal == MealInstruction.NONE) return
    MetaChip(
        text = meal.shortLabel,
        tint = PillPalette.CyanAccent,
        modifier = modifier
    )
}

@Composable
fun SnoozePickerDialog(
    title: String,
    subtitle: String? = null,
    onSelectMinutes: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val options = listOf(
        5 to "5 min",
        10 to "10 min",
        15 to "15 min",
        30 to "30 min",
        60 to "1 hour"
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = PillPalette.CardDark,
        title = { Text(title, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                subtitle?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = PillPalette.TextSecondary)
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        options.take(3).forEach { (mins, label) ->
                            OutlinedButton(
                                onClick = { onSelectMinutes(mins) },
                                modifier = Modifier.weight(1f),
                                border = BorderStroke(1.dp, PillPalette.BorderBright),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = PillPalette.AmberDue)
                            ) {
                                Text(label, maxLines = 1)
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        options.drop(3).forEach { (mins, label) ->
                            OutlinedButton(
                                onClick = { onSelectMinutes(mins) },
                                modifier = Modifier.weight(1f),
                                border = BorderStroke(1.dp, PillPalette.BorderBright),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = PillPalette.AmberDue)
                            ) {
                                Text(label, maxLines = 1)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

// ---------- Formatting helpers ----------

fun minutesLabel(min: Int): String {
    val h = (min / 60).coerceIn(0, 23)
    val m = (min % 60).coerceIn(0, 59)
    val ampm = if (h < 12) "AM" else "PM"
    val h12 = when {
        h == 0 -> 12
        h > 12 -> h - 12
        else -> h
    }
    return "$h12:${m.toString().padStart(2, '0')} $ampm"
}

fun timeOfDayLabel(min: Int): String = when (min / 60) {
    in 5..11 -> "Morning"
    in 12..16 -> "Afternoon"
    in 17..20 -> "Evening"
    else -> "Night"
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

fun timeLabelFromMillis(millis: Long): String =
    SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(millis))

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

fun durationAgoLabel(minutes: Long): String {
    val h = minutes / 60
    val m = minutes % 60
    return when {
        minutes < 1 -> "just now"
        h > 0 && m > 0 -> "${h}h ${m}m ago"
        h > 0 -> "${h}h ago"
        else -> "${m}m ago"
    }
}

fun formatIntervalLabel(minutes: Int): String {
    val h = minutes / 60
    val m = minutes % 60
    return when {
        h > 0 && m > 0 -> "${h}h ${m}m"
        h > 0 -> "${h}h"
        else -> "${m}m"
    }
}
