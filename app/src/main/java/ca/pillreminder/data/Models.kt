package ca.pillreminder.data

import java.util.UUID
import kotlin.math.floor

/** Visual shape of a medication for quick recognition. */
enum class PillShape(val label: String) {
    CAPSULE("Capsule"),
    ROUND("Tablet"),
    OVAL("Oval"),
    LIQUID("Liquid"),
    INHALER("Inhaler"),
    PATCH("Patch");

    companion object {
        fun fromName(raw: String?): PillShape =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: CAPSULE
    }
}

/** Curated dark-mode friendly luminous accent colors for pills. */
enum class PillColor(val label: String, val hex: Long) {
    TEAL("Teal", 0xFF2DD4BF),
    CYAN("Cyan", 0xFF38BDF8),
    EMERALD("Emerald", 0xFF34D399),
    INDIGO("Indigo", 0xFF818CF8),
    VIOLET("Violet", 0xFFA78BFA),
    AMBER("Amber", 0xFFFBBF24),
    CORAL("Coral", 0xFFFB7185),
    SLATE("White", 0xFFCBD5E1);

    companion object {
        fun fromName(raw: String?): PillColor =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: TEAL
    }
}

/** Pill-taking meal guidance (strictly medication timing, no diet tracking). */
enum class MealInstruction(val label: String, val shortLabel: String) {
    NONE("Anytime", ""),
    BEFORE_MEAL("Before meal", "Before meal"),
    WITH_MEAL("With food", "With food"),
    AFTER_MEAL("After meal", "After meal"),
    EMPTY_STOMACH("Empty stomach", "Empty stomach");

    companion object {
        fun fromName(raw: String?): MealInstruction =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: NONE
    }
}

/** Visual presentation styles available for the full-screen alarm screen. */
enum class AlarmStyle(val label: String, val description: String) {
    CALM_PULSE("Calm Pulse", "Dark obsidian screen with a smooth breathing teal glow"),
    ANGRY_PILL("Urgent (Pillo)", "Escalating amber-to-crimson pulse with nagging reminder cues"),
    LARGE_PRINT("Large Print", "Oversized text and extra-tall buttons for quick half-asleep taps");

    companion object {
        fun fromName(raw: String?): AlarmStyle =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: CALM_PULSE

        fun fromNullableName(raw: String?): AlarmStyle? =
            if (raw.isNullOrBlank()) null
            else entries.firstOrNull { it.name.equals(raw, ignoreCase = true) }
    }
}

/** Audio behavior while the full-screen alarm screen is open. */
enum class AlarmAudioMode(val label: String, val description: String) {
    CONTINUOUS_RING("Continuous ring", "Loops alarm tone on Alarm volume until muted or handled"),
    SINGLE_CHIME("Single ring", "Rings once when triggered, then stays quiet on screen"),
    VISUAL_VIBRATE("Visual & vibrate only", "Silent screen alert with optional vibration");

    companion object {
        fun fromName(raw: String?): AlarmAudioMode =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: CONTINUOUS_RING
    }
}

/** One medication with scheduled daily times or as-needed (PRN) tracking. */
data class Medication(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val dose: String = "",
    /** Number of tablets/capsules consumed for each scheduled or PRN dose. */
    val tabletsPerDose: Int = 1,
    /** Minutes since midnight, sorted ascending (ignored when [isAsNeeded] is true). */
    val timesMinutes: List<Int> = emptyList(),
    /** Calendar.DAY_OF_WEEK values; empty = every day. */
    val daysOfWeek: Set<Int> = emptySet(),
    val active: Boolean = true,
    val notes: String = "",
    /** Pills remaining; null = not tracking inventory. */
    val pillsRemaining: Int? = null,
    /** Warn to refill when pillsRemaining <= this; null = no warning. */
    val refillThreshold: Int? = null,
    val shape: PillShape = PillShape.CAPSULE,
    val color: PillColor = PillColor.TEAL,
    val mealInstruction: MealInstruction = MealInstruction.NONE,
    /** As-needed (PRN) medication with no fixed alarm schedule. */
    val isAsNeeded: Boolean = false,
    /** Optional safety minimum spacing between PRN doses in minutes. */
    val prnMinIntervalMinutes: Int? = null,
    /** Optional max doses per calendar day for PRN medications. */
    val prnMaxDailyDoses: Int? = null,
    /** Whether alarms for this med open the full-screen alarm screen. */
    val fullScreenAlarm: Boolean = true,
    /** Optional per-medication full-screen alarm style override (null = use app default). */
    val alarmStyleOverride: AlarmStyle? = null
) {
    /** Approximate days of supply left based on weekly scheduled dose count, or null if N/A. */
    fun estimatedDaysRemaining(): Int? {
        val left = pillsRemaining ?: return null
        if (isAsNeeded || timesMinutes.isEmpty()) return null
        val daysPerWeek = if (daysOfWeek.isEmpty()) 7 else daysOfWeek.size.coerceAtLeast(1)
        val pillsPerWeek = timesMinutes.size * tabletsPerDose.coerceAtLeast(1) * daysPerWeek
        if (pillsPerWeek <= 0) return null
        val avgPerDay = pillsPerWeek / 7.0
        return floor(left / avgPerDay).toInt().coerceAtLeast(0)
    }
}

/** A logged dose outcome. */
data class DoseEvent(
    val id: String = UUID.randomUUID().toString(),
    val medId: String,
    val medName: String,
    val dose: String,
    val scheduledAt: Long,
    val status: String,
    val actedAt: Long = System.currentTimeMillis(),
    val tabletsTaken: Int = 1,
    val isAsNeeded: Boolean = false
) {
    companion object {
        const val TAKEN = "taken"
        const val SKIPPED = "skipped"
        const val MISSED = "missed"
    }
}

/** A scheduled dose whose alarm fired (or was snoozed) and hasn't been finalized yet. */
data class PendingDose(
    val medId: String,
    val timeIndex: Int,
    val scheduledAt: Long,
    val nagCount: Int = 0,
    /** Future epoch millis while snoozed, or null when actively due/ringing. */
    val snoozedUntil: Long? = null
)
