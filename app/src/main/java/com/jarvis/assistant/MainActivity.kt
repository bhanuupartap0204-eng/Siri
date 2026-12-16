package com.jarvis.assistant

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** Setup screen: API key, permissions, default assistant. */
class MainActivity : Activity() {

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("jarvis", MODE_PRIVATE)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(24), dp(20), dp(24))
        }

        fun label(t: String, size: Float) = TextView(this).apply {
            text = t; textSize = size; setPadding(0, dp(10), 0, dp(6))
        }
        fun button(t: String, onClick: () -> Unit) = Button(this).apply {
            text = t
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }

        root.addView(label("सिरी", 30f))
        val crash = prefs.getString("crash", "") ?: ""
        if (crash.isNotBlank()) {
            root.addView(label("पिछली बार ऐप crash हुआ था। ये error का screenshot भेज दो:", 15f))
            root.addView(TextView(this).apply {
                text = crash
                textSize = 10f
                setTextIsSelectable(true)
            })
            root.addView(button("Error साफ़ करो") {
                prefs.edit().remove("crash").apply()
                recreate()
            })
        }
        root.addView(label("स्टेप 1: API key डालो (free: aistudio.google.com से Gemini key, या Claude key sk-ant-...)", 15f))
        val keyBox = EditText(this).apply {
            hint = "sk-ant-..."
            setText(prefs.getString("key", ""))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        }
        root.addView(keyBox)
        root.addView(button("Key सेव करो") {
            prefs.edit().putString("key", keyBox.text.toString().trim()).apply()
            Toast.makeText(this, "सेव हो गई", Toast.LENGTH_SHORT).show()
        })

        root.addView(label("स्टेप 2: अनुमतियाँ दो (माइक, कॉल, contacts, SMS)", 15f))
        root.addView(button("अनुमतियाँ दो") {
            requestPermissions(arrayOf(
                Manifest.permission.RECORD_AUDIO, Manifest.permission.CALL_PHONE,
                Manifest.permission.READ_CONTACTS, Manifest.permission.SEND_SMS), 1)
        })

        root.addView(label("स्टेप 3: Siri को default assistant बनाओ", 15f))
        root.addView(button("Default assistant सेटिंग खोलो") {
            try {
                startActivity(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS))
            } catch (e: Exception) {
                startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
            }
        })

        root.addView(label("स्टेप 4: टेस्ट करो", 15f))
        root.addView(button("अभी टेस्ट करो") {
            startActivity(Intent(this, AssistantActivity::class.java))
        })

        root.addView(label(
            "आख़िर में: Settings में 'Power button' या 'Press and hold power button' खोजकर उसे Assistant पर सेट कर दो।",
            14f))

        setContentView(ScrollView(this).apply { addView(root) })
    }
}
