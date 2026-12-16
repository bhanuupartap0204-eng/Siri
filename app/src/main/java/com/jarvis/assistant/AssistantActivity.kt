package com.jarvis.assistant

import android.Manifest
import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Locale

/** Power button dabane par ye chhota card khulta hai: sunta hai, sochta hai, kaam karta hai, bolta hai. */
class AssistantActivity : Activity() {

    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var pendingSpeech: String? = null
    private var listenAgain = false
    private val ui = Handler(Looper.getMainLooper())

    private lateinit var status: TextView
    private lateinit var heard: TextView

    private val perms = arrayOf(
        Manifest.permission.RECORD_AUDIO,
        Manifest.permission.CALL_PHONE,
        Manifest.permission.READ_CONTACTS,
        Manifest.permission.SEND_SMS
    )

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = FrameLayout(this)
        root.setBackgroundColor(Color.parseColor("#66000000"))
        root.setOnClickListener { finish() }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(24), dp(24), dp(32))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#1E1E2E"))
                cornerRadii = floatArrayOf(dp(28).toFloat(), dp(28).toFloat(), dp(28).toFloat(),
                    dp(28).toFloat(), 0f, 0f, 0f, 0f)
            }
            isClickable = true
        }
        val title = TextView(this).apply {
            text = "सिरी"
            setTextColor(Color.parseColor("#9AA5FF"))
            textSize = 14f
        }
        status = TextView(this).apply {
            text = "सुन रहा हूँ..."
            setTextColor(Color.WHITE)
            textSize = 22f
            setPadding(0, dp(8), 0, dp(8))
        }
        heard = TextView(this).apply {
            setTextColor(Color.parseColor("#B0B0C0"))
            textSize = 15f
        }
        card.addView(title)
        card.addView(status)
        card.addView(heard)
        root.addView(card, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        setContentView(root)

        initTts()

        val missing = perms.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(missing.toTypedArray(), 1)
        } else {
            startListening()
        }
    }

    override fun onRequestPermissionsResult(code: Int, p: Array<out String>, r: IntArray) {
        super.onRequestPermissionsResult(code, p, r)
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            startListening()
        } else {
            say("माइक की अनुमति चाहिए।")
        }
    }

    // ---------------- Text to speech ----------------
    private fun initTts() {
        tts = TextToSpeech(this) { st ->
            if (st == TextToSpeech.SUCCESS) {
                tts?.language = Locale("hi", "IN")
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(id: String?) {}
                    override fun onDone(id: String?) {
                        ui.post {
                            if (listenAgain) { listenAgain = false; startListening() } else finish()
                        }
                    }
                    @Deprecated("Deprecated in Java")
                    override fun onError(id: String?) { ui.post { finish() } }
                })
                ttsReady = true
                pendingSpeech?.let { speakNow(it); pendingSpeech = null }
            }
        }
    }

    private fun speakNow(m: String) {
        tts?.speak(m, TextToSpeech.QUEUE_FLUSH, null, "jarvis")
    }

    private fun say(msg: String, again: Boolean = false) {
        status.text = msg
        listenAgain = again
        if (ttsReady) speakNow(msg) else pendingSpeech = msg
    }

    // ---------------- Speech to text ----------------
    private fun startListening() {
        recognizer?.destroy()
        val google = ComponentName(
            "com.google.android.googlequicksearchbox",
            "com.google.android.voicesearch.serviceapi.GoogleRecognitionService"
        )
        recognizer = try {
            SpeechRecognizer.createSpeechRecognizer(this, google)
        } catch (e: Exception) {
            SpeechRecognizer.createSpeechRecognizer(this)
        }
        recognizer?.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(p: Bundle?) { status.text = "सुन रहा हूँ..." }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(v: Float) {}
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(t: Int, p: Bundle?) {}
            override fun onPartialResults(p: Bundle?) {
                p?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    ?.let { heard.text = it }
            }
            override fun onError(error: Int) {
                status.text = when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "कुछ सुनाई नहीं दिया।"
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "माइक की अनुमति चाहिए।"
                    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "इंटरनेट की दिक्कत है।"
                    else -> "सुनने में दिक्कत आई (कोड $error)।"
                }
                ui.postDelayed({ finish() }, 1800)
            }
            override fun onResults(results: Bundle?) {
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (text.isNullOrBlank()) { finish(); return }
                process(text)
            }
        })
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN")
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
        heard.text = ""
        recognizer?.startListening(i)
    }

    // ---------------- Brain + actions ----------------
    private fun process(text: String) {
        heard.text = "\"$text\""
        status.text = "सोच रहा हूँ..."
        val key = getSharedPreferences("jarvis", MODE_PRIVATE).getString("key", "") ?: ""
        if (key.isBlank()) {
            say("पहले Siri ऐप खोलकर API key डालिए।")
            return
        }
        Thread {
            try {
                val r = Brain.ask(key, text)
                ui.post {
                    val override = Actions.execute(this, r.action, r.args)
                    val msg = override ?: r.reply.ifBlank { "ठीक है।" }
                    val again = r.action == "chat" && msg.trim().let { it.endsWith("?") || it.endsWith("？") }
                    say(msg, again)
                }
            } catch (e: Exception) {
                ui.post {
                    say("माफ़ कीजिए, कुछ दिक्कत आई।")
                    heard.text = (e.message ?: "").take(160)
                }
            }
        }.start()
    }

    override fun onDestroy() {
        recognizer?.destroy()
        tts?.shutdown()
        super.onDestroy()
    }
}
