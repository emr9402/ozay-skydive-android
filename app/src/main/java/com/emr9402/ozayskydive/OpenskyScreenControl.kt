package com.emr9402.ozayskydive

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.TypedValue
import android.view.View
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

sealed interface LocalCommand {
    data object ScrollDown : LocalCommand
    data object ScrollUp : LocalCommand
    data object GoBack : LocalCommand
    data object GoHome : LocalCommand
    data object OpenRecents : LocalCommand
    data object OpenNotifications : LocalCommand
    data object VolumeUp : LocalCommand
    data object VolumeDown : LocalCommand
    data object VolumeMute : LocalCommand
    data object StopCancel : LocalCommand
    data class Flashlight(val turnOn: Boolean) : LocalCommand
    data object TakeScreenshot : LocalCommand
    data object ShowNumbers : LocalCommand
    data object HideNumbers : LocalCommand
    data class TapNumber(val number: Int) : LocalCommand
    data class HighlightTarget(val query: String) : LocalCommand
    data class OpenApp(val appName: String) : LocalCommand
    data object PressSend : LocalCommand
}

object LocalCommandParser {

    private val WHITESPACE_REGEX = Regex("\\s+")
    private val DIGIT_SUFFIX_SPACE_REGEX = Regex("\\b(\\d{1,2})\\s+(e|a|i|u|ye|ya|yi|yu|te|ta|de|da|ne|na|ni|nu)\\b")
    private val DIGIT_WITH_SUFFIX_REGEX = Regex("^(\\d{1,2})(?:e|a|i|u|ye|ya|yi|yu|te|ta|de|da|ne|na|ni|nu)?$")
    private val HIGHLIGHT_TAIL_REGEX = Regex("\\s+(?:g[öo]ster|i[şs]aretle|nerede)\\s*[?.!]*$", RegexOption.IGNORE_CASE)
    private val OPEN_APP_TAIL_REGEX = Regex("\\s+(?:uygulamas[ıi]n[ıi]\\s+)?a[çc]\\s*[?.!]*$", RegexOption.IGNORE_CASE)
    private val APOSTROPHE_CASE_SUFFIX_REGEX = Regex("['’](?:y[ıiuü]|[ıiuü]|n[ıiuü]|y[ae]|[ae])$", RegexOption.IGNORE_CASE)

    private val STOP_COMMANDS = setOf(
        "durdur", "dur", "iptal", "iptal et", "vazgec", "vazgectim",
        "islemi durdur", "islemi iptal et", "dur artik", "kes"
    )

    private val SEND_COMMANDS = setOf(
        "gonder", "gonder tusuna bas", "gonder butonuna bas", "gonder tusuna tikla",
        "gonder butonuna tikla", "gondere bas", "gonder tikla",
        "mesaji gonder", "yolla", "mesaji yolla", "ilet", "mesaji ilet",
        "send", "send message", "press send", "tap send"
    )

    private val HIDE_NUMBERS_COMMANDS = setOf(
        "numaralari gizle", "numaralari kapat", "numaralari kaldir", "numaralari temizle",
        "numara gizle", "numara kapat", "numara kaldir", "numara temizle",
        "etiketleri gizle", "etiketleri kapat", "etiketleri kaldir",
        "isareti kaldir", "vurguyu kaldir", "isaretleri temizle"
    )

    private val SHOW_NUMBERS_COMMANDS = setOf(
        "numaralari goster", "butonlari numarala", "butonlari numaralandir",
        "ekrani numarala", "ekrani numaralandir", "numarala", "numaralandir",
        "sayilari goster", "numaralari ac", "buton numaralarini goster",
        "butonlara numara ver", "tuslari numarala"
    )

    private val SCROLL_DOWN_COMMANDS = setOf(
        "asagi kaydir", "asagiya kaydir", "biraz asagi kaydir",
        "asagi in", "asagi cek", "kaydir", "sayfayi asagi kaydir"
    )

    private val SCROLL_UP_COMMANDS = setOf(
        "yukari kaydir", "yukariya kaydir", "biraz yukari kaydir",
        "yukari cik", "yukari cek", "sayfayi yukari kaydir"
    )

    private val GO_BACK_COMMANDS = setOf(
        "geri", "geri git", "geri don", "geri gel", "onceki ekran", "bir geri"
    )

    private val GO_HOME_COMMANDS = setOf(
        "ana ekran", "ana ekrana don", "ana ekrana git", "ana sayfa", "ana sayfaya don"
    )

    private val OPEN_RECENTS_COMMANDS = setOf(
        "son uygulamalar", "son uygulamalari ac", "son uygulamalar ac",
        "acik uygulamalar", "son acilanlar", "arka plandaki uygulamalar"
    )

    private val OPEN_NOTIFICATIONS_COMMANDS = setOf(
        "bildirimleri ac", "bildirimler", "bildirim panelini ac",
        "bildirim cubugunu ac", "bildirimleri goster", "ust paneli ac"
    )

    private val VOLUME_UP_COMMANDS = setOf(
        "sesi ac", "sesi yukselt", "sesi artir", "ses ac",
        "ses yukselt", "ses artir", "sesi biraz ac", "sesi biraz yukselt"
    )

    private val VOLUME_DOWN_COMMANDS = setOf(
        "sesi kis", "sesi azalt", "sesi dusur", "ses kis",
        "ses azalt", "sesi biraz kis", "sesi biraz azalt"
    )

    private val VOLUME_MUTE_COMMANDS = setOf(
        "sessize al", "sesi kapat", "sesi sifirla", "sessiz", "sessiz mod", "ses kapat"
    )

    private val FLASHLIGHT_ON_COMMANDS = setOf(
        "el fenerini ac", "feneri ac", "flasi ac", "fener ac", "isigi ac"
    )

    private val FLASHLIGHT_OFF_COMMANDS = setOf(
        "el fenerini kapat", "feneri kapat", "flasi kapat", "fener kapat", "isigi kapat"
    )

    private val CHAIN_BLOCK_TOKENS = setOf(
        "ve", "sonra", "ardindan", "girip", "acip", "cekip", "alip", "bakip",
        "bulup", "secip", "yazip", "gonderip", "yolla", "veya", "ama", "fakat",
        "mesaj", "ode", "odeme", "sil"
    )

    private val OPEN_APP_BLOCK_TOKENS = setOf(
        "playlist", "playlisti", "playlistimi", "listemi", "liste",
        "sarki", "sarkiyi", "muzik", "muzigi", "alarm", "alarmi",
        "sayac", "sayaci", "timer", "ara", "yaz", "gonder", "at", "paylas",
        "numara", "numaralari", "bildirim", "bildirimleri", "ses", "sesi",
        "fener", "feneri", "flas", "flasi", "son", "uygulamalar", "uygulamalari",
        "ekran", "goruntusu", "goruntu", "screenshot", "ss", "isik", "isigi"
    )

    private val OZAY_PERSONAL_KEYWORDS = listOf(
        "ders program", "odev", "notlar", "notum", "notlarim", "playlist",
        "calma list", "gorev", "kisiler", "rehber", "hava durum", "saat kac",
        "tarih", "ajanda", "alisveris"
    )

    private val TAP_VERBS = setOf("bas", "tikla", "dokun", "sec", "ac")

    private val UNIT_WORDS: Map<String, Int> = mapOf(
        "bir" to 1, "bire" to 1, "biri" to 1, "birinci" to 1,
        "iki" to 2, "ikiye" to 2, "ikiyi" to 2, "ikinci" to 2,
        "uc" to 3, "uce" to 3, "ucu" to 3, "ucuncu" to 3,
        "dort" to 4, "dorde" to 4, "dordu" to 4, "dortte" to 4, "dorduncu" to 4,
        "bes" to 5, "bese" to 5, "besi" to 5, "beste" to 5, "besinci" to 5,
        "alti" to 6, "altiya" to 6, "altiyi" to 6, "altinci" to 6,
        "yedi" to 7, "yediye" to 7, "yediyi" to 7, "yedinci" to 7,
        "sekiz" to 8, "sekize" to 8, "sekizi" to 8, "sekizinci" to 8,
        "dokuz" to 9, "dokuza" to 9, "dokuzu" to 9, "dokuzuncu" to 9
    )

    private val TENS_WORDS: Map<String, Int> = mapOf(
        "on" to 10, "ona" to 10, "onu" to 10, "onuncu" to 10,
        "yirmi" to 20, "yirmiye" to 20, "yirmiyi" to 20,
        "otuz" to 30, "otuza" to 30, "otuzu" to 30,
        "kirk" to 40, "kirka" to 40, "kirki" to 40,
        "elli" to 50, "elliye" to 50, "elliyi" to 50,
        "altmis" to 60, "altmisa" to 60, "altmisi" to 60,
        "yetmis" to 70, "yetmise" to 70, "yetmisi" to 70,
        "seksen" to 80, "seksene" to 80, "sekseni" to 80,
        "doksan" to 90, "doksana" to 90, "doksani" to 90
    )

    private val TENS_EXACT_WORDS: Map<String, Int> = mapOf(
        "on" to 10, "yirmi" to 20, "otuz" to 30, "kirk" to 40,
        "elli" to 50, "altmis" to 60, "yetmis" to 70, "seksen" to 80, "doksan" to 90
    )

    fun parse(rawInput: String, hasActiveNumberOverlay: Boolean = false): LocalCommand? {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.contains(',') || trimmed.contains(';') || trimmed.contains('\n') || trimmed.contains("...")) {
            return null
        }

        val fixed = TurkishText.fixSpeechTypos(trimmed)
        val g = TurkishText.foldTrWords(fixed).replace(WHITESPACE_REGEX, " ").trim()
        if (g.isEmpty()) return null

        // 1. Stop / cancel must match BEFORE any self-correction stripping
        if (g in STOP_COMMANDS) return LocalCommand.StopCancel

        // 2. Numbering hide / show
        if (g in HIDE_NUMBERS_COMMANDS || (hasActiveNumberOverlay && (g == "gizle" || g == "kapat"))) {
            return LocalCommand.HideNumbers
        }
        if (g in SHOW_NUMBERS_COMMANDS) return LocalCommand.ShowNumbers

        // 2b. Direct Send button press (user explicitly said "gönder" / "yolla")
        if (g in SEND_COMMANDS) return LocalCommand.PressSend

        val tokens = g.split(" ").filter { it.isNotEmpty() }
        if (tokens.size > 6) return null
        if (tokens.any { it in CHAIN_BLOCK_TOKENS }) return null

        // 3. Tap by number ("3'e bas", "5 tıkla", "üçe bas", "on ikiye dokun", bare "4" while overlay active)
        parseTapNumber(g, hasActiveNumberOverlay)?.let { return LocalCommand.TapNumber(it) }

        // 4. Instant navigation commands
        when {
            g in SCROLL_DOWN_COMMANDS -> return LocalCommand.ScrollDown
            g in SCROLL_UP_COMMANDS -> return LocalCommand.ScrollUp
            g in GO_BACK_COMMANDS -> return LocalCommand.GoBack
            g in GO_HOME_COMMANDS -> return LocalCommand.GoHome
            g in OPEN_RECENTS_COMMANDS -> return LocalCommand.OpenRecents
            g in OPEN_NOTIFICATIONS_COMMANDS -> return LocalCommand.OpenNotifications
        }

        // 5. Instant system commands
        when {
            g in VOLUME_UP_COMMANDS -> return LocalCommand.VolumeUp
            g in VOLUME_DOWN_COMMANDS -> return LocalCommand.VolumeDown
            g in VOLUME_MUTE_COMMANDS -> return LocalCommand.VolumeMute
            g in FLASHLIGHT_ON_COMMANDS -> return LocalCommand.Flashlight(turnOn = true)
            g in FLASHLIGHT_OFF_COMMANDS -> return LocalCommand.Flashlight(turnOn = false)
            LocalShortcutGuard.isLocalScreenshotCommand(g) -> return LocalCommand.TakeScreenshot
        }

        // 6. Highlight element ("arama butonunu göster", "ayarları işaretle")
        if (tokens.size in 2..6 && (g.endsWith(" goster") || g.endsWith(" isaretle") || g.endsWith(" nerede"))) {
            val targetFolded = g
                .removeSuffix(" goster")
                .removeSuffix(" isaretle")
                .removeSuffix(" nerede")
                .trim()
            if (targetFolded.isNotEmpty() && OZAY_PERSONAL_KEYWORDS.none { targetFolded.contains(it) }) {
                val rawTarget = fixed
                    .replace(HIGHLIGHT_TAIL_REGEX, "")
                    .replace(APOSTROPHE_CASE_SUFFIX_REGEX, "")
                    .trim()
                val query = rawTarget.ifBlank { targetFolded }
                return LocalCommand.HighlightTarget(query)
            }
        }

        // 7. Instant app open ("WhatsApp aç", "Hesap Makinesi aç")
        if (tokens.size in 2..4 &&
            (g.endsWith(" ac") || g.endsWith(" uygulamasini ac")) &&
            tokens.none { it in OPEN_APP_BLOCK_TOKENS }
        ) {
            val rawApp = fixed
                .replace(OPEN_APP_TAIL_REGEX, "")
                .replace(APOSTROPHE_CASE_SUFFIX_REGEX, "")
                .trim()
            val cleanApp = rawApp.ifBlank {
                g.removeSuffix(" uygulamasini ac").removeSuffix(" ac").trim()
            }
            if (cleanApp.length >= 2) {
                return LocalCommand.OpenApp(cleanApp)
            }
        }

        return null
    }

    fun parseTurkishIndex(rawFolded: String): Int? {
        val compact = rawFolded
            .replace(WHITESPACE_REGEX, " ")
            .trim()
            .replace(DIGIT_SUFFIX_SPACE_REGEX, "$1$2")
        if (compact.isEmpty()) return null

        DIGIT_WITH_SUFFIX_REGEX.matchEntire(compact)?.let { m ->
            val n = m.groupValues[1].toIntOrNull()
            return if (n != null && n in 1..99) n else null
        }

        val words = compact.split(" ").filter { it.isNotEmpty() }
        if (words.size == 1) {
            val w = words[0]
            UNIT_WORDS[w]?.let { return it }
            TENS_WORDS[w]?.let { return it }
        } else if (words.size == 2) {
            val tens = TENS_EXACT_WORDS[words[0]]
            val unit = UNIT_WORDS[words[1]]
            if (tens != null && unit != null) {
                val sum = tens + unit
                if (sum in 1..99) return sum
            }
        }
        return null
    }

    private fun parseTapNumber(folded: String, hasActiveNumberOverlay: Boolean): Int? {
        val normalized = folded
            .replace(DIGIT_SUFFIX_SPACE_REGEX, "$1$2")
            .replace(WHITESPACE_REGEX, " ")
            .trim()
        val tokens = normalized.split(" ").filter { it.isNotEmpty() }
        if (tokens.isEmpty() || tokens.size > 4) return null

        if (tokens.size == 1) {
            return if (hasActiveNumberOverlay) parseTurkishIndex(tokens[0]) else null
        }

        // "numara 4" or "numara 4 bas"
        if (tokens[0] == "numara" || tokens[0] == "numaraya" || tokens[0] == "nolu") {
            val rest = if (tokens.last() in TAP_VERBS && tokens.size >= 3) {
                tokens.subList(1, tokens.size - 1)
            } else {
                tokens.subList(1, tokens.size)
            }
            return parseTurkishIndex(rest.joinToString(" "))
        }

        // "3e bas", "5 tikla", "on ikiye dokun", "4 numara", "4 numaraya bas"
        val last = tokens.last()
        if (last in TAP_VERBS) {
            val body = tokens.subList(0, tokens.size - 1).filterNot {
                it == "numara" || it == "numaraya" || it == "numarayi" || it == "nolu" || it == "butona" || it == "butonuna"
            }
            if (body.isNotEmpty()) {
                return parseTurkishIndex(body.joinToString(" "))
            }
        }

        if (last == "numara" || last == "numaraya" || last == "numarayi" || last == "nolu") {
            val body = tokens.subList(0, tokens.size - 1)
            if (body.isNotEmpty()) {
                return parseTurkishIndex(body.joinToString(" "))
            }
        }

        return null
    }
}

data class UiBounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
) {
    val width: Int get() = (right - left).coerceAtLeast(0)
    val height: Int get() = (bottom - top).coerceAtLeast(0)
    val centerX: Int get() = left + width / 2
    val centerY: Int get() = top + height / 2
    val area: Long get() = width.toLong() * height.toLong()
}

data class RawScreenElement(
    val bounds: UiBounds,
    val text: String = "",
    val contentDescription: String = "",
    val viewId: String = "",
    val clickable: Boolean = false,
    val className: String = "",
    val editable: Boolean = false,
    val focused: Boolean = false,
    val enabled: Boolean = true
)

data class NumberedScreenElement(
    val number: Int,
    val bounds: UiBounds,
    val label: String,
    val viewId: String = ""
)

data class HighlightMatch(
    val element: RawScreenElement,
    val label: String,
    val score: Int
)

object UniversalSendFinder {

    val SEND_RESOURCE_IDS: List<String> = listOf(
        "send",
        "send_container",
        "send_button",
        "send_message_button",
        "send_message_button_icon",
        "send_button_container",
        "row_thread_composer_button_send",
        "chat_send_button",
        "btn_send",
        "send_btn"
    )

    val SEND_TEXT_MATCHES: Set<String> = setOf(
        "gonder", "send", "mesaj gonder", "send message", "yolla", "ilet"
    )

    private val NON_SEND_ID_HINTS = listOf(
        "voice", "mic", "audio_record", "record", "recorder", "ptt",
        "cancel", "iptal", "delete", "trash", "remove", "resend",
        "feedback", "report", "emoji", "sticker", "gif", "attach",
        "camera", "gallery", "photo", "plus", "add_media", "more"
    )

    private val NON_SEND_TEXT_HINTS = listOf(
        "sesli", "mikrofon", "voice", "mic", "record", "kaydet", "kayit",
        "iptal", "cancel", "sil", "delete", "tekrar gonder", "resend",
        "emoji", "cikartma", "sticker", "gif", "kamera", "camera",
        "ekle", "attach", "dosya", "galeri", "gallery"
    )

    private val ICON_CLASS_HINTS = listOf(
        "imagebutton", "imageview", "floatingactionbutton", "appcompatimagebutton", "appcompatimageview"
    )

    fun extractResourceIdTail(viewId: String): String {
        val clean = viewId.trim().lowercase(java.util.Locale.ROOT)
        if (clean.isEmpty()) return ""
        return clean.substringAfter(":id/").substringAfterLast('/')
    }

    fun isRejectedNonSend(el: RawScreenElement): Boolean {
        if (WhatsAppAutoSendHelper.isVoiceMicCandidate(el.viewId, el.contentDescription)) return true
        val idTail = extractResourceIdTail(el.viewId)
        if (idTail.isNotEmpty() && NON_SEND_ID_HINTS.any { idTail.contains(it) }) return true
        val descFold = TurkishText.foldTrWords(el.contentDescription)
        val txtFold = TurkishText.foldTrWords(el.text)
        if (descFold.isNotEmpty() && NON_SEND_TEXT_HINTS.any { descFold.contains(it) }) return true
        if (txtFold.isNotEmpty() && NON_SEND_TEXT_HINTS.any { txtFold.contains(it) }) return true
        return false
    }

    fun isSendResourceId(viewId: String): Boolean {
        val idTail = extractResourceIdTail(viewId)
        if (idTail.isEmpty()) return false
        if (NON_SEND_ID_HINTS.any { idTail.contains(it) }) return false
        if (idTail in SEND_RESOURCE_IDS) return true
        for (known in SEND_RESOURCE_IDS) {
            if (known != "send" && idTail.contains(known)) return true
        }
        val tokens = idTail.split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }
        return tokens.contains("send") && !tokens.contains("sender") && !tokens.contains("sending")
    }

    fun isSendTextOrDesc(raw: String): Boolean {
        val folded = TurkishText.foldTrWords(raw)
        if (folded.isEmpty()) return false
        if (folded in SEND_TEXT_MATCHES) return true
        if (NON_SEND_TEXT_HINTS.any { folded.contains(it) }) return false
        val tokens = folded.split(" ").filter { it.isNotEmpty() }
        return tokens.contains("gonder") || tokens.contains("send")
    }

    fun computeSendFallbackPoint(
        editBounds: UiBounds,
        screenWidth: Int,
        rightInsetPx: Int
    ): Pair<Int, Int>? {
        if (screenWidth <= 40 || editBounds.width <= 4 || editBounds.height <= 4) return null
        val inset = rightInsetPx.coerceIn(8, (screenWidth / 4).coerceAtLeast(8))
        val tapX = (screenWidth - inset).coerceIn(1, screenWidth - 1)
        val tapY = editBounds.centerY.coerceAtLeast(1)
        return tapX to tapY
    }

    fun isIconButtonClass(className: String): Boolean {
        val cls = className.trim().lowercase(java.util.Locale.ROOT)
        return ICON_CLASS_HINTS.any { cls.contains(it) }
    }

    fun isComposerEditText(el: RawScreenElement): Boolean {
        if (el.editable) return true
        val cls = el.className.trim().lowercase(java.util.Locale.ROOT)
        return cls.contains("edittext") || cls.contains("autocompletetextview")
    }

    private fun isCandidateShapeValid(el: RawScreenElement, screenW: Int, screenH: Int): Boolean {
        if (!el.enabled || el.editable) return false
        val clipped = OpenskyScreenUtils.clipBounds(el.bounds, screenW, screenH) ?: return false
        if (clipped.width <= 4 || clipped.height <= 4) return false
        val screenArea = (screenW.toLong() * screenH.toLong()).coerceAtLeast(1L)
        return clipped.area.toDouble() / screenArea <= 0.85
    }

    fun findBestSendElementIndex(
        elements: List<RawScreenElement>,
        screenWidth: Int,
        screenHeight: Int,
        preferredEntryBounds: UiBounds? = null
    ): Int {
        if (elements.isEmpty() || screenWidth <= 0 || screenHeight <= 0) return -1

        // Priority 1: Resource ID match (exact known ID beats partial token match; clickable & compact preferred)
        var bestIdIdx = -1
        var bestIdScore = Int.MIN_VALUE
        for (i in elements.indices) {
            val el = elements[i]
            if (!isCandidateShapeValid(el, screenWidth, screenHeight)) continue
            if (isRejectedNonSend(el)) continue
            if (!isSendResourceId(el.viewId)) continue

            val tail = extractResourceIdTail(el.viewId)
            var score = when {
                tail == "send" || tail == "send_message_button_icon" || tail == "send_button" -> 100
                tail in SEND_RESOURCE_IDS -> 96
                else -> 88
            }
            if (el.clickable) score += 6
            if (isIconButtonClass(el.className)) score += 3
            if (el.bounds.centerY >= screenHeight / 2) score += 2
            val prev = if (bestIdIdx >= 0) elements[bestIdIdx] else null
            if (prev == null || score > bestIdScore || (score == bestIdScore && el.bounds.area < prev.bounds.area)) {
                bestIdIdx = i
                bestIdScore = score
            }
        }
        if (bestIdIdx >= 0) return bestIdIdx

        // Priority 2: Text or contentDescription match (case-insensitive / Turkish-folded)
        var bestTextIdx = -1
        var bestTextScore = Int.MIN_VALUE
        for (i in elements.indices) {
            val el = elements[i]
            if (!isCandidateShapeValid(el, screenWidth, screenHeight)) continue
            if (isRejectedNonSend(el)) continue
            val descMatch = isSendTextOrDesc(el.contentDescription)
            val textMatch = isSendTextOrDesc(el.text)
            if (!descMatch && !textMatch) continue

            var score = if (descMatch) 84 else 80
            if (el.clickable) score += 6
            if (isIconButtonClass(el.className)) score += 3
            if (el.bounds.centerY >= screenHeight / 2) score += 4
            if (el.bounds.centerX >= screenWidth / 2) score += 2
            val prev = if (bestTextIdx >= 0) elements[bestTextIdx] else null
            if (prev == null || score > bestTextScore || (score == bestTextScore && el.bounds.area < prev.bounds.area)) {
                bestTextIdx = i
                bestTextScore = score
            }
        }
        if (bestTextIdx >= 0) return bestTextIdx

        // Priority 3: Position fallback for unlabeled Send icons immediately right of visible/focused EditText
        val entryBounds = preferredEntryBounds ?: run {
            var bestEntry: RawScreenElement? = null
            var bestEntryScore = Int.MIN_VALUE
            for (el in elements) {
                if (!el.enabled || !isComposerEditText(el)) continue
                val clipped = OpenskyScreenUtils.clipBounds(el.bounds, screenWidth, screenHeight) ?: continue
                if (clipped.width < 60 || clipped.height < 24) continue
                // Skip full-screen editors that leave no room on the right for a send button
                if (clipped.width > (screenWidth * 0.96).toInt()) continue
                var score = 0
                if (el.focused) score += 40
                if (clipped.centerY >= screenHeight / 3) score += 20
                score += ((clipped.centerY.toFloat() / screenHeight.coerceAtLeast(1)) * 20f).roundToInt()
                if (bestEntry == null || score > bestEntryScore) {
                    bestEntry = el.copy(bounds = clipped)
                    bestEntryScore = score
                }
            }
            bestEntry?.bounds
        } ?: return -1

        var bestPosIdx = -1
        var bestPosScore = Int.MIN_VALUE
        val minRightEdge = (screenWidth * 0.72f).toInt()
        val maxBtnW = (screenWidth / 3).coerceAtLeast(80)
        val maxBtnH = (screenHeight / 5).coerceAtLeast(80)
        val maxRowDelta = max(entryBounds.height, 96)

        for (i in elements.indices) {
            val el = elements[i]
            if (!el.clickable || !isCandidateShapeValid(el, screenWidth, screenHeight)) continue
            if (isRejectedNonSend(el)) continue
            val b = el.bounds
            if (b.width !in 20..maxBtnW || b.height !in 20..maxBtnH) continue
            // Must sit in the same vertical row as the composer box
            val dy = abs(b.centerY - entryBounds.centerY)
            if (dy > maxRowDelta) continue
            // Must sit immediately to the right of the composer box and near the right edge
            val toRightOfEntry = b.left >= entryBounds.centerX && b.centerX >= entryBounds.right - 24
            if (!toRightOfEntry || b.right < minRightEdge) continue

            // Ignore buttons carrying clearly unrelated visible text (unlabeled icons or short symbols only)
            val cleanTxt = TurkishText.foldTrWords(el.text)
            if (cleanTxt.length > 2 && cleanTxt !in SEND_TEXT_MATCHES) continue

            var score = 60
            if (isIconButtonClass(el.className)) score += 10
            val distFromRightEdge = (screenWidth - b.right).coerceAtLeast(0)
            score -= (distFromRightEdge / 16)
            score -= (dy / 10)
            val prev = if (bestPosIdx >= 0) elements[bestPosIdx] else null
            if (prev == null || score > bestPosScore || (score == bestPosScore && b.area < prev.bounds.area)) {
                bestPosIdx = i
                bestPosScore = score
            }
        }
        return bestPosIdx
    }
}

object OpenskyScreenUtils {

    const val MAX_NUMBERED_ELEMENTS = 45
    const val HIGHLIGHT_DURATION_MS = 3000L

    private const val MIN_CLICKABLE_PX = 14
    private const val MIN_HIGHLIGHT_PX = 12
    private const val MAX_CONTAINER_RATIO = 0.85
    private const val DEDUP_CENTER_DIST_PX = 18
    private const val DEDUP_IOU_THRESHOLD = 0.72
    private const val ROW_BUCKET_PX = 28
    private const val MIN_HIGHLIGHT_SCORE = 50

    private val ICON_ID_HINTS = listOf(
        "send", "icon", "btn", "button", "search", "menu", "more", "back",
        "close", "share", "attach", "camera", "mic", "voice", "like", "comment",
        "settings", "profile", "add", "plus", "fab"
    )

    private val FILLER_TOKENS = setOf(
        "butonunu", "butonu", "buton", "butona", "butonun",
        "tusunu", "tusu", "tus", "tusa", "tusun",
        "ikonunu", "ikonu", "ikon", "ikona", "ikonun",
        "simgesini", "simgesi", "simge", "simgeyi",
        "dugmesini", "dugmesi", "dugme", "dugmeyi",
        "secenegini", "secenegi", "secenek",
        "sekmesini", "sekmesi", "sekme",
        "alanini", "alani", "alan",
        "cubugunu", "cubugu", "cubuk",
        "bolumunu", "bolumu", "bolum"
    )

    private val SYNONYM_GROUPS: List<Set<String>> = listOf(
        setOf("arama", "ara", "search", "find", "magnify", "buyutec", "query"),
        setOf("ayarlar", "ayar", "settings", "setting", "preferences", "config", "secenekler"),
        setOf("geri", "back", "navigate up", "up", "onceki", "don"),
        setOf("paylas", "share", "forward", "ilet"),
        setOf("gonder", "send", "submit", "ok", "onayla"),
        setOf("menu", "more", "more options", "daha fazla", "hamburger", "secenekler", "options"),
        setOf("profil", "profile", "account", "hesap", "hesabim", "ben", "avatar"),
        setOf("bildirim", "notifications", "notification", "bildirimler", "bell", "zil"),
        setOf("ekle", "add", "new", "yeni", "create", "plus", "arti"),
        setOf("sepet", "cart", "basket", "sepetim", "bag"),
        setOf("kamera", "camera", "photo", "fotograf", "cek"),
        setOf("mikrofon", "mic", "microphone", "voice", "ses", "konus"),
        setOf("kapat", "close", "dismiss", "cancel", "iptal", "cik"),
        setOf("begen", "like", "heart", "favori", "kalp"),
        setOf("yorum", "comment", "comments", "reply", "yanitla"),
        setOf("ana sayfa", "home", "anasayfa", "feed", "akis"),
        setOf("mesaj", "message", "messages", "chat", "sohbet", "dm", "inbox")
    )

    private val SYNONYMS: Map<String, Set<String>> = buildMap {
        val mutable = LinkedHashMap<String, LinkedHashSet<String>>()
        for (group in SYNONYM_GROUPS) {
            for (word in group) {
                val target = mutable.getOrPut(word) { LinkedHashSet() }
                for (other in group) {
                    if (other != word) target.add(other)
                }
            }
        }
        putAll(mutable)
    }

    fun isSendQuery(rawQuery: String): Boolean {
        val clean = cleanHighlightQuery(rawQuery)
        return clean in UniversalSendFinder.SEND_TEXT_MATCHES
    }

    fun clipBounds(bounds: UiBounds, screenWidth: Int, screenHeight: Int): UiBounds? {
        if (screenWidth <= 0 || screenHeight <= 0) return null
        val left = bounds.left.coerceIn(0, screenWidth)
        val top = bounds.top.coerceIn(0, screenHeight)
        val right = bounds.right.coerceIn(0, screenWidth)
        val bottom = bounds.bottom.coerceIn(0, screenHeight)
        if (right <= left || bottom <= top) return null
        return UiBounds(left, top, right, bottom)
    }

    private fun computeIoU(a: UiBounds, b: UiBounds): Double {
        val ix1 = max(a.left, b.left)
        val iy1 = max(a.top, b.top)
        val ix2 = min(a.right, b.right)
        val iy2 = min(a.bottom, b.bottom)
        if (ix2 <= ix1 || iy2 <= iy1) return 0.0
        val inter = (ix2 - ix1).toLong() * (iy2 - iy1).toLong()
        val union = a.area + b.area - inter
        return if (union <= 0L) 0.0 else inter.toDouble() / union.toDouble()
    }

    private fun isLikelyIconElement(el: RawScreenElement): Boolean {
        if (UniversalSendFinder.isIconButtonClass(el.className)) return true
        val idTail = UniversalSendFinder.extractResourceIdTail(el.viewId)
        return idTail.isNotEmpty() && ICON_ID_HINTS.any { idTail.contains(it) }
    }

    private fun elementLabel(el: RawScreenElement): String {
        val t = el.text.trim()
        if (t.isNotEmpty()) return t.take(40)
        val d = el.contentDescription.trim()
        if (d.isNotEmpty()) return d.take(40)
        if (UniversalSendFinder.isSendResourceId(el.viewId)) return "Gönder"
        val id = el.viewId.substringAfterLast('/').trim()
        if (id.isNotEmpty()) return id.replace('_', ' ').take(40)
        return if (UniversalSendFinder.isIconButtonClass(el.className)) "İkon" else ""
    }

    fun filterAndNumberClickableElements(
        candidates: List<RawScreenElement>,
        screenWidth: Int,
        screenHeight: Int,
        maxItems: Int = MAX_NUMBERED_ELEMENTS
    ): List<NumberedScreenElement> {
        if (candidates.isEmpty() || screenWidth <= 0 || screenHeight <= 0 || maxItems <= 0) {
            return emptyList()
        }
        val screenArea = (screenWidth.toLong() * screenHeight.toLong()).coerceAtLeast(1L)

        val valid = ArrayList<RawScreenElement>()
        for (raw in candidates) {
            val isIconTarget = isLikelyIconElement(raw) &&
                (raw.contentDescription.isNotBlank() ||
                    UniversalSendFinder.isSendResourceId(raw.viewId) ||
                    raw.className.contains("ImageButton", ignoreCase = true))
            if (!raw.clickable && !isIconTarget) continue
            if (!raw.enabled) continue
            val clipped = clipBounds(raw.bounds, screenWidth, screenHeight) ?: continue
            if (clipped.width < MIN_CLICKABLE_PX || clipped.height < MIN_CLICKABLE_PX) continue
            valid.add(raw.copy(bounds = clipped))
        }
        if (valid.isEmpty()) return emptyList()

        // Filter out full-screen container wrappers when smaller clickable targets exist
        val nonHuge = valid.filter { it.bounds.area.toDouble() / screenArea <= MAX_CONTAINER_RATIO }
        val pool = if (nonHuge.isNotEmpty()) nonHuge else valid

        // Deduplicate overlapping / identical-center nodes (keep labeled, send/icon, smaller item)
        val prioritized = pool.sortedWith(
            compareBy<RawScreenElement> {
                val hasExplicit = it.text.isNotBlank() || it.contentDescription.isNotBlank()
                if (hasExplicit || UniversalSendFinder.isSendResourceId(it.viewId)) 0
                else if (elementLabel(it).isNotEmpty()) 1
                else 2
            }.thenBy { if (UniversalSendFinder.isIconButtonClass(it.className)) 0 else 1 }
                .thenBy { it.bounds.area }
        )
        val deduped = ArrayList<RawScreenElement>()
        for (cand in prioritized) {
            val isDup = deduped.any { existing ->
                val dx = abs(cand.bounds.centerX - existing.bounds.centerX)
                val dy = abs(cand.bounds.centerY - existing.bounds.centerY)
                (dx <= DEDUP_CENTER_DIST_PX && dy <= DEDUP_CENTER_DIST_PX) ||
                    computeIoU(cand.bounds, existing.bounds) > DEDUP_IOU_THRESHOLD
            }
            if (!isDup) deduped.add(cand)
        }

        // Sort in reading order: row bucket (top -> bottom), then left -> right
        val ordered = deduped.sortedWith(
            compareBy<RawScreenElement> { it.bounds.top / ROW_BUCKET_PX }
                .thenBy { it.bounds.left }
                .thenBy { it.bounds.top }
        ).take(maxItems)

        return ordered.mapIndexed { idx, el ->
            NumberedScreenElement(
                number = idx + 1,
                bounds = el.bounds,
                label = elementLabel(el),
                viewId = el.viewId
            )
        }
    }

    fun cleanHighlightQuery(rawQuery: String): String {
        val folded = TurkishText.foldTrWords(rawQuery)
        if (folded.isEmpty()) return ""
        val filtered = folded.split(" ")
            .filter { it.isNotEmpty() && it !in FILLER_TOKENS }
            .map { tok ->
                if (tok.length >= 5) TurkishText.stripTurkishAccusative(tok) else tok
            }
        val joined = filtered.joinToString(" ").trim()
        return joined.ifEmpty { folded }
    }

    private fun expandSynonyms(cleanFolded: String): Set<String> {
        val out = LinkedHashSet<String>()
        out.add(cleanFolded)
        SYNONYMS[cleanFolded]?.let { out.addAll(it) }
        val tokens = cleanFolded.split(" ").filter { it.isNotEmpty() }
        for (tok in tokens) {
            out.add(tok)
            SYNONYMS[tok]?.let { out.addAll(it) }
            if (tok.endsWith("lar") || tok.endsWith("ler")) {
                val stem = tok.dropLast(3)
                if (stem.length >= 3) {
                    out.add(stem)
                    SYNONYMS[stem]?.let { out.addAll(it) }
                }
            }
        }
        return out
    }

    private fun scoreField(
        query: String,
        synonyms: Set<String>,
        rawField: String,
        isResourceId: Boolean
    ): Int {
        val fieldFolded = TurkishText.foldTrWords(rawField)
        if (fieldFolded.isEmpty()) return 0
        if (fieldFolded == query) return if (isResourceId) 80 else 100

        val fieldTokens = fieldFolded.split(" ").filter { it.isNotEmpty() }
        if (fieldTokens.contains(query) || fieldFolded.startsWith(query)) {
            return if (isResourceId) 72 else 84
        }
        if (fieldFolded.contains(query)) {
            return if (isResourceId) 64 else 70
        }

        for (syn in synonyms) {
            if (syn == query || syn.length < 2) continue
            if (fieldFolded == syn || fieldTokens.contains(syn)) {
                return 66
            }
            if (fieldFolded.contains(syn) && syn.length >= 3) {
                return 62
            }
        }

        var bestFuzzy = 0
        for (tok in fieldTokens) {
            if (tok.length < 3 || query.length < 3) continue
            val sim = TurkishText.similarity(query, tok)
            if (sim >= 0.72) {
                val score = (52 + ((sim - 0.72) / 0.28) * 14).roundToInt().coerceIn(52, 66)
                if (score > bestFuzzy) bestFuzzy = score
            }
        }
        if (bestFuzzy > 0) return bestFuzzy

        val wholeSim = TurkishText.similarity(query, fieldFolded)
        return if (wholeSim >= 0.72 && query.length >= 3) {
            (52 + ((wholeSim - 0.72) / 0.28) * 14).roundToInt().coerceIn(52, 66)
        } else {
            0
        }
    }

    fun findBestHighlightMatch(
        query: String,
        candidates: List<RawScreenElement>,
        screenWidth: Int,
        screenHeight: Int
    ): HighlightMatch? {
        val cleanQuery = cleanHighlightQuery(query)
        if (cleanQuery.isEmpty() || candidates.isEmpty() || screenWidth <= 0 || screenHeight <= 0) {
            return null
        }
        val screenArea = (screenWidth.toLong() * screenHeight.toLong()).coerceAtLeast(1L)
        val synonyms = expandSynonyms(cleanQuery)

        var best: HighlightMatch? = null
        for (raw in candidates) {
            val clipped = clipBounds(raw.bounds, screenWidth, screenHeight) ?: continue
            if (clipped.width < MIN_HIGHLIGHT_PX || clipped.height < MIN_HIGHLIGHT_PX) continue
            val areaRatio = clipped.area.toDouble() / screenArea
            if (areaRatio > MAX_CONTAINER_RATIO) continue

            val resIdTail = raw.viewId.substringAfterLast('/')
            val sText = scoreField(cleanQuery, synonyms, raw.text, isResourceId = false)
            val sDesc = scoreField(cleanQuery, synonyms, raw.contentDescription, isResourceId = false)
            val sId = scoreField(cleanQuery, synonyms, resIdTail, isResourceId = true)
            val baseScore = max(sText, max(sDesc, sId))
            if (baseScore < MIN_HIGHLIGHT_SCORE) continue

            var totalScore = baseScore
            if (raw.clickable) totalScore += 4
            if (areaRatio < 0.25) totalScore += 2

            val currentBest = best
            if (currentBest == null ||
                totalScore > currentBest.score ||
                (totalScore == currentBest.score && clipped.area < currentBest.element.bounds.area)
            ) {
                best = HighlightMatch(
                    element = raw.copy(bounds = clipped),
                    label = elementLabel(raw).ifBlank { query.trim().take(40) },
                    score = totalScore
                )
            }
        }
        return best
    }
}

class OpenskyOverlayView(context: Context) : View(context) {

    private val density = context.resources.displayMetrics.density
    private val locBuf = IntArray(2)
    private val drawRect = RectF()
    private val badgeRect = RectF()
    private val labelRect = RectF()

    private val elemOutlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.2f)
        color = Color.parseColor("#6638BDF8")
    }
    private val badgeFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#F00F172A")
    }
    private val badgeStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.5f)
        color = Color.parseColor("#FF38BDF8")
    }
    private val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = sp(11.5f)
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }
    private val glowOuterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(8f)
        color = Color.parseColor("#5538BDF8")
    }
    private val glowMidPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(3.2f)
        color = Color.parseColor("#FF38BDF8")
    }
    private val glowInnerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.5f)
        color = Color.parseColor("#FFFACC15")
    }
    private val labelFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#EB0F172A")
    }
    private val labelStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.2f)
        color = Color.parseColor("#FF38BDF8")
    }
    private val labelTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFF8FAFC")
        textSize = sp(12f)
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }

    private var numberedItems: List<NumberedScreenElement> = emptyList()
    private var highlightBounds: UiBounds? = null
    private var highlightLabel: String = ""

    private fun dp(v: Float): Float = v * density
    private fun sp(v: Float): Float = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_SP, v, resources.displayMetrics
    )

    fun showNumbers(items: List<NumberedScreenElement>) {
        numberedItems = items
        highlightBounds = null
        highlightLabel = ""
        invalidate()
    }

    fun showHighlight(bounds: UiBounds, label: String) {
        highlightBounds = bounds
        highlightLabel = label.trim().take(32)
        invalidate()
    }

    fun clearHighlightOnly() {
        highlightBounds = null
        highlightLabel = ""
        invalidate()
    }

    fun clearAll() {
        numberedItems = emptyList()
        highlightBounds = null
        highlightLabel = ""
        invalidate()
    }

    fun hasNumberedItems(): Boolean = numberedItems.isNotEmpty()
    fun hasContent(): Boolean = numberedItems.isNotEmpty() || highlightBounds != null

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!hasContent()) return

        getLocationOnScreen(locBuf)
        val offsetX = locBuf[0].toFloat()
        val offsetY = locBuf[1].toFloat()
        val viewW = width.toFloat().coerceAtLeast(1f)
        val viewH = height.toFloat().coerceAtLeast(1f)

        val outlineCorner = dp(8f)
        val badgeMinSize = dp(21f)
        val badgePadH = dp(5f)
        val badgeTextOffset = (badgeTextPaint.descent() + badgeTextPaint.ascent()) / 2f

        for (item in numberedItems) {
            val l = item.bounds.left - offsetX
            val t = item.bounds.top - offsetY
            val r = item.bounds.right - offsetX
            val b = item.bounds.bottom - offsetY

            drawRect.set(l, t, r, b)
            canvas.drawRoundRect(drawRect, outlineCorner, outlineCorner, elemOutlinePaint)

            val numStr = item.number.toString()
            val textW = badgeTextPaint.measureText(numStr)
            val bw = max(badgeMinSize, textW + badgePadH * 2f)
            val bh = badgeMinSize
            val bl = (l - dp(2f)).coerceIn(dp(2f), (viewW - bw - dp(2f)).coerceAtLeast(dp(2f)))
            val bt = (t - dp(2f)).coerceIn(dp(2f), (viewH - bh - dp(2f)).coerceAtLeast(dp(2f)))

            badgeRect.set(bl, bt, bl + bw, bt + bh)
            val radius = bh / 2f
            canvas.drawRoundRect(badgeRect, radius, radius, badgeFillPaint)
            canvas.drawRoundRect(badgeRect, radius, radius, badgeStrokePaint)
            canvas.drawText(numStr, badgeRect.centerX(), badgeRect.centerY() - badgeTextOffset, badgeTextPaint)
        }

        val hl = highlightBounds ?: return
        val pad = dp(6f)
        val hlLeft = (hl.left - offsetX - pad).coerceAtLeast(dp(3f))
        val hlTop = (hl.top - offsetY - pad).coerceAtLeast(dp(3f))
        val hlRight = (hl.right - offsetX + pad).coerceAtMost((viewW - dp(3f)).coerceAtLeast(hlLeft + dp(8f)))
        val hlBottom = (hl.bottom - offsetY + pad).coerceAtMost((viewH - dp(3f)).coerceAtLeast(hlTop + dp(8f)))
        val hlRadius = min(max((hlBottom - hlTop) / 2f, dp(14f)), dp(28f))

        drawRect.set(hlLeft, hlTop, hlRight, hlBottom)
        canvas.drawRoundRect(drawRect, hlRadius, hlRadius, glowOuterPaint)
        canvas.drawRoundRect(drawRect, hlRadius, hlRadius, glowMidPaint)
        canvas.drawRoundRect(drawRect, hlRadius, hlRadius, glowInnerPaint)

        if (highlightLabel.isNotEmpty()) {
            val lblW = (labelTextPaint.measureText(highlightLabel) + dp(18f)).coerceAtMost(viewW - dp(16f))
            val lblH = dp(26f)
            val centerX = drawRect.centerX().coerceIn(lblW / 2f + dp(8f), (viewW - lblW / 2f - dp(8f)).coerceAtLeast(lblW / 2f + dp(8f)))
            val aboveTop = hlTop - lblH - dp(8f)
            val lblTop = if (aboveTop >= dp(8f)) aboveTop else (hlBottom + dp(8f)).coerceAtMost((viewH - lblH - dp(8f)).coerceAtLeast(dp(8f)))
            val lblLeft = centerX - lblW / 2f

            labelRect.set(lblLeft, lblTop, lblLeft + lblW, lblTop + lblH)
            val pillRadius = lblH / 2f
            canvas.drawRoundRect(labelRect, pillRadius, pillRadius, labelFillPaint)
            canvas.drawRoundRect(labelRect, pillRadius, pillRadius, labelStrokePaint)
            val lblTextOffset = (labelTextPaint.descent() + labelTextPaint.ascent()) / 2f
            canvas.drawText(highlightLabel, labelRect.centerX(), labelRect.centerY() - lblTextOffset, labelTextPaint)
        }
    }
}
