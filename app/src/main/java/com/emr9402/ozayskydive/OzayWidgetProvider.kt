package com.emr9402.ozayskydive

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.RemoteViews

/**
 * Pure-JVM widget presentation logic (no Android framework dependencies) so unit tests
 * can run directly on the JVM without Robolectric.
 */
object OzayWidgetLogic {
    const val EXPANDED_MIN_HEIGHT_DP = 96

    private const val MAX_SUMMARY_LENGTH = 110
    private val WHITESPACE_REGEX = Regex("\\s+")
    private val COMPLETED_PREFIXES = listOf("[✓]", "✓", "☑", "[x]", "[X]")

    fun shouldShowSummaryRow(minHeightDp: Int, maxHeightDp: Int): Boolean =
        minHeightDp >= EXPANDED_MIN_HEIGHT_DP || maxHeightDp >= EXPANDED_MIN_HEIGHT_DP

    fun formatWidgetSummary(snapshot: OzaySnapshot): String? {
        val activeHomeworks = filterActiveItems(snapshot.homeworks)
        val activeTodos = filterActiveItems(snapshot.todos)
        if (activeHomeworks.isEmpty() && activeTodos.isEmpty()) {
            return null
        }

        val raw = when {
            activeHomeworks.isNotEmpty() && activeTodos.isNotEmpty() -> {
                "📚 Ödev${countSuffix(activeHomeworks.size)}: ${activeHomeworks.first()} · " +
                    "Görev${countSuffix(activeTodos.size)}: ${activeTodos.first()}"
            }
            activeHomeworks.isNotEmpty() -> {
                "📚 Ödev${countSuffix(activeHomeworks.size)}: ${activeHomeworks.first()}"
            }
            else -> {
                "📋 Görev${countSuffix(activeTodos.size)}: ${activeTodos.first()}"
            }
        }

        return truncateCleanly(raw, MAX_SUMMARY_LENGTH)
    }

    private fun filterActiveItems(items: List<String>): List<String> {
        if (items.isEmpty()) return emptyList()
        val result = ArrayList<String>(items.size)
        for (item in items) {
            val trimmed = item.trim()
            if (trimmed.isEmpty()) continue
            if (isCompletedItem(trimmed)) continue
            val singleLine = trimmed.replace(WHITESPACE_REGEX, " ")
            if (singleLine.isNotEmpty()) {
                result.add(singleLine)
            }
        }
        return result
    }

    private fun isCompletedItem(trimmed: String): Boolean =
        COMPLETED_PREFIXES.any { prefix -> trimmed.startsWith(prefix) }

    private fun countSuffix(size: Int): String =
        if (size > 1) " ($size)" else ""

    private fun truncateCleanly(text: String, maxLen: Int): String {
        if (text.length <= maxLen) return text
        var cut = (maxLen - 1).coerceAtLeast(0)
        if (cut > 0 && Character.isHighSurrogate(text[cut - 1])) {
            cut--
        }
        val prefix = text.substring(0, cut).trimEnd()
        return "$prefix…"
    }
}

class OzayWidgetProvider : AppWidgetProvider() {

    companion object {
        const val EXTRA_OPEN_CHAT = "open_chat"
        const val EXTRA_TRIGGER_SKYDIVE_VOICE = "trigger_skydive_voice"
        const val EXTRA_TOGGLE_SKYDIVE_ORB = "toggle_skydive_orb"
        const val ACTION_TOGGLE_ORB = "com.emr9402.ozayskydive.ACTION_WIDGET_TOGGLE_ORB"

        private const val ACTION_OPEN_CHAT = "com.emr9402.ozayskydive.WIDGET_OPEN_CHAT"
        private const val ACTION_TRIGGER_VOICE = "com.emr9402.ozayskydive.WIDGET_TRIGGER_VOICE"

        private const val REQ_OPEN_CHAT = 4101
        private const val REQ_TRIGGER_VOICE = 4102
        private const val REQ_TOGGLE_ORB = 4103

        fun requestUpdateAll(context: Context) {
            try {
                val appContext = context.applicationContext ?: context
                val manager = AppWidgetManager.getInstance(appContext) ?: return
                val component = ComponentName(appContext, OzayWidgetProvider::class.java)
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
            appWidgetId: Int,
            optionsOverride: Bundle? = null
        ) {
            val views = RemoteViews(context.packageName, R.layout.widget_ozay)

            val activityFlags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP
            val pendingFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

            val chatIntent = Intent(context, MainActivity::class.java).apply {
                action = ACTION_OPEN_CHAT
                putExtra(EXTRA_OPEN_CHAT, true)
                addFlags(activityFlags)
            }
            val chatPendingIntent = PendingIntent.getActivity(
                context,
                REQ_OPEN_CHAT,
                chatIntent,
                pendingFlags
            )
            views.setOnClickPendingIntent(R.id.widgetChatArea, chatPendingIntent)

            val voiceIntent = Intent(context, MainActivity::class.java).apply {
                action = ACTION_TRIGGER_VOICE
                putExtra(EXTRA_TRIGGER_SKYDIVE_VOICE, true)
                addFlags(activityFlags)
            }
            val voicePendingIntent = PendingIntent.getActivity(
                context,
                REQ_TRIGGER_VOICE,
                voiceIntent,
                pendingFlags
            )
            views.setOnClickPendingIntent(R.id.widgetBtnVoice, voicePendingIntent)

            val orbIntent = Intent(context, OzayWidgetProvider::class.java).apply {
                action = ACTION_TOGGLE_ORB
            }
            val orbPendingIntent = PendingIntent.getBroadcast(
                context,
                REQ_TOGGLE_ORB,
                orbIntent,
                pendingFlags
            )
            views.setOnClickPendingIntent(R.id.widgetBtnOrb, orbPendingIntent)

            val opts = optionsOverride?.takeIf {
                it.containsKey(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT) ||
                    it.containsKey(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)
            } ?: appWidgetManager.getAppWidgetOptions(appWidgetId)

            val minH = opts?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0) ?: 0
            val maxH = opts?.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0) ?: 0

            val summary = if (OzayWidgetLogic.shouldShowSummaryRow(minH, maxH)) {
                OzayWidgetLogic.formatWidgetSummary(OzayContextStore.loadSnapshot(context))
            } else {
                null
            }

            if (!summary.isNullOrBlank()) {
                views.setTextViewText(R.id.widgetSummary, summary)
                views.setViewVisibility(R.id.widgetSummary, View.VISIBLE)
            } else {
                views.setViewVisibility(R.id.widgetSummary, View.GONE)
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

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        try {
            updateSingleWidget(context, appWidgetManager, appWidgetId, newOptions)
        } catch (_: Exception) {
            // Never crash launcher resize callbacks.
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_TOGGLE_ORB) {
            try {
                val svc = OzayAccessibilityService.instance
                if (svc != null && Settings.canDrawOverlays(context)) {
                    svc.toggleOverlay()
                } else {
                    val launchIntent = Intent(context, MainActivity::class.java).apply {
                        action = ACTION_TOGGLE_ORB
                        putExtra(EXTRA_TOGGLE_SKYDIVE_ORB, true)
                        addFlags(
                            Intent.FLAG_ACTIVITY_NEW_TASK or
                                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                                Intent.FLAG_ACTIVITY_CLEAR_TOP
                        )
                    }
                    context.startActivity(launchIntent)
                }
            } catch (_: Exception) {
                // Never crash broadcast handling on OEM restrictions.
            }
        }
    }
}
