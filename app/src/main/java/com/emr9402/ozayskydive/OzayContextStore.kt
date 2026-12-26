package com.emr9402.ozayskydive

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

data class OzayPlaylist(
    val name: String,
    val url: String,
    val platform: String = ""
)

data class OzayContact(
    val name: String,
    val phone: String,
    val role: String = ""
)

data class OzaySnapshot(
    val playlists: List<OzayPlaylist> = emptyList(),
    val musicPlat: String = "ytmusic",
    val contacts: List<OzayContact> = emptyList(),
    val notes: List<String> = emptyList(),
    val todos: List<String> = emptyList(),
    val homeworks: List<String> = emptyList(),
    val sched: String = "",
    val cfgModel: String = "",
    val updatedAtMs: Long = 0L,
    val schedProfile: String = "default"
) {
    fun toRawContacts(): List<ContactMatcher.RawContact> {
        if (contacts.isEmpty()) return emptyList()
        val result = ArrayList<ContactMatcher.RawContact>(contacts.size * 2)
        for (contact in contacts) {
            val phone = contact.phone.trim()
            if (phone.isEmpty()) continue
            val name = contact.name.trim()
            val role = contact.role.trim()
            if (name.isNotEmpty()) {
                result.add(ContactMatcher.RawContact(name, phone))
            }
            if (role.isNotEmpty()) {
                val foldedName = TurkishText.foldTrWords(name)
                val foldedRole = TurkishText.foldTrWords(role)
                if (foldedRole != foldedName) {
                    result.add(ContactMatcher.RawContact(role, phone))
                }
            }
        }
        return result
    }

    fun isEmpty(): Boolean =
        playlists.isEmpty() &&
            contacts.isEmpty() &&
            notes.isEmpty() &&
            todos.isEmpty() &&
            homeworks.isEmpty() &&
            sched.isBlank()
}

object OzayContextParser {

    private const val MAX_PROMPT_PLAYLISTS = 30
    private const val MAX_PROMPT_LIST_ITEMS = 15
    private const val MAX_PROMPT_SCHED_CHARS = 1200

    private val PLAYLIST_FILLER_TOKENS = setOf(
        "playlist",
        "playlisti",
        "playlistini",
        "playlistim",
        "playlistimi",
        "calma",
        "listesi",
        "listemi",
        "listesini",
        "listeyi",
        "liste",
        "muzik",
        "sarki"
    )

    fun normalizeMusicPlatform(raw: String?): String {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return "ytmusic"

        val fromUrl = detectPlatformFromUrl(text)
        if (fromUrl.isNotEmpty()) return fromUrl

        val compact = TurkishText.foldTrCompact(text)
        return when {
            compact.isEmpty() -> "ytmusic"
            compact.contains("spotify") || compact.contains("spoti") -> "spotify"
            compact.contains("ytmusic") ||
                compact.contains("youtubemusic") ||
                compact == "ytm" ||
                compact == "music" ||
                compact == "ymusic" -> "ytmusic"
            compact.contains("youtube") ||
                compact == "yt" ||
                compact.contains("yutup") ||
                compact.contains("yutub") -> "youtube"
            else -> "ytmusic"
        }
    }

    fun platformPackage(platform: String): String =
        when (normalizeMusicPlatform(platform)) {
            "spotify" -> "com.spotify.music"
            "youtube" -> "com.google.android.youtube"
            else -> "com.google.android.apps.youtube.music"
        }

    fun platformDisplayName(platform: String): String =
        when (normalizeMusicPlatform(platform)) {
            "spotify" -> "Spotify"
            "youtube" -> "YouTube"
            else -> "YouTube Music"
        }

    fun detectPlatformFromUrl(url: String?): String {
        val lower = url?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (lower.isEmpty()) return ""
        return when {
            lower.contains("music.youtube.com") -> "ytmusic"
            lower.contains("open.spotify.com") || lower.startsWith("spotify:") -> "spotify"
            lower.contains("youtube.com") || lower.contains("youtu.be") -> "youtube"
            else -> ""
        }
    }

    fun parseSnapshot(rawJson: String?, nowMs: Long = 0L): OzaySnapshot {
        val trimmed = rawJson?.trim().orEmpty()
        if (trimmed.isEmpty()) return OzaySnapshot(updatedAtMs = nowMs)

        val root = try {
            JSONObject(trimmed)
        } catch (_: Exception) {
            return OzaySnapshot(updatedAtMs = nowMs)
        }

        val musicPlatRaw = unwrapStringValue(root.opt("musicPlat"))
        val musicPlat = normalizeMusicPlatform(musicPlatRaw)
        val playlists = parsePlaylists(unwrapJsonValue(root.opt("playlists")))
        val contacts = parseContacts(unwrapJsonValue(root.opt("contacts")))
        val notes = parseTextItems(unwrapJsonValue(root.opt("notes")))
        val todos = parseTextItems(unwrapJsonValue(root.opt("todos")))
        val homeworks = parseTextItems(unwrapJsonValue(root.opt("homeworks")))
        val sched = parseSchedule(unwrapJsonValue(root.opt("sched")))
        val schedProfile = unwrapStringValue(root.opt("schedProfile")).ifBlank { "default" }
        // Only read cfg.model; never store or emit cfg.key or any API credential.
        val cfgObj = unwrapJsonValue(root.opt("cfg")) as? JSONObject
        val cfgModel = cfgObj?.optSafeString("model").orEmpty()

        return OzaySnapshot(
            playlists = playlists,
            musicPlat = musicPlat,
            contacts = contacts,
            notes = notes,
            todos = todos,
            homeworks = homeworks,
            sched = sched,
            cfgModel = cfgModel,
            updatedAtMs = nowMs,
            schedProfile = schedProfile
        )
    }

    fun findBestPlaylist(
        query: String,
        playlists: List<OzayPlaylist>,
        preferredPlatform: String = ""
    ): OzayPlaylist? {
        if (playlists.isEmpty()) return null
        val rawQuery = query.trim()
        if (rawQuery.isEmpty()) return null

        val prefNorm = if (preferredPlatform.isNotBlank()) {
            normalizeMusicPlatform(preferredPlatform)
        } else {
            ""
        }

        val qWordsRaw = TurkishText.foldTrWords(rawQuery)
        val qCompactRaw = TurkishText.foldTrCompact(rawQuery)
        if (qCompactRaw.isEmpty()) return null

        val qRawTokens = qWordsRaw.split(" ").filter { it.isNotEmpty() }
        val qFilteredTokens = qRawTokens.filterNot { it in PLAYLIST_FILLER_TOKENS }
        val qTokens = if (qFilteredTokens.isNotEmpty()) qFilteredTokens else qRawTokens
        val qCleanWords = qTokens.joinToString(" ")
        val qCleanCompact = qTokens.joinToString("")

        val qAccRaw = TurkishText.stripTurkishAccusative(rawQuery)
        val qAccWords = TurkishText.foldTrWords(qAccRaw)
            .split(" ")
            .filter { it.isNotEmpty() }
            .let { list -> list.filterNot { it in PLAYLIST_FILLER_TOKENS }.ifEmpty { list } }
            .joinToString(" ")
        val qAccCompact = qAccWords.replace(" ", "")
        val qAccTokens = qAccWords.split(" ").filter { it.isNotEmpty() }

        val qStemmedTokens = qTokens.map { token ->
            val stripped = TurkishText.foldTrCompact(TurkishText.stripTurkishAccusative(token))
            stripped.ifEmpty { token }
        }

        var best: ScoredPlaylist? = null

        for (i in playlists.indices) {
            val playlist = playlists[i]
            val name = playlist.name.trim()
            if (name.isEmpty()) continue

            val candWordsRaw = TurkishText.foldTrWords(name)
            val candCompactRaw = TurkishText.foldTrCompact(name)
            if (candCompactRaw.isEmpty()) continue

            val candRawTokens = candWordsRaw.split(" ").filter { it.isNotEmpty() }
            val candFilteredTokens = candRawTokens.filterNot { it in PLAYLIST_FILLER_TOKENS }
            val candTokens = if (candFilteredTokens.isNotEmpty()) candFilteredTokens else candRawTokens
            val candCleanWords = candTokens.joinToString(" ")
            val candCleanCompact = candTokens.joinToString("")

            val score = scorePlaylistMatch(
                qWordsRaw = qWordsRaw,
                qCompactRaw = qCompactRaw,
                qCleanWords = qCleanWords,
                qCleanCompact = qCleanCompact,
                qTokens = qTokens,
                qAccWords = qAccWords,
                qAccCompact = qAccCompact,
                qAccTokens = qAccTokens,
                qStemmedTokens = qStemmedTokens,
                candWordsRaw = candWordsRaw,
                candCompactRaw = candCompactRaw,
                candCleanWords = candCleanWords,
                candCleanCompact = candCleanCompact,
                candTokens = candTokens
            )

            if (score <= 0.0) continue

            val resolvedPlat = playlist.platform.trim()
                .ifBlank { detectPlatformFromUrl(playlist.url) }
                .let { if (it.isNotBlank()) normalizeMusicPlatform(it) else "" }
            val matchesPref = prefNorm.isNotEmpty() && resolvedPlat == prefNorm
            val lengthDelta = abs(candCleanCompact.length - qCleanCompact.length)

            val candidate = ScoredPlaylist(
                playlist = playlist,
                score = score,
                matchesPreferred = matchesPref,
                lengthDelta = lengthDelta,
                index = i
            )

            val currentBest = best
            if (currentBest == null || isBetterPlaylistCandidate(candidate, currentBest)) {
                best = candidate
            }
        }

        return best?.playlist
    }

    fun mergeContacts(
        deviceContacts: List<ContactMatcher.RawContact>,
        ozayContacts: List<ContactMatcher.RawContact>
    ): List<ContactMatcher.RawContact> {
        val seen = HashSet<String>(deviceContacts.size + ozayContacts.size)
        val merged = ArrayList<ContactMatcher.RawContact>(deviceContacts.size + ozayContacts.size)

        fun addAll(source: List<ContactMatcher.RawContact>) {
            for (contact in source) {
                val name = contact.displayName.trim()
                val phone = contact.rawPhone.trim()
                if (name.isEmpty() || phone.isEmpty()) continue
                val key = "${TurkishText.foldTrWords(name)}|${ContactMatcher.normalizePhoneForWhatsApp(phone)}"
                if (seen.add(key)) {
                    merged.add(contact)
                }
            }
        }

        addAll(deviceContacts)
        addAll(ozayContacts)
        return merged
    }

    fun formatContextForPrompt(snapshot: OzaySnapshot): String {
        val sb = StringBuilder()
        val normPlat = normalizeMusicPlatform(snapshot.musicPlat)
        sb.append("Müzik Platformu: ")
            .append(platformDisplayName(normPlat))
            .append(" (")
            .append(normPlat)
            .append(')')

        if (snapshot.isEmpty()) {
            sb.append("\nHenüz senkronize edilmiş Özay verisi yok.")
            return sb.toString()
        }

        if (snapshot.playlists.isNotEmpty()) {
            sb.append("\nKayıtlı Playlistler (ad | platform | link):")
            val shown = snapshot.playlists.take(MAX_PROMPT_PLAYLISTS)
            for (playlist in shown) {
                val rawPlat = playlist.platform.trim().ifBlank { detectPlatformFromUrl(playlist.url) }
                val platLabel = if (rawPlat.isNotBlank()) normalizeMusicPlatform(rawPlat) else "-"
                val nameLabel = playlist.name.trim().ifBlank { "(Adsız)" }
                sb.append("\n- ").append(nameLabel).append(" | ").append(platLabel)
                if (playlist.url.isNotBlank()) {
                    sb.append(" | ").append(playlist.url.trim())
                }
            }
            if (snapshot.playlists.size > MAX_PROMPT_PLAYLISTS) {
                sb.append("\n... (+").append(snapshot.playlists.size - MAX_PROMPT_PLAYLISTS).append(" daha)")
            }
        }

        if (snapshot.contacts.isNotEmpty()) {
            sb.append("\nÖzay Kişileri (ad/rol | son4):")
            for (contact in snapshot.contacts) {
                val name = contact.name.trim()
                val role = contact.role.trim()
                val label = when {
                    name.isNotEmpty() && role.isNotEmpty() &&
                        TurkishText.foldTrWords(name) != TurkishText.foldTrWords(role) -> "$name ($role)"
                    name.isNotEmpty() -> name
                    role.isNotEmpty() -> role
                    else -> "Kişi"
                }
                sb.append("\n- ")
                    .append(label)
                    .append(" | ")
                    .append(ContactMatcher.formatLast4(contact.phone))
            }
        }

        appendPromptListSection(sb, "Notlar", snapshot.notes)
        appendPromptListSection(sb, "Yapılacaklar", snapshot.todos)
        appendPromptListSection(sb, "Ödevler", snapshot.homeworks)

        if (snapshot.sched.isNotBlank()) {
            val trimmedSched = snapshot.sched.trim()
            val formattedSched = if (trimmedSched.length > MAX_PROMPT_SCHED_CHARS) {
                trimmedSched.take(MAX_PROMPT_SCHED_CHARS).trimEnd() + "..."
            } else {
                trimmedSched
            }
            sb.append("\nDers Programı:\n").append(formattedSched)
        }

        return sb.toString()
    }

    private fun appendPromptListSection(sb: StringBuilder, title: String, items: List<String>) {
        if (items.isEmpty()) return
        sb.append('\n').append(title).append(':')
        val shown = items.take(MAX_PROMPT_LIST_ITEMS)
        for (item in shown) {
            sb.append("\n- ").append(item)
        }
        if (items.size > MAX_PROMPT_LIST_ITEMS) {
            sb.append("\n... (+").append(items.size - MAX_PROMPT_LIST_ITEMS).append(" daha)")
        }
    }

    private fun scorePlaylistMatch(
        qWordsRaw: String,
        qCompactRaw: String,
        qCleanWords: String,
        qCleanCompact: String,
        qTokens: List<String>,
        qAccWords: String,
        qAccCompact: String,
        qAccTokens: List<String>,
        qStemmedTokens: List<String>,
        candWordsRaw: String,
        candCompactRaw: String,
        candCleanWords: String,
        candCleanCompact: String,
        candTokens: List<String>
    ): Double {
        // 1. Exact folded match
        if (qWordsRaw == candWordsRaw ||
            qCleanWords == candCleanWords ||
            qAccWords == candCleanWords
        ) {
            return 100.0
        }

        // 2. Compact spaceless match
        if (qCompactRaw == candCompactRaw ||
            qCleanCompact == candCleanCompact ||
            qAccCompact == candCleanCompact
        ) {
            return 96.0
        }

        // 3. Token subset / prefix match
        val exactSubset = matchesAllTokensDistinct(qTokens, candTokens) { qt, ct -> ct == qt } ||
            matchesAllTokensDistinct(qAccTokens, candTokens) { qt, ct -> ct == qt } ||
            matchesAllTokensDistinct(qStemmedTokens, candTokens) { qt, ct -> ct == qt }
        if (exactSubset) {
            return 90.0
        }

        val prefixSubset = matchesAllTokensDistinct(qTokens, candTokens) { qt, ct ->
            qt.length >= 2 && ct.startsWith(qt)
        } || matchesAllTokensDistinct(qStemmedTokens, candTokens) { qt, ct ->
            qt.length >= 2 && ct.startsWith(qt)
        }
        if (prefixSubset) {
            return 84.0
        }

        // 4. Substring match (length >= 3)
        if (qCleanCompact.length >= 3 && candCleanCompact.contains(qCleanCompact)) {
            return 76.0
        }
        if (candCleanCompact.length >= 3 && qCleanCompact.contains(candCleanCompact)) {
            return 74.0
        }
        if (qAccCompact.length >= 3 && candCleanCompact.contains(qAccCompact)) {
            return 75.0
        }

        // 5. Bounded Levenshtein fuzzy match (>= 0.72 for length >= 4)
        var bestSim = 0.0
        if (qCleanCompact.length >= 4 && candCleanCompact.length >= 4) {
            bestSim = max(bestSim, TurkishText.similarity(qCleanCompact, candCleanCompact))
            bestSim = max(bestSim, TurkishText.similarity(qCleanWords, candCleanWords))
        }
        if (qAccCompact.length >= 4 && candCleanCompact.length >= 4) {
            bestSim = max(bestSim, TurkishText.similarity(qAccCompact, candCleanCompact))
        }
        if (qTokens.size == 1 && qTokens[0].length >= 4) {
            for (ct in candTokens) {
                if (ct.length >= 4) {
                    bestSim = max(bestSim, TurkishText.similarity(qTokens[0], ct))
                }
            }
        }
        if (bestSim >= 0.72) {
            return 50.0 + (bestSim * 20.0)
        }

        return 0.0
    }

    private data class ScoredPlaylist(
        val playlist: OzayPlaylist,
        val score: Double,
        val matchesPreferred: Boolean,
        val lengthDelta: Int,
        val index: Int
    )

    private fun isBetterPlaylistCandidate(
        candidate: ScoredPlaylist,
        currentBest: ScoredPlaylist
    ): Boolean {
        if (abs(candidate.score - currentBest.score) > 1e-6) {
            return candidate.score > currentBest.score
        }
        if (candidate.matchesPreferred != currentBest.matchesPreferred) {
            return candidate.matchesPreferred
        }
        if (candidate.lengthDelta != currentBest.lengthDelta) {
            return candidate.lengthDelta < currentBest.lengthDelta
        }
        return candidate.index < currentBest.index
    }

    private fun matchesAllTokensDistinct(
        queryTokens: List<String>,
        targetTokens: List<String>,
        predicate: (qt: String, tt: String) -> Boolean
    ): Boolean {
        if (queryTokens.isEmpty() || queryTokens.size > targetTokens.size) return false
        val used = BooleanArray(targetTokens.size)
        fun backtrack(qi: Int): Boolean {
            if (qi == queryTokens.size) return true
            val qt = queryTokens[qi]
            for (ti in targetTokens.indices) {
                if (!used[ti] && predicate(qt, targetTokens[ti])) {
                    used[ti] = true
                    if (backtrack(qi + 1)) return true
                    used[ti] = false
                }
            }
            return false
        }
        return backtrack(0)
    }

    private fun parsePlaylists(raw: Any?): List<OzayPlaylist> {
        val result = ArrayList<OzayPlaylist>()
        when (raw) {
            is JSONArray -> {
                for (i in 0 until raw.length()) {
                    val elem = unwrapJsonValue(raw.opt(i)) ?: continue
                    when (elem) {
                        is JSONObject -> {
                            val name = elem.optSafeStringFirst("name", "title", "ad")
                            val url = elem.optSafeStringFirst("url", "link", "href")
                            val rawPlat = elem.optSafeStringFirst("platform", "plat", "musicPlat")
                            val plat = if (rawPlat.isNotBlank()) {
                                normalizeMusicPlatform(rawPlat)
                            } else {
                                detectPlatformFromUrl(url)
                            }
                            if (name.isNotBlank() || url.isNotBlank()) {
                                result.add(OzayPlaylist(name = name.ifBlank { url }, url = url, platform = plat))
                            }
                        }
                        else -> {
                            val text = elem.toString().trim()
                            if (text.isEmpty()) continue
                            val playlist = parsePlaylistString(text)
                            if (playlist != null) result.add(playlist)
                        }
                    }
                }
            }
            is JSONObject -> {
                val keys = raw.keys()
                while (keys.hasNext()) {
                    val rawKey = keys.next() ?: continue
                    val key = rawKey.trim()
                    val value = unwrapJsonValue(raw.opt(rawKey)) ?: continue
                    when (value) {
                        is JSONObject -> {
                            val name = value.optSafeStringFirst("name", "title", "ad").ifBlank { key }
                            val url = value.optSafeStringFirst("url", "link", "href")
                            val rawPlat = value.optSafeStringFirst("platform", "plat", "musicPlat")
                            val plat = if (rawPlat.isNotBlank()) {
                                normalizeMusicPlatform(rawPlat)
                            } else {
                                detectPlatformFromUrl(url)
                            }
                            if (name.isNotBlank() || url.isNotBlank()) {
                                result.add(OzayPlaylist(name = name.ifBlank { url }, url = url, platform = plat))
                            }
                        }
                        else -> {
                            val url = value.toString().trim()
                            if (key.isNotBlank()) {
                                result.add(
                                    OzayPlaylist(
                                        name = key,
                                        url = url,
                                        platform = detectPlatformFromUrl(url)
                                    )
                                )
                            }
                        }
                    }
                }
            }
            is String -> {
                for (line in raw.split(Regex("\\r?\\n"))) {
                    val playlist = parsePlaylistString(line.trim())
                    if (playlist != null) result.add(playlist)
                }
            }
        }
        return result
    }

    private fun parsePlaylistString(text: String): OzayPlaylist? {
        if (text.isBlank()) return null
        return if (text.contains('|')) {
            val parts = text.split('|', limit = 2)
            val name = parts[0].trim()
            val url = parts.getOrElse(1) { "" }.trim()
            if (name.isBlank() && url.isBlank()) {
                null
            } else {
                OzayPlaylist(
                    name = name.ifBlank { url },
                    url = url,
                    platform = detectPlatformFromUrl(url)
                )
            }
        } else {
            val detected = detectPlatformFromUrl(text)
            val looksLikeUrl = text.startsWith("http://", ignoreCase = true) ||
                text.startsWith("https://", ignoreCase = true) ||
                text.startsWith("spotify:", ignoreCase = true)
            OzayPlaylist(
                name = text,
                url = if (looksLikeUrl) text else "",
                platform = detected
            )
        }
    }

    private fun parseContacts(raw: Any?): List<OzayContact> {
        val result = ArrayList<OzayContact>()
        when (raw) {
            is JSONArray -> {
                for (i in 0 until raw.length()) {
                    val elem = unwrapJsonValue(raw.opt(i)) as? JSONObject ?: continue
                    val name = elem.optSafeStringFirst("name", "ad", "title", "label")
                    val phone = elem.optSafeStringFirst("phone", "tel", "number", "numara")
                    val role = elem.optSafeStringFirst("role", "relation", "iliski")
                    if (phone.isNotBlank()) {
                        result.add(OzayContact(name = name, phone = phone, role = role))
                    }
                }
            }
            is JSONObject -> {
                val keys = raw.keys()
                while (keys.hasNext()) {
                    val rawKey = keys.next() ?: continue
                    val key = rawKey.trim()
                    val value = unwrapJsonValue(raw.opt(rawKey)) ?: continue
                    when (value) {
                        is JSONObject -> {
                            val name = value.optSafeStringFirst("name", "ad", "title", "label").ifBlank { key }
                            val phone = value.optSafeStringFirst("phone", "tel", "number", "numara")
                            val role = value.optSafeStringFirst("role", "relation", "iliski")
                            if (phone.isNotBlank()) {
                                result.add(OzayContact(name = name, phone = phone, role = role))
                            }
                        }
                        else -> {
                            val phone = value.toString().trim()
                            if (phone.isNotBlank()) {
                                result.add(OzayContact(name = key, phone = phone, role = ""))
                            }
                        }
                    }
                }
            }
        }
        return result
    }

    private fun parseTextItems(raw: Any?): List<String> {
        val result = ArrayList<String>()
        when (raw) {
            is JSONArray -> {
                for (i in 0 until raw.length()) {
                    val elem = unwrapJsonValue(raw.opt(i)) ?: continue
                    when (elem) {
                        is JSONObject -> {
                            val formatted = formatStructuredTextItem(elem)
                            if (formatted.isNotBlank()) result.add(formatted)
                        }
                        else -> {
                            val text = elem.toString().trim()
                            if (text.isNotBlank()) result.add(text)
                        }
                    }
                }
            }
            is JSONObject -> {
                val single = formatStructuredTextItem(raw)
                if (single.isNotBlank()) {
                    result.add(single)
                } else {
                    val keys = raw.keys()
                    while (keys.hasNext()) {
                        val rawKey = keys.next() ?: continue
                        val key = rawKey.trim()
                        val value = unwrapJsonValue(raw.opt(rawKey)) ?: continue
                        val formatted = when (value) {
                            is JSONObject -> formatStructuredTextItem(value)
                            is JSONArray -> value.joinScalars(", ")
                            else -> value.toString().trim()
                        }
                        if (formatted.isNotBlank()) {
                            result.add(if (key.isNotBlank()) "$key: $formatted" else formatted)
                        }
                    }
                }
            }
            is String -> {
                for (line in raw.split(Regex("\\r?\\n"))) {
                    val trimmed = line.trim()
                    if (trimmed.isNotBlank()) result.add(trimmed)
                }
            }
        }
        return result
    }

    private fun formatStructuredTextItem(obj: JSONObject): String {
        val subject = obj.optSafeStringFirst("subject", "ders")
        val main = obj.optSafeStringFirst("title", "name", "text", "content", "desc")
        val due = obj.optSafeStringFirst("due", "date", "tarih")
        val done = obj.optBooleanStrict("done")

        val base = when {
            subject.isNotBlank() && main.isNotBlank() &&
                TurkishText.foldTrWords(subject) != TurkishText.foldTrWords(main) -> "$subject: $main"
            main.isNotBlank() -> main
            subject.isNotBlank() -> subject
            else -> ""
        }
        if (base.isBlank()) return ""

        val sb = StringBuilder()
        if (done) sb.append("[✓] ")
        sb.append(base)
        if (due.isNotBlank()) sb.append(" (").append(due).append(')')
        return sb.toString()
    }

    private fun parseSchedule(raw: Any?): String {
        return when (raw) {
            is JSONObject -> {
                val lines = ArrayList<String>()
                val keys = raw.keys()
                while (keys.hasNext()) {
                    val rawDay = keys.next() ?: continue
                    val day = rawDay.trim()
                    if (day.isEmpty()) continue
                    val value = unwrapJsonValue(raw.opt(rawDay)) ?: continue
                    val lessonText = formatScheduleValue(value)
                    if (lessonText.isNotBlank()) {
                        lines.add("$day: $lessonText")
                    }
                }
                lines.joinToString("\n")
            }
            is JSONArray -> {
                val lines = ArrayList<String>()
                for (i in 0 until raw.length()) {
                    val elem = unwrapJsonValue(raw.opt(i)) ?: continue
                    val line = when (elem) {
                        is JSONObject -> {
                            val day = elem.optSafeStringFirst("day", "gun")
                            val nestedLessons = unwrapJsonValue(
                                elem.opt("lessons") ?: elem.opt("dersler") ?: elem.opt("items")
                            )
                            val body = if (nestedLessons != null) {
                                formatScheduleValue(nestedLessons)
                            } else {
                                formatScheduleLessonObject(elem)
                            }
                            when {
                                day.isNotBlank() && body.isNotBlank() -> "$day: $body"
                                body.isNotBlank() -> body
                                else -> day
                            }
                        }
                        else -> elem.toString().trim()
                    }
                    if (line.isNotBlank()) lines.add(line)
                }
                lines.joinToString("\n")
            }
            is String -> raw.trim()
            else -> ""
        }
    }

    private fun formatScheduleValue(value: Any): String {
        return when (value) {
            is JSONArray -> {
                val items = ArrayList<String>(value.length())
                for (i in 0 until value.length()) {
                    val elem = unwrapJsonValue(value.opt(i)) ?: continue
                    val text = when (elem) {
                        is JSONObject -> formatScheduleLessonObject(elem)
                        else -> elem.toString().trim()
                    }
                    if (text.isNotBlank()) items.add(text)
                }
                items.joinToString(", ")
            }
            is JSONObject -> {
                val asLesson = formatScheduleLessonObject(value)
                if (asLesson.isNotBlank()) {
                    asLesson
                } else {
                    val parts = ArrayList<String>()
                    val keys = value.keys()
                    while (keys.hasNext()) {
                        val rawKey = keys.next() ?: continue
                        val k = rawKey.trim()
                        val v = unwrapJsonValue(value.opt(rawKey)) ?: continue
                        val text = if (v is JSONArray) v.joinScalars(", ") else v.toString().trim()
                        if (text.isNotBlank()) {
                            parts.add(if (k.isNotBlank()) "$k: $text" else text)
                        }
                    }
                    parts.joinToString(", ")
                }
            }
            else -> value.toString().trim()
        }
    }

    private fun formatScheduleLessonObject(obj: JSONObject): String {
        val time = obj.optSafeStringFirst("time", "saat", "hour")
        val lesson = obj.optSafeStringFirst("subject", "ders", "lesson", "name", "title", "text")
        val room = obj.optSafeStringFirst("room", "sinif", "place", "yer")
        if (lesson.isBlank() && time.isBlank()) return ""
        val sb = StringBuilder()
        if (time.isNotBlank()) sb.append(time)
        if (lesson.isNotBlank()) {
            if (sb.isNotEmpty()) sb.append(' ')
            sb.append(lesson)
        }
        if (room.isNotBlank()) {
            if (sb.isNotEmpty()) sb.append(' ')
            sb.append('(').append(room).append(')')
        }
        return sb.toString()
    }

    private fun unwrapJsonValue(raw: Any?): Any? {
        if (raw == null || raw === JSONObject.NULL) return null
        if (raw is JSONArray || raw is JSONObject) return raw
        if (raw is String) {
            val trimmed = raw.trim()
            if (trimmed.isEmpty() || trimmed.equals("null", ignoreCase = true)) return null
            if (trimmed.startsWith('[')) {
                return try {
                    JSONArray(trimmed)
                } catch (_: Exception) {
                    trimmed
                }
            }
            if (trimmed.startsWith('{')) {
                return try {
                    JSONObject(trimmed)
                } catch (_: Exception) {
                    trimmed
                }
            }
            if (trimmed.length >= 2 && trimmed.startsWith('"') && trimmed.endsWith('"')) {
                return try {
                    JSONArray("[$trimmed]").optString(0, "").trim().ifEmpty { null }
                } catch (_: Exception) {
                    trimmed
                }
            }
            return trimmed
        }
        return raw
    }

    private fun unwrapStringValue(raw: Any?): String {
        val unwrapped = unwrapJsonValue(raw) ?: return ""
        return when (unwrapped) {
            is JSONObject, is JSONArray -> ""
            else -> unwrapped.toString().trim()
        }
    }

    private fun JSONObject.optSafeString(key: String): String {
        if (!has(key) || isNull(key)) return ""
        val value = opt(key) ?: return ""
        return when (value) {
            is JSONObject, is JSONArray -> ""
            else -> value.toString().trim()
        }
    }

    private fun JSONObject.optSafeStringFirst(vararg keys: String): String {
        for (key in keys) {
            val value = optSafeString(key)
            if (value.isNotBlank()) return value
        }
        return ""
    }

    private fun JSONObject.optBooleanStrict(key: String): Boolean {
        if (!has(key) || isNull(key)) return false
        return when (val value = opt(key)) {
            is Boolean -> value
            is String -> value.trim().equals("true", ignoreCase = true)
            else -> false
        }
    }

    private fun JSONArray.joinScalars(separator: String): String {
        val items = ArrayList<String>(length())
        for (i in 0 until length()) {
            val v = opt(i)
            if (v == null || v === JSONObject.NULL || v is JSONObject || v is JSONArray) continue
            val s = v.toString().trim()
            if (s.isNotBlank()) items.add(s)
        }
        return items.joinToString(separator)
    }
}

object OzayContextStore {
    private const val PREF = "ozay_skydive_prefs"
    private const val KEY_RAW_JSON = "ozay_context_json"
    private const val KEY_UPDATED_AT = "ozay_context_updated_ms"

    private fun prefs(ctx: Context) =
        (ctx.applicationContext ?: ctx).getSharedPreferences(PREF, Context.MODE_PRIVATE)

    fun saveRawJson(
        ctx: Context,
        rawJson: String,
        nowMs: Long = System.currentTimeMillis()
    ): OzaySnapshot {
        prefs(ctx).edit()
            .putString(KEY_RAW_JSON, rawJson)
            .putLong(KEY_UPDATED_AT, nowMs)
            .apply()
        return OzayContextParser.parseSnapshot(rawJson, nowMs)
    }

    fun mergeAndSaveRawJson(
        ctx: Context,
        incomingJson: String,
        nowMs: Long = System.currentTimeMillis()
    ): OzaySnapshot {
        val sp = prefs(ctx)
        val existing = sp.getString(KEY_RAW_JSON, "").orEmpty()
        val merged = OzayWidgetDataParser.mergeRawContextJson(existing, incomingJson)
        sp.edit()
            .putString(KEY_RAW_JSON, merged)
            .putLong(KEY_UPDATED_AT, nowMs)
            .apply()
        return OzayContextParser.parseSnapshot(merged, nowMs)
    }

    fun loadRawJson(ctx: Context): String =
        prefs(ctx).getString(KEY_RAW_JSON, "").orEmpty()

    fun loadSnapshot(ctx: Context): OzaySnapshot {
        val sp = prefs(ctx)
        val raw = sp.getString(KEY_RAW_JSON, "").orEmpty()
        val updatedAt = sp.getLong(KEY_UPDATED_AT, 0L)
        return OzayContextParser.parseSnapshot(raw, updatedAt)
    }

    fun loadContactsAsRaw(ctx: Context): List<ContactMatcher.RawContact> =
        loadSnapshot(ctx).toRawContacts()

    fun clear(ctx: Context) {
        prefs(ctx).edit()
            .remove(KEY_RAW_JSON)
            .remove(KEY_UPDATED_AT)
            .apply()
    }
}
