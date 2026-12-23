package com.emr9402.ozayskydive

import java.util.Locale
import kotlin.math.max
import kotlin.math.min

object TurkishText {
    private val TR_LOCALE = Locale("tr", "TR")

    private val SPEECH_FIXES: List<Pair<Regex, String>> = listOf(
        Regex("(?<!\\p{L})(?:elraen|elran|elren|elrayn|elraenn|el\\s+rain)(?!\\p{L})", RegexOption.IGNORE_CASE) to "Elraenn",
        Regex("(?<!\\p{L})(?:yutup|yutub|yotub|yut[üu]p|yutube)(?!\\p{L})", RegexOption.IGNORE_CASE) to "YouTube",
        Regex("(?<!\\p{L})(?:spoti|spotifay|ispotify|spotifi)(?!\\p{L})", RegexOption.IGNORE_CASE) to "Spotify",
        Regex("(?<!\\p{L})(?:vatsap|vatsapp|watsap|watsapp)(?!\\p{L})", RegexOption.IGNORE_CASE) to "WhatsApp",
        Regex("(?<!\\p{L})(?:instigram|instgram|instagrm)(?!\\p{L})", RegexOption.IGNORE_CASE) to "Instagram"
    )

    private val SELF_CORRECTION_REGEX = Regex(
        "(?<!\\p{L})(?:ah+|ay+|pardon|yok|hay[ıi]r|dur|vazge[çc]tim|de[ğg]il)(?!\\p{L})[,.!?;:…\\-\\s]*",
        RegexOption.IGNORE_CASE
    )

    private val APOSTROPHE_ACCUSATIVE_REGEX = Regex("['’](?:y[ıiuü]|[ıiuü])$", RegexOption.IGNORE_CASE)
    private val PLAIN_ACCUSATIVE_Y_REGEX = Regex("(?:y[ıiuü])$", RegexOption.IGNORE_CASE)
    private val PLAIN_ACCUSATIVE_VOWEL_REGEX = Regex("(?:[ıiuü])$", RegexOption.IGNORE_CASE)

    fun foldTrLower(s: String): String {
        val pre = s
            .replace('İ', 'i')
            .replace('I', 'i')
            .replace("\u0307", "")
        return pre.lowercase(TR_LOCALE)
            .replace('ı', 'i')
            .replace('ğ', 'g')
            .replace('ü', 'u')
            .replace('ş', 's')
            .replace('ö', 'o')
            .replace('ç', 'c')
    }

    fun foldTrWords(s: String): String =
        foldTrLower(s)
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()

    fun foldTrCompact(s: String): String =
        foldTrLower(s)
            .replace(Regex("[^a-z0-9]"), "")

    fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        val prev = IntArray(b.length + 1) { it }
        val curr = IntArray(b.length + 1)
        for (i in 1..a.length) {
            curr[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                curr[j] = min(min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost)
            }
            System.arraycopy(curr, 0, prev, 0, prev.size)
        }
        return prev[b.length]
    }

    fun similarity(a: String, b: String): Double {
        if (a.isEmpty() && b.isEmpty()) return 1.0
        if (a.isEmpty() || b.isEmpty()) return 0.0
        if (a == b) return 1.0
        val maxLen = max(a.length, b.length)
        return 1.0 - (levenshtein(a, b).toDouble() / maxLen.toDouble())
    }

    fun fixSpeechTypos(raw: String): String {
        var s = raw
        for ((rx, rep) in SPEECH_FIXES) {
            s = rx.replace(s, rep)
        }
        return s.trim()
    }

    fun resolveSelfCorrection(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        // Build a strictly 1-to-1 length lowercase mirror so indices stay aligned with `trimmed`
        val mirror = buildString(trimmed.length) {
            for (ch in trimmed) {
                append(
                    when (ch) {
                        'İ' -> 'i'
                        'I' -> 'i'
                        else -> ch.lowercaseChar()
                    }
                )
            }
        }
        val matches = SELF_CORRECTION_REGEX.findAll(mirror).toList()
        if (matches.isNotEmpty()) {
            val cutIdx = (matches.last().range.last + 1).coerceAtMost(trimmed.length)
            val tail = trimmed.substring(cutIdx).trim()
            if (tail.length >= 3) return tail
        }
        return trimmed
    }

    fun stripTurkishAccusative(appName: String): String {
        val s = appName.trim()
        if (s.length < 3) return s
        if (APOSTROPHE_ACCUSATIVE_REGEX.containsMatchIn(s)) {
            return APOSTROPHE_ACCUSATIVE_REGEX.replace(s, "").trim()
        }
        if (PLAIN_ACCUSATIVE_Y_REGEX.containsMatchIn(s) && s.length >= 5) {
            return PLAIN_ACCUSATIVE_Y_REGEX.replace(s, "").trim()
        }
        if (PLAIN_ACCUSATIVE_VOWEL_REGEX.containsMatchIn(s) && s.length >= 4) {
            return PLAIN_ACCUSATIVE_VOWEL_REGEX.replace(s, "").trim()
        }
        return s
    }
}

object ContactMatcher {

    data class RawContact(
        val displayName: String,
        val rawPhone: String
    )

    data class ContactCandidate(
        val displayName: String,
        val rawPhone: String,
        val normalizedPhone: String,
        val tier: Int,
        val score: Double
    )

    sealed class ContactMatchResult {
        data class ExactSingle(val candidate: ContactCandidate) : ContactMatchResult()
        data class Ambiguous(val candidates: List<ContactCandidate>) : ContactMatchResult()
        data object NotFound : ContactMatchResult()
    }

    fun normalizePhoneForWhatsApp(phone: String): String {
        val digits = phone.replace(Regex("[^0-9]"), "")
        return when {
            digits.startsWith("90") && digits.length == 12 -> digits
            digits.startsWith("0") && digits.length == 11 -> "9$digits"
            digits.length == 10 && digits.startsWith("5") -> "90$digits"
            else -> digits
        }
    }

    fun formatLast4(phone: String): String {
        val digits = phone.replace(Regex("[^0-9]"), "")
        return if (digits.length >= 4) "***${digits.takeLast(4)}" else digits
    }

    private fun matchesAllTokensDistinct(
        queryTokens: List<String>,
        nameTokens: List<String>,
        predicate: (qt: String, nt: String) -> Boolean
    ): Boolean {
        if (queryTokens.isEmpty() || queryTokens.size > nameTokens.size) return false
        val used = BooleanArray(nameTokens.size)
        fun backtrack(qi: Int): Boolean {
            if (qi == queryTokens.size) return true
            val qt = queryTokens[qi]
            for (ni in nameTokens.indices) {
                if (!used[ni] && predicate(qt, nameTokens[ni])) {
                    used[ni] = true
                    if (backtrack(qi + 1)) return true
                    used[ni] = false
                }
            }
            return false
        }
        return backtrack(0)
    }

    fun matchContacts(queryName: String, contacts: List<RawContact>): ContactMatchResult {
        val trimmedQuery = queryName.trim()
        if (trimmedQuery.isEmpty()) return ContactMatchResult.NotFound

        val hasLetters = trimmedQuery.any { it.isLetter() }
        val queryDigits = trimmedQuery.replace(Regex("[^0-9]"), "")
        if (!hasLetters && (queryDigits.length >= 10 || (trimmedQuery.startsWith("+") && queryDigits.length >= 7))) {
            val norm = normalizePhoneForWhatsApp(trimmedQuery)
            val cleanedPhone = trimmedQuery.replace(Regex("[^0-9+]"), "")
            return ContactMatchResult.ExactSingle(
                ContactCandidate(
                    displayName = cleanedPhone,
                    rawPhone = cleanedPhone,
                    normalizedPhone = norm,
                    tier = 1,
                    score = 1.0
                )
            )
        }

        val queryWords = TurkishText.foldTrWords(trimmedQuery)
        val queryCompact = TurkishText.foldTrCompact(trimmedQuery)
        if (queryCompact.length < 2) return ContactMatchResult.NotFound
        val queryTokens = queryWords.split(" ").filter { it.isNotEmpty() }

        // Deduplicate by (folded displayName, phone tail) while keeping distinct numbers selectable
        val seen = HashSet<String>()
        val uniqueContacts = ArrayList<Triple<String, String, String>>(contacts.size)
        for (c in contacts) {
            val name = c.displayName.trim()
            val rawPhone = c.rawPhone.trim()
            if (name.isEmpty() || rawPhone.isEmpty()) continue
            val norm = normalizePhoneForWhatsApp(rawPhone)
            if (norm.isEmpty()) continue
            val dedupKey = if (norm.length >= 10) norm.takeLast(10) else norm
            val key = "${TurkishText.foldTrWords(name)}|$dedupKey"
            if (seen.add(key)) {
                uniqueContacts.add(Triple(name, rawPhone, norm))
            }
        }

        val tier1 = ArrayList<ContactCandidate>()
        val tier2 = ArrayList<ContactCandidate>()

        for ((name, rawPhone, norm) in uniqueContacts) {
            val nameWords = TurkishText.foldTrWords(name)
            val nameCompact = TurkishText.foldTrCompact(name)
            if (nameCompact.isEmpty()) continue
            val nameTokens = nameWords.split(" ").filter { it.isNotEmpty() }

            // Tier 1: Exact name or whole-word / whole-word-prefix match
            val tier1Score: Double = when {
                nameWords == queryWords || nameCompact == queryCompact -> 1.00
                queryTokens.size > 1 && matchesAllTokensDistinct(queryTokens, nameTokens) { qt, nt -> nt == qt } -> 0.97
                queryTokens.size == 1 && nameTokens.any { it == queryTokens[0] } -> 0.96
                queryTokens.size > 1 && matchesAllTokensDistinct(queryTokens, nameTokens) { qt, nt ->
                    qt.length >= 2 && nt.startsWith(qt)
                } -> 0.92
                queryTokens.size == 1 && queryCompact.length >= 3 && nameTokens.any { it.startsWith(queryTokens[0]) } -> 0.90
                else -> -1.0
            }

            if (tier1Score >= 0.0) {
                tier1.add(ContactCandidate(name, rawPhone, norm, tier = 1, score = tier1Score))
                continue
            }

            // Tier 2: High similarity (>= 80%) ONLY for queries with at least 4 characters
            if (queryCompact.length >= 4) {
                val compactSim = if (nameCompact.length >= 4) {
                    TurkishText.similarity(queryCompact, nameCompact)
                } else {
                    0.0
                }
                val tokenOrWordsSim = if (queryTokens.size == 1) {
                    nameTokens
                        .filter { it.length >= 4 }
                        .maxOfOrNull { TurkishText.similarity(queryTokens[0], it) } ?: 0.0
                } else {
                    TurkishText.similarity(queryWords, nameWords)
                }
                val bestSim = max(compactSim, tokenOrWordsSim)
                if (bestSim >= 0.80) {
                    tier2.add(ContactCandidate(name, rawPhone, norm, tier = 2, score = bestSim))
                }
            }
        }

        // Tier 3: Never guess randomly when multiple candidates exist or confidence is low
        val comparator = compareByDescending<ContactCandidate> { it.score }.thenBy { it.displayName }
        return when {
            tier1.size == 1 -> ContactMatchResult.ExactSingle(tier1[0])
            tier1.size > 1 -> ContactMatchResult.Ambiguous(tier1.sortedWith(comparator).take(5))
            tier2.size == 1 -> ContactMatchResult.ExactSingle(tier2[0])
            tier2.size > 1 -> ContactMatchResult.Ambiguous(tier2.sortedWith(comparator).take(5))
            else -> ContactMatchResult.NotFound
        }
    }

    fun matchesUiLabelSafely(query: String, label: String): Boolean {
        val qWords = TurkishText.foldTrWords(query)
        val lWords = TurkishText.foldTrWords(label)
        val qCompact = TurkishText.foldTrCompact(query)
        val lCompact = TurkishText.foldTrCompact(label)
        if (qCompact.length < 2 || lCompact.isEmpty()) return false

        if (qWords == lWords || qCompact == lCompact) return true

        val qTokens = qWords.split(" ").filter { it.isNotEmpty() }
        val lTokens = lWords.split(" ").filter { it.isNotEmpty() }

        if (qCompact.length >= 3) {
            if (matchesAllTokensDistinct(qTokens, lTokens) { qt, lt -> lt == qt || (qt.length >= 3 && lt.startsWith(qt)) }) {
                return true
            }
            if (" $lWords ".contains(" $qWords ")) {
                return true
            }
            if (qCompact.length >= 5 && lWords.contains(qWords)) {
                return true
            }
        }

        if (qCompact.length >= 4 && lCompact.length >= 4) {
            if (TurkishText.similarity(qCompact, lCompact) >= 0.80) return true
            if (qTokens.size == 1 && lTokens.any { it.length >= 4 && TurkishText.similarity(qTokens[0], it) >= 0.80 }) {
                return true
            }
        }

        return false
    }
}

enum class VoiceConfirmDecision { CONFIRM, CANCEL, NONE }

sealed class CandidateVoiceResult {
    data class Selected(val candidate: ContactMatcher.ContactCandidate) : CandidateVoiceResult()
    data object Cancel : CandidateVoiceResult()
    data object None : CandidateVoiceResult()
}

object VoiceConfirmParser {

    private val CANCEL_TOKENS = setOf(
        "iptal", "hayir", "yok", "vazgec", "vazgectim", "dur",
        "gonderme", "arama", "yollama", "atma", "onaylama",
        "olmaz", "degil", "kapat"
    )

    private val CANCEL_PREFIXES = listOf(
        "iptal", "vazgec", "gonderme", "yollama", "onaylama"
    )

    private val CONFIRM_TOKENS = setOf(
        "gonder", "gondersin", "yolla", "evet", "tamam",
        "onayla", "onayliyorum", "olur", "ara", "arasin", "at", "ac"
    )

    private val ORDINAL_TOKEN_MAP = mapOf(
        "birinci" to 0, "birincisi" to 0, "ilk" to 0, "ilki" to 0, "1" to 0,
        "ikinci" to 1, "ikincisi" to 1, "2" to 1,
        "ucuncu" to 2, "ucuncusu" to 2, "3" to 2,
        "dorduncu" to 3, "dorduncusu" to 3, "4" to 3,
        "besinci" to 4, "besincisi" to 4, "5" to 4
    )

    private val NUMARA_PHRASES = listOf(
        "bir numara" to 0,
        "iki numara" to 1,
        "uc numara" to 2,
        "dort numara" to 3,
        "bes numara" to 4
    )

    private val BARE_CARDINALS = mapOf(
        "bir" to 0,
        "iki" to 1,
        "uc" to 2,
        "dort" to 3,
        "bes" to 4
    )

    fun parseConfirmDecision(spoken: String): VoiceConfirmDecision {
        val words = TurkishText.foldTrWords(spoken)
        if (words.isEmpty()) return VoiceConfirmDecision.NONE
        val tokens = words.split(" ").filter { it.isNotEmpty() }

        // Check CANCEL strictly before CONFIRM so negated or mixed phrases never trigger send/call.
        if (tokens.any { tok -> tok in CANCEL_TOKENS || CANCEL_PREFIXES.any { pref -> tok.startsWith(pref) } }) {
            return VoiceConfirmDecision.CANCEL
        }

        if (tokens.any { it in CONFIRM_TOKENS }) {
            return VoiceConfirmDecision.CONFIRM
        }

        return VoiceConfirmDecision.NONE
    }

    fun parseCandidateChoice(
        spoken: String,
        candidates: List<ContactMatcher.ContactCandidate>
    ): CandidateVoiceResult {
        if (candidates.isEmpty()) return CandidateVoiceResult.None
        if (parseConfirmDecision(spoken) == VoiceConfirmDecision.CANCEL) {
            return CandidateVoiceResult.Cancel
        }

        val words = TurkishText.foldTrWords(spoken)
        if (words.isEmpty()) return CandidateVoiceResult.None
        val spokenCompact = TurkishText.foldTrCompact(spoken)
        val tokens = words.split(" ").filter { it.isNotEmpty() }
        val spokenDigits = spoken.replace(Regex("[^0-9]"), "")

        // Explicit ordinal or "<n> numara" phrases first
        for (tok in tokens) {
            val idx = ORDINAL_TOKEN_MAP[tok]
            if (idx != null) {
                return if (idx < candidates.size) {
                    CandidateVoiceResult.Selected(candidates[idx])
                } else {
                    CandidateVoiceResult.None
                }
            }
        }
        val paddedWords = " $words "
        for ((phrase, idx) in NUMARA_PHRASES) {
            if (paddedWords.contains(" $phrase ")) {
                return if (idx < candidates.size) {
                    CandidateVoiceResult.Selected(candidates[idx])
                } else {
                    CandidateVoiceResult.None
                }
            }
        }

        // Name / surname / last-4-digit scoring; require a strictly unique winner
        var bestIdx = -1
        var bestScore = 0.0
        var secondScore = 0.0

        for (i in candidates.indices) {
            val cand = candidates[i]
            val candWords = TurkishText.foldTrWords(cand.displayName)
            val candCompact = TurkishText.foldTrCompact(cand.displayName)
            val candTokens = candWords.split(" ").filter { it.isNotEmpty() }
            val candDigits = cand.rawPhone.replace(Regex("[^0-9]"), "")

            var score = 0.0
            if (candWords == words || (spokenCompact.isNotEmpty() && candCompact == spokenCompact)) {
                score = 100.0
            } else if (spokenDigits.length >= 4 && candDigits.length >= 4 && spokenDigits.endsWith(candDigits.takeLast(4))) {
                score = 95.0
            } else {
                for (ct in candTokens) {
                    var bestTokenMatch = 0.0
                    for (st in tokens) {
                        val tokScore = when {
                            st.length >= 2 && ct == st -> 20.0
                            st.length >= 3 && ct.startsWith(st) -> 12.0
                            st.length >= 4 && ct.length >= 4 && TurkishText.similarity(st, ct) >= 0.80 -> 10.0
                            else -> 0.0
                        }
                        if (tokScore > bestTokenMatch) bestTokenMatch = tokScore
                    }
                    score += bestTokenMatch
                }
            }

            if (score > bestScore) {
                secondScore = bestScore
                bestScore = score
                bestIdx = i
            } else if (score > secondScore) {
                secondScore = score
            }
        }

        if (bestIdx >= 0 && bestScore > 0.0 && bestScore > secondScore) {
            return CandidateVoiceResult.Selected(candidates[bestIdx])
        }

        // Fallback bare cardinal only when it is the entire spoken utterance
        val bareIdx = BARE_CARDINALS[words]
        if (bareIdx != null && bareIdx < candidates.size) {
            return CandidateVoiceResult.Selected(candidates[bareIdx])
        }

        return CandidateVoiceResult.None
    }
}

