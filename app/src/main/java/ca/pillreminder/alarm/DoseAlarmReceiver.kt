package ca.pillreminder.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import ca.pillreminder.data.DoseEvent
import ca.pillreminder.data.MedStore
import ca.pillreminder.data.PendingDose
import ca.pillreminder.widget.PillWidgetProvider

/**
 * Fires when a dose is due (or a nag re-fires). Tracks pending doses, shows the
 * full-screen alarm / persistent notification, arms the next nag, and refreshes widgets.
 */
class DoseAlarmReceiver : BroadcastReceiver() {

    override fun onReceive(ctx: Context, intent: Intent) {
        val medId = intent.getStringExtra(AlarmScheduler.EXTRA_MED_ID) ?: return
        val timeIndex = intent.getIntExtra(AlarmScheduler.EXTRA_TIME_INDEX, -1)
        if (timeIndex < 0) return
        val scheduledAt =
            intent.getLongExtra(AlarmScheduler.EXTRA_SCHEDULED_AT, System.currentTimeMillis())
        val isNag = intent.action == AlarmScheduler.ACTION_NAG
        val isSnooze = intent.getBooleanExtra(AlarmScheduler.EXTRA_SNOOZE, false)

        val store = MedStore(ctx.applicationContext)
        val med = store.getMed(medId)
        if (med == null || !med.active || med.isAsNeeded || timeIndex >= med.timesMinutes.size) {
            store.removePending(medId, timeIndex)
            NotificationHelper.cancel(ctx, medId, timeIndex)
            AlarmScheduler.notifyPendingChanged(ctx)
            PillWidgetProvider.refreshAll(ctx)
            return
        }

        // Guard against firing if this occurrence was already logged early or handled.
        if (store.findLog(medId, scheduledAt) != null) {
            store.removePending(medId, timeIndex)
            NotificationHelper.cancel(ctx, medId, timeIndex)
            AlarmScheduler.notifyPendingChanged(ctx)
            PillWidgetProvider.refreshAll(ctx)
            return
        }

        if (isNag) {
            val pending = store.findPending(medId, timeIndex)
            if (pending == null ||
                pending.scheduledAt != scheduledAt ||
                pending.snoozedUntil != null
            ) return

            if (pending.nagCount < AlarmScheduler.MAX_NAGS) {
                val updated = pending.copy(nagCount = pending.nagCount + 1)
                store.upsertPending(updated)
                NotificationHelper.showDose(
                    ctx, med, timeIndex, scheduledAt, updated.nagCount, triggerFullScreen = true
                )
                AlarmScheduler.setAlarm(
                    ctx, medId, timeIndex,
                    System.currentTimeMillis() + AlarmScheduler.NAG_DELAY_MIN * 60_000L,
                    AlarmScheduler.ACTION_NAG, false, scheduledAt
                )
            } else {
                store.logDose(
                    DoseEvent(
                        medId = medId,
                        medName = med.name,
                        dose = med.dose,
                        scheduledAt = scheduledAt,
                        status = DoseEvent.MISSED,
                        tabletsTaken = med.tabletsPerDose
                    )
                )
                store.removePending(medId, timeIndex)
                NotificationHelper.cancel(ctx, medId, timeIndex)
            }
            AlarmScheduler.notifyPendingChanged(ctx)
            PillWidgetProvider.refreshAll(ctx)
            return
        }

        // Fresh dose alarm (or snooze re-fire).
        if (!isSnooze) {
            store.upsertPending(
                PendingDose(
                    medId = medId,
                    timeIndex = timeIndex,
                    scheduledAt = scheduledAt,
                    nagCount = 0,
                    snoozedUntil = null
                )
            )
            AlarmScheduler.scheduleNextOccurrence(ctx, medId, timeIndex, scheduledAt)
        } else {
            val existing = store.findPending(medId, timeIndex)
            store.upsertPending(
                PendingDose(
                    medId = medId,
                    timeIndex = timeIndex,
                    scheduledAt = scheduledAt,
                    nagCount = existing?.nagCount ?: 0,
                    snoozedUntil = null
                )
            )
        }

        NotificationHelper.showDose(ctx, med, timeIndex, scheduledAt, 0, triggerFullScreen = true)
        AlarmScheduler.setAlarm(
            ctx, medId, timeIndex,
            System.currentTimeMillis() + AlarmScheduler.NAG_DELAY_MIN * 60_000L,
            AlarmScheduler.ACTION_NAG, false, scheduledAt
        )
        AlarmScheduler.notifyPendingChanged(ctx)
        PillWidgetProvider.refreshAll(ctx)
    }
}
