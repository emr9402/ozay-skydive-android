package com.emr9402.ozayskydive

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews

class PomodoroWidgetProvider : AppWidgetProvider() {

    companion object {
        const val ACTION_POMO_TOGGLE = "com.emr9402.ozayskydive.ACTION_POMO_TOGGLE"
        const val ACTION_POMO_RESET = "com.emr9402.ozayskydive.ACTION_POMO_RESET"
        const val ACTION_POMO_SWITCH = "com.emr9402.ozayskydive.ACTION_POMO_SWITCH"
        const val ACTION_POMO_FINISH = "com.emr9402.ozayskydive.ACTION_POMO_FINISH"

        private const val ACTION_OPEN_APP = "com.emr9402.ozayskydive.WIDGET_POMO_OPEN_APP"

        private const val REQ_POMO_TOGGLE = 4401
        private const val REQ_POMO_RESET = 4402
        private const val REQ_POMO_SWITCH = 4403
        private const val REQ_POMO_FINISH = 4404
        private const val REQ_POMO_OPEN_APP = 4405

        fun requestUpdateAll(context: Context) {
            try {
                val appContext = context.applicationContext ?: context
                val manager = AppWidgetManager.getInstance(appContext) ?: return
                val component = ComponentName(appContext, PomodoroWidgetProvider::class.java)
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

        private fun buildFinishPendingIntent(context: Context): PendingIntent {
            val finishIntent = Intent(context, PomodoroWidgetProvider::class.java).apply {
                action = ACTION_POMO_FINISH
            }
            return PendingIntent.getBroadcast(
                context,
                REQ_POMO_FINISH,
                finishIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        private fun scheduleFinishAlarm(context: Context, endAtMs: Long) {
            try {
                val appContext = context.applicationContext ?: context
                val alarmManager =
                    appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
                val finishPi = buildFinishPendingIntent(appContext)
                alarmManager.cancel(finishPi)
                // Use non-exact RTC alarm to avoid exact-alarm permission restrictions.
                alarmManager.set(AlarmManager.RTC, endAtMs, finishPi)
            } catch (_: Exception) {
                // Ignore OEM AlarmManager restrictions; state resolves lazily on update.
            }
        }

        private fun cancelFinishAlarm(context: Context) {
            try {
                val appContext = context.applicationContext ?: context
                val alarmManager =
                    appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
                alarmManager.cancel(buildFinishPendingIntent(appContext))
            } catch (_: Exception) {
                // Ignore OEM AlarmManager restrictions.
            }
        }

        private fun updateSingleWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int
        ) {
            val views = RemoteViews(context.packageName, R.layout.widget_pomodoro)
            val pendingFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

            val nowMs = System.currentTimeMillis()
            val stored = PomodoroStore.load(context)
            val state = PomodoroLogic.resolveCurrent(stored, nowMs)
            if (state != stored) {
                PomodoroStore.save(context, state)
                if (!state.running) {
                    cancelFinishAlarm(context)
                }
            }

            views.setTextViewText(R.id.pomoTitle, "Pomodoro")
            views.setTextViewText(
                R.id.pomoModeBtn,
                if (state.phase == PomodoroPhase.FOCUS) "Mola" else "Odak"
            )
            views.setTextViewText(
                R.id.pomoPhaseText,
                if (state.phase == PomodoroPhase.FOCUS) "Odak (25 dk)" else "Mola (5 dk)"
            )

            if (state.running) {
                views.setViewVisibility(R.id.pomoTimerText, View.GONE)
                views.setViewVisibility(R.id.pomoChronometer, View.VISIBLE)
                views.setChronometerCountDown(R.id.pomoChronometer, true)
                views.setChronometer(
                    R.id.pomoChronometer,
                    SystemClock.elapsedRealtime() + state.remainingMs,
                    "%s",
                    true
                )
                views.setTextViewText(R.id.pomoToggleBtn, "Duraklat")
            } else {
                views.setChronometer(
                    R.id.pomoChronometer,
                    SystemClock.elapsedRealtime(),
                    "%s",
                    false
                )
                views.setViewVisibility(R.id.pomoChronometer, View.GONE)
                views.setViewVisibility(R.id.pomoTimerText, View.VISIBLE)
                views.setTextViewText(R.id.pomoTimerText, PomodoroLogic.formatClock(state.remainingMs))
                views.setTextViewText(R.id.pomoToggleBtn, "Başlat")
            }

            val toggleIntent = Intent(context, PomodoroWidgetProvider::class.java).apply {
                action = ACTION_POMO_TOGGLE
            }
            views.setOnClickPendingIntent(
                R.id.pomoToggleBtn,
                PendingIntent.getBroadcast(context, REQ_POMO_TOGGLE, toggleIntent, pendingFlags)
            )

            val resetIntent = Intent(context, PomodoroWidgetProvider::class.java).apply {
                action = ACTION_POMO_RESET
            }
            views.setOnClickPendingIntent(
                R.id.pomoResetBtn,
                PendingIntent.getBroadcast(context, REQ_POMO_RESET, resetIntent, pendingFlags)
            )

            val switchIntent = Intent(context, PomodoroWidgetProvider::class.java).apply {
                action = ACTION_POMO_SWITCH
            }
            views.setOnClickPendingIntent(
                R.id.pomoModeBtn,
                PendingIntent.getBroadcast(context, REQ_POMO_SWITCH, switchIntent, pendingFlags)
            )

            val openIntent = Intent(context, MainActivity::class.java).apply {
                action = ACTION_OPEN_APP
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP
                )
            }
            views.setOnClickPendingIntent(
                R.id.pomoTitle,
                PendingIntent.getActivity(context, REQ_POMO_OPEN_APP, openIntent, pendingFlags)
            )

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

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val action = intent.action ?: return
        val appContext = context.applicationContext ?: context
        val nowMs = System.currentTimeMillis()
        try {
            when (action) {
                ACTION_POMO_TOGGLE -> {
                    val next = PomodoroLogic.toggleStartPause(PomodoroStore.load(appContext), nowMs)
                    PomodoroStore.save(appContext, next)
                    if (next.running && next.endAtMs > nowMs) {
                        scheduleFinishAlarm(appContext, next.endAtMs)
                    } else {
                        cancelFinishAlarm(appContext)
                    }
                    requestUpdateAll(appContext)
                }
                ACTION_POMO_RESET -> {
                    val next = PomodoroLogic.reset(PomodoroStore.load(appContext))
                    PomodoroStore.save(appContext, next)
                    cancelFinishAlarm(appContext)
                    requestUpdateAll(appContext)
                }
                ACTION_POMO_SWITCH -> {
                    val next = PomodoroLogic.switchPhase(PomodoroStore.load(appContext))
                    PomodoroStore.save(appContext, next)
                    cancelFinishAlarm(appContext)
                    requestUpdateAll(appContext)
                }
                ACTION_POMO_FINISH -> {
                    val current = PomodoroStore.load(appContext)
                    val resolved = PomodoroLogic.resolveCurrent(current, nowMs)
                    if (resolved != current) {
                        PomodoroStore.save(appContext, resolved)
                    }
                    if (!resolved.running) {
                        cancelFinishAlarm(appContext)
                    } else if (resolved.endAtMs > nowMs) {
                        scheduleFinishAlarm(appContext, resolved.endAtMs)
                    }
                    requestUpdateAll(appContext)
                }
            }
        } catch (_: Exception) {
            // Never crash broadcast handling on OEM restrictions.
        }
    }
}
