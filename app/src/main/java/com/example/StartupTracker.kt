package com.example

import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import java.io.File
import java.io.FileWriter
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class StartupStepResult(
    val stepName: String,
    val passed: Boolean,
    val detail: String
)

object StartupTracker {
    private const val PREFS_NAME = "toon_pilot_startup_prefs"
    private const val KEY_LAST_STEP = "last_step"
    private const val TAG = "StartupTracker"

    private val _steps = mutableListOf<StartupStepResult>()
    val steps: List<StartupStepResult>
        get() = synchronized(_steps) { _steps.toList() }

    var isSafeMode: Boolean = false

    fun clearSteps() {
        synchronized(_steps) {
            _steps.clear()
        }
    }

    fun markStepStarted(context: Context, stepName: String) {
        try {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit().putString(KEY_LAST_STEP, stepName).commit()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to record last_step: $stepName", e)
        }
    }

    fun markStepResult(stepName: String, passed: Boolean, detail: String) {
        synchronized(_steps) {
            _steps.add(StartupStepResult(stepName, passed, detail))
        }
    }

    fun getLastStep(context: Context): String {
        return try {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_LAST_STEP, "Unknown") ?: "Unknown"
        } catch (_: Exception) {
            "Unknown"
        }
    }

    fun writeCrashLogSafely(context: Context, thread: Thread, throwable: Throwable) {
        try {
            val sw = StringWriter()
            val pw = PrintWriter(sw)
            throwable.printStackTrace(pw)
            val stackTrace = sw.toString()

            val lastStep = getLastStep(context)
            val appVersion = try {
                val pInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    context.packageManager.getPackageInfo(
                        context.packageName,
                        PackageManager.PackageInfoFlags.of(0)
                    )
                } else {
                    @Suppress("DEPRECATION")
                    context.packageManager.getPackageInfo(context.packageName, 0)
                }
                "${pInfo.versionName} (${pInfo.longVersionCode})"
            } catch (_: Exception) {
                "1.0"
            }

            val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())

            val rawLogContent = buildString {
                appendLine("=== TOON PILOT CRASH LOG ===")
                appendLine("Time: $timestamp")
                appendLine("App Version: $appVersion")
                appendLine("Android Version: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
                appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}")
                appendLine("Last Startup Step: $lastStep")
                appendLine("Thread: ${thread.name}")
                appendLine()
                appendLine("Stack Trace:")
                appendLine(stackTrace)
            }
            val logContent = try {
                com.example.data.secure.SecurePrefs(context).redactSecrets(rawLogContent)
            } catch (_: Exception) {
                rawLogContent
                    .replace(Regex("AIza[0-9A-Za-z_-]{20,}"), "AIza••••REDACTED")
                    .replace(Regex("sk-[0-9A-Za-z_-]{16,}"), "sk-••••REDACTED")
                    .replace(Regex("gsk_[0-9A-Za-z_-]{16,}"), "gsk_••••REDACTED")
            }

            // 1. Write to app internal filesDir/crash_log.txt
            try {
                val internalFile = File(context.filesDir, "crash_log.txt")
                FileWriter(internalFile).use { it.write(logContent) }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to write internal crash_log.txt", e)
            }

            // 2. Write to Download/crash_log.txt via MediaStore (Android 10+) or legacy Downloads dir
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, "crash_log.txt")
                        put(MediaStore.Downloads.MIME_TYPE, "text/plain")
                        put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                    }
                    val resolver = context.contentResolver
                    val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    if (uri != null) {
                        resolver.openOutputStream(uri)?.use { out ->
                            out.write(logContent.toByteArray(Charsets.UTF_8))
                        }
                    }
                } else {
                    @Suppress("DEPRECATION")
                    val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                    if (downloadsDir != null) {
                        if (!downloadsDir.exists()) downloadsDir.mkdirs()
                        val externalFile = File(downloadsDir, "crash_log.txt")
                        FileWriter(externalFile).use { it.write(logContent) }
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to write crash_log.txt to Downloads", e)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Critical error inside writeCrashLogSafely", e)
        }
    }
}
