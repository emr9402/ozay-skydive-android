package com.emr9402.ozayskydive

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

data class AgentAction(
    val action: String,
    val x: Int = 540,
    val y: Int = 960,
    val text: String = "",
    val app: String = "",
    val url: String = "",
    val direction: String = "up",
    val submit: Boolean = false,
    val needVision: Boolean = false,
    val speak: String = ""
)

object GeminiAgentClient {
    private const val PREF = "ozay_skydive_prefs"
    private const val DEFAULT_MODEL = "gemini-3.5-flash-lite"
    private val LEGACY_MODEL_REGEX = Regex("^gemini-(1\\.5|2\\.0|2\\.5)-", RegexOption.IGNORE_CASE)

    private const val SYSTEM_PROMPT =
        "Sen Özay Skydive v2 Android Ekran Ajanısın. Kullanıcının sesli veya yazılı komutunu en az adımda, en hızlı ve kesin biçimde uygularsın. " +
        "Sana ekran çözünürlüğü, aktif uygulama paketi, ekrandaki etkileşimli öğelerin [x,y|özellikler] listesi ve gerekirse ekran görüntüsü verilir. " +
        "SADECE geçerli bir JSON nesnesi döndür. Şema: " +
        "{\"action\":\"open_app\"|\"open_url\"|\"tap\"|\"tap_and_type\"|\"type\"|\"long_press\"|\"swipe\"|\"press_enter\"|\"back\"|\"home\"|\"recents\"|\"notifications\"|\"wait\"|\"need_vision\"|\"done\"," +
        "\"x\":540,\"y\":960,\"text\":\"\",\"app\":\"\",\"url\":\"\",\"direction\":\"up\"|\"down\"|\"left\"|\"right\",\"submit\":false,\"speak\":\"Çok kısa Türkçe bilgi\"}. " +
        "Kritik kurallar: " +
        "1) Kullanıcı bir uygulama açmak istiyorsa ana ekranda ikon arama; DOĞRUDAN action='open_app' ve app='whatsapp'|'instagram'|'youtube'|'spotify'|'chrome'|'ayarlar'|'haritalar'|'kamera'|'galeri' vb. kullan. " +
        "2) Arama çubuğuna veya mesaj kutusuna tıklayıp yazacaksan iki adım harcama; TEK adımda action='tap_and_type', x, y, text ve göndermek/aramak gerekiyorsa submit=true kullan. " +
        "3) Koordinatlar piksel cinsindendir; UI listesindeki tam [x,y] merkezlerini kullan. " +
        "4) Listede aradığın öğe yoksa aşağı kaydırmak için swipe(direction='up') kullan; ekrandaki öğeler yetersizse veya görsel karar gerekiyorsa action='need_vision' döndür. " +
        "5) Aynı koordinata üst üste basıp sonuç alamadıysan farklı bir öğe veya yol dene. " +
        "6) Banka, şifre, ödeme veya kalıcı silme ekranında işlem yapma, action='done' ile kullanıcıya bırak. " +
        "7) Kullanıcı konuşurken kendini düzeltirse (ahh, pardon, yok, hayır, dur, vazgeçtim, değil) önceki kısmı yok say ve SADECE son söylediği düzeltilmiş komutu uygula. " +
        "8) Görev tamamlandığında hemen action='done' döndür ve speak alanına 3-7 kelimelik net Türkçe sonuç yaz."

    fun sanitizeModel(raw: String?): String {
        val m = raw?.trim().orEmpty()
        if (m.isEmpty() || LEGACY_MODEL_REGEX.containsMatchIn(m)) return DEFAULT_MODEL
        return m
    }

    fun saveKeyOrInvite(ctx: Context, raw: String): Boolean {
        val v = raw.trim()
        if (v.isEmpty()) return false
        var key = v
        var model = DEFAULT_MODEL
        if (v.uppercase().startsWith("OZAY-")) {
            try {
                val decoded = String(Base64.decode(v.substring(5).trim(), Base64.DEFAULT), Charsets.UTF_8)
                val obj = JSONObject(decoded)
                val k = obj.optString("k", "").trim()
                if (k.isNotEmpty()) {
                    key = k
                    model = sanitizeModel(obj.optString("m", ""))
                }
            } catch (_: Exception) {
                return false
            }
        }
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putString("api_key", key)
            .putString("model", sanitizeModel(model))
            .apply()
        return true
    }

    fun getApiKey(ctx: Context): String =
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString("api_key", "") ?: ""

    fun getModel(ctx: Context): String =
        sanitizeModel(ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString("model", DEFAULT_MODEL))

    fun isAlwaysVision(ctx: Context): Boolean =
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getBoolean("always_vision", false)

    fun setAlwaysVision(ctx: Context, enabled: Boolean) {
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putBoolean("always_vision", enabled)
            .apply()
    }

    fun isTtsEnabled(ctx: Context): Boolean =
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getBoolean("tts_enabled", true)

    fun setTtsEnabled(ctx: Context, enabled: Boolean) {
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putBoolean("tts_enabled", enabled)
            .apply()
    }

    fun requestNextAction(
        ctx: Context,
        goal: String,
        screenInfo: String,
        uiSummary: String,
        history: List<String>,
        screenshotBase64: String?
    ): AgentAction {
        val key = getApiKey(ctx)
        require(key.isNotEmpty()) { "API anahtarı bulunamadı. Özay hesabına giriş yap." }
        val model = getModel(ctx)
        val endpoint = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$key"

        val histText = if (history.isEmpty()) "Yok" else history.takeLast(6).joinToString(" -> ")
        val prompt = buildString {
            append("Komut: ").append(goal)
            append(" | Ekran: ").append(screenInfo)
            append(" | Önceki adımlar: ").append(histText)
            append(" | Öğeler: ").append(uiSummary)
            append(" | Bir sonraki adımı JSON olarak ver.")
        }

        val parts = JSONArray().apply {
            put(JSONObject().put("text", prompt))
            if (!screenshotBase64.isNullOrEmpty()) {
                put(
                    JSONObject().put(
                        "inline_data",
                        JSONObject()
                            .put("mime_type", "image/jpeg")
                            .put("data", screenshotBase64)
                    )
                )
            }
        }

        val body = JSONObject()
            .put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", SYSTEM_PROMPT))))
            .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
            .put(
                "generationConfig",
                JSONObject()
                    .put("temperature", 0.15)
                    .put("maxOutputTokens", 240)
                    .put("responseMimeType", "application/json")
            )

        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Connection", "Keep-Alive")
            connectTimeout = 8000
            readTimeout = 20000
            doOutput = true
        }
        conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }

        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val respText = BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
        if (code == 429) throw RuntimeException("Kota sınırına ulaşıldı (429).")
        if (code !in 200..299) throw RuntimeException("API $code: ${respText.take(120)}")

        val respJson = JSONObject(respText)
        val raw = respJson
            .optJSONArray("candidates")?.optJSONObject(0)
            ?.optJSONObject("content")?.optJSONArray("parts")
            ?.optJSONObject(0)?.optString("text", "").orEmpty()

        val cleaned = raw.trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()

        val start = cleaned.indexOf('{')
        val end = cleaned.lastIndexOf('}')
        if (start < 0 || end <= start) {
            return AgentAction(action = "done", speak = cleaned.take(80).ifBlank { "İşlem tamamlandı." })
        }

        val obj = JSONObject(cleaned.substring(start, end + 1))
        val actName = obj.optString("action", "done").lowercase().trim()
        return AgentAction(
            action = actName,
            x = obj.optInt("x", 540),
            y = obj.optInt("y", 960),
            text = obj.optString("text", ""),
            app = obj.optString("app", ""),
            url = obj.optString("url", ""),
            direction = obj.optString("direction", "up"),
            submit = obj.optBoolean("submit", false),
            needVision = actName == "need_vision" || obj.optBoolean("need_vision", false),
            speak = obj.optString("speak", "")
        )
    }
}
