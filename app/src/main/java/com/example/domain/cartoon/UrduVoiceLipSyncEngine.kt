package com.example.domain.cartoon

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import java.util.UUID
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

data class DecodedWavAudio(
    val sampleRate: Int,
    val channels: Int,
    val bitsPerSample: Int,
    val pcm16Mono: ByteArray
)

data class SynthesizedCartoonAudio(
    val masterPcmFile: File,
    val sampleRate: Int,
    val totalDurationMs: Long,
    val frameEnvelopes: FloatArray,
    val subtitleCues: List<SubtitleCue>,
    val usedRealTts: Boolean,
    val providerLabel: String
)

/**
 * Pure JVM PCM / WAV / Lip-Sync RMS envelope analyzer & deterministic formant synthesizer.
 */
object LipSyncAnalyzer {
    const val TARGET_SAMPLE_RATE = 44100

    fun computeFrameEnvelopes(pcm16Mono: ByteArray, sampleRate: Int, fps: Int): FloatArray {
        val totalSamples = pcm16Mono.size / 2
        if (totalSamples <= 0 || sampleRate <= 0 || fps <= 0) return FloatArray(0)

        val samplesPerFrame = (sampleRate / fps).coerceAtLeast(1)
        val totalFrames = (totalSamples / samplesPerFrame).coerceAtLeast(1)
        val envelopes = FloatArray(totalFrames)

        for (f in 0 until totalFrames) {
            val startSample = f * samplesPerFrame
            val endSample = minOf(totalSamples, startSample + samplesPerFrame)
            var sumSq = 0.0
            var count = 0
            for (s in startSample until endSample) {
                val lo = pcm16Mono[s * 2].toInt() and 0xFF
                val hi = pcm16Mono[s * 2 + 1].toInt()
                val sample = (hi shl 8) or lo
                val norm = sample / 32768.0
                sumSq += norm * norm
                count++
            }
            val rms = if (count > 0) sqrt(sumSq / count).toFloat() else 0f
            // Scale RMS so conversational speech peaks nicely around 0.65..0.95
            envelopes[f] = (rms * 3.2f).coerceIn(0f, 1f)
        }
        return envelopes
    }

    fun mapRmsToViseme(rms: Float, frameIndex: Int): MouthViseme {
        return when {
            rms < 0.05f -> MouthViseme.CLOSED
            rms < 0.16f -> MouthViseme.SMALL_OPEN
            rms < 0.34f -> if (frameIndex % 3 == 0) MouthViseme.O_SHAPE else MouthViseme.SMALL_OPEN
            else -> if (frameIndex % 4 == 0) MouthViseme.O_SHAPE else MouthViseme.WIDE_OPEN
        }
    }

    fun decodeWavToPcm16Mono(wavBytes: ByteArray): DecodedWavAudio? {
        if (wavBytes.size < 44) return null
        if (wavBytes[0].toInt().toChar() != 'R' || wavBytes[1].toInt().toChar() != 'I') return null

        var pos = 12
        var sampleRate = TARGET_SAMPLE_RATE
        var channels = 1
        var bitsPerSample = 16
        var pcmOffset = -1
        var pcmLength = 0

        while (pos + 8 <= wavBytes.size) {
            val chunkId = String(wavBytes, pos, 4, Charsets.US_ASCII)
            val chunkSize = readLeInt(wavBytes, pos + 4)
            if (chunkId == "fmt " && pos + 8 + chunkSize <= wavBytes.size && chunkSize >= 16) {
                channels = readLeShort(wavBytes, pos + 10)
                sampleRate = readLeInt(wavBytes, pos + 12)
                bitsPerSample = readLeShort(wavBytes, pos + 22)
            } else if (chunkId == "data") {
                pcmOffset = pos + 8
                pcmLength = minOf(chunkSize, wavBytes.size - pcmOffset)
                break
            }
            pos += 8 + chunkSize + (chunkSize and 1)
        }

        if (pcmOffset < 0 || pcmLength <= 0 || bitsPerSample != 16) return null

        // Downmix to mono if stereo
        val monoRaw = if (channels == 2) {
            val frames = pcmLength / 4
            ByteArray(frames * 2).also { out ->
                for (i in 0 until frames) {
                    val left = readLeSignedShort(wavBytes, pcmOffset + i * 4)
                    val right = readLeSignedShort(wavBytes, pcmOffset + i * 4 + 2)
                    val avg = ((left + right) / 2).coerceIn(-32767, 32767)
                    out[i * 2] = (avg and 0xFF).toByte()
                    out[i * 2 + 1] = ((avg shr 8) and 0xFF).toByte()
                }
            }
        } else {
            wavBytes.copyOfRange(pcmOffset, pcmOffset + pcmLength)
        }

        val resampled = if (sampleRate != TARGET_SAMPLE_RATE && sampleRate > 0) {
            resampleLinear(monoRaw, sampleRate, TARGET_SAMPLE_RATE)
        } else {
            monoRaw
        }

        return DecodedWavAudio(TARGET_SAMPLE_RATE, 1, 16, resampled)
    }

    fun resampleLinear(srcPcm16: ByteArray, srcRate: Int, dstRate: Int): ByteArray {
        val srcSamples = srcPcm16.size / 2
        if (srcSamples <= 1 || srcRate <= 0 || dstRate <= 0) return srcPcm16
        val dstSamples = ((srcSamples.toLong() * dstRate) / srcRate).toInt().coerceAtLeast(1)
        val out = ByteArray(dstSamples * 2)
        val ratio = srcRate.toDouble() / dstRate.toDouble()
        for (i in 0 until dstSamples) {
            val srcPos = i * ratio
            val idx0 = srcPos.toInt().coerceIn(0, srcSamples - 1)
            val idx1 = (idx0 + 1).coerceIn(0, srcSamples - 1)
            val frac = srcPos - idx0
            val s0 = readLeSignedShort(srcPcm16, idx0 * 2)
            val s1 = readLeSignedShort(srcPcm16, idx1 * 2)
            val interp = (s0 + (s1 - s0) * frac).toInt().coerceIn(-32767, 32767)
            out[i * 2] = (interp and 0xFF).toByte()
            out[i * 2 + 1] = ((interp shr 8) and 0xFF).toByte()
        }
        return out
    }

    /**
     * Synthesizes syllable-cadenced formant speech envelope PCM when Android TTS is absent.
     * Distinct from constant sine wave: alternates consonant pauses and vowel formants to drive real lip-sync.
     */
    fun synthesizeSpeechCadencePcm(
        textUrdu: String,
        durationMs: Long,
        pitch: Float = 1.0f,
        sampleRate: Int = TARGET_SAMPLE_RATE
    ): ByteArray {
        val totalSamples = ((durationMs.coerceAtLeast(400L) * sampleRate) / 1000L).toInt()
        val bytes = ByteArray(totalSamples * 2)
        val words = textUrdu.split(" ").filter { it.isNotBlank() }.ifEmpty { listOf("کہانی") }
        val basePitchHz = (165.0 * pitch.coerceIn(0.6f, 1.6f))
        val samplesPerWord = (totalSamples / words.size).coerceAtLeast(1)

        for (i in 0 until totalSamples) {
            val sec = i.toDouble() / sampleRate
            val wordIdx = (i / samplesPerWord).coerceAtMost(words.size - 1)
            val wordPosNorm = (i % samplesPerWord).toDouble() / samplesPerWord.toDouble()
            // Brief inter-word pause so lip-sync naturally closes mouth between Urdu words
            val syllableEnv = if (wordPosNorm < 0.08 || wordPosNorm > 0.88) {
                0.03
            } else {
                0.45 + 0.55 * kotlin.math.abs(sin(PI * wordPosNorm * 3.0))
            }
            val intonation = 1.0 + 0.12 * sin(2.0 * PI * (wordIdx + 1) * wordPosNorm)
            val f0 = basePitchHz * intonation
            val f1 = f0 * 2.4
            val wave = 0.65 * sin(2.0 * PI * f0 * sec) + 0.35 * sin(2.0 * PI * f1 * sec)
            val sampleVal = (wave * syllableEnv * 15000.0).toInt().coerceIn(-32767, 32767)
            bytes[i * 2] = (sampleVal and 0xFF).toByte()
            bytes[i * 2 + 1] = ((sampleVal shr 8) and 0xFF).toByte()
        }
        return bytes
    }

    private fun readLeInt(b: ByteArray, off: Int): Int {
        return (b[off].toInt() and 0xFF) or
            ((b[off + 1].toInt() and 0xFF) shl 8) or
            ((b[off + 2].toInt() and 0xFF) shl 16) or
            ((b[off + 3].toInt() and 0xFF) shl 24)
    }

    private fun readLeShort(b: ByteArray, off: Int): Int {
        return (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8)
    }

    private fun readLeSignedShort(b: ByteArray, off: Int): Int {
        val u = readLeShort(b, off)
        return if (u >= 32768) u - 65536 else u
    }
}

class UrduVoiceLipSyncEngine(private val context: Context) {

    suspend fun synthesizeStoryAudio(
        story: UrduStoryJson,
        outputPcmFile: File,
        fps: Int = 15
    ): SynthesizedCartoonAudio = withContext(Dispatchers.IO) {
        val sampleRate = LipSyncAnalyzer.TARGET_SAMPLE_RATE
        val masterStream = ByteArrayOutputStream()
        val cues = mutableListOf<SubtitleCue>()
        var cursorMs = 0L
        var realTtsSegments = 0
        var totalDialogueSegments = 0

        val ttsSession = initUrduTts()

        try {
            for (scene in story.scenes) {
                val sceneStartMs = cursorMs
                val sceneTargetMs = scene.durationSeconds * 1000L

                if (scene.dialogues.isEmpty()) {
                    val silentGap = synthesizePausePcm(sceneTargetMs, sampleRate)
                    masterStream.write(silentGap)
                    cursorMs += sceneTargetMs
                } else {
                    for (dlg in scene.dialogues) {
                        totalDialogueSegments++
                        val estimatedMs = maxOf(
                            2200L,
                            ((dlg.textUrdu.split(" ").size * 520L) / dlg.speechRate.coerceIn(0.6f, 1.5f)).toLong()
                        )
                        var segmentPcm: ByteArray? = null

                        if (ttsSession != null) {
                            val wavTemp = File(outputPcmFile.parentFile, "tts_${UUID.randomUUID()}.wav")
                            try {
                                ttsSession.setPitch(dlg.pitch.coerceIn(0.6f, 1.6f))
                                ttsSession.setSpeechRate(dlg.speechRate.coerceIn(0.6f, 1.5f))
                                val ok = synthesizeSegmentToWav(ttsSession, dlg.textUrdu, wavTemp)
                                if (ok && wavTemp.exists() && wavTemp.length() > 44L) {
                                    val decoded = LipSyncAnalyzer.decodeWavToPcm16Mono(wavTemp.readBytes())
                                    if (decoded != null && decoded.pcm16Mono.isNotEmpty()) {
                                        segmentPcm = decoded.pcm16Mono
                                        realTtsSegments++
                                    }
                                }
                            } finally {
                                try { wavTemp.delete() } catch (_: Exception) {}
                            }
                        }

                        val finalPcm = segmentPcm ?: LipSyncAnalyzer.synthesizeSpeechCadencePcm(
                            textUrdu = dlg.textUrdu,
                            durationMs = estimatedMs,
                            pitch = dlg.pitch,
                            sampleRate = sampleRate
                        )
                        val actualDurMs = ((finalPcm.size / 2L) * 1000L) / sampleRate
                        cues.add(
                            SubtitleCue(
                                sceneNumber = scene.sceneNumber,
                                speakerKey = dlg.speakerKey,
                                speakerNameUrdu = dlg.speakerNameUrdu,
                                textUrdu = dlg.textUrdu,
                                startMs = cursorMs,
                                endMs = cursorMs + actualDurMs
                            )
                        )
                        masterStream.write(finalPcm)
                        cursorMs += actualDurMs

                        // Short 250ms breath pause between lines
                        val pauseMs = 250L
                        masterStream.write(synthesizePausePcm(pauseMs, sampleRate))
                        cursorMs += pauseMs
                    }

                    // Pad remaining scene time if spoken audio finished earlier than minimum scene duration
                    val sceneElapsed = cursorMs - sceneStartMs
                    if (sceneElapsed < sceneTargetMs) {
                        val padMs = sceneTargetMs - sceneElapsed
                        masterStream.write(synthesizePausePcm(padMs, sampleRate))
                        cursorMs += padMs
                    }
                }
            }
        } finally {
            try {
                ttsSession?.stop()
                ttsSession?.shutdown()
            } catch (_: Exception) {}
        }

        val masterBytes = masterStream.toByteArray()
        outputPcmFile.parentFile?.mkdirs()
        outputPcmFile.writeBytes(masterBytes)

        val envelopes = LipSyncAnalyzer.computeFrameEnvelopes(masterBytes, sampleRate, fps)
        val usedReal = realTtsSegments > 0 && realTtsSegments == totalDialogueSegments
        val label = when {
            realTtsSegments == totalDialogueSegments && totalDialogueSegments > 0 ->
                "Android TextToSpeech (ur-PK) + Lip-Sync RMS"
            realTtsSegments > 0 ->
                "Hybrid Android TTS ($realTtsSegments/$totalDialogueSegments) + Formant Lip-Sync"
            else ->
                "Speech Formant Synth (Android Urdu TTS unavailable on device)"
        }

        SynthesizedCartoonAudio(
            masterPcmFile = outputPcmFile,
            sampleRate = sampleRate,
            totalDurationMs = cursorMs.coerceAtLeast(1000L),
            frameEnvelopes = envelopes,
            subtitleCues = cues,
            usedRealTts = usedReal,
            providerLabel = label
        )
    }

    private suspend fun initUrduTts(): TextToSpeech? {
        return withTimeoutOrNull(4500L) {
            val ready = CompletableDeferred<Boolean>()
            var engine: TextToSpeech? = null
            engine = TextToSpeech(context.applicationContext) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    val urPk = engine?.setLanguage(Locale("ur", "PK")) ?: TextToSpeech.LANG_NOT_SUPPORTED
                    val urAny = if (urPk == TextToSpeech.LANG_MISSING_DATA || urPk == TextToSpeech.LANG_NOT_SUPPORTED) {
                        engine?.setLanguage(Locale("ur")) ?: TextToSpeech.LANG_NOT_SUPPORTED
                    } else urPk
                    ready.complete(urAny != TextToSpeech.LANG_MISSING_DATA && urAny != TextToSpeech.LANG_NOT_SUPPORTED)
                } else {
                    ready.complete(false)
                }
            }
            val ok = ready.await()
            if (ok) engine else {
                try { engine?.shutdown() } catch (_: Exception) {}
                null
            }
        }
    }

    private suspend fun synthesizeSegmentToWav(tts: TextToSpeech, text: String, outFile: File): Boolean {
        return withTimeoutOrNull(12_000L) {
            val done = CompletableDeferred<Boolean>()
            val uttId = "toon_${UUID.randomUUID()}"
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) {
                    if (utteranceId == uttId) done.complete(true)
                }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    if (utteranceId == uttId) done.complete(false)
                }
                override fun onError(utteranceId: String?, errorCode: Int) {
                    if (utteranceId == uttId) done.complete(false)
                }
            })
            val params = Bundle()
            val queued = tts.synthesizeToFile(text, params, outFile, uttId)
            if (queued != TextToSpeech.SUCCESS) {
                false
            } else {
                done.await()
            }
        } ?: false
    }

    private fun synthesizePausePcm(durationMs: Long, sampleRate: Int): ByteArray {
        val samples = ((durationMs.coerceAtLeast(0L) * sampleRate) / 1000L).toInt()
        // Subtle gentle ambient bed (-48dB) instead of hard digital zero so audio track remains valid
        val out = ByteArray(samples * 2)
        for (i in 0 until samples) {
            val sec = i.toDouble() / sampleRate
            val v = (sin(2.0 * PI * 220.0 * sec) * 140.0).toInt()
            out[i * 2] = (v and 0xFF).toByte()
            out[i * 2 + 1] = ((v shr 8) and 0xFF).toByte()
        }
        return out
    }
}
