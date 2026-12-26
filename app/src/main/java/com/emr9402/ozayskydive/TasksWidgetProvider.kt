package com.emr9402.ozayskydive

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews

class TasksWidgetProvider : AppWidgetProvider() {

    companion object {
        private const val ACTION_OPEN_TASKS = "com.emr9402.ozayskydive.WIDGET_OPEN_TASKS"
        private const val ACTION_ADD_TASK = "com.emr9402.ozayskydive.WIDGET_ADD_TASK"
        private const val EXTRA_OPEN_SECTION = "open_section"
        private const val SECTION_TASKS = "tasks"

        private const val REQ_OPEN_TASKS = 4301
        private const val REQ_ADD_TASK = 4302
        private const val MAX_TASK_ROWS = 4

        private val ROW_IDS = intArrayOf(
            R.id.taskRow1,
            R.id.taskRow2,
            R.id.taskRow3,
            R.id.taskRow4
        )
        private val TEXT_IDS = intArrayOf(
            R.id.taskText1,
            R.id.taskText2,
            R.id.taskText3,
            R.id.taskText4
        )
        private val META_IDS = intArrayOf(
            R.id.taskMeta1,
            R.id.taskMeta2,
            R.id.taskMeta3,
            R.id.taskMeta4
        )

        fun requestUpdateAll(context: Context) {
            try {
                val appContext = context.applicationContext ?: context
                val manager = AppWidgetManager.getInstance(appContext) ?: return
                val component = ComponentName(appContext, TasksWidgetProvider::class.java)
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
            val views = RemoteViews(context.packageName, R.layout.widget_tasks)

            val activityFlags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP
            val pendingFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

            val openIntent = Intent(context, MainActivity::class.java).apply {
                action = ACTION_OPEN_TASKS
                addFlags(activityFlags)
            }
            val openPendingIntent = PendingIntent.getActivity(
                context,
                REQ_OPEN_TASKS,
                openIntent,
                pendingFlags
            )
            views.setOnClickPendingIntent(R.id.widgetTasksRoot, openPendingIntent)

            val addIntent = Intent(context, MainActivity::class.java).apply {
                action = ACTION_ADD_TASK
                putExtra(EXTRA_OPEN_SECTION, SECTION_TASKS)
                addFlags(activityFlags)
            }
            val addPendingIntent = PendingIntent.getActivity(
                context,
                REQ_ADD_TASK,
                addIntent,
                pendingFlags
            )
            views.setOnClickPendingIntent(R.id.tasksBtnAdd, addPendingIntent)

            views.setTextViewText(R.id.tasksTitle, "Ödev & Görevler")

            val items = OzayWidgetDataParser.parseUpcomingTasks(
                OzayContextStore.loadRawJson(context),
                MAX_TASK_ROWS
            )
            if (items.isEmpty()) {
                views.setViewVisibility(R.id.tasksEmpty, View.VISIBLE)
                for (rowId in ROW_IDS) {
                    views.setViewVisibility(rowId, View.GONE)
                }
            } else {
                views.setViewVisibility(R.id.tasksEmpty, View.GONE)
                for (i in 0 until MAX_TASK_ROWS) {
                    if (i < items.size) {
                        val item = items[i]
                        val prefix = if (item.isHomework) "📚 " else "📋 "
                        views.setTextViewText(TEXT_IDS[i], prefix + item.title)
                        views.setTextViewText(META_IDS[i], item.meta)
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
