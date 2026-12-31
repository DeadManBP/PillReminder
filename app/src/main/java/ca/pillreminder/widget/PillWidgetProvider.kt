package ca.pillreminder.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import ca.pillreminder.MainActivity
import ca.pillreminder.R
import ca.pillreminder.alarm.AlarmScheduler
import ca.pillreminder.alarm.DoseActionReceiver
import ca.pillreminder.data.AdherenceCalculator
import ca.pillreminder.data.DoseStatus
import ca.pillreminder.data.MedStore
import ca.pillreminder.ui.countdownLabel
import ca.pillreminder.ui.minutesLabel
import ca.pillreminder.ui.timeLabelFromMillis

/**
 * Dark OLED home screen widget displaying today's adherence progress and next due/upcoming pills,
 * with a one-tap Take button for active due doses.
 */
class PillWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        for (widgetId in appWidgetIds) {
            updateWidget(context, appWidgetManager, widgetId)
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: android.os.Bundle?
    ) {
        updateWidget(context, appWidgetManager, appWidgetId)
    }

    companion object {
        private val ROW_IDS = intArrayOf(R.id.widget_row_1, R.id.widget_row_2, R.id.widget_row_3)
        private val TIME_IDS = intArrayOf(R.id.widget_time_1, R.id.widget_time_2, R.id.widget_time_3)
        private val TITLE_IDS = intArrayOf(R.id.widget_title_1, R.id.widget_title_2, R.id.widget_title_3)
        private val STATUS_IDS = intArrayOf(R.id.widget_status_1, R.id.widget_status_2, R.id.widget_status_3)
        private val TAKE_IDS = intArrayOf(R.id.widget_take_1, R.id.widget_take_2, R.id.widget_take_3)

        fun refreshAll(context: Context) {
            val appCtx = context.applicationContext
            val manager = AppWidgetManager.getInstance(appCtx)
            val ids = manager.getAppWidgetIds(ComponentName(appCtx, PillWidgetProvider::class.java))
            if (ids.isNotEmpty()) {
                for (id in ids) {
                    updateWidget(appCtx, manager, id)
                }
            }
        }

        private fun updateWidget(
            context: Context,
            manager: AppWidgetManager,
            widgetId: Int
        ) {
            val appCtx = context.applicationContext
            val store = MedStore(appCtx)
            val now = System.currentTimeMillis()
            val todayStr = AlarmScheduler.todayString(now)

            val doses = AdherenceCalculator.computeDosesForDate(
                meds = store.loadMeds(),
                log = store.loadLog(),
                pendingList = store.getPendingList(),
                overridesForDate = store.getAllOverridesForDate(todayStr),
                dayMillis = now,
                now = now
            )

            val views = RemoteViews(appCtx.packageName, R.layout.pill_widget)

            val openIntent = Intent(appCtx, MainActivity::class.java)
                .setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            val openPi = PendingIntent.getActivity(
                appCtx, 0, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_root, openPi)
            views.setOnClickPendingIntent(R.id.widget_header, openPi)

            val total = doses.size
            val taken = doses.count { it.status == DoseStatus.TAKEN }
            val allDone = total > 0 && taken == total
            views.setTextViewText(
                R.id.widget_progress,
                when {
                    total == 0 -> "No doses"
                    allDone -> "$taken/$total Done"
                    else -> "$taken/$total taken"
                }
            )
            views.setTextColor(
                R.id.widget_progress,
                if (allDone) 0xFF34D399.toInt() else 0xFF2DD4BF.toInt()
            )

            val actionable = doses.filter {
                it.status == DoseStatus.DUE || it.status == DoseStatus.OPEN ||
                    it.status == DoseStatus.SNOOZED || it.status == DoseStatus.UPCOMING
            }
            val display = if (actionable.isNotEmpty()) actionable.take(3) else emptyList()

            if (display.isEmpty()) {
                views.setViewVisibility(R.id.widget_empty, View.VISIBLE)
                views.setTextViewText(
                    R.id.widget_empty,
                    if (allDone) "All $total doses taken today" else "No scheduled pills today"
                )
                for (i in 0 until 3) {
                    views.setViewVisibility(ROW_IDS[i], View.GONE)
                }
            } else {
                views.setViewVisibility(R.id.widget_empty, View.GONE)
                for (i in 0 until 3) {
                    if (i < display.size) {
                        val item = display[i]
                        views.setViewVisibility(ROW_IDS[i], View.VISIBLE)
                        views.setTextViewText(TIME_IDS[i], minutesLabel(item.effectiveMinutes))
                        val title = listOfNotNull(
                            item.med.name,
                            item.med.dose.takeIf { it.isNotBlank() }
                        ).joinToString(" · ")
                        views.setTextViewText(TITLE_IDS[i], title)

                        when (item.status) {
                            DoseStatus.DUE -> {
                                views.setTextColor(TIME_IDS[i], 0xFFFB7185.toInt())
                                views.setTextViewText(STATUS_IDS[i], "Due")
                                views.setTextColor(STATUS_IDS[i], 0xFFFB7185.toInt())
                                views.setViewVisibility(TAKE_IDS[i], View.VISIBLE)
                            }
                            DoseStatus.OPEN -> {
                                views.setTextColor(TIME_IDS[i], 0xFFFBBF24.toInt())
                                views.setTextViewText(STATUS_IDS[i], "Open")
                                views.setTextColor(STATUS_IDS[i], 0xFFFBBF24.toInt())
                                views.setViewVisibility(TAKE_IDS[i], View.VISIBLE)
                            }
                            DoseStatus.SNOOZED -> {
                                val until = item.pending?.snoozedUntil
                                views.setTextColor(TIME_IDS[i], 0xFFFBBF24.toInt())
                                views.setTextViewText(
                                    STATUS_IDS[i],
                                    if (until != null) "Snoozed ${timeLabelFromMillis(until)}" else "Snoozed"
                                )
                                views.setTextColor(STATUS_IDS[i], 0xFFFBBF24.toInt())
                                views.setViewVisibility(TAKE_IDS[i], View.VISIBLE)
                            }
                            else -> {
                                views.setTextColor(TIME_IDS[i], 0xFF2DD4BF.toInt())
                                views.setTextViewText(STATUS_IDS[i], countdownLabel(item.scheduledAt, now))
                                views.setTextColor(STATUS_IDS[i], 0xFF94A3B8.toInt())
                                views.setViewVisibility(TAKE_IDS[i], View.GONE)
                            }
                        }

                        if (item.status == DoseStatus.DUE || item.status == DoseStatus.OPEN || item.status == DoseStatus.SNOOZED) {
                            val takePi = DoseActionReceiver.actionIntent(
                                appCtx,
                                DoseActionReceiver.ACTION_TAKEN,
                                item.med.id,
                                item.timeIndex,
                                item.scheduledAt
                            )
                            views.setOnClickPendingIntent(TAKE_IDS[i], takePi)
                        }
                    } else {
                        views.setViewVisibility(ROW_IDS[i], View.GONE)
                    }
                }
            }

            manager.updateAppWidget(widgetId, views)
        }
    }
}
