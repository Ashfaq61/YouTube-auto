package com.example

import android.app.Application
import android.os.Build
import android.os.Environment
import android.util.Log
import java.io.File
import java.io.FileWriter
import java.io.PrintWriter
import java.io.StringWriter

class ToonPilotApp : Application() {
    override fun onCreate() {
        super.onCreate()
        try {
            val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                try {
                    val sw = StringWriter()
                    val pw = PrintWriter(sw)
                    throwable.printStackTrace(pw)
                    val stackTrace = sw.toString()

                    val logContent = """
                        === TOON PILOT CRASH LOG ===
                        Time: ${System.currentTimeMillis()}
                        App Version: 1.0
                        Android Version: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})
                        Device: ${Build.MANUFACTURER} ${Build.MODEL}
                        Thread: ${thread.name}
                        
                        Stack Trace:
                        $stackTrace
                    """.trimIndent()

                    // Save to app files dir
                    val file = File(filesDir, "crash_log.txt")
                    FileWriter(file).use { it.write(logContent) }

                    // Save to Downloads folder
                    try {
                        val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                        if (downloadsDir != null) {
                            if (!downloadsDir.exists()) downloadsDir.mkdirs()
                            val externalFile = File(downloadsDir, "toon_pilot_crash_log.txt")
                            FileWriter(externalFile).use { it.write(logContent) }
                        }
                    } catch (e: Exception) {
                        Log.e("ToonPilotApp", "Failed to save crash log to downloads", e)
                    }

                    defaultHandler?.uncaughtException(thread, throwable)
                } catch (e: Exception) {
                    Log.e("ToonPilotApp", "Error in crash handler", e)
                    defaultHandler?.uncaughtException(thread, throwable)
                }
            }
        } catch (e: Exception) {
            Log.e("ToonPilotApp", "Failed to init crash handler", e)
        }
    }
}
