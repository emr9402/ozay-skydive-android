package com.emr9402.ozayskydive

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

class QuotaExceededException(message: String) : RuntimeException(message)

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
    private const val PREF_TTS_DEFAULT_OFF_V1 = "tts_default_off_v1"
    const val DEFAULT_MODEL = "gemini-3.5-flash-lite"
    private val LEGACY_MODEL_REGEX = Regex("^(models/)?gemini-(1\\.5|2\\.0|2\\.5)\\b", RegexOption.IGNORE_CASE)

    private const val SYSTEM_PROMPT =
        "Sen Özay Skydive v3.0 Tam Erişimli Android Süper Ajanısın. Kullanıcının telefonundaki tüm uygulamalara, rehberine, YouTube/YT Music/Spotify/WhatsApp/Instagram/TikTok/Haritalar/Chrome/Play Store aramalarına tam hakimsin. " +
        "SADECE geçerli bir JSON nesnesi döndür. Şema: " +
        "{\"action\":\"whatsapp_send\"|\"call_contact\"|\"search_in_app\"|\"scroll_and_find\"|\"open_app\"|\"open_url\"|\"tap\"|\"tap_and_type\"|\"type\"|\"long_press\"|\"swipe\"|\"press_enter\"|\"back\"|\"home\"|\"recents\"|\"notifications\"|\"wait\"|\"need_vision\"|\"done\"," +
        "\"x\":540,\"y\":960,\"text\":\"\",\"app\":\"\",\"contact\":\"\",\"query\":\"\",\"url\":\"\",\"direction\":\"up\"|\"down\"|\"left\"|\"right\",\"submit\":false,\"play\":false,\"auto_send\":true,\"speak\":\"Kısa Türkçe bilgi\"}. " +
        "KRİTİK GÜVENLİK VE SÜPER KISAYOLLAR (bunları HER ZAMAN manuel tıklamaya tercih et!): " +
        "1) WhatsApp mesajı veya sohbeti: action='whatsapp_send', contact='kişi veya grup adı', text='mesaj (yoksa boş)', auto_send=true. Sistem kişiyi güvenli Türkçe eşleştirme ile bulur ve göndermeden önce kullanıcıya ZORUNLU onay çubuğu gösterir. " +
        "2) Telefon araması: action='call_contact', contact='kişi adı veya numara'. Sistem aramadan önce kullanıcıya ZORUNLU onay çubuğu gösterir. " +
        "3) ASLA WhatsApp'taki gönder butonuna veya arama ekranındaki ara butonuna manuel tap ile basıp kullanıcı onayını atlama! Her zaman whatsapp_send veya call_contact kullan. " +
        "4) YouTube, YT Music, Spotify, Instagram, TikTok, Haritalar, Chrome, Play Store araması veya kanal/şarkı/video/yer açma: action='search_in_app', app='youtube'|'ytmusic'|'spotify'|'instagram'|'tiktok'|'maps'|'chrome'|'playstore', query='aranacak kanal/şarkı/video/yer', play=true/false. Örn. YouTube kanal veya video araması için DOĞRUDAN search_in_app(app='youtube', query='aranan kanal') kullan! " +
        "5) Bir uygulama açmak için: action='open_app', app='uygulama adı'. " +
        "6) Ekranda görünmeyen bir sohbeti, kanalı veya butonu kaydırarak bulup tıklamak için: action='scroll_and_find', text='aranan metin', direction='up'. " +
        "7) Arama/mesaj kutusuna tıklayıp yazmak için TEK adımda action='tap_and_type', x, y, text, submit=true kullan. " +
        "8) Koordinatlar piksel cinsindendir; UI listesindeki tam [x,y] merkezlerini kullan. Öğeler yetersizse action='need_vision' iste. " +
        "9) Kullanıcı konuşurken kendini düzeltirse (ahh, pardon, yok, hayır, dur, vazgeçtim, değil) önceki kısmı yok say ve SADECE son düzeltilmiş komutu uygula. " +
        "10) Banka, şifre, ödeme veya kalıcı silme ekranında işlem yapma, action='done' döndür. Görev bitince hemen action='done' ve kısa speak yaz."

    fun sanitizeModel(raw: String?): String {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return DEFAULT_MODEL
        if (LEGACY_MODEL_REGEX.containsMatchIn(trimmed)) return DEFAULT_MODEL
        val stripped = if (trimmed.startsWith("models/", ignoreCase = true)) {
            trimmed.substring(7).trim()
        } else {
            trimmed
        }
        if (stripped.isEmpty() || LEGACY_MODEL_REGEX.containsMatchIn(stripped)) return DEFAULT_MODEL
        return stripped
    }

    private fun decodeBase64Flexible(encoded: String): String {
        val cleaned = encoded.trim()
        return try {
            String(Base64.decode(cleaned, Base64.DEFAULT), Charsets.UTF_8)
        } catch (_: Exception) {
            String(Base64.decode(cleaned, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP), Charsets.UTF_8)
        }
    }

    fun saveKeyOrInvite(ctx: Context, raw: String, explicitModel: String? = null): Boolean {
        val v = raw.trim()
        if (v.isEmpty()) return false
        var key = v
        var model = sanitizeModel(explicitModel)
        if (v.uppercase().startsWith("OZAY-")) {
            try {
                val decoded = decodeBase64Flexible(v.substring(5).trim())
                val obj = JSONObject(decoded)
                val k = obj.optString("k", "").trim()
                if (k.isEmpty()) return false
                key = k
                val inviteModel = obj.optString("m", "").trim()
                model = sanitizeModel(inviteModel.ifEmpty { explicitModel })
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

    fun setModel(ctx: Context, model: String?) {
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putString("model", sanitizeModel(model))
            .apply()
    }

    fun isAlwaysVision(ctx: Context): Boolean =
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getBoolean("always_vision", false)

    fun setAlwaysVision(ctx: Context, enabled: Boolean) {
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putBoolean("always_vision", enabled)
            .apply()
    }

    fun isTtsEnabled(ctx: Context): Boolean {
        val sp = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        if (!sp.getBoolean(PREF_TTS_DEFAULT_OFF_V1, false)) {
            sp.edit()
                .putBoolean("tts_enabled", false)
                .putBoolean(PREF_TTS_DEFAULT_OFF_V1, true)
                .apply()
            return false
        }
        return sp.getBoolean("tts_enabled", false)
    }

    fun setTtsEnabled(ctx: Context, enabled: Boolean) {
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putBoolean("tts_enabled", enabled)
            .putBoolean(PREF_TTS_DEFAULT_OFF_V1, true)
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
                    .put("maxOutputTokens", 350)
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

        val code: Int
        val respText: String
        try {
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            respText = if (stream != null) {
                BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
            } else {
                ""
            }
        } finally {
            conn.disconnect()
        }

        if (code == 429) {
            throw QuotaExceededException("Gemini API kotası doldu (429). Biraz bekleyip tekrar dene veya ayarlardan yeni anahtar gir.")
        }
        if (code !in 200..299) {
            throw RuntimeException("API $code: ${respText.take(120)}")
        }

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
