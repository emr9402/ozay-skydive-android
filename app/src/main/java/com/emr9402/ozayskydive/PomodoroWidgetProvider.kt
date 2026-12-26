package com.emr9402.ozayskydive

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.View
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

class PomodoroWidgetProvider : AppWidgetProvider() {

    companion object {
        const val ACTION_POMO_START = "com.emr9402.ozayskydive.ACTION_POMO_START"
        const val ACTION_POMO_TOGGLE = "com.emr9402.ozayskydive.ACTION_POMO_TOGGLE"
        const val ACTION_POMO_RESET = "com.emr9402.ozayskydive.ACTION_POMO_RESET"
        const val ACTION_POMO_SWITCH = "com.emr9402.ozayskydive.ACTION_POMO_SWITCH"
        const val ACTION_POMO_FINISH = "com.emr9402.ozayskydive.ACTION_POMO_FINISH"
        const val ACTION_POMO_PICK_DURATION = "com.emr9402.ozayskydive.ACTION_POMO_PICK_DURATION"
        const val ACTION_POMO_STATE_CHANGED = "com.emr9402.ozayskydive.ACTION_POMO_STATE_CHANGED"

        private const val ACTION_OPEN_APP = "com.emr9402.ozayskydive.WIDGET_POMO_OPEN_APP"
        private const val ALERT_CHANNEL_ID = "ozay_pomodoro_alerts"
        private const val ALERT_NOTIFICATION_ID = 4410

        private const val REQ_POMO_TOGGLE = 4401
        private const val REQ_POMO_RESET = 4402
        private const val REQ_POMO_FINISH = 4404
        private const val REQ_POMO_OPEN_APP = 4405
        private const val REQ_POMO_START = 4406
        private const val REQ_POMO_ALERT_OPEN = 4407
        private const val REQ_POMO_PICK_BASE = 45000

        fun syncAlarmForState(
            context: Context,
            state: PomodoroState,
            nowMs: Long = System.currentTimeMillis()
        ) {
            val appContext = context.applicationContext ?: context
            if (state.running && state.endAtMs > nowMs) {
                scheduleFinishAlarm(appContext, state.endAtMs)
            } else {
                cancelFinishAlarm(appContext)
            }
        }

        fun requestUpdateAll(context: Context, notifyPickerLists: Boolean = false) {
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
                if (notifyPickerLists && ids.isNotEmpty()) {
                    notifyPickerDataChanged(manager, ids)
                }
            } catch (_: Exception) {
                // Never throw from widget refresh requests.
            }
        }

        private fun notifyPickerDataChanged(manager: AppWidgetManager, ids: IntArray) {
            try {
                manager.notifyAppWidgetViewDataChanged(ids, R.id.pomoFocusList)
                manager.notifyAppWidgetViewDataChanged(ids, R.id.pomoBreakList)
            } catch (_: Exception) {
                // Ignore launcher collection refresh errors.
            }
        }

        private fun notifyStateChangedToApp(context: Context) {
            try {
                val appContext = context.applicationContext ?: context
                appContext.sendBroadcast(
                    Intent(ACTION_POMO_STATE_CHANGED).setPackage(appContext.packageName)
                )
            } catch (_: Exception) {
                // Ignore broadcast errors when app process is unavailable.
            }
        }

        private fun notifyPhaseAlert(
            context: Context,
            event: PomodoroFinishEvent,
            state: PomodoroState
        ) {
            if (event == PomodoroFinishEvent.NONE) return
            val appContext = context.applicationContext ?: context
            val (title, body) = when (event) {
                PomodoroFinishEvent.FOCUS_TO_BREAK ->
                    "Odaklanma bitti!" to "Mola (${state.breakMin} dk) otomatik başladı."
                PomodoroFinishEvent.BREAK_COMPLETED ->
                    "Mola bitti!" to "Yeni odaklanma (${state.focusMin} dk) için hazırsın."
                PomodoroFinishEvent.NONE -> return
            }

            try {
                val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val vm =
                        appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                    vm?.defaultVibrator
                } else {
                    @Suppress("DEPRECATION")
                    appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                }
                if (vibrator?.hasVibrator() == true) {
                    vibrator.vibrate(
                        VibrationEffect.createWaveform(longArrayOf(0L, 280L, 120L, 280L), -1)
                    )
                }
            } catch (_: Exception) {
                // Ignore OEM vibrator restrictions.
            }

            try {
                val nm =
                    appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                        ?: return
                val channel = NotificationChannel(
                    ALERT_CHANNEL_ID,
                    "Özay Pomodoro",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Pomodoro odaklanma ve mola bitiş uyarıları"
                    enableVibration(true)
                    vibrationPattern = longArrayOf(0L, 280L, 120L, 280L)
                }
                nm.createNotificationChannel(channel)

                val canNotify = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                    ContextCompat.checkSelfPermission(
                        appContext,
                        Manifest.permission.POST_NOTIFICATIONS
                    ) == PackageManager.PERMISSION_GRANTED
                if (!canNotify) return

                val openIntent = Intent(appContext, MainActivity::class.java).apply {
                    action = ACTION_OPEN_APP
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP
                    )
                }
                val contentPi = PendingIntent.getActivity(
                    appContext,
                    REQ_POMO_ALERT_OPEN,
                    openIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                val notification = NotificationCompat.Builder(appContext, ALERT_CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_skydive_star)
                    .setContentTitle(title)
                    .setContentText(body)
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setCategory(NotificationCompat.CATEGORY_ALARM)
                    .setAutoCancel(true)
                    .setContentIntent(contentPi)
                    .build()
                nm.notify(ALERT_NOTIFICATION_ID, notification)
            } catch (_: Exception) {
                // Ignore notification restrictions on OEM builds.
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
                try {
                    alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, endAtMs, finishPi)
                } catch (_: Exception) {
                    alarmManager.set(AlarmManager.RTC_WAKEUP, endAtMs, finishPi)
                }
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
            val res = PomodoroLogic.resolveWithEvent(stored, nowMs)
            val state = res.state
            var needsPickerRefresh = false
            if (state != stored) {
                PomodoroStore.save(
                    context,
                    state,
                    markDirtyForWeb = res.event != PomodoroFinishEvent.NONE
                )
                syncAlarmForState(context, state, nowMs)
                if (res.event != PomodoroFinishEvent.NONE) {
                    notifyPhaseAlert(context, res.event, state)
                    notifyStateChangedToApp(context)
                    needsPickerRefresh = !state.isSessionActive
                }
            }

            views.setTextViewText(R.id.pomoTitle, "Pomodoro")
            views.setTextViewText(
                R.id.pomoSelectedBadge,
                "${state.focusMin} / ${state.breakMin} dk"
            )

            try {
                val focusAdapterIntent = Intent(context, PomodoroDurationService::class.java).apply {
                    putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                    putExtra(
                        PomodoroDurationService.EXTRA_COLUMN,
                        PomodoroDurationService.COLUMN_FOCUS
                    )
                    data = Uri.parse("ozay-pomo://widget/$appWidgetId/focus")
                }
                val breakAdapterIntent = Intent(context, PomodoroDurationService::class.java).apply {
                    putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                    putExtra(
                        PomodoroDurationService.EXTRA_COLUMN,
                        PomodoroDurationService.COLUMN_BREAK
                    )
                    data = Uri.parse("ozay-pomo://widget/$appWidgetId/break")
                }
                views.setRemoteAdapter(R.id.pomoFocusList, focusAdapterIntent)
                views.setRemoteAdapter(R.id.pomoBreakList, breakAdapterIntent)
            } catch (_: Exception) {
                // Ignore adapter binding errors on restricted launchers.
            }

            val templateIntent = Intent(context, PomodoroWidgetProvider::class.java).apply {
                action = ACTION_POMO_PICK_DURATION
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
            }
            val templateFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            val templatePi = PendingIntent.getBroadcast(
                context,
                REQ_POMO_PICK_BASE + appWidgetId,
                templateIntent,
                templateFlags
            )
            views.setPendingIntentTemplate(R.id.pomoFocusList, templatePi)
            views.setPendingIntentTemplate(R.id.pomoBreakList, templatePi)

            if (!state.isSessionActive) {
                views.setViewVisibility(R.id.pomoIdleGroup, View.VISIBLE)
                views.setViewVisibility(R.id.pomoActiveGroup, View.GONE)
                views.setChronometer(
                    R.id.pomoChronometer,
                    SystemClock.elapsedRealtime(),
                    "%s",
                    false
                )
                views.setViewVisibility(R.id.pomoChronometer, View.GONE)
            } else {
                views.setViewVisibility(R.id.pomoIdleGroup, View.GONE)
                views.setViewVisibility(R.id.pomoActiveGroup, View.VISIBLE)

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
                    if (state.phase == PomodoroPhase.FOCUS) {
                        views.setTextViewText(R.id.pomoPhaseText, "Odaklanma · ${state.focusMin} dk")
                        views.setTextColor(R.id.pomoPhaseText, Color.parseColor("#93C5FD"))
                    } else {
                        views.setTextViewText(R.id.pomoPhaseText, "Mola · ${state.breakMin} dk")
                        views.setTextColor(R.id.pomoPhaseText, Color.parseColor("#86EFAC"))
                    }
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
                    views.setTextViewText(
                        R.id.pomoTimerText,
                        PomodoroLogic.formatClock(state.remainingMs)
                    )
                    views.setTextViewText(
                        R.id.pomoPhaseText,
                        if (state.phase == PomodoroPhase.FOCUS) {
                            "Odaklanma · Duraklatıldı"
                        } else {
                            "Mola · Duraklatıldı"
                        }
                    )
                    views.setTextColor(R.id.pomoPhaseText, Color.parseColor("#FCD34D"))
                    views.setTextViewText(R.id.pomoToggleBtn, "Devam")
                }
            }

            val startIntent = Intent(context, PomodoroWidgetProvider::class.java).apply {
                action = ACTION_POMO_START
            }
            views.setOnClickPendingIntent(
                R.id.pomoStartBtn,
                PendingIntent.getBroadcast(context, REQ_POMO_START, startIntent, pendingFlags)
            )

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
            if (needsPickerRefresh) {
                val component = ComponentName(context, PomodoroWidgetProvider::class.java)
                val allIds = appWidgetManager.getAppWidgetIds(component)
                if (allIds != null && allIds.isNotEmpty()) {
                    notifyPickerDataChanged(appWidgetManager, allIds)
                }
            }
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
                ACTION_POMO_PICK_DURATION -> {
                    val column = intent.getStringExtra(PomodoroDurationService.EXTRA_COLUMN)
                    val minutes = intent.getIntExtra(PomodoroDurationService.EXTRA_MINUTES, -1)
                    if (minutes <= 0) return
                    val current = PomodoroStore.load(appContext)
                    val next = when (column) {
                        PomodoroDurationService.COLUMN_BREAK ->
                            PomodoroLogic.selectBreakMinutes(current, minutes, nowMs)
                        PomodoroDurationService.COLUMN_FOCUS ->
                            PomodoroLogic.selectFocusMinutes(current, minutes, nowMs)
                        else -> return
                    }
                    PomodoroStore.save(appContext, next, markDirtyForWeb = false)
                    requestUpdateAll(appContext, notifyPickerLists = true)
                }
                ACTION_POMO_START -> {
                    val next = PomodoroLogic.startFocus(PomodoroStore.load(appContext), nowMs)
                    PomodoroStore.save(appContext, next, markDirtyForWeb = true)
                    syncAlarmForState(appContext, next, nowMs)
                    notifyStateChangedToApp(appContext)
                    requestUpdateAll(appContext, notifyPickerLists = false)
                }
                ACTION_POMO_TOGGLE -> {
                    val next = PomodoroLogic.toggleStartPause(PomodoroStore.load(appContext), nowMs)
                    PomodoroStore.save(appContext, next, markDirtyForWeb = true)
                    syncAlarmForState(appContext, next, nowMs)
                    notifyStateChangedToApp(appContext)
                    requestUpdateAll(appContext, notifyPickerLists = false)
                }
                ACTION_POMO_RESET -> {
                    val next = PomodoroLogic.reset(PomodoroStore.load(appContext), nowMs)
                    PomodoroStore.save(appContext, next, markDirtyForWeb = true)
                    syncAlarmForState(appContext, next, nowMs)
                    notifyStateChangedToApp(appContext)
                    requestUpdateAll(appContext, notifyPickerLists = true)
                }
                ACTION_POMO_SWITCH -> {
                    val next = PomodoroLogic.switchPhase(PomodoroStore.load(appContext), nowMs)
                    PomodoroStore.save(appContext, next, markDirtyForWeb = true)
                    syncAlarmForState(appContext, next, nowMs)
                    notifyStateChangedToApp(appContext)
                    requestUpdateAll(appContext, notifyPickerLists = true)
                }
                ACTION_POMO_FINISH -> {
                    val current = PomodoroStore.load(appContext)
                    val res = PomodoroLogic.resolveWithEvent(current, nowMs)
                    if (res.state != current) {
                        PomodoroStore.save(
                            appContext,
                            res.state,
                            markDirtyForWeb = res.event != PomodoroFinishEvent.NONE
                        )
                    }
                    syncAlarmForState(appContext, res.state, nowMs)
                    if (res.event != PomodoroFinishEvent.NONE) {
                        notifyPhaseAlert(appContext, res.event, res.state)
                        notifyStateChangedToApp(appContext)
                    }
                    requestUpdateAll(appContext, notifyPickerLists = !res.state.isSessionActive)
                }
            }
        } catch (_: Exception) {
            // Never crash broadcast handling on OEM restrictions.
        }
    }
}
