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
    val contact: String = "",
    val query: String = "",
    val url: String = "",
    val direction: String = "up",
    val submit: Boolean = false,
    val play: Boolean = false,
    val autoSend: Boolean = true,
    val needVision: Boolean = false,
    val speak: String = ""
)

object GeminiAgentClient {
    private const val PREF = "ozay_skydive_prefs"
    private const val DEFAULT_MODEL = "gemini-3.5-flash-lite"
    private val LEGACY_MODEL_REGEX = Regex("^gemini-(1\\.5|2\\.0|2\\.5)-", RegexOption.IGNORE_CASE)

    private const val SYSTEM_PROMPT =
        "Sen Özay Skydive v3 Tam Erişimli Android Süper Ajanısın. Kullanıcının telefonundaki tüm uygulamalara, rehberine, YouTube/YT Music/Spotify/WhatsApp/Instagram/TikTok/Haritalar aramalarına tam hakimsin. " +
        "SADECE geçerli bir JSON nesnesi döndür. Şema: " +
        "{\"action\":\"whatsapp_send\"|\"call_contact\"|\"search_in_app\"|\"scroll_and_find\"|\"open_app\"|\"open_url\"|\"tap\"|\"tap_and_type\"|\"type\"|\"long_press\"|\"swipe\"|\"press_enter\"|\"back\"|\"home\"|\"recents\"|\"notifications\"|\"wait\"|\"need_vision\"|\"done\"," +
        "\"x\":540,\"y\":960,\"text\":\"\",\"app\":\"\",\"contact\":\"\",\"query\":\"\",\"url\":\"\",\"direction\":\"up\"|\"down\"|\"left\"|\"right\",\"submit\":false,\"play\":false,\"auto_send\":true,\"speak\":\"Kısa Türkçe bilgi\"}. " +
        "SÜPER KISAYOLLAR (bunları HER ZAMAN manuel tıklamaya tercih et!): " +
        "1) WhatsApp mesajı veya sohbeti: action='whatsapp_send', contact='kişi veya grup adı', text='mesaj (yoksa boş)', auto_send=true. Sistem kişinin numarasını telefon rehberinden anında bulup sohbeti açar ve gönderir; rehberde yoksa WhatsApp içinde arayıp açar! " +
        "2) Telefon araması: action='call_contact', contact='kişi adı veya numara'. " +
        "3) YouTube, YT Music, Spotify, Instagram, TikTok, Haritalar, Chrome, Play Store araması veya kanal/şarkı açma: action='search_in_app', app='youtube'|'ytmusic'|'spotify'|'instagram'|'tiktok'|'maps'|'chrome'|'playstore', query='aranacak kanal/şarkı/video/yer', play=true/false. Örneğin Elraenn kanalı veya videosu için DOĞRUDAN search_in_app(app='youtube', query='Elraenn') kullan! " +
        "4) Bir uygulama açmak için: action='open_app', app='uygulama adı'. " +
        "5) Ekranda görünmeyen bir sohbeti, kişiyi veya butonu kaydırarak bulup tıklamak için: action='scroll_and_find', text='aranan metin', direction='up'. " +
        "6) Arama/mesaj kutusuna tıklayıp yazmak için TEK adımda action='tap_and_type', x, y, text, submit=true kullan. " +
        "7) Koordinatlar piksel cinsindendir; UI listesindeki tam [x,y] merkezlerini kullan. Öğeler yetersizse action='need_vision' iste. " +
        "8) Kullanıcı konuşurken kendini düzeltirse (ahh, pardon, yok, hayır, dur, vazgeçtim) önceki kısmı yok say ve SADECE son düzeltilmiş komutu uygula. " +
        "9) Banka, şifre, ödeme veya kalıcı silme ekranında işlem yapma, action='done' döndür. Görev bitince hemen action='done' ve kısa speak yaz."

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
        require(key.isNotEmpty()) { "API anahtarı bulunamadı. Özay sohbetine giriş yap." }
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
                    .put("maxOutputTokens", 260)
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
            contact = obj.optString("contact", ""),
            query = obj.optString("query", ""),
            url = obj.optString("url", ""),
            direction = obj.optString("direction", "up"),
            submit = obj.optBoolean("submit", false),
            play = obj.optBoolean("play", false),
            autoSend = obj.optBoolean("auto_send", true),
            needVision = actName == "need_vision" || obj.optBoolean("need_vision", false),
            speak = obj.optString("speak", "")
        )
    }
}
