package com.jarvis.assistant

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.provider.Settings
import android.telephony.SmsManager
import android.view.KeyEvent
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Calendar

object Actions {
    private val DAYS = listOf("रविवार", "सोमवार", "मंगलवार", "बुधवार", "गुरुवार", "शुक्रवार", "शनिवार")
    private val MONTHS = listOf("जनवरी", "फ़रवरी", "मार्च", "अप्रैल", "मई", "जून", "जुलाई",
        "अगस्त", "सितंबर", "अक्टूबर", "नवंबर", "दिसंबर")

    /** Kaam karta hai. Agar bolne ka jawab badalna ho to string wapas deta hai, warna null. */
    fun execute(ctx: Context, action: String, a: JSONObject): String? =
        try {
            doIt(ctx, action, a)
        } catch (e: Exception) {
            "माफ़ कीजिए, यह काम नहीं हो पाया।"
        }

    private fun go(ctx: Context, i: Intent) {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(i)
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun has(ctx: Context, perm: String) =
        ctx.checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED

    private fun doIt(ctx: Context, action: String, a: JSONObject): String? {
        when (action) {
            "open_app" -> {
                val pm = ctx.packageManager
                val apps = pm.queryIntentActivities(
                    Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0
                ).map { it.loadLabel(pm).toString() to it.activityInfo.packageName }
                val pkg = fuzzy(a.optString("app"), apps) ?: return "यह ऐप मुझे नहीं मिला।"
                val li = pm.getLaunchIntentForPackage(pkg) ?: return "यह ऐप नहीं खुल पाया।"
                go(ctx, li)
            }

            "call" -> {
                val (num, err) = resolveNumber(ctx, a)
                if (num == null) return err
                val i = Intent(
                    if (has(ctx, Manifest.permission.CALL_PHONE)) Intent.ACTION_CALL else Intent.ACTION_DIAL,
                    Uri.parse("tel:" + Uri.encode(num))
                )
                go(ctx, i)
            }

            "sms" -> {
                val (num, err) = resolveNumber(ctx, a)
                if (num == null) return err
                val msg = a.optString("message")
                if (has(ctx, Manifest.permission.SEND_SMS)) {
                    @Suppress("DEPRECATION")
                    val sm = if (Build.VERSION.SDK_INT >= 31) ctx.getSystemService(SmsManager::class.java)
                    else SmsManager.getDefault()
                    sm.sendTextMessage(num, null, msg, null, null)
                } else {
                    go(ctx, Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(num))).putExtra("sms_body", msg))
                }
            }

            "whatsapp" -> {
                val (num0, err) = resolveNumber(ctx, a)
                if (num0 == null) return err
                var num = num0.trimStart('+')
                if (num.length == 10) num = "91$num"
                go(ctx, Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$num?text=" + enc(a.optString("message")))))
            }

            "alarm" -> {
                go(ctx, Intent(AlarmClock.ACTION_SET_ALARM)
                    .putExtra(AlarmClock.EXTRA_HOUR, a.optInt("hour"))
                    .putExtra(AlarmClock.EXTRA_MINUTES, a.optInt("minute"))
                    .putExtra(AlarmClock.EXTRA_MESSAGE, a.optString("label", "Siri"))
                    .putExtra(AlarmClock.EXTRA_SKIP_UI, true))
            }

            "timer" -> {
                go(ctx, Intent(AlarmClock.ACTION_SET_TIMER)
                    .putExtra(AlarmClock.EXTRA_LENGTH, a.optInt("seconds", 60))
                    .putExtra(AlarmClock.EXTRA_SKIP_UI, true))
            }

            "torch" -> {
                val cm = ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager
                val id = cm.cameraIdList.firstOrNull {
                    cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                } ?: return "इस फ़ोन में टॉर्च नहीं मिली।"
                cm.setTorchMode(id, a.optString("state") == "on")
            }

            "volume" -> {
                val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                am.setStreamVolume(AudioManager.STREAM_MUSIC, max * a.optInt("percent", 50) / 100, AudioManager.FLAG_SHOW_UI)
            }

            "media" -> {
                val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                val code = when (a.optString("command")) {
                    "next" -> KeyEvent.KEYCODE_MEDIA_NEXT
                    "previous" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
                    "pause" -> KeyEvent.KEYCODE_MEDIA_PAUSE
                    "play" -> KeyEvent.KEYCODE_MEDIA_PLAY
                    else -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
                }
                am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
                am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
            }

            "settings" -> {
                val act = when (a.optString("page")) {
                    "wifi" -> if (Build.VERSION.SDK_INT >= 29) Settings.Panel.ACTION_INTERNET_CONNECTIVITY
                              else Settings.ACTION_WIFI_SETTINGS
                    "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS
                    "battery" -> Settings.ACTION_BATTERY_SAVER_SETTINGS
                    else -> Settings.ACTION_SETTINGS
                }
                go(ctx, Intent(act))
            }

            "youtube" -> go(ctx, Intent(Intent.ACTION_VIEW,
                Uri.parse("https://www.youtube.com/results?search_query=" + enc(a.optString("query")))))

            "google" -> go(ctx, Intent(Intent.ACTION_VIEW,
                Uri.parse("https://www.google.com/search?q=" + enc(a.optString("query")))))

            "navigate" -> go(ctx, Intent(Intent.ACTION_VIEW,
                Uri.parse("google.navigation:q=" + enc(a.optString("place")))))

            "battery" -> {
                val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
                val pct = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
                val ch = if (bm.isCharging) " और चार्जिंग पर लगा है" else ""
                return "आपके फ़ोन में $pct प्रतिशत बैटरी है$ch।"
            }

            "time" -> {
                val c = Calendar.getInstance()
                val h = c.get(Calendar.HOUR_OF_DAY)
                val h12 = if (h % 12 == 0) 12 else h % 12
                val part = when {
                    h in 4..11 -> "सुबह"
                    h in 12..15 -> "दोपहर"
                    h in 16..19 -> "शाम"
                    else -> "रात"
                }
                return "अभी $part के $h12 बजकर ${c.get(Calendar.MINUTE)} मिनट हुए हैं।"
            }

            "date" -> {
                val c = Calendar.getInstance()
                return "आज ${DAYS[c.get(Calendar.DAY_OF_WEEK) - 1]}, ${c.get(Calendar.DAY_OF_MONTH)} " +
                        "${MONTHS[c.get(Calendar.MONTH)]} ${c.get(Calendar.YEAR)} है।"
            }
        }
        return null
    }

    // ---------- contacts ----------
    private fun resolveNumber(ctx: Context, a: JSONObject): Pair<String?, String?> {
        val direct = a.optString("number")
        if (direct.isNotBlank()) return direct.filter { it.isDigit() || it == '+' } to null
        if (!has(ctx, Manifest.permission.READ_CONTACTS))
            return null to "Contacts की अनुमति नहीं है। ऐप खोलकर अनुमति दे दीजिए।"
        val list = mutableListOf<Pair<String, String>>()
        ctx.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER),
            null, null, null
        )?.use { c ->
            while (c.moveToNext()) {
                val n = c.getString(0)
                val p = c.getString(1)
                if (n != null && p != null) list.add(n to p)
            }
        }
        val hit = fuzzy(a.optString("name"), list) ?: fuzzy(a.optString("name_hi"), list)
        return if (hit != null) hit.filter { it.isDigit() || it == '+' } to null
        else null to "यह नाम आपके contacts में नहीं मिला।"
    }

    // ---------- fuzzy matching ----------
    private fun lev(a: String, b: String): Int {
        val dp = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = dp[0]
            dp[0] = i
            for (j in 1..b.length) {
                val tmp = dp[j]
                dp[j] = minOf(dp[j] + 1, dp[j - 1] + 1, prev + if (a[i - 1] == b[j - 1]) 0 else 1)
                prev = tmp
            }
        }
        return dp[b.length]
    }

    private fun <T> fuzzy(q: String, items: List<Pair<String, T>>): T? {
        val query = q.lowercase().trim()
        if (query.isEmpty() || items.isEmpty()) return null
        items.firstOrNull { it.first.lowercase() == query }?.let { return it.second }
        items.firstOrNull {
            val n = it.first.lowercase()
            query.length > 2 && (n.contains(query) || (n.length > 2 && query.contains(n)))
        }?.let { return it.second }
        val best = items.minByOrNull { lev(query, it.first.lowercase()) } ?: return null
        return if (lev(query, best.first.lowercase()) <= maxOf(1, query.length / 3)) best.second else null
    }
}
