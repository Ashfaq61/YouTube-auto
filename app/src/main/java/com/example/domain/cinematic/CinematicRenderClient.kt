package com.example.domain.cinematic

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

class CinematicRenderClient(private val serverUrl: String = "http://127.0.0.1:8787") {

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(300, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    suspend fun checkHealth(): Map<String, Any> = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder().url("$serverUrl/health").get().build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val json = JSONObject(resp.body?.string() ?: "{}")
                    mapOf(
                        "ok" to json.optBoolean("ok", false),
                        "engine" to json.optString("engine", "Unknown"),
                        "skiaAvailable" to json.optBoolean("skiaAvailable", false),
                        "ffmpegAvailable" to json.optBoolean("ffmpegAvailable", false)
                    )
                } else {
                    mapOf("ok" to false, "error" to "HTTP ${resp.code}")
                }
            }
        } catch (e: Exception) {
            Log.w("CinematicRenderClient", "Health check failed: ${e.localizedMessage}")
            mapOf("ok" to false, "error" to (e.localizedMessage ?: "Connection refused"))
        }
    }

    suspend fun renderProject(
        projectDir: File,
        mode: String = "draft",
        size: String = "1280x720",
        narrationMode: String = "en",
        t0: Double? = null,
        t1: Double? = null
    ): CinematicRenderResponse = withContext(Dispatchers.IO) {
        try {
            val bodyObj = JSONObject().apply {
                put("projectDir", projectDir.absolutePath)
                put("mode", mode)
                put("size", size)
                put("narrationMode", narrationMode)
                if (t0 != null) put("t0", t0)
                if (t1 != null) put("t1", t1)
            }
            val body = bodyObj.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
            val req = Request.Builder().url("$serverUrl/projects/render").post(body).build()

            client.newCall(req).execute().use { resp ->
                val respStr = resp.body?.string() ?: "{}"
                val json = JSONObject(respStr)
                if (resp.isSuccessful && json.optBoolean("ok", false)) {
                    CinematicRenderResponse(
                        ok = true,
                        projectDir = json.optString("projectDir", projectDir.absolutePath),
                        mp4Path = json.optString("mp4Path"),
                        contactSheetPath = json.optString("contactSheetPath"),
                        srtPath = json.optString("srtPath"),
                        creditsPath = json.optString("creditsPath")
                    )
                } else {
                    CinematicRenderResponse(
                        ok = false,
                        projectDir = projectDir.absolutePath,
                        mp4Path = "",
                        contactSheetPath = "",
                        srtPath = "",
                        creditsPath = "",
                        error = json.optString("error", "Render server returned HTTP ${resp.code}")
                    )
                }
            }
        } catch (e: Exception) {
            Log.e("CinematicRenderClient", "Render request failed", e)
            CinematicRenderResponse(
                ok = false,
                projectDir = projectDir.absolutePath,
                mp4Path = "",
                contactSheetPath = "",
                srtPath = "",
                creditsPath = "",
                error = e.localizedMessage ?: "Network or server error"
            )
        }
    }
}
