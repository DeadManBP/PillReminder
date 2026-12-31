package ca.pillreminder.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object PillPalette {
    val BgObsidian = Color(0xFF07090E)
    val SurfaceDark = Color(0xFF0E121B)
    val CardDark = Color(0xFF141925)
    val CardElevated = Color(0xFF1C2333)
    val BorderSubtle = Color(0xFF232B3E)
    val BorderBright = Color(0xFF33415C)

    val TealPrimary = Color(0xFF2DD4BF)
    val TealMuted = Color(0xFF134E4A)
    val CyanAccent = Color(0xFF38BDF8)
    val EmeraldTaken = Color(0xFF34D399)
    val EmeraldSurface = Color(0xFF064E3B)
    val AmberDue = Color(0xFFFBBF24)
    val AmberSurface = Color(0xFF451A03)
    val RoseAlert = Color(0xFFFB7185)
    val RoseSurface = Color(0xFF4C0519)

    val TextPrimary = Color(0xFFF1F5F9)
    val TextSecondary = Color(0xFF94A3B8)
    val TextMuted = Color(0xFF64748B)
}

private val ObsidianColorScheme = darkColorScheme(
    primary = PillPalette.TealPrimary,
    onPrimary = Color(0xFF042F2E),
    primaryContainer = PillPalette.TealMuted,
    onPrimaryContainer = PillPalette.TealPrimary,
    secondary = PillPalette.TextSecondary,
    onSecondary = PillPalette.BgObsidian,
    secondaryContainer = PillPalette.CardElevated,
    onSecondaryContainer = PillPalette.TextPrimary,
    tertiary = PillPalette.AmberDue,
    onTertiary = Color(0xFF271700),
    background = PillPalette.BgObsidian,
    onBackground = PillPalette.TextPrimary,
    surface = PillPalette.SurfaceDark,
    onSurface = PillPalette.TextPrimary,
    surfaceVariant = PillPalette.CardDark,
    onSurfaceVariant = PillPalette.TextSecondary,
    surfaceContainer = PillPalette.SurfaceDark,
    surfaceContainerLow = PillPalette.BgObsidian,
    surfaceContainerHigh = PillPalette.CardElevated,
    outline = PillPalette.BorderSubtle,
    outlineVariant = PillPalette.BorderSubtle,
    error = PillPalette.RoseAlert,
    onError = Color(0xFF4C0519),
    errorContainer = PillPalette.RoseSurface,
    onErrorContainer = Color(0xFFFDA4AF)
)

@Composable
fun PillReminderTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = ObsidianColorScheme,
        content = content
    )
}
