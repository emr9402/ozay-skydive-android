package com.emr9402.ozayskydive

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.widget.RemoteViews
import android.widget.RemoteViewsService

class PomodoroDurationService : RemoteViewsService() {

    companion object {
        const val EXTRA_COLUMN = "pomo_picker_column"
        const val COLUMN_FOCUS = "focus"
        const val COLUMN_BREAK = "break"
        const val EXTRA_MINUTES = "pomo_picker_minutes"
    }

    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory {
        val column = intent.getStringExtra(EXTRA_COLUMN) ?: COLUMN_FOCUS
        return DurationFactory(applicationContext ?: this, column)
    }

    private class DurationFactory(
        private val context: Context,
        private val column: String
    ) : RemoteViewsFactory {

        private val isBreak = column == COLUMN_BREAK
        private val options: List<Int> =
            if (isBreak) PomodoroLogic.BREAK_OPTIONS_MIN else PomodoroLogic.FOCUS_OPTIONS_MIN

        @Volatile
        private var selectedMinutes: Int = if (isBreak) 5 else 25

        override fun onCreate() {
            refreshSelection()
        }

        override fun onDataSetChanged() {
            refreshSelection()
        }

        private fun refreshSelection() {
            try {
                val state = PomodoroStore.load(context)
                selectedMinutes = if (isBreak) state.breakMin else state.focusMin
            } catch (_: Exception) {
                // Keep previous selection if preferences are temporarily unavailable.
            }
        }

        override fun onDestroy() = Unit

        override fun getCount(): Int = options.size

        override fun getViewAt(position: Int): RemoteViews? {
            if (position !in options.indices) return null
            val minutes = options[position]
            val selected = minutes == selectedMinutes
            return RemoteViews(context.packageName, R.layout.widget_pomodoro_duration_item).apply {
                setTextViewText(R.id.pomoItemLabel, "$minutes dk")
                setInt(
                    R.id.pomoItemRoot,
                    "setBackgroundResource",
                    if (selected) R.drawable.widget_item_active_bg else R.drawable.widget_item_bg
                )
                setTextColor(
                    R.id.pomoItemLabel,
                    Color.parseColor(if (selected) "#FFFFFF" else "#94A3B8")
                )
                setOnClickFillInIntent(
                    R.id.pomoItemRoot,
                    Intent().apply {
                        putExtra(EXTRA_COLUMN, column)
                        putExtra(EXTRA_MINUTES, minutes)
                    }
                )
            }
        }

        override fun getLoadingView(): RemoteViews? = null

        override fun getViewTypeCount(): Int = 1

        override fun getItemId(position: Int): Long =
            if (position in options.indices) options[position].toLong() else -1L

        override fun hasStableIds(): Boolean = true
    }
}
