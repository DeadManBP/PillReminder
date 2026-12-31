package ca.pillreminder.data

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.io.OutputStream

/**
 * All data lives on-device in SharedPreferences as JSON. No account, no network.
 */
class MedStore(ctx: Context) {

    private val prefs: SharedPreferences =
        ctx.applicationContext.getSharedPreferences("pillreminder", Context.MODE_PRIVATE)

    // ---------- Medications ----------

    fun loadMeds(): List<Medication> = synchronized(STORE_LOCK) {
        val out = mutableListOf<Medication>()
        val arr = JSONArray(prefs.getString(KEY_MEDS, "[]"))
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val days = mutableSetOf<Int>()
            val daysArr = o.optJSONArray("days")
            if (daysArr != null) for (j in 0 until daysArr.length()) days.add(daysArr.optInt(j))
            val times = mutableListOf<Int>()
            val timesArr = o.optJSONArray("times")
            if (timesArr != null) for (j in 0 until timesArr.length()) times.add(timesArr.optInt(j))
            out.add(
                Medication(
                    id = o.optString("id"),
                    name = o.optString("name"),
                    dose = o.optString("dose"),
                    tabletsPerDose = o.optInt("tabletsPerDose", 1).coerceAtLeast(1),
                    timesMinutes = times.sorted(),
                    daysOfWeek = days,
                    active = o.optBoolean("active", true),
                    notes = o.optString("notes"),
                    pillsRemaining = if (o.isNull("pillsRemaining")) null else o.optInt("pillsRemaining"),
                    refillThreshold = if (o.isNull("refillThreshold")) null else o.optInt("refillThreshold"),
                    shape = PillShape.fromName(o.optString("shape", "")),
                    color = PillColor.fromName(o.optString("color", "")),
                    mealInstruction = MealInstruction.fromName(o.optString("mealInstruction", "")),
                    isAsNeeded = o.optBoolean("isAsNeeded", false),
                    prnMinIntervalMinutes = if (o.isNull("prnMinIntervalMinutes")) null else o.optInt("prnMinIntervalMinutes"),
                    prnMaxDailyDoses = if (o.isNull("prnMaxDailyDoses")) null else o.optInt("prnMaxDailyDoses"),
                    fullScreenAlarm = o.optBoolean("fullScreenAlarm", true),
                    alarmStyleOverride = if (o.isNull("alarmStyleOverride")) null else AlarmStyle.fromNullableName(o.optString("alarmStyleOverride", ""))
                )
            )
        }
        out
    }

    fun saveMeds(meds: List<Medication>) = synchronized(STORE_LOCK) {
        val arr = JSONArray()
        for (m in meds) {
            val daysArr = JSONArray()
            for (d in m.daysOfWeek) daysArr.put(d)
            val timesArr = JSONArray()
            for (t in m.timesMinutes) timesArr.put(t)
            val jo = JSONObject()
                .put("id", m.id)
                .put("name", m.name)
                .put("dose", m.dose)
                .put("tabletsPerDose", m.tabletsPerDose.coerceAtLeast(1))
                .put("times", timesArr)
                .put("days", daysArr)
                .put("active", m.active)
                .put("notes", m.notes)
                .put("shape", m.shape.name)
                .put("color", m.color.name)
                .put("mealInstruction", m.mealInstruction.name)
                .put("isAsNeeded", m.isAsNeeded)
                .put("fullScreenAlarm", m.fullScreenAlarm)
            if (m.pillsRemaining != null) jo.put("pillsRemaining", m.pillsRemaining) else jo.put("pillsRemaining", JSONObject.NULL)
            if (m.refillThreshold != null) jo.put("refillThreshold", m.refillThreshold) else jo.put("refillThreshold", JSONObject.NULL)
            if (m.prnMinIntervalMinutes != null) jo.put("prnMinIntervalMinutes", m.prnMinIntervalMinutes) else jo.put("prnMinIntervalMinutes", JSONObject.NULL)
            if (m.prnMaxDailyDoses != null) jo.put("prnMaxDailyDoses", m.prnMaxDailyDoses) else jo.put("prnMaxDailyDoses", JSONObject.NULL)
            if (m.alarmStyleOverride != null) jo.put("alarmStyleOverride", m.alarmStyleOverride.name) else jo.put("alarmStyleOverride", JSONObject.NULL)
            arr.put(jo)
        }
        prefs.edit().putString(KEY_MEDS, arr.toString()).apply()
    }

    fun getMed(id: String): Medication? = loadMeds().find { it.id == id }

    fun upsertMed(med: Medication) = synchronized(STORE_LOCK) {
        val meds = loadMeds().toMutableList()
        val i = meds.indexOfFirst { it.id == med.id }
        if (i >= 0) meds[i] = med else meds.add(med)
        saveMeds(meds)
    }

    fun deleteMed(id: String) = synchronized(STORE_LOCK) {
        saveMeds(loadMeds().filterNot { it.id == id })
    }

    /**
     * Decrement pill inventory after a dose is taken.
     * @return Pair(crossedLowThreshold, hitZero) for refill notifications.
     */
    fun decrementPills(medId: String, amount: Int = 1): Pair<Boolean, Boolean> = synchronized(STORE_LOCK) {
        val med = getMed(medId) ?: return@synchronized false to false
        val old = med.pillsRemaining ?: return@synchronized false to false
        val new = (old - amount.coerceAtLeast(1)).coerceAtLeast(0)
        upsertMed(med.copy(pillsRemaining = new))
        val threshold = med.refillThreshold
        val crossedLow = threshold != null && old > threshold && new <= threshold
        val hitZero = old > 0 && new == 0
        crossedLow to hitZero
    }

    /** Restore pill inventory if a logged TAKEN dose is undone. */
    fun incrementPills(medId: String, amount: Int = 1) = synchronized(STORE_LOCK) {
        val med = getMed(medId) ?: return@synchronized
        val old = med.pillsRemaining ?: return@synchronized
        upsertMed(med.copy(pillsRemaining = old + amount.coerceAtLeast(1)))
    }

    // ---------- Dose log ----------

    fun logDose(event: DoseEvent) = synchronized(STORE_LOCK) {
        val arr = JSONArray(prefs.getString(KEY_LOG, "[]"))
        arr.put(
            JSONObject()
                .put("id", event.id)
                .put("medId", event.medId)
                .put("medName", event.medName)
                .put("dose", event.dose)
                .put("scheduledAt", event.scheduledAt)
                .put("status", event.status)
                .put("actedAt", event.actedAt)
                .put("tabletsTaken", event.tabletsTaken.coerceAtLeast(1))
                .put("isAsNeeded", event.isAsNeeded)
        )
        while (arr.length() > MAX_LOG) arr.remove(0)
        prefs.edit().putString(KEY_LOG, arr.toString()).apply()
    }

    fun removeLogEvent(eventId: String): DoseEvent? = synchronized(STORE_LOCK) {
        val arr = JSONArray(prefs.getString(KEY_LOG, "[]"))
        val kept = JSONArray()
        var removed: DoseEvent? = null
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optString("id") == eventId && removed == null) {
                removed = parseEvent(o)
            } else {
                kept.put(o)
            }
        }
        if (removed != null) {
            prefs.edit().putString(KEY_LOG, kept.toString()).apply()
        }
        removed
    }

    fun loadLog(limit: Int = MAX_LOG): List<DoseEvent> = synchronized(STORE_LOCK) {
        val out = mutableListOf<DoseEvent>()
        val arr = JSONArray(prefs.getString(KEY_LOG, "[]"))
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out.add(parseEvent(o))
        }
        out.sortedByDescending { it.actedAt }.take(limit)
    }

    private fun parseEvent(o: JSONObject) = DoseEvent(
        id = o.optString("id"),
        medId = o.optString("medId"),
        medName = o.optString("medName"),
        dose = o.optString("dose"),
        scheduledAt = o.optLong("scheduledAt"),
        status = o.optString("status"),
        actedAt = o.optLong("actedAt"),
        tabletsTaken = o.optInt("tabletsTaken", 1).coerceAtLeast(1),
        isAsNeeded = o.optBoolean("isAsNeeded", false)
    )

    fun findLog(medId: String, scheduledAt: Long): DoseEvent? =
        loadLog(MAX_LOG).find { it.medId == medId && it.scheduledAt == scheduledAt }

    // ---------- Pending (unacknowledged / snoozed) doses ----------

    fun getPendingList(): List<PendingDose> = synchronized(STORE_LOCK) {
        val rawList = prefs.getString(KEY_PENDING_LIST, null)
        if (rawList != null) {
            val arr = JSONArray(rawList)
            val out = mutableListOf<PendingDose>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                out.add(parsePending(o))
            }
            return@synchronized out
        }
        val legacyRaw = prefs.getString(KEY_PENDING, null) ?: return@synchronized emptyList()
        val legacy = parsePending(JSONObject(legacyRaw))
        savePendingList(listOf(legacy))
        prefs.edit().remove(KEY_PENDING).apply()
        listOf(legacy)
    }

    private fun parsePending(o: JSONObject) = PendingDose(
        medId = o.optString("medId"),
        timeIndex = o.optInt("timeIndex"),
        scheduledAt = o.optLong("scheduledAt"),
        nagCount = o.optInt("nagCount"),
        snoozedUntil = if (o.isNull("snoozedUntil")) null else o.optLong("snoozedUntil")
    )

    private fun savePendingList(list: List<PendingDose>) {
        val arr = JSONArray()
        for (p in list) {
            val jo = JSONObject()
                .put("medId", p.medId)
                .put("timeIndex", p.timeIndex)
                .put("scheduledAt", p.scheduledAt)
                .put("nagCount", p.nagCount)
            if (p.snoozedUntil != null) jo.put("snoozedUntil", p.snoozedUntil)
            else jo.put("snoozedUntil", JSONObject.NULL)
            arr.put(jo)
        }
        prefs.edit()
            .putString(KEY_PENDING_LIST, arr.toString())
            .remove(KEY_PENDING)
            .apply()
    }

    fun findPending(medId: String, timeIndex: Int): PendingDose? = synchronized(STORE_LOCK) {
        getPendingList().find { it.medId == medId && it.timeIndex == timeIndex }
    }

    fun upsertPending(p: PendingDose) = synchronized(STORE_LOCK) {
        val list = getPendingList().toMutableList()
        val idx = list.indexOfFirst { it.medId == p.medId && it.timeIndex == p.timeIndex }
        if (idx >= 0) list[idx] = p else list.add(p)
        savePendingList(list)
    }

    fun removePending(medId: String, timeIndex: Int) = synchronized(STORE_LOCK) {
        val current = getPendingList()
        val filtered = current.filterNot { it.medId == medId && it.timeIndex == timeIndex }
        if (filtered.size != current.size) {
            savePendingList(filtered)
        }
    }

    fun removeAllPendingForMed(medId: String) = synchronized(STORE_LOCK) {
        val current = getPendingList()
        val filtered = current.filterNot { it.medId == medId }
        if (filtered.size != current.size) {
            savePendingList(filtered)
        }
    }

    fun getPending(): PendingDose? = getPendingList().firstOrNull()

    fun setPending(p: PendingDose) = upsertPending(p)

    fun clearPending() = synchronized(STORE_LOCK) {
        prefs.edit().remove(KEY_PENDING).remove(KEY_PENDING_LIST).apply()
    }

    // ---------- One-time daily dose overrides ----------

    private fun overrideKey(medId: String, timeIndex: Int, dateStr: String) =
        "$medId#$timeIndex#$dateStr"

    fun getDoseOverride(medId: String, timeIndex: Int, dateStr: String): Int? = synchronized(STORE_LOCK) {
        val raw = prefs.getString(KEY_OVERRIDES, null) ?: return@synchronized null
        val o = JSONObject(raw)
        val k = overrideKey(medId, timeIndex, dateStr)
        if (o.has(k)) o.optInt(k) else null
    }

    fun getAllOverridesForDate(dateStr: String): Map<Pair<String, Int>, Int> = synchronized(STORE_LOCK) {
        val raw = prefs.getString(KEY_OVERRIDES, null) ?: return@synchronized emptyMap()
        val o = JSONObject(raw)
        val out = mutableMapOf<Pair<String, Int>, Int>()
        val keys = o.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val parts = k.split("#")
            if (parts.size == 3 && parts[2] == dateStr) {
                val idx = parts[1].toIntOrNull() ?: continue
                out[parts[0] to idx] = o.optInt(k)
            }
        }
        out
    }

    fun setDoseOverride(medId: String, timeIndex: Int, dateStr: String, minutes: Int) = synchronized(STORE_LOCK) {
        val raw = prefs.getString(KEY_OVERRIDES, null)
        val o = if (raw != null) JSONObject(raw) else JSONObject()
        val keys = o.keys()
        val toRemove = mutableListOf<String>()
        while (keys.hasNext()) {
            val k = keys.next()
            val datePart = k.substringAfterLast("#")
            if (datePart < dateStr) toRemove.add(k)
        }
        for (k in toRemove) o.remove(k)
        o.put(overrideKey(medId, timeIndex, dateStr), minutes)
        prefs.edit().putString(KEY_OVERRIDES, o.toString()).apply()
    }

    fun clearDoseOverride(medId: String, timeIndex: Int, dateStr: String) = synchronized(STORE_LOCK) {
        val raw = prefs.getString(KEY_OVERRIDES, null) ?: return@synchronized
        val o = JSONObject(raw)
        o.remove(overrideKey(medId, timeIndex, dateStr))
        prefs.edit().putString(KEY_OVERRIDES, o.toString()).apply()
    }

    // ---------- Notification & alarm settings ----------

    fun getNotifSoundUri(): String? = prefs.getString(KEY_SOUND, null)

    fun setNotifSoundUri(uri: String?) {
        prefs.edit().putString(KEY_SOUND, uri).apply()
    }

    fun isVibrationEnabled(): Boolean = prefs.getBoolean(KEY_VIBRATION, true)

    fun setVibrationEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_VIBRATION, enabled).apply()
    }

    fun isFullScreenAlertsEnabled(): Boolean = prefs.getBoolean(KEY_FULLSCREEN_ALERTS, true)

    fun setFullScreenAlertsEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_FULLSCREEN_ALERTS, enabled).apply()
    }

    fun getAlarmStyle(): AlarmStyle =
        AlarmStyle.fromName(prefs.getString(KEY_ALARM_STYLE, AlarmStyle.CALM_PULSE.name))

    fun setAlarmStyle(style: AlarmStyle) {
        prefs.edit().putString(KEY_ALARM_STYLE, style.name).apply()
    }

    fun getAlarmAudioMode(): AlarmAudioMode =
        AlarmAudioMode.fromName(prefs.getString(KEY_ALARM_AUDIO_MODE, AlarmAudioMode.CONTINUOUS_RING.name))

    fun setAlarmAudioMode(mode: AlarmAudioMode) {
        prefs.edit().putString(KEY_ALARM_AUDIO_MODE, mode.name).apply()
    }

    fun getDefaultSnoozeMinutes(): Int = prefs.getInt(KEY_DEFAULT_SNOOZE_MIN, 10).coerceIn(1, 120)

    fun setDefaultSnoozeMinutes(minutes: Int) {
        prefs.edit().putInt(KEY_DEFAULT_SNOOZE_MIN, minutes.coerceIn(1, 120)).apply()
    }

    fun getChannelConfigHash(): String? = prefs.getString(KEY_CHANNEL_HASH, null)

    fun setChannelConfigHash(hash: String) {
        prefs.edit().putString(KEY_CHANNEL_HASH, hash).apply()
    }

    // ---------- Backup and restore ----------

    fun writeBackup(output: OutputStream) = synchronized(STORE_LOCK) {
        val values = JSONObject()
        prefs.all.forEach { (key, value) ->
            val entry = JSONObject()
            when (value) {
                is String -> entry.put("type", "string").put("value", value)
                is Boolean -> entry.put("type", "boolean").put("value", value)
                is Int -> entry.put("type", "int").put("value", value)
                is Long -> entry.put("type", "long").put("value", value)
                is Float -> entry.put("type", "float").put("value", value.toDouble())
                is Set<*> -> {
                    val items = JSONArray()
                    value.filterIsInstance<String>().forEach { items.put(it) }
                    entry.put("type", "string_set").put("value", items)
                }
                else -> return@forEach
            }
            values.put(key, entry)
        }

        val backup = JSONObject()
            .put("format", BACKUP_FORMAT)
            .put("version", BACKUP_VERSION)
            .put("createdAt", System.currentTimeMillis())
            .put("preferences", values)

        output.write(backup.toString(2).toByteArray(Charsets.UTF_8))
        output.flush()
    }

    fun restoreBackup(input: InputStream) = synchronized(STORE_LOCK) {
        val root = JSONObject(input.bufferedReader(Charsets.UTF_8).use { it.readText() })
        require(root.optString("format") == BACKUP_FORMAT) {
            "This file is not a Pill Reminder backup."
        }
        require(root.optInt("version") == BACKUP_VERSION) {
            "This backup version is not supported."
        }

        val values = root.optJSONObject("preferences")
            ?: throw IllegalArgumentException("Backup data is missing.")

        val medsEntry = values.optJSONObject(KEY_MEDS)
            ?: throw IllegalArgumentException("The backup does not contain medication data.")
        require(medsEntry.optString("type") == "string") {
            "The medication data in this backup is invalid."
        }
        JSONArray(medsEntry.optString("value", "[]"))

        values.optJSONObject(KEY_LOG)?.let { logEntry ->
            if (logEntry.optString("type") == "string") {
                JSONArray(logEntry.optString("value", "[]"))
            }
        }

        val editor = prefs.edit().clear()
        val keys = values.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val entry = values.optJSONObject(key) ?: continue
            when (entry.optString("type")) {
                "string" -> editor.putString(key, entry.optString("value"))
                "boolean" -> editor.putBoolean(key, entry.optBoolean("value"))
                "int" -> editor.putInt(key, entry.optInt("value"))
                "long" -> editor.putLong(key, entry.optLong("value"))
                "float" -> editor.putFloat(key, entry.optDouble("value").toFloat())
                "string_set" -> {
                    val items = entry.optJSONArray("value") ?: JSONArray()
                    val set = mutableSetOf<String>()
                    for (i in 0 until items.length()) set.add(items.optString(i))
                    editor.putStringSet(key, set)
                }
            }
        }
        check(editor.commit()) { "Android could not save the restored backup." }
    }

    companion object {
        private val STORE_LOCK = Any()
        private const val KEY_MEDS = "meds_v1"
        private const val KEY_LOG = "log_v1"
        private const val KEY_PENDING = "pending_v1"
        private const val KEY_PENDING_LIST = "pending_list_v1"
        private const val KEY_OVERRIDES = "dose_overrides_v1"
        private const val KEY_SOUND = "notif_sound_v1"
        private const val KEY_VIBRATION = "notif_vibration_v1"
        private const val KEY_FULLSCREEN_ALERTS = "fullscreen_alerts_v1"
        private const val KEY_ALARM_STYLE = "alarm_style_v1"
        private const val KEY_ALARM_AUDIO_MODE = "alarm_audio_mode_v1"
        private const val KEY_DEFAULT_SNOOZE_MIN = "default_snooze_min_v1"
        private const val KEY_CHANNEL_HASH = "notif_channel_hash_v1"
        private const val MAX_LOG = 2000
        private const val BACKUP_FORMAT = "ca.pillreminder.backup"
        private const val BACKUP_VERSION = 1
    }
}
