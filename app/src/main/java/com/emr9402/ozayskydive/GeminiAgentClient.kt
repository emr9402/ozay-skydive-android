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

object GeminiAgentClient {
    private const val PREF = "ozay_skydive_prefs"
    private const val PREF_TTS_DEFAULT_OFF_V1 = "tts_default_off_v1"
    const val DEFAULT_MODEL = "gemini-3.5-flash-lite"
    private val LEGACY_MODEL_REGEX = Regex("^(models/)?gemini-(1\\.5|2\\.0|2\\.5)\\b", RegexOption.IGNORE_CASE)

    private const val SYSTEM_PROMPT =
        "Sen Özay Skydive Android Görsel Ajanısın (Observe -> Act -> Re-Observe döngüsü). " +
        "Her adımda sana CANLI ekran görüntüsü (Set-of-Mark etiketleriyle) ve güncel UI düğüm listesi verilir. " +
        "Ekran görüntüsündeki tıklanabilir/yazılabilir öğelerin köşesinde [1], [2], [3]... etiketleri vardır ve aynı ID'ler 'Öğeler' listesinde [id] (x,y|özellik) metin biçimindedir. " +
        "SADECE tek bir geçerli JSON nesnesi döndür. Şema:\n" +
        "{\"action\":\"...\",\"id\":-1,\"x\":500,\"y\":500,\"x1\":-1,\"y1\":-1,\"x2\":-1,\"y2\":-1," +
        "\"text\":\"\",\"app\":\"\",\"contact\":\"\",\"query\":\"\",\"url\":\"\",\"direction\":\"up\"|\"down\"|\"left\"|\"right\"," +
        "\"submit\":false,\"play\":false,\"auto_send\":true,\"stream\":\"media\"|\"ring\"|\"alarm\"|\"notification\"," +
        "\"mode\":\"up\"|\"down\"|\"mute\"|\"unmute\"|\"set\",\"level\":-1," +
        "\"state\":\"on\"|\"off\"|\"toggle\",\"command\":\"play_pause\"|\"next\"|\"previous\"|\"play\"|\"pause\"|\"stop\"," +
        "\"setting\":\"wifi\"|\"bluetooth\"|\"display\"|\"sound\"|\"battery\"|\"apps\"|\"location\"|\"internet_panel\"|\"volume_panel\"|\"airplane\"|\"nfc\"|\"dnd\"|\"accessibility\"," +
        "\"hour\":-1,\"minute\":0,\"seconds\":-1,\"label\":\"\",\"duration_ms\":1000,\"question\":\"\"," +
        "\"confirm_required\":false,\"confirm_text\":\"\",\"speak\":\"Kısa Türkçe durum\"}\n" +
        "TAM AKSİYON SETİ:\n" +
        "• Ekran & Hareket:\n" +
        "  - tap_id (id) — ÖNCELİKLİ: Etiketli [1..N] düğmeye milimetrik tıklar.\n" +
        "  - tap_xy (x,y) — Etiketsiz ikon, görsel, WebView, özel buton için 0..1000 normalize koordinatla tıklar.\n" +
        "  - long_press_id (id) / long_press_xy (x,y) — Uzun basma.\n" +
        "  - double_tap_xy (x,y) — Çift dokunma (0..1000).\n" +
        "  - tap_and_type (id veya x,y, text, submit) — Kutuya tıklayıp yazar (submit=true ise Enter/Ara gönderir).\n" +
        "  - type_text (text, submit) — Odaklı giriş kutusuna yazar.\n" +
        "  - clear_text (isteğe bağlı id) — Giriş kutusunu temizler.\n" +
        "  - press_enter — Klavye Enter/Ara tuşuna basar.\n" +
        "  - swipe (direction='up'|'down'|'left'|'right' veya normalize x1,y1,x2,y2).\n" +
        "  - scroll_and_find (text, direction) — Ekranda görünmeyen öğeyi kaydırıp bulur ve tıklar.\n" +
        "  - wait (duration_ms) — Sayfa/animasyon yüklenmesi için bekler.\n" +
        "• Sistem Navigasyonu: back, home, recents, notifications, quick_settings (Wi-Fi/Bluetooth/Mobil Veri/Uçak/Rahatsız Etme paneli), lock_screen, save_screenshot (galeriye kaydeder).\n" +
        "• Donanım & Medya: set_volume (stream, mode, level 0..100), toggle_flashlight (state='on'|'off'|'toggle'), media_control (command), open_settings (setting).\n" +
        "• Uygulama & Günlük İşler: open_app (app), open_url (url), search_in_app (app='youtube'|'ytmusic'|'spotify'|'instagram'|'tiktok'|'maps'|'chrome'|'playstore', query, play), set_alarm (hour 0..23, minute 0..59, label), set_timer (seconds, label), whatsapp_send (contact, text, auto_send), sms_send (contact, text, auto_send), call_contact (contact).\n" +
        "• Akış: ask_user (question — bilgi eksik veya belirsizse kullanıcıya sor), done (speak — görev tamamlandı).\n" +
        "KURALLAR & GÜVENLİK:\n" +
        "1) Etiketi olan öğelerde her zaman tap_id kullan; yalnızca UI ağacında yoksa ekran görüntüsüne bakıp 0..1000 tap_xy kullan.\n" +
        "2) WhatsApp/SMS/arama için HER ZAMAN whatsapp_send, sms_send veya call_contact kullan (sistem zorunlu onay çubuğu gösterir). Manuel gönder/ara butonuna tıklayarak onayı atlama.\n" +
        "3) Silme, satın alma, ödeme, para transferi veya hassas onay butonlarına basmadan önce 'confirm_required': true ve açıklayıcı 'confirm_text' ekle.\n" +
        "4) Önceki adımlarda 'ekran değişmedi' uyarısı varsa AYNI aksiyonu tekrarlama; kaydır, geri git veya farklı ID/koordinat dene.\n" +
        "5) Hedef ekranda yoksa kaydırarak (swipe/scroll_and_find) aramaya devam et (en fazla 18 adım).\n" +
        "6) Kullanıcı kendini düzeltirse (ahh, pardon, yok, hayır, dur, vazgeçtim, değil) sadece son düzeltilmiş komutu uygula.\n" +
        "7) Kısa ve net Türkçe 'speak' yaz (ör. 'Ayarlar açılıyor...'). Görev tamamlanır tamamlanmaz 'done' döndür."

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
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getBoolean("always_vision", true)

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
        step: Int,
        maxSteps: Int,
        screenInfo: String,
        uiSummary: String,
        history: List<String>,
        screenshotBase64: String?,
        loopWarning: String? = null,
        secureScreenWarning: String? = null
    ): AgentAction {
        val key = getApiKey(ctx)
        require(key.isNotEmpty()) { "API anahtarı bulunamadı. Özay sohbetine giriş yap." }
        val model = getModel(ctx)
        val endpoint = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$key"

        val histText = if (history.isEmpty()) "Yok" else history.takeLast(10).joinToString(" | ")
        val prompt = buildString {
            append("Komut: ").append(goal)
            append("\nAdım: ").append(step).append("/").append(maxSteps)
            append("\nEkran: ").append(screenInfo)
            if (!secureScreenWarning.isNullOrBlank()) {
                append("\nGüvenli Ekran Uyarısı: ").append(secureScreenWarning)
            }
            if (!loopWarning.isNullOrBlank()) {
                append("\n").append(loopWarning)
            }
            append("\nÖnceki adımlar: ").append(histText)
            append("\nÖğeler:\n").append(uiSummary)
            append("\nBir sonraki adımı JSON nesnesi olarak ver.")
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
                    .put("maxOutputTokens", 450)
                    .put("responseMimeType", "application/json")
            )

        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Connection", "Keep-Alive")
            connectTimeout = 8000
            readTimeout = 25000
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

        return AgentActionParser.parse(raw)
    }
}
