package com.emr9402.ozayskydive

import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.net.UnknownHostException
import java.util.Locale
import javax.net.ssl.SSLException
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.roundToLong

class AgentFriendlyException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

class AgentAbortedException : RuntimeException("cancelled")

class HttpRetryableException(val statusCode: Int, message: String) : RuntimeException(message)

object AgentState {
    @Volatile var lastScreenshotPath: String? = null
    @Volatile var lastScreenshotPackage: String = ""
    @Volatile var lastScreenshotAtMs: Long = 0L

    fun hasSavedScreenshot(): Boolean {
        val p = lastScreenshotPath ?: return false
        return try {
            File(p).let { it.exists() && it.length() > 0L }
        } catch (_: Exception) {
            false
        }
    }

    fun recordScreenshot(path: String, activePackage: String, timestampMs: Long = System.currentTimeMillis()) {
        lastScreenshotPath = path
        lastScreenshotPackage = activePackage
        lastScreenshotAtMs = timestampMs
    }

    fun clearScreenshot() {
        lastScreenshotPath = null
        lastScreenshotPackage = ""
        lastScreenshotAtMs = 0L
    }
}

data class AgentAction(
    val action: String,
    val id: Int = -1,
    val x: Int = 500,
    val y: Int = 500,
    val x1: Int = -1,
    val y1: Int = -1,
    val x2: Int = -1,
    val y2: Int = -1,
    val text: String = "",
    val app: String = "",
    val contact: String = "",
    val query: String = "",
    val url: String = "",
    val direction: String = "up",
    val submit: Boolean = false,
    val play: Boolean = false,
    val autoSend: Boolean = true,
    val stream: String = "media",
    val mode: String = "",
    val level: Int = -1,
    val state: String = "toggle",
    val command: String = "play_pause",
    val setting: String = "",
    val hour: Int = -1,
    val minute: Int = 0,
    val seconds: Int = -1,
    val label: String = "",
    val durationMs: Long = 1000L,
    val question: String = "",
    val confirmRequired: Boolean = false,
    val confirmText: String = "",
    val speak: String = "",
    val plan: List<String> = emptyList(),
    val thought: String = "",
    val stepLabel: String = "",
    val caption: String = "",
    val saveToGallery: Boolean = false,
    val clearFirst: Boolean = false,
    val annotations: List<ScreenAnnotation> = emptyList(),
    val expectedScreen: String = "",
    val progress: String = "",
    val reply: String = "",
    val answer: String = "",
    val platform: String = "",
    val playlistName: String = ""
)

enum class ActionSpeedProfile(
    val key: String,
    val labelTr: String,
    val icon: String,
    val tapDurationMs: Long,
    val swipeDurationMs: Long,
    val settleScale: Float,
    val preActionPauseMs: Long,
    val rippleDurationMs: Long
) {
    SLOW("slow", "Yavaş", "🐢", tapDurationMs = 95L, swipeDurationMs = 420L, settleScale = 1.45f, preActionPauseMs = 300L, rippleDurationMs = 520L),
    NORMAL("normal", "Normal", "⚖️", tapDurationMs = 55L, swipeDurationMs = 260L, settleScale = 1.00f, preActionPauseMs = 0L, rippleDurationMs = 340L),
    TURBO("turbo", "Turbo", "🚀", tapDurationMs = 38L, swipeDurationMs = 175L, settleScale = 0.68f, preActionPauseMs = 0L, rippleDurationMs = 240L);

    fun next(): ActionSpeedProfile = when (this) {
        SLOW -> NORMAL
        NORMAL -> TURBO
        TURBO -> SLOW
    }

    fun scaleMinSettle(baseMs: Long): Long = (baseMs * settleScale).toLong().coerceIn(300L, 2200L)
    fun scaleMaxWait(baseMs: Long): Long = (baseMs * settleScale).toLong().coerceIn(500L, 2600L)

    companion object {
        fun fromKey(raw: String?): ActionSpeedProfile {
            val k = raw?.trim()?.lowercase(Locale.ROOT).orEmpty()
            return entries.firstOrNull { it.key == k } ?: NORMAL
        }
    }
}

data class ScreenAnnotation(
    val shape: String = "circle",
    val targetId: Int = -1,
    val x: Int = 500,
    val y: Int = 500,
    val x2: Int = -1,
    val y2: Int = -1,
    val radius: Int = 75,
    val label: String = "",
    val strokeColorHex: String = "#38BDF8",
    val textColorHex: String = "#F8FAFC",
    val bgColorHex: String = "#EB0F172A",
    val clearPrevious: Boolean = true,
    val autoDismissMs: Long = 15000L
)

object AnnotationColorResolver {
    private val NAMED_COLORS: Map<String, String> = mapOf(
        "kirmizi" to "#EF4444", "red" to "#EF4444",
        "mavi" to "#38BDF8", "blue" to "#38BDF8",
        "lacivert" to "#1E3A8A", "navy" to "#1E3A8A",
        "yesil" to "#10B981", "green" to "#10B981",
        "sari" to "#FACC15", "yellow" to "#FACC15",
        "turuncu" to "#FB923C", "orange" to "#FB923C",
        "mor" to "#A855F7", "purple" to "#A855F7", "violet" to "#A855F7",
        "pembe" to "#EC4899", "pink" to "#EC4899",
        "beyaz" to "#FFFFFF", "white" to "#FFFFFF",
        "siyah" to "#090D16", "black" to "#090D16",
        "turkuaz" to "#06B6D4", "camgobegi" to "#06B6D4", "cyan" to "#06B6D4",
        "gri" to "#475569", "gray" to "#475569", "grey" to "#475569"
    )

    private val HEX_CHARS_REGEX = Regex("^[0-9A-Fa-f]+$")

    fun resolveHex(raw: String?, defaultHex: String, defaultAlphaHex: String? = null): String {
        val cleaned = raw?.trim().orEmpty()
        if (cleaned.isEmpty()) return defaultHex

        val folded = TurkishText.foldTrWords(cleaned)
        NAMED_COLORS[folded]?.let { named ->
            return if (defaultAlphaHex != null && named.length == 7) {
                "#$defaultAlphaHex${named.substring(1)}"
            } else {
                named
            }
        }

        val hex = cleaned.removePrefix("#")
        if (!HEX_CHARS_REGEX.matches(hex)) return defaultHex
        return when (hex.length) {
            3 -> {
                val expanded = "${hex[0]}${hex[0]}${hex[1]}${hex[1]}${hex[2]}${hex[2]}".uppercase(Locale.ROOT)
                if (defaultAlphaHex != null) "#${defaultAlphaHex.uppercase(Locale.ROOT)}$expanded" else "#$expanded"
            }
            6 -> {
                val up = hex.uppercase(Locale.ROOT)
                if (defaultAlphaHex != null) "#${defaultAlphaHex.uppercase(Locale.ROOT)}$up" else "#$up"
            }
            8 -> "#${hex.uppercase(Locale.ROOT)}"
            else -> defaultHex
        }
    }

    fun normalizeShape(raw: String?): String = when (TurkishText.foldTrWords(raw.orEmpty())) {
        "circle", "daire", "halka", "yuvarlak" -> "circle"
        "arrow", "ok", "pointer", "isaret", "isaretci" -> "arrow"
        "highlight", "vurgu", "kutu", "box", "rect", "kare" -> "highlight"
        "callout", "balon", "note", "not", "text", "yazi", "metin" -> "callout"
        else -> "circle"
    }
}

object AgentActionParser {
    private fun stripMarkdownFences(raw: String): String {
        val trimmed = raw.trim()
        val withoutStart = when {
            trimmed.startsWith("```json", ignoreCase = true) -> trimmed.substring(7)
            trimmed.startsWith("```") -> trimmed.substring(3)
            else -> trimmed
        }.trim()
        return if (withoutStart.endsWith("```")) {
            withoutStart.substring(0, withoutStart.length - 3).trim()
        } else {
            withoutStart
        }
    }

    private val FENCED_BLOCK_REGEX = Regex("```(?:json)?\\s*(.*?)\\s*```", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))

    fun extractFirstJsonObject(rawText: String): String? {
        if (rawText.isBlank()) return null
        val sources = ArrayList<String>()
        for (match in FENCED_BLOCK_REGEX.findAll(rawText)) {
            val block = match.groupValues.getOrNull(1)?.trim().orEmpty()
            if (block.isNotEmpty()) sources.add(block)
        }
        val stripped = stripMarkdownFences(rawText)
        if (stripped.isNotEmpty()) sources.add(stripped)
        sources.add(rawText.trim())

        var firstValidObject: String? = null
        for (source in sources) {
            var i = 0
            val n = source.length
            while (i < n) {
                if (source[i] == '{') {
                    var depth = 0
                    var inString = false
                    var escaped = false
                    var j = i
                    while (j < n) {
                        val ch = source[j]
                        if (inString) {
                            if (escaped) {
                                escaped = false
                            } else if (ch == '\\') {
                                escaped = true
                            } else if (ch == '"') {
                                inString = false
                            }
                        } else {
                            when (ch) {
                                '"' -> inString = true
                                '{' -> depth++
                                '}' -> {
                                    depth--
                                    if (depth == 0) {
                                        val candidate = source.substring(i, j + 1)
                                        try {
                                            val parsed = JSONObject(candidate)
                                            if (parsed.has("action") && !parsed.isNull("action")) {
                                                return candidate
                                            }
                                            if (firstValidObject == null) {
                                                firstValidObject = candidate
                                            }
                                        } catch (_: JSONException) {
                                            // keep scanning later '{' positions
                                        }
                                        break
                                    }
                                }
                            }
                        }
                        j++
                    }
                }
                i++
            }
        }
        return firstValidObject
    }

    private fun optStr(primary: JSONObject, fallback: JSONObject, vararg keys: String, default: String = ""): String {
        for (k in keys) {
            if (primary.has(k) && !primary.isNull(k)) {
                val v = primary.optString(k, "").trim()
                if (v.isNotEmpty()) return v
            }
        }
        for (k in keys) {
            if (fallback.has(k) && !fallback.isNull(k)) {
                val v = fallback.optString(k, "").trim()
                if (v.isNotEmpty()) return v
            }
        }
        return default
    }

    private fun coerceInt(raw: Any?): Int? = when (raw) {
        is Number -> raw.toDouble().let { if (it.isFinite()) it.roundToInt() else null }
        is String -> raw.trim().toDoubleOrNull()?.let { if (it.isFinite()) it.roundToInt() else null }
        else -> null
    }

    private fun coerceLong(raw: Any?): Long? = when (raw) {
        is Number -> raw.toDouble().let { if (it.isFinite()) it.roundToLong() else null }
        is String -> raw.trim().toDoubleOrNull()?.let { if (it.isFinite()) it.roundToLong() else null }
        else -> null
    }

    private fun coerceBool(raw: Any?): Boolean? = when (raw) {
        is Boolean -> raw
        is Number -> raw.toDouble().let { if (it.isFinite()) it != 0.0 else null }
        is String -> when (raw.trim().lowercase(Locale.ROOT)) {
            "true", "1", "yes", "evet" -> true
            "false", "0", "no", "hayir", "hayır" -> false
            else -> null
        }
        else -> null
    }

    private fun optIntVal(primary: JSONObject, fallback: JSONObject, vararg keys: String, default: Int): Int {
        for (k in keys) {
            if (primary.has(k) && !primary.isNull(k)) {
                coerceInt(primary.opt(k))?.let { return it }
            }
        }
        for (k in keys) {
            if (fallback.has(k) && !fallback.isNull(k)) {
                coerceInt(fallback.opt(k))?.let { return it }
            }
        }
        return default
    }

    private fun optLongVal(primary: JSONObject, fallback: JSONObject, vararg keys: String, default: Long): Long {
        for (k in keys) {
            if (primary.has(k) && !primary.isNull(k)) {
                coerceLong(primary.opt(k))?.let { return it }
            }
        }
        for (k in keys) {
            if (fallback.has(k) && !fallback.isNull(k)) {
                coerceLong(fallback.opt(k))?.let { return it }
            }
        }
        return default
    }

    private fun optBoolVal(primary: JSONObject, fallback: JSONObject, vararg keys: String, default: Boolean): Boolean {
        for (k in keys) {
            if (primary.has(k) && !primary.isNull(k)) {
                coerceBool(primary.opt(k))?.let { return it }
            }
        }
        for (k in keys) {
            if (fallback.has(k) && !fallback.isNull(k)) {
                coerceBool(fallback.opt(k))?.let { return it }
            }
        }
        return default
    }

    private fun optPlanList(primary: JSONObject, fallback: JSONObject): List<String> {
        val arr = when {
            primary.has("plan") && !primary.isNull("plan") -> primary.optJSONArray("plan")
            fallback.has("plan") && !fallback.isNull("plan") -> fallback.optJSONArray("plan")
            else -> null
        } ?: return emptyList()

        val result = ArrayList<String>()
        for (idx in 0 until arr.length()) {
            if (!arr.isNull(idx)) {
                val item = arr.optString(idx, "").trim()
                if (item.isNotEmpty()) {
                    result.add(item.take(120))
                    if (result.size >= 10) break
                }
            }
        }
        return result
    }

    fun parseStrict(rawText: String): AgentAction {
        val jsonStr = extractFirstJsonObject(rawText)
            ?: throw JSONException("Geçerli JSON nesnesi bulunamadı")

        val obj = JSONObject(jsonStr)
        val params = if (obj.has("params") && !obj.isNull("params")) {
            obj.optJSONObject("params") ?: JSONObject()
        } else {
            JSONObject()
        }

        val rawAction = optStr(obj, params, "action").lowercase(Locale.ROOT)
        if (rawAction.isEmpty()) {
            throw JSONException("JSON içinde 'action' alanı eksik")
        }

        val idVal = optIntVal(params, obj, "id", default = -1)
        val actName = when (rawAction) {
            "tap" -> if (idVal > 0) "tap_id" else "tap_xy"
            "long_press" -> if (idVal > 0) "long_press_id" else "long_press_xy"
            "type" -> "type_text"
            "double_tap" -> "double_tap_xy"
            "screenshot", "take_screenshot" -> "capture_shot"
            "annotate", "draw_annotation", "show_guide" -> "annotate_screen"
            "clear_annotation", "remove_annotations", "clear_overlay" -> "clear_annotations"
            else -> rawAction
        }

        fun parseSingleAnnotation(primary: JSONObject, fallback: JSONObject): ScreenAnnotation {
            val rawX2 = optIntVal(primary, fallback, "x2", default = -1)
            val rawY2 = optIntVal(primary, fallback, "y2", default = -1)
            val xVal = if (primary.has("x") && !primary.isNull("x") || fallback.has("x") && !fallback.isNull("x")) {
                optIntVal(primary, fallback, "x", default = 500)
            } else {
                optIntVal(primary, fallback, "x1", default = 500)
            }
            val yVal = if (primary.has("y") && !primary.isNull("y") || fallback.has("y") && !fallback.isNull("y")) {
                optIntVal(primary, fallback, "y", default = 500)
            } else {
                optIntVal(primary, fallback, "y1", default = 500)
            }
            return ScreenAnnotation(
                shape = AnnotationColorResolver.normalizeShape(optStr(primary, fallback, "shape", "style", "type", default = "circle")),
                targetId = optIntVal(primary, fallback, "id", "target_id", default = -1),
                x = xVal.coerceIn(0, 1000),
                y = yVal.coerceIn(0, 1000),
                x2 = if (rawX2 in 0..1000) rawX2 else -1,
                y2 = if (rawY2 in 0..1000) rawY2 else -1,
                radius = optIntVal(primary, fallback, "radius", default = 75).coerceIn(20, 450),
                label = optStr(primary, fallback, "label", "text", "note", "message").take(220),
                strokeColorHex = AnnotationColorResolver.resolveHex(
                    optStr(primary, fallback, "color", "stroke_color", "border_color"),
                    "#38BDF8"
                ),
                textColorHex = AnnotationColorResolver.resolveHex(
                    optStr(primary, fallback, "text_color", "textColor"),
                    "#F8FAFC"
                ),
                bgColorHex = AnnotationColorResolver.resolveHex(
                    optStr(primary, fallback, "bg_color", "background_color", "bgColor"),
                    "#EB0F172A",
                    defaultAlphaHex = "EB"
                ),
                clearPrevious = optBoolVal(primary, fallback, "clear_previous", "clearPrevious", default = true),
                autoDismissMs = optLongVal(primary, fallback, "duration_ms", "durationMs", default = 15000L)
                    .coerceIn(3000L, 45000L)
            )
        }

        val parsedAnnotations: List<ScreenAnnotation> = if (actName == "annotate_screen") {
            val arr = when {
                params.has("annotations") && !params.isNull("annotations") -> params.optJSONArray("annotations")
                obj.has("annotations") && !obj.isNull("annotations") -> obj.optJSONArray("annotations")
                else -> null
            }
            if (arr != null && arr.length() > 0) {
                val list = ArrayList<ScreenAnnotation>()
                val defaultClearPrev = optBoolVal(params, obj, "clear_previous", "clearPrevious", default = true)
                val defaultDismiss = optLongVal(params, obj, "duration_ms", "durationMs", default = 15000L)
                    .coerceIn(3000L, 45000L)
                for (idx in 0 until arr.length()) {
                    val item = arr.optJSONObject(idx) ?: continue
                    val parsed = parseSingleAnnotation(item, JSONObject())
                    list.add(
                        parsed.copy(
                            clearPrevious = if (idx == 0) {
                                if (item.has("clear_previous") || item.has("clearPrevious")) parsed.clearPrevious else defaultClearPrev
                            } else {
                                false
                            },
                            autoDismissMs = if (item.has("duration_ms") || item.has("durationMs")) parsed.autoDismissMs else defaultDismiss
                        )
                    )
                    if (list.size >= 8) break
                }
                list
            } else {
                listOf(parseSingleAnnotation(params, obj))
            }
        } else {
            emptyList()
        }

        val rawSetting = optStr(params, obj, "setting", "target").lowercase(Locale.ROOT)
        val rawTextField = optStr(params, obj, "text", "message")
        val rawCaption = optStr(params, obj, "caption", "text", "message")
        val rawSeconds = when {
            (params.has("seconds") && !params.isNull("seconds")) || (obj.has("seconds") && !obj.isNull("seconds")) ->
                optIntVal(params, obj, "seconds", default = -1)
            (params.has("minutes") && !params.isNull("minutes")) || (obj.has("minutes") && !obj.isNull("minutes")) -> {
                val m = optIntVal(params, obj, "minutes", default = -1)
                if (m >= 0) m * 60 else -1
            }
            else -> -1
        }
        val rawDurationMs = optLongVal(params, obj, "duration_ms", "durationMs", default = 1000L)
            .coerceIn(200L, 5000L)

        val stepLabel = optStr(obj, params, "step_label", "stepLabel", "speak")
        val thought = optStr(obj, params, "thought", "reasoning")
        val speak = optStr(params, obj, "speak", "step_label", "stepLabel", "message")
        val expectedScreen = optStr(obj, params, "expected_screen", "expectedScreen")
        val rawProgress = TurkishText.foldTrWords(optStr(obj, params, "progress", "goal_progress", "goalProgress"))
        val normalizedProgress = when (rawProgress) {
            "yaklasiyor", "ilerliyor", "progress", "improving", "closer" -> "yaklasiyor"
            "ayni", "sabit", "stalled", "same", "unchanged" -> "ayni"
            "uzaklasti", "geriledi", "yanlis", "wrong", "regressed" -> "uzaklasti"
            "tamamlandi", "bitti", "done", "completed" -> "tamamlandi"
            else -> rawProgress
        }
        val parsedReply = optStr(obj, JSONObject(), "reply")
        val parsedAnswer = optStr(params, obj, "answer").ifBlank {
            if (actName == "answer_from_ozay") parsedReply.ifBlank { rawTextField } else ""
        }
        val parsedApp = optStr(params, obj, "app")
        val parsedPlatform = optStr(params, obj, "platform").ifBlank { parsedApp }
        val parsedPlaylistName = optStr(params, obj, "name", "playlist_name", "playlist")

        return AgentAction(
            action = actName,
            id = idVal,
            x = optIntVal(params, obj, "x", default = 500),
            y = optIntVal(params, obj, "y", default = 500),
            x1 = optIntVal(params, obj, "x1", default = -1),
            y1 = optIntVal(params, obj, "y1", default = -1),
            x2 = optIntVal(params, obj, "x2", default = -1),
            y2 = optIntVal(params, obj, "y2", default = -1),
            text = rawTextField,
            app = parsedApp,
            contact = optStr(params, obj, "contact_name", "contact"),
            query = optStr(params, obj, "query"),
            url = optStr(params, obj, "url"),
            direction = optStr(params, obj, "direction", default = "up").lowercase(Locale.ROOT),
            submit = optBoolVal(params, obj, "submit", default = false),
            play = optBoolVal(params, obj, "play", default = false),
            autoSend = optBoolVal(params, obj, "auto_send", "autoSend", default = true),
            stream = optStr(params, obj, "stream", default = "media").lowercase(Locale.ROOT),
            mode = optStr(params, obj, "mode").lowercase(Locale.ROOT),
            level = optIntVal(params, obj, "level", default = -1),
            state = optStr(params, obj, "state", default = "toggle").lowercase(Locale.ROOT),
            command = optStr(params, obj, "command", default = "play_pause").lowercase(Locale.ROOT),
            setting = rawSetting,
            hour = optIntVal(params, obj, "hour", default = -1),
            minute = optIntVal(params, obj, "minute", default = 0),
            seconds = rawSeconds,
            label = optStr(params, obj, "label"),
            durationMs = rawDurationMs,
            question = optStr(params, obj, "question"),
            confirmRequired = optBoolVal(params, obj, "confirm_required", "confirmRequired", default = false),
            confirmText = optStr(params, obj, "confirm_text", "confirmText"),
            speak = speak,
            plan = optPlanList(obj, params),
            thought = thought,
            stepLabel = stepLabel,
            caption = rawCaption,
            saveToGallery = optBoolVal(params, obj, "save_to_gallery", "saveToGallery", default = false),
            clearFirst = optBoolVal(params, obj, "clear_first", "clearFirst", default = false),
            annotations = parsedAnnotations,
            expectedScreen = expectedScreen,
            progress = normalizedProgress,
            reply = parsedReply,
            answer = parsedAnswer,
            platform = parsedPlatform,
            playlistName = parsedPlaylistName
        )
    }

    fun parse(rawText: String): AgentAction = parseStrict(rawText)
}

object AgentRetryExecutor {
    val DEFAULT_TRANSIENT_RETRY_DELAYS_MS: List<Long> = listOf(2000L, 4000L, 6000L)

    fun sleepInterruptibly(delayMs: Long, sleepFn: (Long) -> Unit, shouldAbort: () -> Boolean) {
        var remaining = delayMs.coerceAtLeast(0L)
        while (remaining > 0L) {
            if (shouldAbort()) throw AgentAbortedException()
            val slice = remaining.coerceAtMost(100L)
            sleepFn(slice)
            remaining -= slice
        }
        if (shouldAbort()) throw AgentAbortedException()
    }

    fun execute(
        maxTransientRetries: Int = 3,
        maxJsonRetries: Int = 1,
        retryDelayMs: Long? = null,
        retryDelaysMs: List<Long> = DEFAULT_TRANSIENT_RETRY_DELAYS_MS,
        sleepFn: (Long) -> Unit = { Thread.sleep(it) },
        shouldAbort: () -> Boolean = { false },
        onRetryStatus: ((String) -> Unit)? = null,
        callModel: (jsonCorrectionHint: String?) -> String,
        parseAction: (String) -> AgentAction = { AgentActionParser.parseStrict(it) }
    ): AgentAction {
        fun delayForAttempt(attemptIndex: Int): Long {
            if (retryDelayMs != null) return retryDelayMs.coerceAtLeast(0L)
            if (retryDelaysMs.isEmpty()) return 2000L
            return retryDelaysMs.getOrElse(attemptIndex) { retryDelaysMs.last() }.coerceAtLeast(0L)
        }

        for (jsonAttempt in 0..maxJsonRetries) {
            if (shouldAbort()) throw AgentAbortedException()
            val hint = if (jsonAttempt == 0) {
                null
            } else {
                "Önceki yanıtın geçerli JSON değildi. Sadece tek bir geçerli JSON nesnesi döndür; başka açıklama veya markdown yazma."
            }

            var rawText: String? = null
            for (transientAttempt in 0..maxTransientRetries) {
                if (shouldAbort()) throw AgentAbortedException()
                try {
                    rawText = callModel(hint)
                    break
                } catch (e: HttpRetryableException) {
                    if (shouldAbort()) throw AgentAbortedException()
                    val code = e.statusCode
                    val isQuota = code == 429
                    val isTransient = isQuota || code in 500..599
                    if (isTransient && transientAttempt < maxTransientRetries) {
                        val stepText = "(${transientAttempt + 1}/$maxTransientRetries)"
                        val msg = when {
                            code == 503 -> "Sunucu yoğun (503), tekrar deneniyor $stepText..."
                            isQuota -> "API yoğun (429), tekrar deneniyor $stepText..."
                            else -> "Sunucu yoğun ($code), tekrar deneniyor $stepText..."
                        }
                        onRetryStatus?.invoke(msg)
                        sleepInterruptibly(delayForAttempt(transientAttempt), sleepFn, shouldAbort)
                    } else if (isQuota) {
                        throw QuotaExceededException(
                            "Gemini API kotası doldu (429). Biraz bekleyip tekrar dene veya ayarlardan yeni anahtar gir."
                        )
                    } else if (code == 503) {
                        throw AgentFriendlyException(
                            "Gemini sunucusu geçici olarak yoğun (503), birazdan tekrar dene",
                            e
                        )
                    } else {
                        throw AgentFriendlyException(
                            "Gemini sunucusu geçici olarak yoğun ($code), birazdan tekrar dene",
                            e
                        )
                    }
                } catch (e: SocketTimeoutException) {
                    if (shouldAbort()) throw AgentAbortedException()
                    if (transientAttempt < maxTransientRetries) {
                        onRetryStatus?.invoke(
                            "Bağlantı zaman aşımı, tekrar deneniyor (${transientAttempt + 1}/$maxTransientRetries)..."
                        )
                        sleepInterruptibly(delayForAttempt(transientAttempt), sleepFn, shouldAbort)
                    } else {
                        throw AgentFriendlyException(
                            "Bağlantı zaman aşımına uğradı. İnternetini kontrol edip tekrar dene.",
                            e
                        )
                    }
                } catch (e: IOException) {
                    if (shouldAbort()) throw AgentAbortedException()
                    if (transientAttempt < maxTransientRetries) {
                        onRetryStatus?.invoke(
                            "Ağ hatası, tekrar deneniyor (${transientAttempt + 1}/$maxTransientRetries)..."
                        )
                        sleepInterruptibly(delayForAttempt(transientAttempt), sleepFn, shouldAbort)
                    } else {
                        throw AgentFriendlyException(
                            "İnternet bağlantısında sorun oluştu. Bağlantını kontrol edip tekrar dene.",
                            e
                        )
                    }
                }
            }

            val response = rawText
                ?: throw AgentFriendlyException("Sunucudan yanıt alınamadı. Lütfen tekrar dene.")

            try {
                return parseAction(response)
            } catch (e: JSONException) {
                if (shouldAbort()) throw AgentAbortedException()
                if (jsonAttempt < maxJsonRetries) {
                    onRetryStatus?.invoke("Yanıt biçimi düzeltiliyor...")
                } else {
                    throw AgentFriendlyException(
                        "Yapay zeka geçerli yanıt üretemedi. Lütfen tekrar dene.",
                        e
                    )
                }
            }
        }

        throw AgentFriendlyException("Yapay zeka geçerli yanıt üretemedi. Lütfen tekrar dene.")
    }
}

object LocalShortcutGuard {
    const val MAX_SHORTCUT_WORDS = 4

    private val CONJUNCTION_BLOCK_TOKENS = setOf(
        "ve", "sonra", "ardindan", "girip", "acip", "cekip", "alip", "bakip",
        "bulup", "secip", "yazip", "gonderip", "at", "gonder", "yolla",
        "paylas", "veya", "ama", "fakat", "diye",
        "goster", "nasil", "nerede", "nereden", "isaretle", "ogret", "anlat", "ciz", "tarif"
    )

    private val MULTI_INTENT_TOKENS = CONJUNCTION_BLOCK_TOKENS + setOf(
        "once", "ile", "yaz", "ara", "bul", "cal", "izle", "dinle",
        "mesaj", "tikla", "bas", "kaydir", "kur", "ayarla", "kapat",
        "sil", "foto", "fotograf", "resim", "video", "kisiye", "sohbet",
        "oradan", "buradan"
    )

    private val OPEN_APP_EXTRA_BLOCK_TOKENS = setOf(
        "ekran", "goruntusu", "goruntu", "screenshot", "ss"
    )

    private val WHITESPACE_REGEX = Regex("\\s+")

    private val LOCAL_SCREENSHOT_COMMANDS = setOf(
        "ekran goruntusu cek",
        "ekran goruntusu al",
        "ekran goruntusu kaydet",
        "ekran goruntusunu cek",
        "ekran goruntusunu al",
        "ekran goruntusunu kaydet",
        "ekran resmi cek",
        "ekran resmi al",
        "ekran resmini cek",
        "ekran resmini al",
        "ss al",
        "ss cek",
        "ss kaydet",
        "screenshot al",
        "screenshot cek",
        "screenshot kaydet",
        "ekran fotografi cek",
        "ekran fotografi al",
        "ekran fotografini cek",
        "ekran fotografini al"
    )

    private fun hasChainingPunctuation(rawGoal: String): Boolean =
        rawGoal.contains(',') || rawGoal.contains(';') || rawGoal.contains('\n') || rawGoal.contains("...")

    fun isShortSingleCommand(rawGoal: String, foldedWords: String): Boolean {
        if (hasChainingPunctuation(rawGoal)) return false
        val tokens = foldedWords.split(" ").filter { it.isNotEmpty() }
        if (tokens.isEmpty() || tokens.size > MAX_SHORTCUT_WORDS) return false
        return tokens.none { it in CONJUNCTION_BLOCK_TOKENS }
    }

    fun isLocalScreenshotCommand(foldedWords: String): Boolean {
        val normalized = foldedWords.trim().replace(WHITESPACE_REGEX, " ")
        return normalized in LOCAL_SCREENSHOT_COMMANDS
    }

    fun canUseOpenAppShortcut(rawGoal: String, foldedWords: String): Boolean {
        if (!isShortSingleCommand(rawGoal, foldedWords)) return false
        val tokens = foldedWords.split(" ").filter { it.isNotEmpty() }
        return tokens.none { it in MULTI_INTENT_TOKENS || it in OPEN_APP_EXTRA_BLOCK_TOKENS }
    }
}

object AgentErrorFormatter {
    fun toTurkishMessage(t: Throwable): String = when (t) {
        is QuotaExceededException ->
            t.message?.takeIf { it.isNotBlank() }
                ?: "Gemini API kotası doldu (429). Biraz bekleyip tekrar dene."
        is AgentFriendlyException ->
            t.message?.takeIf { it.isNotBlank() }
                ?: "İşlem tamamlanamadı. Lütfen tekrar dene."
        is IllegalArgumentException -> {
            val msg = t.message.orEmpty()
            if (msg.contains("API anahtarı", ignoreCase = true)) {
                msg
            } else {
                "Beklenmeyen bir sorun oluştu, işlem güvenle durduruldu."
            }
        }
        is SocketTimeoutException ->
            "Bağlantı zaman aşımına uğradı. İnternetini kontrol edip tekrar dene."
        is UnknownHostException, is ConnectException, is SSLException, is IOException ->
            "İnternet bağlantısında sorun oluştu. Bağlantını kontrol edip tekrar dene."
        is JSONException ->
            "Yapay zeka yanıtı çözümlenemedi. Lütfen tekrar dene."
        is SecurityException ->
            "Gerekli izin eksik. Skydive panelinden izinleri kontrol et."
        is OutOfMemoryError ->
            "Cihaz belleği yetersiz kaldı; işlem güvenle durduruldu."
        else ->
            "Beklenmeyen bir sorun oluştu, işlem güvenle durduruldu."
    }

    fun extractShortServerError(rawBody: String, fallback: String): String {
        val cleanedFallback = fallback.replace(Regex("\\s+"), " ").trim().take(140)
        val trimmed = rawBody.trim()
        if (trimmed.isEmpty()) return cleanedFallback
        val fromJson = try {
            val obj = JSONObject(trimmed)
            val errObj = obj.optJSONObject("error")
            errObj?.optString("message", "").orEmpty()
                .ifBlank { obj.optString("message", "") }
        } catch (_: Exception) {
            ""
        }
        val candidate = fromJson.ifBlank { trimmed }
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(140)
        return candidate.ifEmpty { cleanedFallback }
    }
}

data class SomNode(
    val id: Int,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val centerX: Int,
    val centerY: Int,
    val normX: Int,
    val normY: Int,
    val label: String,
    val resId: String,
    val clickable: Boolean,
    val editable: Boolean,
    val scrollable: Boolean,
    val checkable: Boolean,
    val checked: Boolean
)

object SomFormatter {
    fun formatForPrompt(nodes: List<SomNode>, passiveTexts: List<String>): String {
        val sb = StringBuilder()
        if (nodes.isEmpty()) {
            sb.append("Etkileşimli UI düğümü yok.")
        } else {
            for (n in nodes) {
                val flags = mutableListOf<String>()
                if (n.editable) flags.add("edit")
                if (n.clickable) flags.add("click")
                if (n.scrollable) flags.add("scroll")
                if (n.checkable) flags.add(if (n.checked) "checked" else "unchecked")
                if (n.resId.isNotEmpty()) flags.add("id=${n.resId}")
                sb.append("[").append(n.id).append("] (").append(n.normX).append(",").append(n.normY)
                if (flags.isNotEmpty()) sb.append("|").append(flags.joinToString(","))
                sb.append(")")
                val cleanLabel = n.label.replace("\n", " ").replace("\r", " ").trim().take(50)
                if (cleanLabel.isNotEmpty()) sb.append(" ").append(cleanLabel)
                sb.append("\n")
            }
        }
        if (passiveTexts.isNotEmpty()) {
            sb.append("Metinler: ")
            sb.append(passiveTexts.joinToString(" | ") { it.replace("\n", " ").trim().take(40) })
        }
        return sb.toString().trim()
    }

    fun computeUiHash(pkg: String, nodes: List<SomNode>, passiveTexts: List<String>): String {
        var h = -3750763034362895579L // FNV-1a 64-bit offset basis
        fun mix(s: String) {
            for (ch in s) {
                h = h xor ch.code.toLong()
                h *= 1099511628211L
            }
            h = h xor '|'.code.toLong()
            h *= 1099511628211L
        }
        mix(pkg)
        mix(nodes.size.toString())
        for (n in nodes) {
            mix("${n.id}:${n.normX / 10}:${n.normY / 10}:${n.checked}:${n.resId}:${n.label.take(24)}")
        }
        for (t in passiveTexts) {
            mix(t.take(24))
        }
        return java.lang.Long.toHexString(h)
    }
}

object NormalizedCoords {
    fun toPixelX(normX: Int, screenW: Int): Int {
        val safeW = screenW.coerceAtLeast(2)
        val clamped = normX.coerceIn(0, 1000)
        return ((clamped * safeW) / 1000).coerceIn(1, safeW - 1)
    }

    fun toPixelY(normY: Int, screenH: Int): Int {
        val safeH = screenH.coerceAtLeast(2)
        val clamped = normY.coerceIn(0, 1000)
        return ((clamped * safeH) / 1000).coerceIn(1, safeH - 1)
    }

    fun toNormX(px: Int, screenW: Int): Int {
        val safeW = screenW.coerceAtLeast(1)
        return ((px.coerceIn(0, safeW) * 1000) / safeW).coerceIn(0, 1000)
    }

    fun toNormY(py: Int, screenH: Int): Int {
        val safeH = screenH.coerceAtLeast(1)
        return ((py.coerceIn(0, safeH) * 1000) / safeH).coerceIn(0, 1000)
    }
}

object ScreenFrameAnalyzer {
    fun isLikelySecureBlackFrame(sampleRgb: IntArray): Boolean {
        if (sampleRgb.isEmpty()) return false
        var nearBlack = 0
        for (pixel in sampleRgb) {
            val r = (pixel shr 16) and 0xFF
            val g = (pixel shr 8) and 0xFF
            val b = pixel and 0xFF
            if (r <= 8 && g <= 8 && b <= 8) nearBlack++
        }
        return nearBlack.toDouble() / sampleRgb.size.toDouble() >= 0.99
    }

    fun computeVisualGridHash(grayscaleGrid: IntArray): String {
        val hexChars = "0123456789abcdef"
        val sb = StringBuilder(grayscaleGrid.size)
        for (v in grayscaleGrid) {
            val bucket = (v.coerceIn(0, 255) / 16).coerceIn(0, 15)
            sb.append(hexChars[bucket])
        }
        return sb.toString()
    }
}

class LoopGuard {
    private companion object {
        val CAPTURE_ACTIONS = setOf("capture_shot", "save_screenshot")
    }

    private var lastScreenSig: String? = null
    private var currentScreenSig: String? = null
    private var consecutiveUnchangedSteps: Int = 0
    private var lastActionSig: String? = null
    private var sameActionStreak: Int = 0
    private var lastExecutedActionName: String? = null
    private var lastCaptureScreenSig: String? = null

    val unchangedCount: Int
        get() = consecutiveUnchangedSteps

    fun observeScreen(screenSig: String): Int {
        currentScreenSig = screenSig
        if (lastScreenSig == screenSig) {
            consecutiveUnchangedSteps++
        } else {
            lastScreenSig = screenSig
            consecutiveUnchangedSteps = 0
            sameActionStreak = 0
            lastActionSig = null
        }
        return consecutiveUnchangedSteps
    }

    fun buildStuckWarning(lastActionDesc: String): String? {
        if (consecutiveUnchangedSteps < 2) return null
        val desc = lastActionDesc.ifBlank { "son aksiyon" }
        return "UYARI: Önceki $consecutiveUnchangedSteps adımda ekran hiç değişmedi (son: $desc). " +
            "Önceki aksiyon ekranı değiştirmedi; farklı bir buton, koordinat, kaydırma (swipe/scroll_and_find), " +
            "geri tuşu veya farklı bir yöntem dene. Aynı aksiyonu tekrarlama."
    }

    fun shouldBlockRepeatedAction(actionSig: String): Boolean {
        if (actionSig.isEmpty() || actionSig != lastActionSig) return false
        val isTapRepeat = actionSig.startsWith("tap_id:") || actionSig.startsWith("tap_xy:")
        if (isTapRepeat && consecutiveUnchangedSteps >= 1 && sameActionStreak >= 1) {
            return true
        }
        return consecutiveUnchangedSteps >= 2 && sameActionStreak >= 2
    }

    fun shouldBlockConsecutiveCapture(actionName: String): Boolean {
        val normalized = actionName.lowercase(Locale.ROOT).trim()
        return normalized in CAPTURE_ACTIONS &&
            lastExecutedActionName in CAPTURE_ACTIONS &&
            lastCaptureScreenSig != null &&
            lastCaptureScreenSig == currentScreenSig
    }

    fun recordAction(actionSig: String) {
        if (actionSig == lastActionSig) {
            sameActionStreak++
        } else {
            lastActionSig = actionSig
            sameActionStreak = 1
        }
    }

    fun recordExecutedAction(actionName: String) {
        val normalized = actionName.lowercase(Locale.ROOT).trim()
        lastExecutedActionName = normalized
        if (normalized in CAPTURE_ACTIONS) {
            lastCaptureScreenSig = currentScreenSig
        }
    }

    fun resetOnUserSteering() {
        consecutiveUnchangedSteps = 0
        sameActionStreak = 0
        lastActionSig = null
    }
}

object SensitiveActionGuard {
    private val PURCHASE_PHRASES = listOf(
        "satin al", "satin almayi onayla", "odeme yap", "odemeyi onayla",
        "odemeyi tamamla", "odemeye gec", "sepeti onayla", "siparis ver",
        "siparis olustur", "siparisi tamamla", "siparisi onayla",
        "buy now", "place order", "confirm order", "confirm purchase",
        "complete order", "proceed to checkout", "pay now"
    )
    private val PURCHASE_TOKENS = setOf(
        "ode", "havale", "eft", "transfer", "buy", "purchase", "pay", "checkout"
    )
    private val DELETE_PHRASES = listOf(
        "kalici sil", "hesabi sil", "tumunu sil", "cop kutusundan sil",
        "remove permanently", "delete permanently", "clear all"
    )
    private val DELETE_TOKENS = setOf("sil", "delete", "erase", "format")

    private val MESSAGING_PACKAGES = setOf(
        "com.whatsapp",
        "com.whatsapp.w4b",
        "org.telegram.messenger",
        "com.instagram.android",
        "com.google.android.apps.messaging",
        "com.samsung.android.messaging",
        "com.android.mms"
    )

    private val MESSAGING_SEND_ID_SUFFIXES = listOf(
        ":id/send",
        ":id/send_btn",
        ":id/fab_send",
        ":id/send_media_button",
        ":id/send_message_button_icon",
        ":id/send_button",
        ":id/chat_send_btn"
    )

    private val MESSAGING_SEND_LABELS = setOf(
        "gonder", "send", "sms gonder", "mesaj gonder", "resmi gonder", "fotografi gonder"
    )

    private val MESSAGING_SEND_TOKENS = setOf("gonder", "send", "yolla")

    private val CALL_PACKAGE_HINTS = listOf("dialer", "telecom")

    private val CALL_ID_SUFFIXES = listOf(
        ":id/dialpad_floating_action_button",
        ":id/call_button",
        ":id/call_btn",
        ":id/voice_call",
        ":id/video_call",
        ":id/menuitem_call"
    )

    private val EXPLICIT_CALL_PHRASES = listOf("sesli arama", "goruntulu arama")
    private val DIALER_CALL_LABELS = setOf("ara", "call", "sesli arama", "goruntulu arama")

    fun getSensitiveReason(
        label: String,
        resId: String,
        pkg: String,
        confirmRequired: Boolean
    ): String? {
        if (confirmRequired) return "Hassas işlem onayı"

        val foldedWords = TurkishText.foldTrWords(label)
        val padded = " $foldedWords "
        val tokens = if (foldedWords.isEmpty()) emptyList() else foldedWords.split(" ").filter { it.isNotEmpty() }
        val lowerId = resId.lowercase(Locale.ROOT).trim()
        val lowerPkg = pkg.lowercase(Locale.ROOT).trim()

        if (PURCHASE_PHRASES.any { padded.contains(" $it ") } || tokens.any { it in PURCHASE_TOKENS }) {
            return "Ödeme / satın alma onayı"
        }

        if (DELETE_PHRASES.any { padded.contains(" $it ") } || tokens.any { it in DELETE_TOKENS }) {
            return "Silme işlemi onayı"
        }

        if (lowerPkg in MESSAGING_PACKAGES || lowerId.contains("whatsapp") || lowerId.contains("messaging")) {
            if (MESSAGING_SEND_ID_SUFFIXES.any { lowerId.endsWith(it) } ||
                lowerId == "send" ||
                lowerId == "send_btn" ||
                lowerId == "fab_send" ||
                lowerId == "send_media_button" ||
                lowerId == "send_message_button_icon" ||
                lowerId == "send_button" ||
                foldedWords in MESSAGING_SEND_LABELS ||
                tokens.any { it in MESSAGING_SEND_TOKENS }
            ) {
                return "Mesaj gönderme onayı"
            }
        }

        val isCallPackage = CALL_PACKAGE_HINTS.any { lowerPkg.contains(it) }
        if (CALL_ID_SUFFIXES.any { lowerId.endsWith(it) } ||
            lowerId == "dialpad_floating_action_button" ||
            lowerId == "call_button" ||
            lowerId == "voice_call" ||
            lowerId == "video_call" ||
            lowerId == "menuitem_call" ||
            EXPLICIT_CALL_PHRASES.any { padded.contains(" $it ") } ||
            (isCallPackage && foldedWords in DIALER_CALL_LABELS)
        ) {
            return "Arama başlatma onayı"
        }

        return null
    }
}

data class EditableCandidateInfo(
    val index: Int,
    val viewId: String,
    val className: String,
    val isEditable: Boolean,
    val isFocused: Boolean,
    val isVisibleToUser: Boolean,
    val isEnabled: Boolean,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
)

object TextInputHelper {
    val PRIORITY_INPUT_IDS = listOf(
        "search_src_text",
        "search_input",
        "search_bar",
        "url_bar",
        "search_box_text",
        "entry",
        "input"
    )

    private val SECONDARY_INPUT_IDS = listOf(
        "search_edit",
        "omnibox",
        "query",
        "composer",
        "message_input",
        "search_plate"
    )

    private val BROWSER_PACKAGES = setOf(
        "com.android.chrome",
        "com.chrome.beta",
        "com.chrome.dev",
        "com.chrome.canary",
        "com.sec.android.app.sbrowser",
        "org.mozilla.firefox",
        "com.microsoft.emmx",
        "com.brave.browser",
        "com.opera.browser",
        "com.opera.mini.native",
        "com.duckduckgo.mobile.android"
    )

    fun isTextInputClass(className: String): Boolean {
        val lower = className.lowercase(Locale.ROOT)
        return lower.contains("edittext") || lower.contains("autocompletetextview")
    }

    fun isEditableOrTextInput(isEditable: Boolean, className: String): Boolean =
        isEditable || isTextInputClass(className)

    fun isPriorityInputViewId(viewId: String): Boolean {
        val lower = viewId.lowercase(Locale.ROOT)
        return PRIORITY_INPUT_IDS.any { lower.contains(it) }
    }

    fun isNativeBrowserBarId(viewId: String): Boolean {
        val lower = viewId.lowercase(Locale.ROOT)
        return lower.contains("url_bar") || lower.contains("omnibox") || lower.contains("search_box_text")
    }

    fun isWebOrBrowserContext(
        activePackage: String,
        nodeClassName: String,
        hasWebViewAncestor: Boolean
    ): Boolean =
        hasWebViewAncestor ||
            nodeClassName.contains("WebView", ignoreCase = true) ||
            activePackage.lowercase(Locale.ROOT).trim() in BROWSER_PACKAGES

    fun didTextWriteSucceed(
        expectedText: String,
        actualText: String?,
        isHintShowing: Boolean,
        hintText: String?
    ): Boolean {
        if (expectedText.isEmpty()) {
            return actualText.isNullOrEmpty() || isHintShowing
        }
        if (isHintShowing) return false
        val actual = actualText?.trim().orEmpty()
        if (actual.isEmpty()) return false
        val expected = expectedText.trim()
        val hint = hintText?.trim().orEmpty()
        if (hint.isNotEmpty() && actual.equals(hint, ignoreCase = true) && !expected.equals(hint, ignoreCase = true)) {
            return false
        }
        return actual == expected || actual.contains(expected, ignoreCase = true)
    }

    private fun areaOf(c: EditableCandidateInfo): Long =
        (c.right - c.left).toLong() * (c.bottom - c.top).toLong()

    fun selectBestEditableIndex(
        candidates: List<EditableCandidateInfo>,
        targetX: Int?,
        targetY: Int?
    ): Int {
        val valid = candidates.filter {
            it.isEnabled &&
                it.right > it.left &&
                it.bottom > it.top &&
                isEditableOrTextInput(it.isEditable, it.className)
        }
        if (valid.isEmpty()) return -1

        val visible = valid.filter { it.isVisibleToUser }
        if (visible.isNotEmpty()) {
            if (targetX != null && targetY != null && visible.none { it.isFocused }) {
                val tappedNonBar = visible.filter {
                    !isNativeBrowserBarId(it.viewId) &&
                        targetX in it.left..it.right &&
                        targetY in it.top..it.bottom
                }
                if (tappedNonBar.isNotEmpty()) {
                    return tappedNonBar.minWith(compareBy<EditableCandidateInfo> { areaOf(it) }.thenBy { it.index }).index
                }
            }

            fun score(c: EditableCandidateInfo): Int {
                var s = 0
                val lowerId = c.viewId.lowercase(Locale.ROOT)
                val shortId = lowerId.substringAfterLast("/")
                if (c.isFocused && c.isEditable) s += 200
                if (isPriorityInputViewId(lowerId)) {
                    s += 100
                    if (shortId in PRIORITY_INPUT_IDS) s += 10
                }
                if (SECONDARY_INPUT_IDS.any { lowerId.contains(it) }) s += 25
                if (c.isEditable) s += 40
                if (c.isFocused) s += 30
                if (targetX != null && targetY != null && targetX in c.left..c.right && targetY in c.top..c.bottom) {
                    s += 35
                }
                return s
            }

            return visible.maxWith(
                compareBy<EditableCandidateInfo> { score(it) }
                    .thenByDescending { -areaOf(it) }
                    .thenByDescending { -it.index }
            ).index
        }

        if (targetX != null && targetY != null) {
            val underCoords = valid.filter {
                targetX in it.left..it.right && targetY in it.top..it.bottom
            }
            if (underCoords.isNotEmpty()) {
                return underCoords.minWith(compareBy<EditableCandidateInfo> { areaOf(it) }.thenBy { it.index }).index
            }
        }

        return -1
    }
}

data class NavDecision(
    val allowed: Boolean,
    val warningForPrompt: String? = null,
    val logNote: String? = null
)

class AppNavigationGuard {
    companion object {
        private val KNOWN_PACKAGE_LABELS: Map<String, String> = mapOf(
            "com.whatsapp" to "WhatsApp",
            "com.whatsapp.w4b" to "WhatsApp Business",
            "com.instagram.android" to "Instagram",
            "com.google.android.youtube" to "YouTube",
            "com.google.android.apps.youtube.music" to "YouTube Music",
            "com.spotify.music" to "Spotify",
            "com.zhiliaoapp.musically" to "TikTok",
            "com.ss.android.ugc.trill" to "TikTok",
            "com.android.chrome" to "Chrome",
            "com.sec.android.app.sbrowser" to "Samsung Internet",
            "com.android.settings" to "Ayarlar",
            "com.google.android.apps.maps" to "Google Haritalar",
            "com.google.android.gm" to "Gmail",
            "com.google.android.googlequicksearchbox" to "Google",
            "org.telegram.messenger" to "Telegram",
            "com.discord" to "Discord",
            "com.twitter.android" to "X",
            "com.android.vending" to "Play Store",
            "com.google.android.apps.messaging" to "Mesajlar",
            "com.samsung.android.messaging" to "Mesajlar",
            "com.samsung.android.dialer" to "Telefon",
            "com.google.android.dialer" to "Telefon",
            "com.android.dialer" to "Telefon",
            "com.samsung.android.app.contacts" to "Rehber",
            "com.google.android.contacts" to "Rehber",
            "com.sec.android.gallery3d" to "Galeri",
            "com.google.android.apps.photos" to "Fotoğraflar",
            "com.sec.android.app.myfiles" to "Dosyalarım",
            "com.google.android.apps.nbu.files" to "Files",
            "com.sec.android.app.notes" to "Samsung Notes",
            "com.google.android.keep" to "Google Keep",
            "com.emr9402.ozayskydive" to "Özay Skydive"
        )

        private val LAUNCHER_PACKAGE_HINTS = listOf(
            "launcher",
            "miui.home",
            "trebuchet",
            "quickstep",
            "hilauncher",
            "nova",
            "lawnchair",
            "oneplus.launcher",
            "oppo.launcher",
            "huawei.android.launcher",
            "sec.android.app.launcher",
            "nexuslauncher"
        )

        private val SEARCH_RES_ID_HINTS = listOf(
            "search", "menuitem_search", "action_search", "search_bar",
            "search_src_text", "search_input", "search_box", "search_button"
        )

        private val SEARCH_LABEL_HINTS = listOf(
            "ara", "arama", "search", "meta ai"
        )

        private val SAME_SCREEN_PHRASES = listOf(
            "bu ekrandaki", "bu ekranda", "buradaki", "ekrandaki",
            "su anki ekranda", "mevcut ekrandaki", "bunu sil", "sunu sil",
            "buna bas", "suna bas", "buna tikla", "suna tikla",
            "bu mesaji", "bu sohbeti", "bu fotografi", "bu videoyu", "bu ogeyi"
        )

        private val MULTI_APP_OR_EXIT_CUES = listOf(
            "sonra", "ardindan", "geri git", "geri don", "geri bas",
            "ana ekran", "ana sayfaya", "uygulamadan cik", "kapatip", "baska uygulama"
        )

        private val EXPLICIT_BACK_OR_EXIT_PHRASES = listOf(
            "geri git", "geri don", "geri bas", "bir geri", "onceki ekrana",
            "ana ekran", "ana sayfaya don", "ana sayfaya git",
            "uygulamadan cik", "uygulamayi kapat", "cikis yap"
        )

        private val EXPLICIT_LAUNCHER_RETURN_PHRASES = listOf(
            "ana ekrana don",
            "ana sayfaya don",
            "ana sayfaya git",
            "uygulamadan cik",
            "uygulamayi kapat",
            "uygulamadan cikis",
            "cikis yap",
            "eve don"
        )

        private val EXACT_LAUNCHER_RETURN_COMMANDS = setOf("ana ekran", "kapat", "cik", "home")

        private val IGNORED_APP_NAMES = setOf(
            "ana ekran", "ekran", "bilinmiyor", "home", "launcher"
        )

        private val APP_CONTEXT_TOKENS = setOf(
            "uygulama", "uygulamasi", "uygulamasini", "uygulamasina", "uygulamasindan",
            "ac", "gir", "gec", "baslat", "app"
        )

        private val AMBIGUOUS_APP_NAMES = setOf(
            "ara", "not", "git", "mesaj", "dosya", "ayar", "kamera", "getir",
            "mesajlar", "ayarlar", "telefon", "rehber", "galeri", "haritalar", "dosyalarim"
        )

        private val EXTRA_DISTINCT_APP_NAMES = listOf(
            "instagram", "whatsapp", "youtube", "tiktok", "telegram", "chrome",
            "spotify", "trendyol", "yemeksepeti", "getir", "hepsiburada", "migros",
            "gmail", "discord", "snapchat", "linkedin", "reddit", "pinterest",
            "facebook", "maps", "haritalar", "ayarlar", "mesajlar", "galeri",
            "dosyalarim", "telefon", "rehber", "play store"
        )

        private val BOTTOM_TAB_RES_ID_HINTS = listOf(
            "tab", "bottom_nav", "navigation_", "nav_", "menuitem"
        )

        private val BOTTOM_TAB_LABELS = setOf(
            "sohbet", "sohbetler", "chats", "durum", "guncellemeler", "updates",
            "topluluk", "topluluklar", "communities", "aramalar", "calls",
            "ana sayfa", "home", "kesfet", "explore", "search", "reels",
            "profil", "profile", "sepet", "sepetim", "cart", "kategoriler",
            "categories", "favoriler", "favorilerim", "siparisler", "siparislerim",
            "akis", "feed", "abonelikler", "kitaplik", "bildirimler", "gelen kutusu"
        )

        private val CHAT_COMPOSE_RES_ID_HINTS = listOf(
            "entry", "compose", "comment_edit", "message_input", "chat_input"
        )

        private val NAV_UP_HINTS = listOf("back", "geri", "navigate up", "yukari git")

        private val MAIN_LIST_RES_ID_HINTS = listOf(
            "conversations_row", "conversation_list", "main_list", "feed_list"
        )

        private val TURKISH_SUFFIX_PATTERN =
            "(?:a|e|i|u|da|de|ta|te|dan|den|tan|ten|ya|ye|yi|yu|nin|nun|in|un)?"

        fun isLauncherPackage(pkg: String, defaultLauncherPkg: String? = null): Boolean {
            val lower = pkg.trim().lowercase(Locale.ROOT)
            if (lower.isEmpty() || lower == "bilinmiyor") return false
            if (!defaultLauncherPkg.isNullOrBlank() && lower == defaultLauncherPkg.trim().lowercase(Locale.ROOT)) {
                return true
            }
            return lower in AppEcosystemKnowledge.ALL_ECOSYSTEM_LAUNCHER_PACKAGES ||
                LAUNCHER_PACKAGE_HINTS.any { lower.contains(it) }
        }

        fun knownAppNameForPackage(pkg: String, defaultLauncherPkg: String? = null): String {
            val lower = pkg.trim().lowercase(Locale.ROOT)
            if (lower.isEmpty() || lower == "bilinmiyor") return "Bilinmiyor"
            KNOWN_PACKAGE_LABELS[lower]?.let { return it }
            if (isLauncherPackage(lower, defaultLauncherPkg)) return "Ana Ekran"
            val tail = lower.substringAfterLast('.').ifBlank { lower }
            return tail.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.ROOT) else it.toString() }
        }

        fun formatActiveAppHeader(appName: String, activePkg: String): String {
            val pkg = activePkg.trim().ifEmpty { "bilinmiyor" }
            val name = appName.trim().ifEmpty { knownAppNameForPackage(pkg) }
            return "Şu anki uygulama: $name ($pkg)"
        }

        fun hasInAppSearchNode(nodes: List<SomNode>): Boolean {
            return nodes.any { node ->
                val res = node.resId.lowercase(Locale.ROOT)
                val lbl = TurkishText.foldTrWords(node.label)
                SEARCH_RES_ID_HINTS.any { res.contains(it) } ||
                    lbl == "ara" ||
                    lbl == "arama" ||
                    lbl == "search" ||
                    SEARCH_LABEL_HINTS.any { lbl.startsWith("$it ") || lbl.contains(" $it") }
            }
        }

        fun isSameScreenGoal(goal: String): Boolean {
            val folded = TurkishText.foldTrWords(goal)
            if (folded.isEmpty()) return false
            if (MULTI_APP_OR_EXIT_CUES.any { folded.contains(it) }) return false
            return SAME_SCREEN_PHRASES.any { folded.contains(it) }
        }

        fun goalExplicitlyWantsBackOrExit(goal: String): Boolean {
            val folded = TurkishText.foldTrWords(goal)
            if (folded.isEmpty()) return false
            return EXPLICIT_BACK_OR_EXIT_PHRASES.any { folded.contains(it) }
        }

        fun isLauncherReturnAllowedByGoal(goal: String): Boolean {
            val folded = TurkishText.foldTrWords(goal)
            if (folded.isEmpty()) return false
            if (folded in EXACT_LAUNCHER_RETURN_COMMANDS) return true
            val padded = " $folded "
            return EXPLICIT_LAUNCHER_RETURN_PHRASES.any { padded.contains(" $it ") }
        }

        fun goalMentionsOtherApp(
            goal: String,
            currentPkg: String,
            currentAppName: String,
            candidateAppNames: Collection<String> = emptyList()
        ): Boolean {
            val foldedGoal = TurkishText.foldTrWords(goal)
            if (foldedGoal.isEmpty()) return false
            val goalTokens = foldedGoal.split(" ").filter { it.isNotEmpty() }
            val paddedGoal = " $foldedGoal "

            val currentPkgLower = currentPkg.trim().lowercase(Locale.ROOT)
            val currentNames = buildSet {
                val foldedName = TurkishText.foldTrWords(currentAppName)
                if (foldedName.isNotEmpty()) add(foldedName)
                KNOWN_PACKAGE_LABELS[currentPkgLower]?.let {
                    val known = TurkishText.foldTrWords(it)
                    if (known.isNotEmpty()) add(known)
                }
            }

            fun isCurrentApp(candidate: String): Boolean {
                if (candidate in currentNames) return true
                return currentNames.any { cur ->
                    candidate.length >= 4 && cur.contains(candidate)
                }
            }

            fun hasNearbyAppContext(tokenIndex: Int): Boolean {
                val start = (tokenIndex - 2).coerceAtLeast(0)
                val end = (tokenIndex + 2).coerceAtMost(goalTokens.lastIndex)
                for (j in start..end) {
                    if (j != tokenIndex && goalTokens[j] in APP_CONTEXT_TOKENS) return true
                }
                return false
            }

            val pool = LinkedHashSet<String>()
            for (raw in candidateAppNames) {
                val folded = TurkishText.foldTrWords(raw)
                if (folded.isNotEmpty()) pool.add(folded)
            }
            for (raw in KNOWN_PACKAGE_LABELS.values) {
                val folded = TurkishText.foldTrWords(raw)
                if (folded.isNotEmpty()) pool.add(folded)
            }
            pool.addAll(EXTRA_DISTINCT_APP_NAMES)

            for (cand in pool) {
                if (cand in IGNORED_APP_NAMES || isCurrentApp(cand)) continue

                if (cand == "x") {
                    if (currentPkgLower != "com.twitter.android") {
                        for (i in goalTokens.indices) {
                            if (goalTokens[i] == "x" && hasNearbyAppContext(i)) return true
                        }
                    }
                    continue
                }

                if (cand in AMBIGUOUS_APP_NAMES) {
                    for (i in goalTokens.indices) {
                        if (goalTokens[i] == cand && hasNearbyAppContext(i)) return true
                    }
                    continue
                }

                if (cand.length < 4) continue

                if (paddedGoal.contains(" $cand ")) {
                    return true
                }

                // Allow Turkish case suffixes on single-token distinct names (skip verbs like "getir")
                if (!cand.contains(' ') && cand.length >= 6 && cand != "google") {
                    val inflectedRegex = Regex("(?<![a-z0-9])${Regex.escape(cand)}$TURKISH_SUFFIX_PATTERN(?![a-z0-9])")
                    if (inflectedRegex.containsMatchIn(foldedGoal)) {
                        return true
                    }
                }
            }

            return false
        }

        fun isLikelyAppHomeScreen(
            activePkg: String,
            nodes: List<SomNode>,
            passiveTexts: List<String>,
            screenHeight: Int
        ): Boolean {
            val pkg = activePkg.trim().lowercase(Locale.ROOT)
            if (pkg.isEmpty() || pkg == "bilinmiyor" || isLauncherPackage(pkg)) return false

            val hasComposeBox = nodes.any { n ->
                val resLower = n.resId.lowercase(Locale.ROOT)
                CHAT_COMPOSE_RES_ID_HINTS.any { resLower.contains(it) }
            }
            if (hasComposeBox) return false

            val distinctBottomTabs = HashSet<String>()
            for (n in nodes) {
                if (!n.clickable && !n.checkable) continue
                val isBottom = if (screenHeight > 0) {
                    n.centerY >= (screenHeight * 0.85f).toInt() || n.bottom >= (screenHeight * 0.90f).toInt()
                } else {
                    n.normY >= 850
                }
                if (!isBottom) continue
                val resLower = n.resId.lowercase(Locale.ROOT)
                val lblFolded = TurkishText.foldTrWords(n.label)
                val hasTabResId = BOTTOM_TAB_RES_ID_HINTS.any { resLower.contains(it) }
                val hasTabLabel = lblFolded.isNotEmpty() && lblFolded.length <= 24 && (
                    lblFolded in BOTTOM_TAB_LABELS ||
                        (lblFolded.split(" ").size <= 2 && BOTTOM_TAB_LABELS.any { lblFolded.startsWith("$it ") })
                    )
                if (hasTabResId || hasTabLabel) {
                    val bucketKey = if (n.normX > 0 || n.centerX > 0) "x${n.normX / 80}" else "${n.resId}:$lblFolded"
                    distinctBottomTabs.add(bucketKey)
                }
            }
            if (distinctBottomTabs.size >= 2) return true

            val hasTopLeftBackArrow = nodes.any { n ->
                if (n.normX > 160 || n.normY > 140) return@any false
                val resLower = n.resId.lowercase(Locale.ROOT)
                val lblFolded = TurkishText.foldTrWords(n.label)
                NAV_UP_HINTS.any { hint -> resLower.contains(hint) || lblFolded.contains(hint) }
            }
            if (hasTopLeftBackArrow) return false

            val hasMainListRow = nodes.any { n ->
                val resLower = n.resId.lowercase(Locale.ROOT)
                MAIN_LIST_RES_ID_HINTS.any { resLower.contains(it) }
            }
            if (hasMainListRow) return true

            val hasFab = nodes.any { n ->
                n.clickable && n.normY >= 700 && n.resId.lowercase(Locale.ROOT).contains("fab")
            }
            if (hasFab) {
                val hasSearchOrMetaAi = nodes.any { n ->
                    val lblFolded = TurkishText.foldTrWords(n.label)
                    val resLower = n.resId.lowercase(Locale.ROOT)
                    lblFolded == "ara" || lblFolded == "search" || lblFolded.contains("meta ai") ||
                        SEARCH_RES_ID_HINTS.any { resLower.contains(it) }
                } || passiveTexts.any { t ->
                    val lblFolded = TurkishText.foldTrWords(t)
                    lblFolded == "ara" || lblFolded.contains("meta ai")
                }
                if (hasSearchOrMetaAi) return true
            }

            return false
        }

        private fun matchesActiveAppName(requestedApp: String, activeAppName: String): Boolean {
            val req = TurkishText.foldTrWords(requestedApp)
            val act = TurkishText.foldTrWords(activeAppName)
            if (req.isEmpty() || act.isEmpty()) return false
            return req == act || (req.length >= 4 && (act.contains(req) || req.contains(act)))
        }
    }

    var sessionTargetPackage: String? = null
        private set

    private var currentPkg: String = ""
    private var currentUiHash: String = ""
    private var lastExecutedAction: String = ""
    private var lastBackFromPkg: String = ""
    private var lastBackFromUiHash: String = ""
    private var consecutiveBackInSamePkg: Int = 0
    private var uiChangedSinceLastBack: Boolean = true
    private val backCausedLauncherExitPkgs = HashSet<String>()
    private var lastExitedPkgToLauncher: String? = null
    private val openAppCountByKey = HashMap<String, Int>()

    fun lockSessionTargetPackage(pkg: String?, defaultLauncherPkg: String? = null) {
        val norm = pkg?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (norm.isEmpty() || norm == "bilinmiyor" || isLauncherPackage(norm, defaultLauncherPkg)) {
            return
        }
        sessionTargetPackage = norm
    }

    fun clearSessionTargetPackage() {
        sessionTargetPackage = null
    }

    fun isLauncherReturnAllowedByGoal(goal: String): Boolean =
        Companion.isLauncherReturnAllowedByGoal(goal)

    fun goalMentionsOtherApp(
        goal: String,
        currentPkg: String,
        currentAppName: String,
        candidateAppNames: Collection<String> = emptyList()
    ): Boolean = Companion.goalMentionsOtherApp(goal, currentPkg, currentAppName, candidateAppNames)

    fun evaluateHome(
        goal: String,
        activePkg: String,
        defaultLauncherPkg: String? = null
    ): NavDecision {
        if (isLauncherReturnAllowedByGoal(goal)) {
            return NavDecision(allowed = true)
        }
        val currentDisplayPkg = activePkg.ifBlank { sessionTargetPackage.orEmpty() }
        return NavDecision(
            allowed = false,
            warningForPrompt = "UYARI: Kullanıcı açıkça ana ekrana dönmeni veya uygulamadan çıkmanı istemedi. 'home' aksiyonu engellendi; mevcut uygulama ($currentDisplayPkg) içinde devam et.",
            logNote = "izinsiz home engellendi"
        )
    }

    fun shouldRecoverSessionAppFromLauncher(
        activePkg: String,
        goal: String,
        defaultLauncherPkg: String? = null
    ): String? {
        val locked = sessionTargetPackage ?: return null
        if (isLauncherPackage(activePkg, defaultLauncherPkg) && !isLauncherReturnAllowedByGoal(goal)) {
            return locked
        }
        return null
    }

    fun observeScreen(activePkg: String, uiHash: String, defaultLauncherPkg: String? = null) {
        val pkg = activePkg.trim().lowercase(Locale.ROOT)
        val launcherNow = isLauncherPackage(pkg, defaultLauncherPkg)

        if (lastExecutedAction == "back" && lastBackFromPkg.isNotEmpty()) {
            if (launcherNow && !isLauncherPackage(lastBackFromPkg, defaultLauncherPkg)) {
                backCausedLauncherExitPkgs.add(lastBackFromPkg)
                lastExitedPkgToLauncher = lastBackFromPkg
                consecutiveBackInSamePkg = 0
            } else if (pkg == lastBackFromPkg) {
                uiChangedSinceLastBack = (uiHash != lastBackFromUiHash)
            } else if (pkg.isNotEmpty() && pkg != lastBackFromPkg) {
                consecutiveBackInSamePkg = 0
                uiChangedSinceLastBack = true
            }
        } else if (pkg.isNotEmpty() && pkg != currentPkg && !launcherNow) {
            consecutiveBackInSamePkg = 0
            uiChangedSinceLastBack = true
        }

        currentPkg = pkg
        currentUiHash = uiHash
    }

    fun evaluateBack(
        goal: String,
        activePkg: String,
        activeAppName: String,
        hasInAppSearch: Boolean,
        defaultLauncherPkg: String? = null,
        isAppHomeScreen: Boolean = false
    ): NavDecision {
        if (goalExplicitlyWantsBackOrExit(goal)) {
            return NavDecision(allowed = true)
        }
        val pkg = activePkg.trim().lowercase(Locale.ROOT)
        val appDisplay = activeAppName.ifBlank { knownAppNameForPackage(pkg, defaultLauncherPkg) }

        if (isLauncherPackage(pkg, defaultLauncherPkg)) {
            return NavDecision(
                allowed = false,
                warningForPrompt = "UYARI: Zaten Ana Ekran'dasın, back tuşu işe yaramaz. Hedef uygulamayı open_app ile aç.",
                logNote = "ana ekranda gereksiz back engellendi"
            )
        }

        if (isSameScreenGoal(goal)) {
            return NavDecision(
                allowed = false,
                warningForPrompt = "UYARI: Kullanıcı bu ekrandaki öğe üzerinde işlem istedi. ASLA back veya open_app kullanma; doğrudan mevcut ekrandaki öğeye tap_id, long_press_id veya tap_xy uygula!",
                logNote = "aynı ekran görevinde back engellendi"
            )
        }

        if (isAppHomeScreen) {
            return NavDecision(
                allowed = false,
                warningForPrompt = "Zaten uygulamanın ana ekranındasın, back basma; aşağı kaydır veya arama çubuğunu kullan",
                logNote = "$pkg ana ekranında back engellendi"
            )
        }

        if (pkg.isNotEmpty() && pkg in backCausedLauncherExitPkgs) {
            return NavDecision(
                allowed = false,
                warningForPrompt = "UYARI: Az önce back tuşu $appDisplay ($pkg) uygulamasından çıkıp ana ekrana düşürdü! Çık-gir döngüsünü önlemek için tekrar back engellendi. Aradığın kişi, sohbet veya içerik ekranda yoksa uygulamadaki arama çubuğuna / büyüteç ikonuna tap_and_type ile aranan ifadeyi yaz.",
                logNote = "$pkg çık-gir back engellendi"
            )
        }

        if (consecutiveBackInSamePkg >= 1 && (hasInAppSearch || !uiChangedSinceLastBack)) {
            return NavDecision(
                allowed = false,
                warningForPrompt = "UYARI: $appDisplay ($pkg) içinde üst üste back basmak uygulamadan çıkıp ana ekrana düşürür; bu nedenle back engellendi! Aradığın öğe ekranda yoksa uygulamadaki arama çubuğuna / büyüteç ikonuna tap_and_type ile aranan ifadeyi yaz, çıkan sonucu tıkla.",
                logNote = "$pkg üst üste back engellendi (arama/sabit ekran)"
            )
        }

        if (consecutiveBackInSamePkg >= 2) {
            return NavDecision(
                allowed = false,
                warningForPrompt = "UYARI: $appDisplay ($pkg) içinde art arda 2 kez back basıldı; uygulamadan çıkıp ana ekrana düşmemek için daha fazla back engellendi. Uygulama içi arama çubuğuna / büyüteç ikonuna tap_and_type kullan veya ekrandaki menülerden ilerle.",
                logNote = "$pkg art arda 3. back engellendi"
            )
        }

        return NavDecision(allowed = true)
    }

    fun evaluateOpenApp(
        goal: String,
        requestedApp: String,
        resolvedTargetPkg: String?,
        activePkg: String,
        activeAppName: String,
        defaultLauncherPkg: String? = null
    ): NavDecision {
        val curPkg = activePkg.trim().lowercase(Locale.ROOT)
        val targetPkg = resolvedTargetPkg?.trim()?.lowercase(Locale.ROOT).orEmpty()
        val targetKey = targetPkg.ifEmpty { TurkishText.foldTrWords(requestedApp) }
        val appDisplay = activeAppName.ifBlank { knownAppNameForPackage(curPkg, defaultLauncherPkg) }

        val alreadyInTarget = (targetPkg.isNotEmpty() && targetPkg == curPkg) ||
            (targetPkg.isEmpty() && matchesActiveAppName(requestedApp, appDisplay))
        if (alreadyInTarget) {
            return NavDecision(
                allowed = false,
                warningForPrompt = "UYARI: Zaten $appDisplay ($curPkg) uygulaması içindesin! Zaten bu uygulamanın içindesin, mevcut ekranda devam et. Aynı uygulamayı tekrar open_app ile açma; mevcut ekrandaki öğeye tap_id/long_press_id/tap_xy ile dokun veya uygulama içi arama çubuğuna / büyüteç ikonuna tap_and_type ile aranan ifadeyi yaz.",
                logNote = "zaten açık olan $curPkg için open_app engellendi"
            )
        }

        if (isSameScreenGoal(goal)) {
            return NavDecision(
                allowed = false,
                warningForPrompt = "UYARI: Kullanıcı bu ekrandaki öğe üzerinde işlem istedi. ASLA open_app veya back kullanma; doğrudan mevcut ekrandaki öğeye tap_id, long_press_id veya tap_xy uygula!",
                logNote = "aynı ekran görevinde open_app engellendi"
            )
        }

        val opensSoFar = if (targetKey.isNotEmpty()) openAppCountByKey[targetKey] ?: 0 else 0
        if (opensSoFar >= 2) {
            return NavDecision(
                allowed = false,
                warningForPrompt = "UYARI: '$requestedApp' uygulaması bu görevde zaten $opensSoFar kez açıldı; çık-gir döngüsünü önlemek için tekrar open_app engellendi. Mevcut ekrandaki öğelerle veya arama çubuğuyla devam et.",
                logNote = "$targetKey çık-gir open_app ($opensSoFar) engellendi"
            )
        }

        // Allow 1 recovery open_app from Launcher if back accidentally dropped us out, with an immediate warning
        if (opensSoFar <= 1 && isLauncherPackage(curPkg, defaultLauncherPkg) && targetPkg.isNotEmpty() && targetPkg == lastExitedPkgToLauncher) {
            return NavDecision(
                allowed = true,
                warningForPrompt = "UYARI: Az önce back tuşu seni '$requestedApp' uygulamasından ana ekrana çıkardı. Uygulamaya dönüldüğünde tekrar back basma; aradığın kişi/içerik görünmüyorsa uygulama içi arama çubuğuna / büyüteç ikonuna tap_and_type ile yaz!"
            )
        }

        return NavDecision(allowed = true)
    }

    fun recordActionExecuted(
        actionName: String,
        activePkg: String,
        resolvedTargetPkg: String? = null,
        requestedApp: String = ""
    ) {
        val act = actionName.trim().lowercase(Locale.ROOT)
        val pkg = activePkg.trim().lowercase(Locale.ROOT)
        lastExecutedAction = act
        when (act) {
            "back" -> {
                lastBackFromPkg = pkg
                lastBackFromUiHash = currentUiHash
                consecutiveBackInSamePkg++
            }
            "open_app" -> {
                consecutiveBackInSamePkg = 0
                val key = resolvedTargetPkg?.trim()?.lowercase(Locale.ROOT)?.ifEmpty { null }
                    ?: TurkishText.foldTrWords(requestedApp)
                if (key.isNotEmpty()) {
                    openAppCountByKey[key] = (openAppCountByKey[key] ?: 0) + 1
                }
            }
            else -> {
                consecutiveBackInSamePkg = 0
            }
        }
    }

    fun recordLauncherDropFromBack(exitedPkg: String) {
        val pkg = exitedPkg.trim().lowercase(Locale.ROOT)
        if (pkg.isEmpty() || pkg == "bilinmiyor" || isLauncherPackage(pkg)) return
        backCausedLauncherExitPkgs.add(pkg)
        lastExitedPkgToLauncher = pkg
        consecutiveBackInSamePkg = 0
        lastExecutedAction = "back"
    }

    fun resetOnUserSteering() {
        consecutiveBackInSamePkg = 0
        uiChangedSinceLastBack = true
        backCausedLauncherExitPkgs.clear()
        lastExitedPkgToLauncher = null
        openAppCountByKey.clear()
    }
}

class ModelChainSession(
    val models: List<String> = ModelChainExecutor.MODEL_CHAIN
) {
    init {
        require(models.isNotEmpty()) { "Model zinciri boş olamaz" }
    }

    @Volatile
    private var activeIndex: Int = 0

    val currentModel: String
        get() = models[activeIndex.coerceIn(0, models.lastIndex)]

    val isUsingFallback: Boolean
        get() = activeIndex > 0

    fun reset() {
        activeIndex = 0
    }

    fun pinIndex(idx: Int) {
        if (idx in models.indices) {
            activeIndex = idx
        }
    }

    fun candidateIndices(): List<Int> {
        val safeActive = activeIndex.coerceIn(0, models.lastIndex)
        return (safeActive..models.lastIndex).toList() + (0 until safeActive).toList()
    }
}

object ModelChainExecutor {
    val MODEL_CHAIN: List<String> = listOf(
        "gemini-3.8-flash",
        "gemini-helium",
        "gemini-3.6-flash",
        "gemini-3.5-flash-lite"
    )
    val RETRYABLE_HTTP_CODES: Set<Int> = setOf(429, 500, 502, 503, 504)
    const val SWITCH_DELAY_MS: Long = 600L
    const val REMEMBERED_MODEL_TTL_MS: Long = 30L * 60L * 1000L

    fun isRetryableHttpCode(code: Int): Boolean = code in RETRYABLE_HTTP_CODES

    private val LEGACY_REGEX = Regex("^(models/)?gemini-(1\\.5|2\\.0|2\\.5)\\b", RegexOption.IGNORE_CASE)

    private fun cleanNonLegacyModel(model: String?): String? {
        val raw = model?.trim().orEmpty()
        if (raw.isEmpty() || LEGACY_REGEX.containsMatchIn(raw)) return null
        val cleaned = if (raw.startsWith("models/", ignoreCase = true)) {
            raw.substring(7).trim()
        } else {
            raw
        }
        return if (cleaned.isNotEmpty() && !LEGACY_REGEX.containsMatchIn(cleaned)) cleaned else null
    }

    fun resolveRememberedModel(
        savedModel: String?,
        savedAtMs: Long,
        nowMs: Long,
        ttlMs: Long = REMEMBERED_MODEL_TTL_MS
    ): String? {
        if (savedAtMs <= 0L || nowMs < savedAtMs || ttlMs <= 0L) return null
        if ((nowMs - savedAtMs) >= ttlMs) return null
        return cleanNonLegacyModel(savedModel)
    }

    fun buildChain(preferredModel: String? = null, rememberedModel: String? = null): List<String> {
        val result = LinkedHashSet<String>()
        cleanNonLegacyModel(rememberedModel)?.let { result.add(it) }
        cleanNonLegacyModel(preferredModel)?.let { result.add(it) }
        result.addAll(MODEL_CHAIN)
        return result.toList()
    }

    fun execute(
        session: ModelChainSession,
        switchDelayMs: Long = SWITCH_DELAY_MS,
        maxJsonRetries: Int = 1,
        sleepFn: (Long) -> Unit = { Thread.sleep(it) },
        shouldAbort: () -> Boolean = { false },
        onModelSwitch: ((nextModel: String, statusCode: Int?) -> Unit)? = null,
        onRetryStatus: ((String) -> Unit)? = null,
        callModel: (modelName: String, jsonCorrectionHint: String?) -> String,
        parseAction: (String) -> AgentAction = { AgentActionParser.parseStrict(it) }
    ): AgentAction {
        val candidates = session.candidateIndices()
        var lastStatusCode = 0
        var lastErrorDetail = ""
        var allQuota429 = true

        for (idxPos in candidates.indices) {
            if (shouldAbort()) throw AgentAbortedException()
            val modelIdx = candidates[idxPos]
            val modelName = session.models[modelIdx]

            for (jsonAttempt in 0..maxJsonRetries) {
                if (shouldAbort()) throw AgentAbortedException()
                val hint = if (jsonAttempt == 0) {
                    null
                } else {
                    "Önceki yanıtın geçerli JSON değildi. Sadece tek bir geçerli JSON nesnesi döndür; başka açıklama veya markdown yazma."
                }

                val rawText: String = try {
                    callModel(modelName, hint)
                } catch (e: AgentAbortedException) {
                    throw e
                } catch (e: AgentFriendlyException) {
                    throw e
                } catch (e: HttpRetryableException) {
                    if (shouldAbort()) throw AgentAbortedException()
                    val code = e.statusCode
                    val detail = AgentErrorFormatter.extractShortServerError(
                        e.message.orEmpty(),
                        "HTTP $code"
                    )
                    if (!isRetryableHttpCode(code)) {
                        throw AgentFriendlyException("Sunucu yanıt vermedi (HTTP $code): $detail", e)
                    }
                    lastStatusCode = code
                    lastErrorDetail = detail
                    if (code != 429) allQuota429 = false
                    if (idxPos < candidates.lastIndex) {
                        val nextModel = session.models[candidates[idxPos + 1]]
                        onModelSwitch?.invoke(nextModel, code)
                        AgentRetryExecutor.sleepInterruptibly(switchDelayMs, sleepFn, shouldAbort)
                    }
                    break
                } catch (e: SocketTimeoutException) {
                    if (shouldAbort()) throw AgentAbortedException()
                    allQuota429 = false
                    lastErrorDetail = AgentErrorFormatter.extractShortServerError(
                        e.message.orEmpty(),
                        "Bağlantı zaman aşımı"
                    )
                    if (idxPos < candidates.lastIndex) {
                        val nextModel = session.models[candidates[idxPos + 1]]
                        onModelSwitch?.invoke(nextModel, null)
                        AgentRetryExecutor.sleepInterruptibly(switchDelayMs, sleepFn, shouldAbort)
                    }
                    break
                } catch (e: IOException) {
                    if (shouldAbort()) throw AgentAbortedException()
                    allQuota429 = false
                    lastErrorDetail = AgentErrorFormatter.extractShortServerError(
                        e.message.orEmpty(),
                        "Ağ bağlantı hatası"
                    )
                    if (idxPos < candidates.lastIndex) {
                        val nextModel = session.models[candidates[idxPos + 1]]
                        onModelSwitch?.invoke(nextModel, null)
                        AgentRetryExecutor.sleepInterruptibly(switchDelayMs, sleepFn, shouldAbort)
                    }
                    break
                }

                try {
                    val action = parseAction(rawText)
                    session.pinIndex(modelIdx)
                    return action
                } catch (e: JSONException) {
                    if (shouldAbort()) throw AgentAbortedException()
                    if (jsonAttempt < maxJsonRetries) {
                        onRetryStatus?.invoke("Yanıt biçimi düzeltiliyor...")
                    } else {
                        throw AgentFriendlyException(
                            "Yapay zeka geçerli yanıt üretemedi. Lütfen tekrar dene.",
                            e
                        )
                    }
                }
            }
        }

        val shortDetail = lastErrorDetail.ifBlank { "Sunucu yanıt vermedi" }
        if (allQuota429 && lastStatusCode == 429) {
            throw QuotaExceededException("Tüm modeller kota sınırında (HTTP 429): $shortDetail")
        }
        if (lastStatusCode > 0) {
            throw AgentFriendlyException("Tüm modeller yanıt vermedi (HTTP $lastStatusCode): $shortDetail")
        }
        throw AgentFriendlyException("Tüm modeller yanıt vermedi (Ağ/Zaman aşımı): $shortDetail")
    }
}

enum class ObstacleType {
    CAPTCHA,
    AUTH_OR_SECRET,
    SECURE_SCREEN
}

data class DetectedObstacle(
    val type: ObstacleType,
    val code: String,
    val userPrompt: String
)

data class ScreenInterruptHint(
    val kind: String,
    val dismissNodeId: Int?,
    val promptHint: String
)

object ScreenObstacleDetector {
    private val CAPTCHA_PHRASES = listOf(
        "ben robot degilim", "robot degilim", "i am not a robot", "im not a robot",
        "recaptcha", "hcaptcha", "captcha", "insan oldugunuzu dogrulayin",
        "verify you are human", "guvenlik dogrulamasini tamamlayin", "bulmacayi tamamlayin"
    )

    private val EDITABLE_SECRET_HINTS = listOf(
        "sifre", "parola", "password", "passwd", "passcode",
        "pin_code", "pin_entry", "otp", "verification_code", "dogrulama_kodu",
        "cvv", "card_number", "kart_numara", "security_code"
    )

    private val AUTH_PROMPT_PHRASES = listOf(
        "sifrenizi girin", "parolanizi girin", "enter your password",
        "dogrulama kodunu girin", "enter verification code", "sms kodunu girin",
        "tek kullanimlik sifre", "parmak izinizi okutun", "kimliginizi dogrulayin",
        "3d secure"
    )

    private val BIOMETRIC_PKG_HINTS = listOf("biometrics", "keyguard", "credential")
    private val BIOMETRIC_VERIFY_HINTS = listOf(
        "dogrula", "verify", "parmak izi", "fingerprint", "yuz", "face", "pin", "desen", "pattern", "sifre", "parola"
    )

    private val PERMISSION_PKG_HINTS = listOf("permissioncontroller", "packageinstaller")
    private val PERMISSION_LABEL_HINTS = listOf(
        "uygulamayi kullanirken", "while using the app", "yalnizca bu sefer", "only this time"
    )

    private val DISMISS_LABEL_EXACT = setOf(
        "reklami atla", "skip ad", "reklami kapat", "close ad",
        "simdi degil", "not now", "daha sonra", "maybe later",
        "hayir tesekkurler", "no thanks", "kapat", "close", "atla", "skip", "dismiss"
    )
    private val DISMISS_RES_ID_HINTS = listOf("close_btn", "close_button", "dismiss", "skip_ad", "ad_close")
    private val POPUP_CONTEXT_HINTS = listOf(
        "reklam", "sponsored", "sponsorlu", "cerez", "cookie", "kampanya",
        "premium", "ucretsiz dene", "bildirimleri ac", "degerlendir", "puan ver",
        "guncelleme", "ad_badge", "ad_container", "reklami atla", "skip ad"
    )

    private val NON_KEYBOARD_BLOCKING_ACTIONS = setOf(
        "tap_and_type", "type_text", "clear_text", "press_enter"
    )

    fun detectHumanHandoffObstacle(
        activePackage: String,
        nodes: List<SomNode>,
        passiveTexts: List<String>,
        isSecureBlack: Boolean
    ): DetectedObstacle? {
        if (isSecureBlack && nodes.isEmpty() && passiveTexts.isEmpty()) {
            return DetectedObstacle(
                type = ObstacleType.SECURE_SCREEN,
                code = "secure_screen",
                userPrompt = "🔒 Korumalı ekran (şifre/banka/FLAG_SECURE) algılandı. İşlemi tamamlayıp 'Devam Et'e bas."
            )
        }

        val foldedCorpus = buildString {
            for (n in nodes) {
                append(' ').append(TurkishText.foldTrWords(n.label))
                append(' ').append(TurkishText.foldTrWords(n.resId))
            }
            for (t in passiveTexts) {
                append(' ').append(TurkishText.foldTrWords(t))
            }
        }

        if (CAPTCHA_PHRASES.any { foldedCorpus.contains(it) }) {
            return DetectedObstacle(
                type = ObstacleType.CAPTCHA,
                code = "captcha",
                userPrompt = "🤖 Güvenlik doğrulaması (CAPTCHA) algılandı. Doğrulamayı tamamlayıp 'Devam Et'e bas."
            )
        }

        val hasEditableSecret = nodes.any { n ->
            if (!n.editable) return@any false
            val lbl = TurkishText.foldTrWords(n.label)
            val resLower = n.resId.lowercase(Locale.ROOT)
            val resFold = TurkishText.foldTrWords(n.resId)
            EDITABLE_SECRET_HINTS.any { hint ->
                lbl.contains(hint) || resLower.contains(hint) || resFold.contains(hint)
            }
        }

        val hasAuthPrompt = AUTH_PROMPT_PHRASES.any { foldedCorpus.contains(it) }

        val pkgLower = activePackage.trim().lowercase(Locale.ROOT)
        val hasBiometricOverlay = BIOMETRIC_PKG_HINTS.any { pkgLower.contains(it) } &&
            BIOMETRIC_VERIFY_HINTS.any { foldedCorpus.contains(it) }

        if (hasEditableSecret || hasAuthPrompt || hasBiometricOverlay) {
            return DetectedObstacle(
                type = ObstacleType.AUTH_OR_SECRET,
                code = "auth_or_secret",
                userPrompt = "🔐 Şifre / doğrulama ekranı algılandı. Güvenliğin için girişi tamamlayıp 'Devam Et'e bas."
            )
        }

        return null
    }

    fun detectRecoverableInterrupt(
        activePackage: String,
        nodes: List<SomNode>,
        passiveTexts: List<String>,
        imeVisible: Boolean,
        lastActionName: String,
        unchangedCount: Int
    ): ScreenInterruptHint? {
        val pkgLower = activePackage.trim().lowercase(Locale.ROOT)
        val hasPermLabel = nodes.any { n ->
            val lbl = TurkishText.foldTrWords(n.label)
            PERMISSION_LABEL_HINTS.any { lbl.contains(it) }
        }
        if (PERMISSION_PKG_HINTS.any { pkgLower.contains(it) } || hasPermLabel) {
            return ScreenInterruptHint(
                kind = "permission",
                dismissNodeId = null,
                promptHint = "İzin diyalogu algılandı: Hedef için gerçekten gerekli değilse reddet/kapat; izin gerekiyorsa confirm_required=true veya ask_user ile kullanıcıya sor."
            )
        }

        val screenContext = buildString {
            for (n in nodes) {
                append(' ').append(TurkishText.foldTrWords(n.label))
                append(' ').append(n.resId.lowercase(Locale.ROOT))
            }
            for (t in passiveTexts) {
                append(' ').append(TurkishText.foldTrWords(t))
            }
        }
        val hasPopupContext = POPUP_CONTEXT_HINTS.any { screenContext.contains(it) }
        if (hasPopupContext) {
            val dismissNode = nodes.firstOrNull { n ->
                val raw = n.label.trim()
                val folded = TurkishText.foldTrWords(raw)
                val resLower = n.resId.lowercase(Locale.ROOT)
                raw == "✕" || raw == "×" ||
                    folded in DISMISS_LABEL_EXACT ||
                    DISMISS_RES_ID_HINTS.any { resLower.contains(it) }
            }
            if (dismissNode != null) {
                return ScreenInterruptHint(
                    kind = "popup",
                    dismissNodeId = dismissNode.id,
                    promptHint = "Popup/reklam/çerez penceresi algılandı: Önce [${dismissNode.id}] ('${dismissNode.label.ifBlank { dismissNode.resId }.take(24)}') kapatma/atlama düğmesine tap_id ile basıp hedef ekrana dön."
                )
            }
        }

        if (imeVisible && unchangedCount >= 1 && lastActionName.lowercase(Locale.ROOT) !in NON_KEYBOARD_BLOCKING_ACTIONS) {
            return ScreenInterruptHint(
                kind = "keyboard",
                dismissNodeId = null,
                promptHint = "Klavye ekranın alt kısmını kapatıyor olabilir: Aradığın buton görünmüyorsa önce klavyeyi gizlemeyi veya yukarı kaydırmayı dene."
            )
        }

        return null
    }
}

data class RecoveryDecision(
    val allowExecution: Boolean,
    val warningForPrompt: String? = null,
    val escalateToHandoff: Boolean = false,
    val logNote: String? = null
)

class RecoveryPlanner {
    private companion object {
        val EXEMPT_ACTIONS = setOf("done", "ask_user", "annotate_screen", "clear_annotations")
        val KEYBOARD_INTENDED_ACTIONS = setOf("tap_and_type", "type_text", "clear_text", "press_enter", "wait")
        const val MAX_RECENT_SCREENS = 6
    }

    var lastExpectedScreen: String = ""
        private set
    var lastExecutedActionName: String = ""
        private set
    var lastExecutedActionDesc: String = ""
        private set
    var noProgressStreak: Int = 0
        private set
    var blockedOnCurrentScreen: Int = 0
        private set

    private var currentScreenSig: String = ""
    private var autoHidKeyboardOnScreenSig: String? = null
    private val recentScreenSigs = ArrayDeque<String>()
    private val screenActionCounts = HashMap<String, Int>()

    fun observeNewScreen(screenSig: String, screenChanged: Boolean, previousProgress: String) {
        currentScreenSig = screenSig
        recentScreenSigs.addLast(screenSig)
        while (recentScreenSigs.size > MAX_RECENT_SCREENS) {
            recentScreenSigs.removeFirst()
        }

        val normProg = TurkishText.foldTrWords(previousProgress)
        if (!screenChanged || normProg == "ayni" || normProg == "uzaklasti") {
            noProgressStreak++
        } else {
            noProgressStreak = 0
        }

        if (screenChanged) {
            blockedOnCurrentScreen = 0
            autoHidKeyboardOnScreenSig = null
        }
    }

    fun hasPingPongOscillation(): Boolean {
        if (recentScreenSigs.size < 4) return false
        val list = recentScreenSigs.toList()
        val s1 = list[list.size - 4]
        val s2 = list[list.size - 3]
        val s3 = list[list.size - 2]
        val s4 = list[list.size - 1]
        return s1 != s2 && s1 == s3 && s2 == s4
    }

    fun shouldAutoHideKeyboard(imeVisible: Boolean, unchangedCount: Int): Boolean {
        if (!imeVisible || unchangedCount < 1) return false
        val last = lastExecutedActionName.lowercase(Locale.ROOT)
        if (last.isEmpty() || last in KEYBOARD_INTENDED_ACTIONS) return false
        return autoHidKeyboardOnScreenSig != currentScreenSig
    }

    fun recordAutoKeyboardHidden() {
        autoHidKeyboardOnScreenSig = currentScreenSig
    }

    private fun buildTierHint(unchangedCount: Int, hasInAppSearch: Boolean): String? {
        return when {
            unchangedCount >= 3 || noProgressStreak >= 4 ->
                "KRİZ KURTARMA (Katman 3 - Devir): $unchangedCount adımdır ekran değişmedi / ilerleme yok. " +
                    "Aynı yöntemi bırak; uygulama içi arama veya farklı ekran işe yaramıyorsa ask_user ile kullanıcıdan yardım iste."
            unchangedCount >= 2 || noProgressStreak >= 2 ->
                if (hasInAppSearch) {
                    "KRİZ KURTARMA (Katman 2 - Strateji Değişimi): Önceki strateji ilerlemiyor. " +
                        "Uygulamadaki arama çubuğuna / büyüteç ikonuna tap_and_type ile aranan ifadeyi yaz."
                } else {
                    "KRİZ KURTARMA (Katman 2 - Strateji Değişimi): Önceki strateji ilerlemiyor. " +
                        "search_in_app, open_settings, open_url veya scroll_and_find ile alternatif yola geç."
                }
            unchangedCount == 1 ->
                when (lastExecutedActionName.lowercase(Locale.ROOT)) {
                    "tap_id" ->
                        "KURTARMA (Katman 1 - Yöntem Değiştir): tap_id ekranı değiştirmedi; tap_xy ile görsel merkez koordinatına tıklamayı veya kaydırmayı dene."
                    "tap_xy" ->
                        "KURTARMA (Katman 1 - Yöntem Değiştir): tap_xy ekranı değiştirmedi; etiketli tap_id öğesini, hafif kaydırılmış koordinatı veya uzun basmayı dene."
                    "type_text" ->
                        "KURTARMA (Katman 1 - Yöntem Değiştir): type_text ekranı değiştirmedi; önce kutuya tap_and_type ile odaklanıp yaz."
                    "swipe", "scroll_and_find" ->
                        if (hasInAppSearch) {
                            "KURTARMA (Katman 1 - Yöntem Değiştir): Kaydırma ekranı değiştirmedi; arama çubuğuna tap_and_type kullan veya ters yöne kaydır."
                        } else {
                            "KURTARMA (Katman 1 - Yöntem Değiştir): Kaydırma ekranı değiştirmedi; ters yöne kaydırmayı veya farklı bir öğeye dokunmayı dene."
                        }
                    else ->
                        "KURTARMA (Katman 1 - Yöntem Değiştir): Son aksiyon ekranı değiştirmedi; aynı adımı tekrarlamak yerine alternatif yöntem dene."
                }
            else -> null
        }
    }

    fun buildPromptRecoveryContext(
        unchangedCount: Int,
        hasInAppSearch: Boolean,
        interruptHint: ScreenInterruptHint?
    ): String? {
        val parts = mutableListOf<String>()
        if (lastExpectedScreen.isNotBlank()) {
            parts.add(
                "Önceki Beklenen Ekran (expected_screen): '$lastExpectedScreen' -> Gerçek ekranla (actual_screen) karşılaştır; uyuşmuyorsa uygulamadan çık-gir yapmadan toparla."
            )
        }
        if (interruptHint != null && interruptHint.promptHint.isNotBlank()) {
            parts.add(interruptHint.promptHint)
        }
        if (hasPingPongOscillation()) {
            parts.add(
                "KRİZ KURTARMA (Salınım Döngüsü): İki ekran arasında gidip geliyorsun! Aynı geçişi tekrarlama; uygulama içi arama (tap_and_type), farklı menü veya sistem aksiyonuna geç."
            )
        }
        buildTierHint(unchangedCount, hasInAppSearch)?.let { parts.add(it) }
        return if (parts.isEmpty()) null else parts.joinToString("\n")
    }

    fun evaluateBeforeExecution(
        screenSig: String,
        actionName: String,
        actionSig: String,
        unchangedCount: Int,
        hasInAppSearch: Boolean
    ): RecoveryDecision {
        val normAction = actionName.trim().lowercase(Locale.ROOT)
        if (normAction in EXEMPT_ACTIONS) {
            return RecoveryDecision(allowExecution = true)
        }

        val key = "$screenSig||$actionSig"
        val priorCount = screenActionCounts[key] ?: 0
        val shouldBlock = priorCount >= 2 || (unchangedCount >= 1 && priorCount >= 1 && normAction != "wait")
        if (!shouldBlock) {
            return RecoveryDecision(allowExecution = true)
        }

        blockedOnCurrentScreen++
        val escalate = blockedOnCurrentScreen >= 2 || unchangedCount >= 3
        val warning = buildTierHint(maxOf(unchangedCount, if (escalate) 3 else 1), hasInAppSearch)
            ?: "UYARI: Aynı aksiyon bu ekranda daha önce denendi ve engellendi; farklı bir yöntem dene."
        val note = if (priorCount >= 2) {
            "aynı ekran+aksiyon 2+ kez denendi"
        } else {
            "değişmeyen ekranda tekrar aksiyon engellendi"
        }
        return RecoveryDecision(
            allowExecution = false,
            warningForPrompt = warning,
            escalateToHandoff = escalate,
            logNote = note
        )
    }

    fun recordExecuted(
        screenSig: String,
        actionName: String,
        actionSig: String,
        actionDesc: String,
        expectedScreen: String
    ) {
        val key = "$screenSig||$actionSig"
        screenActionCounts[key] = (screenActionCounts[key] ?: 0) + 1
        lastExecutedActionName = actionName.trim().lowercase(Locale.ROOT)
        lastExecutedActionDesc = actionDesc
        lastExpectedScreen = expectedScreen.trim()
    }

    fun resetOnUserSteeringOrHandoff() {
        noProgressStreak = 0
        blockedOnCurrentScreen = 0
        autoHidKeyboardOnScreenSig = null
        recentScreenSigs.clear()
        screenActionCounts.clear()
        lastExpectedScreen = ""
    }
}

object WhatsAppAutoSendHelper {
    const val WHATSAPP_PKG = "com.whatsapp"
    const val WHATSAPP_BUSINESS_PKG = "com.whatsapp.w4b"

    const val SEND_WAIT_TIMEOUT_MS = 6000L
    const val SEND_POLL_INTERVAL_MS = 250L
    const val SEND_SETTLE_DELAY_MS = 150L
    const val SEND_VERIFY_DELAY_MS = 300L

    val SEND_BUTTON_IDS: Set<String> = setOf(
        "com.whatsapp:id/send",
        "com.whatsapp.w4b:id/send"
    )
    val ENTRY_VIEW_IDS: Set<String> = setOf(
        "com.whatsapp:id/entry",
        "com.whatsapp.w4b:id/entry"
    )

    private val VOICE_MIC_ID_HINTS = listOf(
        "voice_note", "voice_btn", "mic", "record", "audio", "ptt"
    )
    private val VOICE_MIC_DESC_HINTS = listOf(
        "sesli", "mikrofon", "voice", "mic", "kayit", "record"
    )
    private val SEND_DESC_EXACT = setOf("gonder", "send")
    private val ALLOWED_FALLBACK_CLASSES = listOf(
        "imagebutton", "imageview", "button", "view"
    )

    data class EntryBounds(
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int
    ) {
        val centerX: Int get() = (left + right) / 2
        val centerY: Int get() = (top + bottom) / 2
        val height: Int get() = (bottom - top).coerceAtLeast(1)
    }

    data class SendButtonCandidate(
        val viewId: String,
        val contentDescription: String,
        val className: String,
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int,
        val visible: Boolean,
        val enabled: Boolean,
        val editable: Boolean
    ) {
        val centerX: Int get() = (left + right) / 2
        val centerY: Int get() = (top + bottom) / 2
        val width: Int get() = right - left
        val height: Int get() = bottom - top
    }

    enum class SendFollowUp {
        DONE_SENT,
        FALLBACK_GESTURE_TAP,
        DONE_UNCONFIRMED
    }

    fun normalizeDigitsOnly(rawPhone: String): String =
        rawPhone.replace(Regex("[^0-9]"), "")

    fun buildDirectSendUrl(normalizedPhone: String, message: String): String {
        val digits = normalizeDigitsOnly(normalizedPhone)
        if (message.isBlank()) {
            return "https://api.whatsapp.com/send?phone=$digits"
        }
        val encoded = URLEncoder.encode(message, "UTF-8").replace("+", "%20")
        return "https://api.whatsapp.com/send?phone=$digits&text=$encoded"
    }

    fun choosePreferredWhatsAppPackage(installedPackages: Set<String>): String? {
        val lower = installedPackages.map { it.trim().lowercase(Locale.ROOT) }.toSet()
        return when {
            WHATSAPP_PKG in lower -> WHATSAPP_PKG
            WHATSAPP_BUSINESS_PKG in lower -> WHATSAPP_BUSINESS_PKG
            else -> null
        }
    }

    fun isExactSendViewId(viewId: String?): Boolean {
        val id = viewId?.trim()?.lowercase(Locale.ROOT).orEmpty()
        return id in SEND_BUTTON_IDS
    }

    fun isEntryViewId(viewId: String?): Boolean {
        val id = viewId?.trim()?.lowercase(Locale.ROOT).orEmpty()
        return id in ENTRY_VIEW_IDS
    }

    fun isVoiceMicCandidate(viewId: String?, contentDescription: String?): Boolean {
        val id = viewId?.trim()?.lowercase(Locale.ROOT).orEmpty()
        val desc = TurkishText.foldTrWords(contentDescription.orEmpty())
        return VOICE_MIC_ID_HINTS.any { id.contains(it) } ||
            VOICE_MIC_DESC_HINTS.any { desc.contains(it) }
    }

    fun isAllowedFallbackSendCandidate(
        candidate: SendButtonCandidate,
        entryBounds: EntryBounds?,
        screenWidth: Int,
        screenHeight: Int
    ): Boolean {
        if (!candidate.visible || !candidate.enabled || candidate.editable) return false
        if (candidate.width <= 4 || candidate.height <= 4) return false
        if (isVoiceMicCandidate(candidate.viewId, candidate.contentDescription)) return false

        val desc = TurkishText.foldTrWords(candidate.contentDescription)
        if (desc !in SEND_DESC_EXACT) return false

        val cls = candidate.className.trim().lowercase(Locale.ROOT)
        if (cls.isNotEmpty() && ALLOWED_FALLBACK_CLASSES.none { cls.contains(it) }) {
            return false
        }

        val safeW = screenWidth.coerceAtLeast(2)
        val safeH = screenHeight.coerceAtLeast(2)
        // Must sit in the bottom half of the screen
        if (candidate.centerY < safeH / 2) return false

        // Must sit to the right of the message entry box (or right half if entry bounds unavailable)
        return if (entryBounds != null && entryBounds.right > entryBounds.left) {
            val horizontallyRight = candidate.centerX >= entryBounds.right - 20 ||
                candidate.left >= entryBounds.centerX
            val verticallyAligned = abs(candidate.centerY - entryBounds.centerY) <=
                max(entryBounds.height * 2, 220)
            horizontallyRight && verticallyAligned
        } else {
            candidate.centerX >= safeW / 2
        }
    }

    fun selectBestSendButtonIndex(
        candidates: List<SendButtonCandidate>,
        entryBounds: EntryBounds?,
        screenWidth: Int,
        screenHeight: Int
    ): Int {
        // Priority (a): exact viewIdResourceName == com.whatsapp:id/send or com.whatsapp.w4b:id/send
        for (i in candidates.indices) {
            val c = candidates[i]
            if (c.visible && c.enabled && !c.editable &&
                isExactSendViewId(c.viewId) &&
                !isVoiceMicCandidate(c.viewId, c.contentDescription)
            ) {
                return i
            }
        }
        // Priority (b): contentDescription "gönder"/"send" in bottom half right of entry box (never voice mic)
        for (i in candidates.indices) {
            if (isAllowedFallbackSendCandidate(candidates[i], entryBounds, screenWidth, screenHeight)) {
                return i
            }
        }
        return -1
    }

    fun isEntryTextNonEmpty(
        rawText: String?,
        hintText: String?,
        isShowingHintText: Boolean
    ): Boolean {
        if (isShowingHintText) return false
        val txt = rawText?.trim().orEmpty()
        if (txt.isEmpty()) return false
        val hint = hintText?.trim().orEmpty()
        if (hint.isNotEmpty() && txt.equals(hint, ignoreCase = true)) return false
        return true
    }

    fun decideAfterActionClick(
        actionClickSucceeded: Boolean,
        entryFound: Boolean,
        entryStillHasText: Boolean,
        sendButtonStillVisible: Boolean
    ): SendFollowUp {
        if (!actionClickSucceeded) {
            return if (sendButtonStillVisible && (!entryFound || entryStillHasText)) {
                SendFollowUp.FALLBACK_GESTURE_TAP
            } else if (entryFound && !entryStillHasText) {
                SendFollowUp.DONE_SENT
            } else {
                SendFollowUp.DONE_UNCONFIRMED
            }
        }
        // ACTION_CLICK returned true:
        if (!entryFound) {
            // Cannot inspect entry box; conservatively treat as sent to guarantee zero double-send
            return SendFollowUp.DONE_SENT
        }
        if (!entryStillHasText || !sendButtonStillVisible) {
            return SendFollowUp.DONE_SENT
        }
        // ACTION_CLICK returned true, yet 300ms later entry still holds text and Send is still visible
        return SendFollowUp.FALLBACK_GESTURE_TAP
    }
}

object UiGestureMath {
    const val PANEL_SWIPE_EDGE_MARGIN_DP = 28f
    const val PANEL_SWIPE_MIN_DISTANCE_DP = 90f
    const val PANEL_SWIPE_MIN_RATIO = 1.5f

    fun isMainSwipeRight(
        startX: Float,
        endX: Float,
        startY: Float,
        endY: Float,
        screenWidthPx: Float,
        density: Float
    ): Boolean {
        val safeDensity = density.coerceAtLeast(0.5f)
        val edgePx = PANEL_SWIPE_EDGE_MARGIN_DP * safeDensity
        val minDistPx = PANEL_SWIPE_MIN_DISTANCE_DP * safeDensity
        val dx = endX - startX
        val dy = endY - startY
        return startX >= edgePx &&
            startX <= screenWidthPx - edgePx &&
            dx >= minDistPx &&
            abs(dx) >= abs(dy) * PANEL_SWIPE_MIN_RATIO
    }

    fun isMainSwipeLeft(
        startX: Float,
        endX: Float,
        startY: Float,
        endY: Float,
        screenWidthPx: Float,
        density: Float
    ): Boolean {
        val safeDensity = density.coerceAtLeast(0.5f)
        val edgePx = PANEL_SWIPE_EDGE_MARGIN_DP * safeDensity
        val minDistPx = PANEL_SWIPE_MIN_DISTANCE_DP * safeDensity
        val dx = endX - startX
        val dy = endY - startY
        return startX >= edgePx &&
            startX <= screenWidthPx - edgePx &&
            dx <= -minDistPx &&
            abs(dx) >= abs(dy) * PANEL_SWIPE_MIN_RATIO
    }

    fun isOzayMenuOpenSwipe(
        startX: Float,
        endX: Float,
        startY: Float,
        endY: Float,
        screenWidthPx: Float,
        density: Float
    ): Boolean = isMainSwipeRight(startX, endX, startY, endY, screenWidthPx, density)

    fun isPanelOpenSwipe(
        startX: Float,
        endX: Float,
        startY: Float,
        endY: Float,
        screenWidthPx: Float,
        density: Float
    ): Boolean = isMainSwipeLeft(startX, endX, startY, endY, screenWidthPx, density)

    fun isPanelCloseSwipe(
        startX: Float,
        endX: Float,
        startY: Float,
        endY: Float,
        density: Float
    ): Boolean {
        val safeDensity = density.coerceAtLeast(0.5f)
        val minDistPx = PANEL_SWIPE_MIN_DISTANCE_DP * safeDensity
        val dx = endX - startX
        val dy = endY - startY
        return dx >= minDistPx && abs(dx) >= abs(dy) * PANEL_SWIPE_MIN_RATIO
    }
}

object OrbLayoutHelper {
    const val ORB_SIZE_DP = 46f
    const val ORB_SNAP_THRESHOLD_DP = 56f
    const val ORB_EDGE_MARGIN_DP = 10f
    const val ORB_MIN_TOP_MARGIN_DP = 40f
    const val ORB_BOTTOM_RESERVE_DP = 120f
    const val ORB_CLOSE_BADGE_SIZE_DP = 20f
    const val ORB_WRAPPER_SIZE_DP = 58f

    fun computeSmartSnapX(
        dropX: Int,
        orbSizePx: Int,
        screenWidthPx: Int,
        density: Float
    ): Int {
        val safeDensity = density.coerceAtLeast(0.5f)
        val edgeMargin = (ORB_EDGE_MARGIN_DP * safeDensity).roundToInt()
        val maxX = (screenWidthPx - orbSizePx - edgeMargin).coerceAtLeast(edgeMargin)
        val leftDist = dropX.coerceAtLeast(0)
        val rightDist = (screenWidthPx - (dropX + orbSizePx)).coerceAtLeast(0)
        val thresholdPx = ORB_SNAP_THRESHOLD_DP * safeDensity
        return when {
            leftDist < thresholdPx -> edgeMargin
            rightDist < thresholdPx -> maxX
            else -> dropX.coerceIn(edgeMargin, maxX)
        }
    }

    fun shouldShowOrbForOrientation(isLandscape: Boolean, overlayWantedByUser: Boolean): Boolean =
        !isLandscape && overlayWantedByUser
}

object OrbDismissHelper {
    const val DISMISS_TARGET_SIZE_DP = 56f
    const val DISMISS_WRAPPER_SIZE_DP = 84f
    const val DISMISS_BOTTOM_MARGIN_DP = 44f
    const val DISMISS_PROXIMITY_RADIUS_DP = 76f
    const val DISMISS_ACTIVE_SCALE = 1.18f
    const val DISMISS_HAPTIC_MS = 28L
    const val DRAG_SLOP_DP = 8f

    fun computeDismissTargetCenter(
        screenWidthPx: Int,
        screenHeightPx: Int,
        density: Float
    ): Pair<Float, Float> {
        val cx = screenWidthPx / 2f
        val cy = screenHeightPx - (DISMISS_BOTTOM_MARGIN_DP + DISMISS_TARGET_SIZE_DP / 2f) * density.coerceAtLeast(0.5f)
        return cx to cy
    }

    fun computeOrbCenter(
        windowX: Int,
        windowY: Int,
        orbWrapperSizePx: Int
    ): Pair<Float, Float> = (windowX + orbWrapperSizePx / 2f) to (windowY + orbWrapperSizePx / 2f)

    fun isWithinDismissRadius(
        orbCenterX: Float,
        orbCenterY: Float,
        targetCenterX: Float,
        targetCenterY: Float,
        density: Float
    ): Boolean {
        val r = DISMISS_PROXIMITY_RADIUS_DP * density.coerceAtLeast(0.5f)
        val dx = orbCenterX - targetCenterX
        val dy = orbCenterY - targetCenterY
        return (dx * dx + dy * dy) <= (r * r)
    }

    fun isInDismissZone(
        orbCenterX: Float,
        orbCenterY: Float,
        screenWidthPx: Int,
        screenHeightPx: Int,
        density: Float
    ): Boolean {
        val (targetCenterX, targetCenterY) = computeDismissTargetCenter(screenWidthPx, screenHeightPx, density)
        return isWithinDismissRadius(orbCenterX, orbCenterY, targetCenterX, targetCenterY, density)
    }

    fun isInDismissZoneForWindow(
        windowX: Int,
        windowY: Int,
        orbWrapperSizePx: Int,
        screenWidthPx: Int,
        screenHeightPx: Int,
        density: Float
    ): Boolean {
        val (orbCenterX, orbCenterY) = computeOrbCenter(windowX, windowY, orbWrapperSizePx)
        return isInDismissZone(orbCenterX, orbCenterY, screenWidthPx, screenHeightPx, density)
    }
}
