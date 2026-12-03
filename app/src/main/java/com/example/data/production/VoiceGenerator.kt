package com.example.data.production

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

class VoiceGenerator(context: Context, private val onReady: (Boolean) -> Unit) {
    private var tts: TextToSpeech? = null
    var isInitialized = false

    init {
        tts = TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val result = tts?.setLanguage(Locale("ur", "PK"))
                isInitialized = result != TextToSpeech.LANG_MISSING_DATA && result != TextToSpeech.LANG_NOT_SUPPORTED
                onReady(isInitialized)
            } else {
                onReady(false)
            }
        }
    }

    fun speak(text: String) {
        if (isInitialized) {
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "utterance_id")
        }
    }

    fun shutdown() {
        tts?.stop()
        tts?.shutdown()
    }
}
