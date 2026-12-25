package com.emr9402.ozayskydive

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

data class WebSearchResult(
    val title: String,
    val snippet: String
)

object OzayWebSearch {
    const val MAX_RESULTS = 5
    private const val CONNECT_TIMEOUT_MS = 6000
    private const val READ_TIMEOUT_MS = 8000
    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

    internal var duckDuckGoBaseUrl: String = "https://html.duckduckgo.com/html/"
    internal var wikipediaBaseUrl: String = "https://tr.wikipedia.org/w/api.php"

    private val DDG_ANCHOR_REGEX = Regex(
        """<a\b([^>]*\bclass\s*=\s*["'][^"']*\bresult__a\b[^"']*["'][^>]*)>([\s\S]*?)</a>""",
        RegexOption.IGNORE_CASE
    )
    private val DDG_SNIPPET_REGEX = Regex(
        """<(?:a|div|span)\b[^>]*\bclass\s*=\s*["'][^"']*\bresult__snippet\b[^"']*["'][^>]*>([\s\S]*?)</(?:a|div|span)>""",
        RegexOption.IGNORE_CASE
    )
    private val DDG_AD_MARKER_REGEX = Regex(
        """\bresult--ad\b|duckduckgo\.com/y\.js""",
        RegexOption.IGNORE_CASE
    )
    private val BLOCK_TAG_REGEX = Regex(
        """</?(?:br|p|div|li|tr|td|th|h[1-6])\b[^>]*>""",
        RegexOption.IGNORE_CASE
    )
    private val HTML_TAG_REGEX = Regex("""<[^>]+>""")
    private val SCRIPT_OR_STYLE_REGEX = Regex("""<(script|style)\b[^>]*>[\s\S]*?</\1>""", RegexOption.IGNORE_CASE)
    private val WHITESPACE_REGEX = Regex("""\s+""")
    private val NUMERIC_ENTITY_REGEX = Regex("""&#(x?[0-9a-fA-F]+);""")

    fun searchJson(query: String, maxResults: Int = MAX_RESULTS): String {
        val cleanedQuery = query.trim()
        val limit = maxResults.coerceIn(1, 10)
        if (cleanedQuery.isEmpty()) {
            return formatResultsJson(emptyList())
        }

        val combined = ArrayList<WebSearchResult>(limit)
        val seenTitles = HashSet<String>()

        fun addUnique(items: List<WebSearchResult>) {
            for (item in items) {
                if (combined.size >= limit) break
                val title = item.title.trim()
                if (title.isEmpty()) continue
                val key = title.lowercase(Locale("tr", "TR"))
                if (seenTitles.add(key)) {
                    combined.add(WebSearchResult(title = title, snippet = item.snippet.trim()))
                }
            }
        }

        // 1) Primary: DuckDuckGo HTML search
        val ddgHtml = runCatching {
            val encoded = URLEncoder.encode(cleanedQuery, "UTF-8")
            httpGet("${duckDuckGoBaseUrl}?q=$encoded")
        }.getOrNull()
        if (!ddgHtml.isNullOrBlank()) {
            addUnique(parseDuckDuckGoHtml(ddgHtml, limit))
        }

        // 2) Fallback / top-up: Turkish Wikipedia search API
        if (combined.size < limit) {
            val wikiJson = runCatching {
                val encoded = URLEncoder.encode(cleanedQuery, "UTF-8")
                httpGet(
                    "${wikipediaBaseUrl}?action=query&list=search&srsearch=$encoded&utf8=1&format=json&srlimit=$limit"
                )
            }.getOrNull()
            if (!wikiJson.isNullOrBlank()) {
                addUnique(parseWikipediaJson(wikiJson, limit - combined.size))
            }
        }

        return formatResultsJson(combined)
    }

    internal fun parseDuckDuckGoHtml(html: String, maxResults: Int = MAX_RESULTS): List<WebSearchResult> {
        if (html.isBlank() || maxResults <= 0) return emptyList()
        val results = ArrayList<WebSearchResult>()
        val anchors = DDG_ANCHOR_REGEX.findAll(html).toList()
        for (idx in anchors.indices) {
            if (results.size >= maxResults) break
            val match = anchors[idx]
            val attrs = match.groupValues[1]
            val rawTitle = match.groupValues[2]

            // Skip DuckDuckGo ad entries without leaking a previous ad's class into the next organic result
            val prevAnchorEnd = if (idx > 0) anchors[idx - 1].range.last + 1 else 0
            val contextStart = (match.range.first - 320).coerceAtLeast(prevAnchorEnd)
            val contextPrefix = html.substring(contextStart, match.range.first)
            if (DDG_AD_MARKER_REGEX.containsMatchIn(attrs) ||
                contextPrefix.contains("result--ad", ignoreCase = true)
            ) {
                continue
            }

            val title = cleanHtmlText(rawTitle)
            if (title.isEmpty()) continue

            val segmentStart = match.range.last + 1
            val segmentEnd = if (idx + 1 < anchors.size) {
                anchors[idx + 1].range.first
            } else {
                (segmentStart + 2500).coerceAtMost(html.length)
            }
            val segment = if (segmentEnd > segmentStart) html.substring(segmentStart, segmentEnd) else ""
            val snippetMatch = DDG_SNIPPET_REGEX.find(segment)
            val snippet = snippetMatch?.let { cleanHtmlText(it.groupValues[1]) }.orEmpty()

            results.add(WebSearchResult(title = title, snippet = snippet))
        }
        return results
    }

    internal fun parseWikipediaJson(rawJson: String, maxResults: Int = MAX_RESULTS): List<WebSearchResult> {
        if (rawJson.isBlank() || maxResults <= 0) return emptyList()
        return try {
            val root = JSONObject(rawJson)
            val arr = root.optJSONObject("query")?.optJSONArray("search") ?: return emptyList()
            val results = ArrayList<WebSearchResult>()
            for (i in 0 until arr.length()) {
                if (results.size >= maxResults) break
                val item = arr.optJSONObject(i) ?: continue
                val title = cleanHtmlText(item.optString("title", ""))
                if (title.isEmpty()) continue
                val snippet = cleanHtmlText(item.optString("snippet", ""))
                results.add(WebSearchResult(title = title, snippet = snippet))
            }
            results
        } catch (_: Exception) {
            emptyList()
        }
    }

    internal fun formatResultsJson(results: List<WebSearchResult>): String {
        val arr = JSONArray()
        for (item in results) {
            arr.put(
                JSONObject()
                    .put("title", item.title)
                    .put("snippet", item.snippet)
            )
        }
        return JSONObject().put("results", arr).toString()
    }

    internal fun cleanHtmlText(raw: String): String {
        if (raw.isEmpty()) return ""
        val withoutScripts = SCRIPT_OR_STYLE_REGEX.replace(raw, " ")
        val withBlockSpaces = BLOCK_TAG_REGEX.replace(withoutScripts, " ")
        val withoutTags = HTML_TAG_REGEX.replace(withBlockSpaces, "")
        val decoded = decodeHtmlEntities(withoutTags)
        return WHITESPACE_REGEX.replace(decoded, " ").trim()
    }

    private fun decodeHtmlEntities(input: String): String {
        if (!input.contains('&')) return input
        var s = input
            .replace("&nbsp;", " ")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
            .replace("&#39;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&hellip;", "…")
            .replace("&ndash;", "–")
            .replace("&mdash;", "—")
            .replace("&amp;", "&")
        s = NUMERIC_ENTITY_REGEX.replace(s) { m ->
            val token = m.groupValues[1]
            val codePoint = if (token.startsWith("x", ignoreCase = true)) {
                token.substring(1).toIntOrNull(16)
            } else {
                token.toIntOrNull(10)
            }
            if (codePoint != null && codePoint in 1..0x10FFFF) {
                String(Character.toChars(codePoint))
            } else {
                m.value
            }
        }
        return s
    }

    private fun httpGet(urlStr: String): String? {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            instanceFollowRedirects = true
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "text/html,application/json;q=0.9,*/*;q=0.8")
            setRequestProperty("Accept-Language", "tr-TR,tr;q=0.9,en;q=0.8")
        }
        return try {
            val code = conn.responseCode
            if (code !in 200..299) return null
            BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }
}
