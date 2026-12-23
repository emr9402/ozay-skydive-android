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
    val x: Int = 500,
    val y: Int = 500,
    val text: String = "",
    val direction: String = "down",
    val speak: String = ""
)

object GeminiAgentClient {
    private const val PREF = "ozay_skydive_prefs"
    private const val DEFAULT_MODEL = "gemini-2.5-flash"

    private const val SYSTEM_PROMPT = """Sen Özay Skydive Android Ajanısın. Kullanıcının telefon ekranındaki öğeleri (ve varsa ekran görüntüsünü) görerek sesli komutları adım adım uygularsın.
Koordinatlar piksel cinsindendir; UI listesinde verilen merkez (x,y) değerlerini kullan.

SADECE geçerli bir JSON döndür:
{
  "action": "tap" | "type" | "swipe" | "back" | "home" | "wait" | "done",
  "x": 540,
  "y": 900,
  "text": "yazılacak metin (type için)",
  "direction": "up" | "down" | "left" | "right",
  "speak": "Kullanıcıya çok kısa Türkçe bilgi"
}

Kurallar:
- Her adımda tek bir kesin eylem yap.
- Bir metin kutusuna yazmadan önce gerekiyorsa ona tap yap, sonraki adımda type kullan.
- Banka, şifre, ödeme veya silme ekranında işlem yapma, action="done" ile kullanıcıya bırak.
- Görev bittiğinde action="done" döndür.
"""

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
                    val m = obj.optString("m", "").trim()
                    if (m.isNotEmpty()) model = m
                }
            } catch (_: Exception) {
                return false
            }
        }
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putString("api_key", key)
            .putString("model", model)
            .apply()
        return true
    }

    fun getApiKey(ctx: Context): String =
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString("api_key", "") ?: ""

    fun getModel(ctx: Context): String =
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString("model", DEFAULT_MODEL) ?: DEFAULT_MODEL

    fun requestNextAction(
        ctx: Context,
        goal: String,
        uiSummary: String,
        history: List<String>,
        screenshotBase64: String?
    ): AgentAction {
        val key = getApiKey(ctx)
        require(key.isNotEmpty()) { "API anahtarı ayarlanmamış." }
        val model = getModel(ctx)
        val endpoint = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$key"

        val parts = JSONArray().apply {
            put(
                JSONObject().put(
                    "text",
                    "Kullanıcı komutu: $goal

Önceki adımlar:
${
                        if (history.isEmpty()) "Yok" else history.takeLast(5).joinToString("
")
                    }

Ekrandaki öğeler:
$uiSummary

Bir sonraki adımı JSON olarak ver."
                )
            )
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
            .put("generationConfig", JSONObject().put("temperature", 0.1).put("responseMimeType", "application/json"))

        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 20000
            readTimeout = 30000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
        }
        conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }

        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val respText = BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
        if (code !in 200..299) {
            throw RuntimeException("Gemini API hatası ($code): ${respText.take(140)}")
        }

        val root = JSONObject(respText)
        val text = root.getJSONArray("candidates")
            .getJSONObject(0)
            .getJSONObject("content")
            .getJSONArray("parts")
            .getJSONObject(0)
            .getString("text")
            .trim()

        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        val json = JSONObject(if (start >= 0 && end > start) text.substring(start, end + 1) else text)

        return AgentAction(
            action = json.optString("action", "done").lowercase(),
            x = json.optInt("x", 500),
            y = json.optInt("y", 900),
            text = json.optString("text", ""),
            direction = json.optString("direction", "down").lowercase(),
            speak = json.optString("speak", "")
        )
    }
}
