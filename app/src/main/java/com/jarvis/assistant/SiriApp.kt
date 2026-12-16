package com.jarvis.assistant

import android.app.Application
import android.util.Log

/** Crash hua to uska error save kar leta hai, taaki Siri app kholne par dikh jaye. */
class SiriApp : Application() {
    override fun onCreate() {
        super.onCreate()
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                getSharedPreferences("jarvis", MODE_PRIVATE).edit()
                    .putString("crash", Log.getStackTraceString(e).take(3500))
                    .commit()
            } catch (_: Throwable) {
            }
            prev?.uncaughtException(t, e)
        }
    }
}
