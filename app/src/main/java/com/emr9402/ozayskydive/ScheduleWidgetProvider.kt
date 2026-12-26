package com.emr9402.ozayskydive

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import java.util.Calendar

class ScheduleWidgetProvider : AppWidgetProvider() {

    companion object {
        private const val ACTION_OPEN_SCHEDULE = "com.emr9402.ozayskydive.WIDGET_OPEN_SCHEDULE"
        private const val REQ_OPEN_SCHEDULE = 4201
        private const val MAX_LESSON_ROWS = 4

        private val ROW_IDS = intArrayOf(
            R.id.schedRow1,
            R.id.schedRow2,
            R.id.schedRow3,
            R.id.schedRow4
        )
        private val LESSON_IDS = intArrayOf(
            R.id.schedLesson1,
            R.id.schedLesson2,
            R.id.schedLesson3,
            R.id.schedLesson4
        )
        private val TIME_IDS = intArrayOf(
            R.id.schedTime1,
            R.id.schedTime2,
            R.id.schedTime3,
            R.id.schedTime4
        )

        fun requestUpdateAll(context: Context) {
            try {
                val appContext = context.applicationContext ?: context
                val manager = AppWidgetManager.getInstance(appContext) ?: return
                val component = ComponentName(appContext, ScheduleWidgetProvider::class.java)
                val ids = manager.getAppWidgetIds(component) ?: return
                for (id in ids) {
                    try {
                        updateSingleWidget(appContext, manager, id)
                    } catch (_: Exception) {
                        // Ignore per-widget failures so remaining widgets still refresh.
                    }
                }
            } catch (_: Exception) {
                // Never throw from widget refresh requests.
            }
        }

        private fun updateSingleWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int
        ) {
            val views = RemoteViews(context.packageName, R.layout.widget_schedule)

            val pendingFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            val openIntent = Intent(context, MainActivity::class.java).apply {
                action = ACTION_OPEN_SCHEDULE
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP
                )
            }
            val openPendingIntent = PendingIntent.getActivity(
                context,
                REQ_OPEN_SCHEDULE,
                openIntent,
                pendingFlags
            )
            views.setOnClickPendingIntent(R.id.widgetScheduleRoot, openPendingIntent)

            val cal = Calendar.getInstance()
            val dayOfWeek = cal.get(Calendar.DAY_OF_WEEK)
            val nowMin = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
            val model = OzayWidgetDataParser.parseTodaySchedule(
                OzayContextStore.loadRawJson(context),
                dayOfWeek,
                nowMin
            )

            views.setTextViewText(R.id.scheduleTitle, "${model.dayLabel} Programı")
            if (model.profileLabel.isNotBlank()) {
                views.setTextViewText(R.id.scheduleProfileBadge, model.profileLabel)
                views.setViewVisibility(R.id.scheduleProfileBadge, View.VISIBLE)
            } else {
                views.setViewVisibility(R.id.scheduleProfileBadge, View.GONE)
            }
            views.setTextViewText(R.id.scheduleStatus, model.statusBadge)

            if (model.isEmpty) {
                views.setTextViewText(R.id.scheduleEmpty, "Bugün ders yok")
                views.setViewVisibility(R.id.scheduleEmpty, View.VISIBLE)
                for (rowId in ROW_IDS) {
                    views.setViewVisibility(rowId, View.GONE)
                }
            } else {
                views.setViewVisibility(R.id.scheduleEmpty, View.GONE)
                val visibleLessons = OzayWidgetDataParser.selectVisibleLessons(model, MAX_LESSON_ROWS)
                for (i in 0 until MAX_LESSON_ROWS) {
                    if (i < visibleLessons.size) {
                        val (lesson, isActive) = visibleLessons[i]
                        val lessonLabel = if (lesson.detail.isNotBlank()) {
                            "${lesson.title} · ${lesson.detail}"
                        } else {
                            lesson.title
                        }
                        views.setTextViewText(LESSON_IDS[i], lessonLabel)
                        views.setTextViewText(TIME_IDS[i], lesson.time)
                        val bgRes = if (isActive) {
                            R.drawable.widget_item_active_bg
                        } else {
                            R.drawable.widget_item_bg
                        }
                        views.setInt(ROW_IDS[i], "setBackgroundResource", bgRes)
                        views.setViewVisibility(ROW_IDS[i], View.VISIBLE)
                    } else {
                        views.setViewVisibility(ROW_IDS[i], View.GONE)
                    }
                }
            }

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        for (appWidgetId in appWidgetIds) {
            try {
                updateSingleWidget(context, appWidgetManager, appWidgetId)
            } catch (_: Exception) {
                // Keep updating remaining widgets even if one fails.
            }
        }
    }
}
