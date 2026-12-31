package ca.pillreminder.alarm

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import ca.pillreminder.data.DoseEvent
import ca.pillreminder.data.MedStore
import ca.pillreminder.widget.PillWidgetProvider

/**
 * Handles the Taken / Snooze / Skip buttons on dose notifications and widgets.
 */
class DoseActionReceiver : BroadcastReceiver() {

    override fun onReceive(ctx: Context, intent: Intent) {
        val medId = intent.getStringExtra(AlarmScheduler.EXTRA_MED_ID) ?: return
        val timeIndex = intent.getIntExtra(AlarmScheduler.EXTRA_TIME_INDEX, -1)
        if (timeIndex < 0) return
        val scheduledAt =
            intent.getLongExtra(AlarmScheduler.EXTRA_SCHEDULED_AT, System.currentTimeMillis())

        val store = MedStore(ctx.applicationContext)
        val med = store.getMed(medId)

        when (intent.action) {
            ACTION_TAKEN -> {
                if (med != null) {
                    val existing = store.findLog(medId, scheduledAt)
                    if (existing == null || existing.status != DoseEvent.TAKEN) {
                        if (existing != null) store.removeLogEvent(existing.id)
                        store.logDose(
                            DoseEvent(
                                medId = medId,
                                medName = med.name,
                                dose = med.dose,
                                scheduledAt = scheduledAt,
                                status = DoseEvent.TAKEN,
                                tabletsTaken = med.tabletsPerDose
                            )
                        )
                        val (crossedLow, hitZero) = store.decrementPills(medId, med.tabletsPerDose)
                        if (crossedLow || hitZero) {
                            store.getMed(medId)?.let { updated ->
                                NotificationHelper.showRefillAlert(ctx, updated, hitZero)
                            }
                        }
                    }
                }
                finishDose(ctx, store, medId, timeIndex, scheduledAt)
            }
            ACTION_SKIP -> {
                if (med != null && store.findLog(medId, scheduledAt) == null) {
                    store.logDose(
                        DoseEvent(
                            medId = medId,
                            medName = med.name,
                            dose = med.dose,
                            scheduledAt = scheduledAt,
                            status = DoseEvent.SKIPPED,
                            tabletsTaken = med.tabletsPerDose
                        )
                    )
                }
                finishDose(ctx, store, medId, timeIndex, scheduledAt)
            }
            ACTION_SNOOZE -> {
                val mins = intent.getIntExtra(
                    EXTRA_SNOOZE_MINUTES,
                    store.getDefaultSnoozeMinutes()
                ).toLong().coerceAtLeast(1L)
                NotificationHelper.cancel(ctx, medId, timeIndex)
                AlarmScheduler.snooze(ctx, medId, timeIndex, scheduledAt, mins)
                AlarmScheduler.notifyPendingChanged(ctx)
                PillWidgetProvider.refreshAll(ctx)
            }
        }
    }

    private fun finishDose(
        ctx: Context,
        store: MedStore,
        medId: String,
        timeIndex: Int,
        scheduledAt: Long
    ) {
        val pending = store.findPending(medId, timeIndex)
        if (pending == null || pending.scheduledAt == scheduledAt) {
            store.removePending(medId, timeIndex)
            AlarmScheduler.cancelNag(ctx, medId, timeIndex)
            AlarmScheduler.cancelSnoozeAlarm(ctx, medId, timeIndex)
            NotificationHelper.cancel(ctx, medId, timeIndex)
        }
        AlarmScheduler.scheduleNextOccurrence(ctx, medId, timeIndex, scheduledAt)
        AlarmScheduler.notifyPendingChanged(ctx)
        PillWidgetProvider.refreshAll(ctx)
    }

    companion object {
        const val ACTION_TAKEN = "ca.pillreminder.action.TAKEN"
        const val ACTION_SNOOZE = "ca.pillreminder.action.SNOOZE"
        const val ACTION_SKIP = "ca.pillreminder.action.SKIP"
        const val EXTRA_SNOOZE_MINUTES = "snooze_minutes"

        fun actionIntent(
            ctx: Context,
            action: String,
            medId: String,
            timeIndex: Int,
            scheduledAt: Long,
            snoozeMinutes: Int? = null
        ): PendingIntent {
            val intent = Intent(ctx, DoseActionReceiver::class.java)
                .setAction(action)
                .putExtra(AlarmScheduler.EXTRA_MED_ID, medId)
                .putExtra(AlarmScheduler.EXTRA_TIME_INDEX, timeIndex)
                .putExtra(AlarmScheduler.EXTRA_SCHEDULED_AT, scheduledAt)
            if (snoozeMinutes != null) {
                intent.putExtra(EXTRA_SNOOZE_MINUTES, snoozeMinutes)
            }
            val rc = AlarmScheduler.requestCode(medId, timeIndex) + when (action) {
                ACTION_TAKEN -> 100_000_000
                ACTION_SNOOZE -> 200_000_000
                else -> 300_000_000
            }
            return PendingIntent.getBroadcast(
                ctx, rc, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
    }
}
