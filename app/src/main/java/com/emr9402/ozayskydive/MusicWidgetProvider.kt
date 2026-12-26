package com.emr9402.ozayskydive

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.View
import android.widget.RemoteViews

class MusicWidgetProvider : AppWidgetProvider() {

    companion object {
        private const val YTM_PACKAGE = "com.google.android.apps.youtube.music"
        private const val SPOTIFY_PACKAGE = "com.spotify.music"
        private const val YOUTUBE_PACKAGE = "com.google.android.youtube"

        private const val YTM_HOME_URL = "https://music.youtube.com"
        private const val SPOTIFY_HOME_URL = "https://open.spotify.com"
        private const val YOUTUBE_HOME_URL = "https://www.youtube.com"

        private const val EMPTY_BUTTON_LABEL = "YouTube Music Aç"

        private const val REQ_OPEN_EMPTY = 4501
        private const val REQ_SLOT_BASE = 4510

        private val SLOT_VIEW_IDS = intArrayOf(
            R.id.musicSlot1,
            R.id.musicSlot2,
            R.id.musicSlot3
        )

        fun requestUpdateAll(context: Context) {
            try {
                val appContext = context.applicationContext ?: context
                val manager = AppWidgetManager.getInstance(appContext) ?: return
                val component = ComponentName(appContext, MusicWidgetProvider::class.java)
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
            val views = RemoteViews(context.packageName, R.layout.widget_music)
            val pendingFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

            val model = OzayWidgetDataParser.parseTopPlaylists(OzayContextStore.loadRawJson(context), 3)
            val playlists = model.playlists.filter { it.name.trim().isNotEmpty() }.take(SLOT_VIEW_IDS.size)

            if (playlists.isEmpty()) {
                views.setTextViewText(R.id.musicEmptyBtn, EMPTY_BUTTON_LABEL)
                views.setViewVisibility(R.id.musicEmptyBtn, View.VISIBLE)
                views.setViewVisibility(R.id.musicSlotsRow, View.GONE)

                val emptyIntent = buildYouTubeMusicLaunchIntent(context)
                val emptyPendingIntent = try {
                    PendingIntent.getActivity(
                        context,
                        REQ_OPEN_EMPTY,
                        emptyIntent,
                        pendingFlags
                    )
                } catch (_: Exception) {
                    null
                }
                if (emptyPendingIntent != null) {
                    views.setOnClickPendingIntent(R.id.musicEmptyBtn, emptyPendingIntent)
                }
            } else {
                views.setViewVisibility(R.id.musicEmptyBtn, View.GONE)
                views.setViewVisibility(R.id.musicSlotsRow, View.VISIBLE)

                for (index in SLOT_VIEW_IDS.indices) {
                    val slotId = SLOT_VIEW_IDS[index]
                    if (index < playlists.size) {
                        val playlist = playlists[index]
                        val displayName = playlist.name.trim()
                        views.setTextViewText(slotId, displayName)
                        views.setViewVisibility(slotId, View.VISIBLE)

                        val slotIntent = buildPlaylistIntent(
                            context = context,
                            playlist = playlist,
                            defaultPlatform = model.defaultPlatform
                        )
                        val reqCode = REQ_SLOT_BASE + appWidgetId * 10 + index
                        val slotPendingIntent = try {
                            PendingIntent.getActivity(
                                context,
                                reqCode,
                                slotIntent,
                                pendingFlags
                            )
                        } catch (_: Exception) {
                            null
                        }
                        if (slotPendingIntent != null) {
                            views.setOnClickPendingIntent(slotId, slotPendingIntent)
                        }
                    } else {
                        views.setTextViewText(slotId, "")
                        views.setViewVisibility(slotId, View.GONE)
                    }
                }
            }

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }

        private fun buildYouTubeMusicLaunchIntent(context: Context): Intent {
            val launchIntent = try {
                context.packageManager?.getLaunchIntentForPackage(YTM_PACKAGE)
            } catch (_: Exception) {
                null
            }
            if (launchIntent != null) {
                return launchIntent.apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            return Intent(Intent.ACTION_VIEW, Uri.parse(YTM_HOME_URL)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }

        private fun buildPlaylistIntent(
            context: Context,
            playlist: OzayPlaylist,
            defaultPlatform: String
        ): Intent {
            val url = playlist.url.trim()
            if (isValidPlaylistUrl(url)) {
                val uri = try {
                    Uri.parse(url)
                } catch (_: Exception) {
                    null
                }
                if (uri != null) {
                    val platform = OzayContextParser.detectPlatformFromUrl(url)
                        .ifBlank { playlist.platform }
                        .ifBlank { defaultPlatform }
                    val preferredPkg = OzayContextParser.platformPackage(platform)
                    if (preferredPkg.isNotBlank()) {
                        val targeted = Intent(Intent.ACTION_VIEW, uri).apply {
                            setPackage(preferredPkg)
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        if (canResolveActivity(context, targeted)) {
                            return targeted
                        }
                    }
                    return Intent(Intent.ACTION_VIEW, uri).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                }
            }

            val fallbackPlatform = OzayContextParser.normalizeMusicPlatform(
                playlist.platform.ifBlank { defaultPlatform }
            )
            return buildPlatformSearchIntent(context, playlist.name.trim(), fallbackPlatform)
        }

        private fun isValidPlaylistUrl(url: String): Boolean {
            if (url.isEmpty()) return false
            val isHttp = url.startsWith("https://", ignoreCase = true) ||
                url.startsWith("http://", ignoreCase = true)
            val isSpotify = url.startsWith("spotify:", ignoreCase = true)
            if (!isHttp && !isSpotify) return false
            if (isHttp) {
                return try {
                    !Uri.parse(url).host.isNullOrBlank()
                } catch (_: Exception) {
                    false
                }
            }
            return url.length > "spotify:".length
        }

        private fun buildPlatformSearchIntent(
            context: Context,
            query: String,
            normalizedPlatform: String
        ): Intent {
            if (query.isEmpty()) {
                val homeUrl = when (normalizedPlatform) {
                    "spotify" -> SPOTIFY_HOME_URL
                    "youtube" -> YOUTUBE_HOME_URL
                    else -> YTM_HOME_URL
                }
                return Intent(Intent.ACTION_VIEW, Uri.parse(homeUrl)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }

            val encoded = Uri.encode(query)
            val (preferredPkg, preferredUri, fallbackUri) = when (normalizedPlatform) {
                "spotify" -> Triple(
                    SPOTIFY_PACKAGE,
                    Uri.parse("spotify:search:$encoded"),
                    Uri.parse("https://open.spotify.com/search/$encoded")
                )
                "youtube" -> Triple(
                    YOUTUBE_PACKAGE,
                    Uri.parse("https://www.youtube.com/results?search_query=$encoded"),
                    Uri.parse("https://www.youtube.com/results?search_query=$encoded")
                )
                else -> Triple(
                    YTM_PACKAGE,
                    Uri.parse("https://music.youtube.com/search?q=$encoded"),
                    Uri.parse("https://music.youtube.com/search?q=$encoded")
                )
            }

            val targeted = Intent(Intent.ACTION_VIEW, preferredUri).apply {
                setPackage(preferredPkg)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (canResolveActivity(context, targeted)) {
                return targeted
            }
            return Intent(Intent.ACTION_VIEW, fallbackUri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }

        private fun canResolveActivity(context: Context, intent: Intent): Boolean =
            try {
                val pm = context.packageManager
                pm != null && intent.resolveActivity(pm) != null
            } catch (_: Exception) {
                false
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
