package com.jarvis.assistant

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Dimaag: key "sk-ant-" se shuru ho to Claude, warna Google Gemini (free tier).
 */
object Brain {
    const val CLAUDE_MODEL = "claude-haiku-5-5"
    // Pehla model na chale to agla try hota hai
    private val GEMINI_MODELS = listOf("gemini-3.8-flash", "gemini-3.7-flash", "gemini-2.5-flash")

    class Result(val action: String, val args: JSONObject, val reply: String)

    private class Http(val code: Int, val body: String)

    private val history = mutableListOf<Pair<String, String>>()

    private const val SYSTEM = """तुम "सिरी" हो, एक दोस्ताना हिंदी voice assistant जो Android फ़ोन पर चलता है।
यूज़र हिंदी, अंग्रेज़ी या हिंग्लिश में बोलेगा। उसकी बात समझकर नीचे दिए actions में से सही एक चुनो।

तुम्हारा जवाब सिर्फ़ एक JSON होना चाहिए, और कुछ नहीं (कोई markdown नहीं):
{"action": "...", "args": {...}, "reply": "..."}

"reply" हमेशा देवनागरी हिंदी में, छोटा और दोस्ताना (1-3 वाक्य), क्योंकि उसे बोलकर सुनाया जाएगा।
emoji या markdown मत लिखो।

Actions और उनके args:
- open_app: {"app": "ऐप का नाम English अक्षरों में, जैसा फ़ोन में दिखता है (WhatsApp, YouTube, Camera, Chrome, Instagram, PhonePe, Settings ...)"}
- call: {"name": "contact का नाम English अक्षरों में", "name_hi": "नाम जैसा यूज़र ने बोला", "number": "अगर सीधा नंबर बोला"}
- sms: {"name": "...", "name_hi": "...", "number": "...", "message": "..."}
- whatsapp: {"name": "...", "name_hi": "...", "number": "...", "message": "..."}
- alarm: {"hour": 0-23, "minute": 0-59, "label": "..."}
- timer: {"seconds": संख्या}
- torch: {"state": "on|off"}
- volume: {"percent": 0-100}
- media: {"command": "play_pause|next|previous|pause|play"}
- settings: {"page": "main|wifi|bluetooth|battery"}
- youtube: {"query": "क्या चलाना या खोजना है"}
- google: {"query": "..."}
- navigate: {"place": "जगह का नाम"}
- battery: {}
- time: {}
- date: {}
- chat: {}  (सामान्य सवाल, बातचीत, जानकारी, चुटकुला - जवाब "reply" में दो)
- stop: {}  (यूज़र कहे बंद हो जाओ / बाय)

नियम:
- अगर कमांड अधूरी है (जैसे संदेश बताया ही नहीं), तो action "chat" रखो और reply में सवाल पूछ लो, और reply "?" पर खत्म करो।
- चैट के जवाब छोटे रखो।
- समय या तारीख बताने वाले वाक्य खुद मत बनाओ, action "time" या "date" दो।"""

    @Synchronized
    fun ask(apiKey: String, text: String): Result {
        history.add("user" to text)
        while (history.size > 7) history.removeAt(0)
        while (history.isNotEmpty() && history[0].first != "user") history.removeAt(0)

        try {
            val now = SimpleDateFormat("EEEE dd MMMM yyyy, HH:mm", Locale.ENGLISH).format(Date())
            val system = SYSTEM + "\nअभी का समय: " + now
            val raw = if (apiKey.startsWith("sk-ant")) askClaude(apiKey, system) else askGemini(apiKey, system)
            val s = raw.indexOf('{')
            val e = raw.lastIndexOf('}')
            val obj = JSONObject(raw.substring(s, e + 1))
            history.add("assistant" to raw)
            return Result(
                obj.optString("action", "chat"),
                obj.optJSONObject("args") ?: JSONObject(),
                obj.optString("reply", "")
            )
        } catch (e: Exception) {
            if (history.isNotEmpty() && history.last().first == "user") history.removeAt(history.size - 1)
            throw e
        }
    }

    private fun post(url: String, headers: Map<String, String>, body: JSONObject): Http {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 15000
            conn.readTimeout = 30000
            conn.doOutput = true
            conn.setRequestProperty("content-type", "application/json")
            for ((k, v) in headers) conn.setRequestProperty(k, v)
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val resp = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            return Http(code, resp)
        } finally {
            conn.disconnect()
        }
    }

    private fun askClaude(key: String, system: String): String {
        val msgs = JSONArray()
        for ((role, content) in history) {
            msgs.put(JSONObject().put("role", role).put("content", content))
        }
        val body = JSONObject()
            .put("model", CLAUDE_MODEL)
            .put("max_tokens", 500)
            .put("system", system)
            .put("messages", msgs)
        val r = post(
            "https://api.anthropic.com/v1/messages",
            mapOf("x-api-key" to key, "anthropic-version" to "2023-06-01"),
            body
        )
        if (r.code !in 200..299) throw RuntimeException("Claude error " + r.code + ": " + r.body.take(200))
        return JSONObject(r.body).getJSONArray("content").getJSONObject(0).getString("text")
    }

    private fun askGemini(key: String, system: String): String {
        val contents = JSONArray()
        for ((role, content) in history) {
            contents.put(
                JSONObject()
                    .put("role", if (role == "assistant") "model" else "user")
                    .put("parts", JSONArray().put(JSONObject().put("text", content)))
            )
        }
        val body = JSONObject()
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
            .put("contents", contents)
            .put("generationConfig", JSONObject()
                .put("responseMimeType", "application/json")
                .put("maxOutputTokens", 1000))

        var lastErr = ""
        for (m in GEMINI_MODELS) {
            val r = post(
                "https://generativelanguage.googleapis.com/v1beta/models/" + m + ":generateContent",
                mapOf("x-goog-api-key" to key),
                body
            )
            if (r.code in 200..299) {
                val parts = JSONObject(r.body).getJSONArray("candidates").getJSONObject(0)
                    .getJSONObject("content").getJSONArray("parts")
                val sb = StringBuilder()
                for (i in 0 until parts.length()) {
                    val p = parts.getJSONObject(i)
                    if (!p.optBoolean("thought", false)) sb.append(p.optString("text"))
                }
                return sb.toString()
            }
            lastErr = "Gemini " + m + " " + r.code + ": " + r.body.take(200)
            if (r.code == 401 || r.code == 403) break
        }
        throw RuntimeException(lastErr)
    }
}
