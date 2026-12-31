package ca.pillreminder.data

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

enum class DoseStatus {
    DUE,
    SNOOZED,
    OPEN,
    UPCOMING,
    TAKEN,
    SKIPPED,
    MISSED
}

enum class DayAdherence {
    NONE,
    SCHEDULED,
    COMPLETE,
    PARTIAL,
    MISSED
}

data class ScheduledDoseItem(
    val med: Medication,
    val timeIndex: Int,
    val scheduledAt: Long,
    val effectiveMinutes: Int,
    val originalMinutes: Int,
    val overrideMinutes: Int?,
    val status: DoseStatus,
    val logEvent: DoseEvent? = null,
    val pending: PendingDose? = null
)

data class PrnMedStatus(
    val med: Medication,
    val lastTakenAt: Long?,
    val takenTodayCount: Int,
    val minutesSinceLast: Long?,
    val tooSoon: Boolean,
    val atDailyMax: Boolean
)

data class AdherenceSummary(
    val sevenDayPercent: Int?,
    val thirtyDayPercent: Int?,
    val streakDays: Int,
    val takenCount: Int,
    val skippedCount: Int,
    val missedCount: Int,
    val dailyRates: List<Pair<String, Float?>>
)

object AdherenceCalculator {

    fun dayKey(millis: Long): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(millis))

    fun startOfDayMillis(millis: Long): Long {
        val c = Calendar.getInstance().apply {
            timeInMillis = millis
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return c.timeInMillis
    }

    fun addDays(dayStartMillis: Long, deltaDays: Int): Long {
        val c = Calendar.getInstance().apply {
            timeInMillis = dayStartMillis
            add(Calendar.DAY_OF_YEAR, deltaDays)
        }
        return c.timeInMillis
    }

    /** Returns the Monday..Sunday start-of-day timestamps for the week containing [anchorMillis]. */
    fun weekDaysMonToSun(anchorMillis: Long): List<Long> {
        val c = Calendar.getInstance().apply {
            timeInMillis = startOfDayMillis(anchorMillis)
            val dow = get(Calendar.DAY_OF_WEEK)
            val offsetFromMonday = when (dow) {
                Calendar.MONDAY -> 0
                Calendar.TUESDAY -> -1
                Calendar.WEDNESDAY -> -2
                Calendar.THURSDAY -> -3
                Calendar.FRIDAY -> -4
                Calendar.SATURDAY -> -5
                Calendar.SUNDAY -> -6
                else -> 0
            }
            add(Calendar.DAY_OF_YEAR, offsetFromMonday)
        }
        return (0 until 7).map { i ->
            val day = (c.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, i) }
            day.timeInMillis
        }
    }

    fun computeDosesForDate(
        meds: List<Medication>,
        log: List<DoseEvent>,
        pendingList: List<PendingDose>,
        overridesForDate: Map<Pair<String, Int>, Int>,
        dayMillis: Long,
        now: Long = System.currentTimeMillis()
    ): List<ScheduledDoseItem> {
        val targetCal = Calendar.getInstance().apply {
            timeInMillis = startOfDayMillis(dayMillis)
        }
        val targetDow = targetCal.get(Calendar.DAY_OF_WEEK)
        val targetKey = dayKey(targetCal.timeInMillis)
        val todayKey = dayKey(now)
        val rel = targetKey.compareTo(todayKey)

        val out = mutableListOf<ScheduledDoseItem>()
        for (med in meds) {
            if (!med.active || med.isAsNeeded) continue
            if (med.daysOfWeek.isNotEmpty() && targetDow !in med.daysOfWeek) continue
            med.timesMinutes.forEachIndexed { idx, origMin ->
                val overrideMin = if (rel == 0) overridesForDate[med.id to idx] else null
                val useMin = overrideMin ?: origMin
                val slotCal = (targetCal.clone() as Calendar).apply {
                    set(Calendar.HOUR_OF_DAY, useMin / 60)
                    set(Calendar.MINUTE, useMin % 60)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }
                val scheduledAt = slotCal.timeInMillis
                val logEvent = log.firstOrNull {
                    !it.isAsNeeded && it.medId == med.id && it.scheduledAt == scheduledAt
                }
                val pending = if (rel == 0) {
                    pendingList.firstOrNull {
                        it.medId == med.id && it.timeIndex == idx && dayKey(it.scheduledAt) == todayKey
                    }
                } else null

                val status = when {
                    logEvent != null -> when (logEvent.status) {
                        DoseEvent.TAKEN -> DoseStatus.TAKEN
                        DoseEvent.SKIPPED -> DoseStatus.SKIPPED
                        else -> DoseStatus.MISSED
                    }
                    rel == 0 && pending != null -> {
                        val sn = pending.snoozedUntil
                        if (sn != null && sn > now) DoseStatus.SNOOZED else DoseStatus.DUE
                    }
                    rel == 0 -> if (scheduledAt <= now) DoseStatus.OPEN else DoseStatus.UPCOMING
                    rel < 0 -> DoseStatus.MISSED
                    else -> DoseStatus.UPCOMING
                }

                out.add(
                    ScheduledDoseItem(
                        med = med,
                        timeIndex = idx,
                        scheduledAt = scheduledAt,
                        effectiveMinutes = useMin,
                        originalMinutes = origMin,
                        overrideMinutes = overrideMin,
                        status = status,
                        logEvent = logEvent,
                        pending = pending
                    )
                )
            }
        }
        return out.sortedWith(compareBy({ it.effectiveMinutes }, { it.med.name.lowercase(Locale.getDefault()) }))
    }

    fun computePrnStatuses(
        meds: List<Medication>,
        log: List<DoseEvent>,
        now: Long = System.currentTimeMillis()
    ): List<PrnMedStatus> {
        val todayKey = dayKey(now)
        return meds.filter { it.active && it.isAsNeeded }.map { med ->
            val medTakenEvents = log.filter { it.medId == med.id && it.status == DoseEvent.TAKEN }
            val lastTakenAt = medTakenEvents.maxOfOrNull { it.actedAt }
            val takenTodayCount = medTakenEvents.count { dayKey(it.actedAt) == todayKey }
            val minsSince = lastTakenAt?.let { ((now - it) / 60_000L).coerceAtLeast(0L) }
            val minInt = med.prnMinIntervalMinutes
            val tooSoon = minInt != null && minsSince != null && minsSince < minInt
            val maxDaily = med.prnMaxDailyDoses
            val atDailyMax = maxDaily != null && takenTodayCount >= maxDaily
            PrnMedStatus(
                med = med,
                lastTakenAt = lastTakenAt,
                takenTodayCount = takenTodayCount,
                minutesSinceLast = minsSince,
                tooSoon = tooSoon,
                atDailyMax = atDailyMax
            )
        }
    }

    fun computeDayAdherence(
        meds: List<Medication>,
        log: List<DoseEvent>,
        pendingList: List<PendingDose>,
        overridesToday: Map<Pair<String, Int>, Int>,
        dayMillis: Long,
        now: Long = System.currentTimeMillis()
    ): DayAdherence {
        val targetKey = dayKey(dayMillis)
        val todayKey = dayKey(now)
        val doses = computeDosesForDate(
            meds = meds,
            log = log,
            pendingList = pendingList,
            overridesForDate = if (targetKey == todayKey) overridesToday else emptyMap(),
            dayMillis = dayMillis,
            now = now
        )
        if (doses.isEmpty()) return DayAdherence.NONE
        if (targetKey > todayKey) return DayAdherence.SCHEDULED

        val earliestKey = log
            .filter { !it.isAsNeeded }
            .minOfOrNull { minOf(dayKey(it.scheduledAt), dayKey(it.actedAt)) }
        if (targetKey < todayKey && (earliestKey == null || targetKey < earliestKey)) {
            return DayAdherence.NONE
        }

        val takenCount = doses.count { it.status == DoseStatus.TAKEN }
        val missedCount = doses.count { it.status == DoseStatus.MISSED }
        return when {
            takenCount == doses.size -> DayAdherence.COMPLETE
            takenCount > 0 -> DayAdherence.PARTIAL
            targetKey == todayKey && doses.any {
                it.status == DoseStatus.DUE || it.status == DoseStatus.OPEN || it.status == DoseStatus.SNOOZED
            } -> DayAdherence.PARTIAL
            missedCount > 0 -> DayAdherence.MISSED
            else -> DayAdherence.SCHEDULED
        }
    }

    fun computeStreakDays(
        meds: List<Medication>,
        log: List<DoseEvent>,
        now: Long = System.currentTimeMillis()
    ): Int {
        val scheduledLog = log.filter { !it.isAsNeeded }
        if (scheduledLog.isEmpty()) return 0
        val earliestKey = scheduledLog.minOf { minOf(dayKey(it.scheduledAt), dayKey(it.actedAt)) }
        val todayStart = startOfDayMillis(now)

        var streak = 0
        // Walk backwards starting from yesterday up to 365 days.
        for (offset in 1..365) {
            val day = addDays(todayStart, -offset)
            val key = dayKey(day)
            if (key < earliestKey) break
            val doses = computeDosesForDate(
                meds = meds,
                log = scheduledLog,
                pendingList = emptyList(),
                overridesForDate = emptyMap(),
                dayMillis = day,
                now = now
            )
            if (doses.isEmpty()) continue
            if (doses.all { it.status == DoseStatus.TAKEN }) {
                streak++
            } else {
                break
            }
        }

        // Count today as well if every scheduled dose for today is already taken.
        val todayDoses = computeDosesForDate(
            meds = meds,
            log = scheduledLog,
            pendingList = emptyList(),
            overridesForDate = emptyMap(),
            dayMillis = todayStart,
            now = now
        )
        if (todayDoses.isNotEmpty() && todayDoses.all { it.status == DoseStatus.TAKEN }) {
            streak++
        }
        return streak
    }

    fun computeAdherenceSummary(
        meds: List<Medication>,
        log: List<DoseEvent>,
        now: Long = System.currentTimeMillis()
    ): AdherenceSummary {
        val scheduledLog = log.filter { !it.isAsNeeded }
        val todayStart = startOfDayMillis(now)
        val sevenStart = addDays(todayStart, -6)
        val thirtyStart = addDays(todayStart, -29)

        val log7 = scheduledLog.filter { it.actedAt >= sevenStart }
        val log30 = scheduledLog.filter { it.actedAt >= thirtyStart }

        val rate7 = if (log7.isEmpty()) null else {
            val t = log7.count { it.status == DoseEvent.TAKEN }
            ((t * 100f) / log7.size).toInt()
        }
        val rate30 = if (log30.isEmpty()) null else {
            val t = log30.count { it.status == DoseEvent.TAKEN }
            ((t * 100f) / log30.size).toInt()
        }

        val dailyRates = (6 downTo 0).map { back ->
            val d = addDays(todayStart, -back)
            val key = dayKey(d)
            val dayEvents = scheduledLog.filter { dayKey(it.actedAt) == key }
            val rate = if (dayEvents.isEmpty()) null else {
                dayEvents.count { it.status == DoseEvent.TAKEN }.toFloat() / dayEvents.size.toFloat()
            }
            val label = SimpleDateFormat("EEE", Locale.getDefault()).format(Date(d)).take(1)
            label to rate
        }

        return AdherenceSummary(
            sevenDayPercent = rate7,
            thirtyDayPercent = rate30,
            streakDays = computeStreakDays(meds, log, now),
            takenCount = scheduledLog.count { it.status == DoseEvent.TAKEN },
            skippedCount = scheduledLog.count { it.status == DoseEvent.SKIPPED },
            missedCount = scheduledLog.count { it.status == DoseEvent.MISSED },
            dailyRates = dailyRates
        )
    }
}
