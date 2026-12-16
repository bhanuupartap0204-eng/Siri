package com.jarvis.assistant

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Brain {
    const val MODEL = "claude-haiku-5-5"   // chaho to "claude-sonnet-5-5" kar do

    class Result(val action: String, val args: JSONObject, val reply: String)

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
            val msgs = JSONArray()
            for ((role, content) in history) {
                msgs.put(JSONObject().put("role", role).put("content", content))
            }
            val now = SimpleDateFormat("EEEE dd MMMM yyyy, HH:mm", Locale.ENGLISH).format(Date())
            val body = JSONObject()
                .put("model", MODEL)
                .put("max_tokens", 500)
                .put("system", SYSTEM + "\nअभी का समय: " + now)
                .put("messages", msgs)

            val conn = URL("https://api.anthropic.com/v1/messages").openConnection() as HttpURLConnection
            try {
                conn.requestMethod = "POST"
                conn.connectTimeout = 15000
                conn.readTimeout = 30000
                conn.doOutput = true
                conn.setRequestProperty("x-api-key", apiKey)
                conn.setRequestProperty("anthropic-version", "2023-06-01")
                conn.setRequestProperty("content-type", "application/json")
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }

                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val resp = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                if (code !in 200..299) throw RuntimeException("API error $code: $resp")

                val txt = JSONObject(resp).getJSONArray("content").getJSONObject(0).getString("text")
                val s = txt.indexOf('{')
                val e = txt.lastIndexOf('}')
                val obj = JSONObject(txt.substring(s, e + 1))
                history.add("assistant" to txt)
                return Result(
                    obj.optString("action", "chat"),
                    obj.optJSONObject("args") ?: JSONObject(),
                    obj.optString("reply", "")
                )
            } finally {
                conn.disconnect()
            }
        } catch (e: Exception) {
            if (history.isNotEmpty() && history.last().first == "user") history.removeAt(history.size - 1)
            throw e
        }
    }
}
