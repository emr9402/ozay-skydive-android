package com.emr9402.ozayskydive

import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Locale
import javax.net.ssl.SSLException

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
    val annotations: List<ScreenAnnotation> = emptyList()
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

    fun extractFirstJsonObject(rawText: String): String? {
        val cleaned = stripMarkdownFences(rawText)
        if (cleaned.isEmpty()) return null

        var i = 0
        val n = cleaned.length
        while (i < n) {
            if (cleaned[i] == '{') {
                var depth = 0
                var inString = false
                var escaped = false
                var j = i
                while (j < n) {
                    val ch = cleaned[j]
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
                                    val candidate = cleaned.substring(i, j + 1)
                                    try {
                                        JSONObject(candidate)
                                        return candidate
                                    } catch (_: JSONException) {
                                        break
                                    }
                                }
                            }
                        }
                    }
                    j++
                }
            }
            i++
        }
        return null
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

    private fun optIntVal(primary: JSONObject, fallback: JSONObject, vararg keys: String, default: Int): Int {
        for (k in keys) {
            if (primary.has(k) && !primary.isNull(k)) {
                val v = primary.optInt(k, Int.MIN_VALUE)
                if (v != Int.MIN_VALUE) return v
            }
        }
        for (k in keys) {
            if (fallback.has(k) && !fallback.isNull(k)) {
                val v = fallback.optInt(k, Int.MIN_VALUE)
                if (v != Int.MIN_VALUE) return v
            }
        }
        return default
    }

    private fun optLongVal(primary: JSONObject, fallback: JSONObject, vararg keys: String, default: Long): Long {
        for (k in keys) {
            if (primary.has(k) && !primary.isNull(k)) {
                val v = primary.optLong(k, Long.MIN_VALUE)
                if (v != Long.MIN_VALUE) return v
            }
        }
        for (k in keys) {
            if (fallback.has(k) && !fallback.isNull(k)) {
                val v = fallback.optLong(k, Long.MIN_VALUE)
                if (v != Long.MIN_VALUE) return v
            }
        }
        return default
    }

    private fun optBoolVal(primary: JSONObject, fallback: JSONObject, vararg keys: String, default: Boolean): Boolean {
        for (k in keys) {
            if (primary.has(k) && !primary.isNull(k)) {
                return primary.optBoolean(k, default)
            }
        }
        for (k in keys) {
            if (fallback.has(k) && !fallback.isNull(k)) {
                return fallback.optBoolean(k, default)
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
            app = optStr(params, obj, "app"),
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
            annotations = parsedAnnotations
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

    private fun hasChainingPunctuation(rawGoal: String): Boolean =
        rawGoal.contains(',') || rawGoal.contains(';') || rawGoal.contains('\n') || rawGoal.contains("...")

    fun isShortSingleCommand(rawGoal: String, foldedWords: String): Boolean {
        if (hasChainingPunctuation(rawGoal)) return false
        val tokens = foldedWords.split(" ").filter { it.isNotEmpty() }
        if (tokens.isEmpty() || tokens.size > MAX_SHORTCUT_WORDS) return false
        return tokens.none { it in CONJUNCTION_BLOCK_TOKENS }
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
        return consecutiveUnchangedSteps >= 2 &&
            actionSig.isNotEmpty() &&
            actionSig == lastActionSig &&
            sameActionStreak >= 2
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
        "satin al", "odeme yap", "siparis ver", "siparisi onayla",
        "buy now", "place order", "confirm order", "pay now"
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

    private val CALL_ID_SUFFIXES = listOf(
        ":id/dialpad_floating_action_button",
        ":id/call_button",
        ":id/call_btn"
    )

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
                foldedWords in MESSAGING_SEND_LABELS
            ) {
                return "Mesaj gönderme onayı"
            }
        }

        if (CALL_ID_SUFFIXES.any { lowerId.endsWith(it) } ||
            lowerId == "dialpad_floating_action_button" ||
            lowerId == "call_button"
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

        fun isLauncherPackage(pkg: String, defaultLauncherPkg: String? = null): Boolean {
            val lower = pkg.trim().lowercase(Locale.ROOT)
            if (lower.isEmpty() || lower == "bilinmiyor") return false
            if (!defaultLauncherPkg.isNullOrBlank() && lower == defaultLauncherPkg.trim().lowercase(Locale.ROOT)) {
                return true
            }
            return LAUNCHER_PACKAGE_HINTS.any { lower.contains(it) }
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

        private fun matchesActiveAppName(requestedApp: String, activeAppName: String): Boolean {
            val req = TurkishText.foldTrWords(requestedApp)
            val act = TurkishText.foldTrWords(activeAppName)
            if (req.isEmpty() || act.isEmpty()) return false
            return req == act || (req.length >= 4 && (act.contains(req) || req.contains(act)))
        }
    }

    private var currentPkg: String = ""
    private var currentUiHash: String = ""
    private var lastExecutedAction: String = ""
    private var lastBackFromPkg: String = ""
    private var lastBackFromUiHash: String = ""
    private var consecutiveBackInSamePkg: Int = 0
    private var uiChangedSinceLastBack: Boolean = true
    private var navigatedDeeperSinceReentry: Boolean = false
    private val backCausedLauncherExitPkgs = HashSet<String>()
    private var lastExitedPkgToLauncher: String? = null
    private val openAppCountByKey = HashMap<String, Int>()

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
        defaultLauncherPkg: String? = null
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

        if (pkg.isNotEmpty() && pkg in backCausedLauncherExitPkgs && !navigatedDeeperSinceReentry) {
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
                warningForPrompt = "UYARI: Zaten $appDisplay ($curPkg) uygulaması içindesin! Aynı uygulamayı tekrar open_app ile açma; mevcut ekrandaki öğeye tap_id/long_press_id/tap_xy ile dokun veya uygulama içi arama çubuğuna / büyüteç ikonuna tap_and_type ile aranan ifadeyi yaz.",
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
        if (opensSoFar == 1 && isLauncherPackage(curPkg, defaultLauncherPkg) && targetPkg.isNotEmpty() && targetPkg == lastExitedPkgToLauncher) {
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
                navigatedDeeperSinceReentry = false
                val key = resolvedTargetPkg?.trim()?.lowercase(Locale.ROOT)?.ifEmpty { null }
                    ?: TurkishText.foldTrWords(requestedApp)
                if (key.isNotEmpty()) {
                    openAppCountByKey[key] = (openAppCountByKey[key] ?: 0) + 1
                }
            }
            else -> {
                consecutiveBackInSamePkg = 0
                if (act in setOf("tap_id", "tap_xy", "tap_and_type", "scroll_and_find", "search_in_app")) {
                    navigatedDeeperSinceReentry = true
                }
            }
        }
    }

    fun resetOnUserSteering() {
        consecutiveBackInSamePkg = 0
        uiChangedSinceLastBack = true
        navigatedDeeperSinceReentry = false
        backCausedLauncherExitPkgs.clear()
        lastExitedPkgToLauncher = null
        openAppCountByKey.clear()
    }
}
