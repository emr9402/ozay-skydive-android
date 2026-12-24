package com.emr9402.ozayskydive

import org.json.JSONObject
import java.util.Locale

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
    val speak: String = ""
)

object AgentActionParser {
    fun parse(rawText: String): AgentAction {
        val cleaned = rawText.trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()

        val start = cleaned.indexOf('{')
        val end = cleaned.lastIndexOf('}')
        if (start < 0 || end <= start) {
            return AgentAction(
                action = "done",
                speak = cleaned.take(100).ifBlank { "İşlem tamamlandı." }
            )
        }

        val obj = JSONObject(cleaned.substring(start, end + 1))
        val rawAction = obj.optString("action", "done").lowercase(Locale.ROOT).trim()
        val actName = when (rawAction) {
            "tap" -> if (obj.optInt("id", -1) > 0) "tap_id" else "tap_xy"
            "long_press" -> if (obj.optInt("id", -1) > 0) "long_press_id" else "long_press_xy"
            "type" -> "type_text"
            "double_tap" -> "double_tap_xy"
            else -> rawAction
        }

        val rawSetting = obj.optString("setting", "").ifBlank { obj.optString("target", "") }
        val rawTextField = obj.optString("text", "").ifBlank { obj.optString("message", "") }
        val rawSeconds = if (obj.has("seconds")) {
            obj.optInt("seconds", -1)
        } else if (obj.has("minutes")) {
            val m = obj.optInt("minutes", -1)
            if (m >= 0) m * 60 else -1
        } else {
            -1
        }
        val rawDurationMs = when {
            obj.has("duration_ms") -> obj.optLong("duration_ms", 1000L)
            obj.has("durationMs") -> obj.optLong("durationMs", 1000L)
            else -> 1000L
        }.coerceIn(200L, 5000L)

        val autoSend = when {
            obj.has("auto_send") -> obj.optBoolean("auto_send", true)
            obj.has("autoSend") -> obj.optBoolean("autoSend", true)
            else -> true
        }
        val confirmRequired = when {
            obj.has("confirm_required") -> obj.optBoolean("confirm_required", false)
            obj.has("confirmRequired") -> obj.optBoolean("confirmRequired", false)
            else -> false
        }
        val confirmText = obj.optString("confirm_text", "").ifBlank {
            obj.optString("confirmText", "")
        }

        return AgentAction(
            action = actName,
            id = obj.optInt("id", -1),
            x = obj.optInt("x", 500),
            y = obj.optInt("y", 500),
            x1 = obj.optInt("x1", -1),
            y1 = obj.optInt("y1", -1),
            x2 = obj.optInt("x2", -1),
            y2 = obj.optInt("y2", -1),
            text = rawTextField,
            app = obj.optString("app", "").trim(),
            contact = obj.optString("contact", "").trim(),
            query = obj.optString("query", "").trim(),
            url = obj.optString("url", "").trim(),
            direction = obj.optString("direction", "up").lowercase(Locale.ROOT).trim(),
            submit = obj.optBoolean("submit", false),
            play = obj.optBoolean("play", false),
            autoSend = autoSend,
            stream = obj.optString("stream", "media").lowercase(Locale.ROOT).trim(),
            mode = obj.optString("mode", "").lowercase(Locale.ROOT).trim(),
            level = obj.optInt("level", -1),
            state = obj.optString("state", "toggle").lowercase(Locale.ROOT).trim(),
            command = obj.optString("command", "play_pause").lowercase(Locale.ROOT).trim(),
            setting = rawSetting.lowercase(Locale.ROOT).trim(),
            hour = obj.optInt("hour", -1),
            minute = obj.optInt("minute", 0),
            seconds = rawSeconds,
            label = obj.optString("label", "").trim(),
            durationMs = rawDurationMs,
            question = obj.optString("question", "").trim(),
            confirmRequired = confirmRequired,
            confirmText = confirmText.trim(),
            speak = obj.optString("speak", "").trim()
        )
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
    private var lastScreenSig: String? = null
    private var consecutiveUnchangedSteps: Int = 0
    private var lastActionSig: String? = null
    private var sameActionStreak: Int = 0

    val unchangedCount: Int
        get() = consecutiveUnchangedSteps

    fun observeScreen(screenSig: String): Int {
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
            "Önceki aksiyon ekranı değiştirmedi; farklı bir yöntem, kaydırma (swipe/scroll_and_find), " +
            "geri tuşu veya farklı bir ID/koordinat dene. Aynı aksiyonu tekrarlama."
    }

    fun shouldBlockRepeatedAction(actionSig: String): Boolean {
        return consecutiveUnchangedSteps >= 2 &&
            actionSig.isNotEmpty() &&
            actionSig == lastActionSig &&
            sameActionStreak >= 2
    }

    fun recordAction(actionSig: String) {
        if (actionSig == lastActionSig) {
            sameActionStreak++
        } else {
            lastActionSig = actionSig
            sameActionStreak = 1
        }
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
        ":id/send_message_button_icon",
        ":id/send_button",
        ":id/chat_send_btn"
    )

    private val MESSAGING_SEND_LABELS = setOf("gonder", "send", "sms gonder")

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
