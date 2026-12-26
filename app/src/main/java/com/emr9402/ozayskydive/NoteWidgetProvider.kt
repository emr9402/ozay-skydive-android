package com.emr9402.ozayskydive

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews

class NoteWidgetProvider : AppWidgetProvider() {

    companion object {
        private const val ACTION_OPEN_NOTES = "com.emr9402.ozayskydive.WIDGET_OPEN_NOTES"
        private const val EXTRA_OPEN_SECTION = "open_section"
        private const val SECTION_NOTES = "notes"
        private const val REQ_OPEN_NOTES = 4601

        fun requestUpdateAll(context: Context) {
            try {
                val appContext = context.applicationContext ?: context
                val manager = AppWidgetManager.getInstance(appContext) ?: return
                val component = ComponentName(appContext, NoteWidgetProvider::class.java)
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
            val views = RemoteViews(context.packageName, R.layout.widget_note)
            val model = OzayWidgetDataParser.parseLatestOrPinnedNote(OzayContextStore.loadRawJson(context))

            views.setTextViewText(R.id.noteHeader, model.header)
            views.setViewVisibility(R.id.notePinBadge, if (model.isPinned) View.VISIBLE else View.GONE)
            views.setTextViewText(R.id.noteBody, model.body)

            val openIntent = Intent(context, MainActivity::class.java).apply {
                action = ACTION_OPEN_NOTES
                putExtra(EXTRA_OPEN_SECTION, SECTION_NOTES)
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP
                )
            }
            val openPendingIntent = PendingIntent.getActivity(
                context,
                REQ_OPEN_NOTES,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widgetNoteRoot, openPendingIntent)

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
