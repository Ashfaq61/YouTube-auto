package com.example.domain.cartoon

import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import java.util.zip.CRC32
import java.util.zip.Deflater
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

data class AudioLicenseCheckResult(
    val allowed: Boolean,
    val blockedReasons: List<String>
)

data class MixedComedyAudioResult(
    val pcm16Mono: ByteArray,
    val sampleRate: Int,
    val durationMs: Long,
    val musicRmsDbfs: Double,
    val sfxPeakDbfs: Double,
    val mixedRmsDbfs: Double,
    val peakSampleAbs: Double,
    val clippingDetected: Boolean,
    val sfxCuesMixedCount: Int,
    val licenseCheck: AudioLicenseCheckResult
)

/**
 * Enforces strict copyright / monetization licensing on every music and SFX track.
 * Upload and rendering are blocked if any track lacks a valid license, author, URL, date,
 * owner verification, or monetized YouTube permission.
 */
object MusicLicenseGuard {

    val DEFAULT_PROCEDURAL_MUSIC_LICENSE = AudioAssetLicenseSpec(
        assetKey = "music:procedural_comedy_loops_v1",
        title = "Toon Pilot Procedural Comedy Loops",
        assetKind = "MUSIC",
        licenseType = "TOON_PILOT_ORIGINAL_CC0",
        author = "Toon Pilot Procedural Audio Synth Engine",
        sourceUrl = "app://toon-pilot/domain/cartoon/SilentComedyAudioEngine.kt",
        recordedDateIso = "2026-12-06",
        allowsMonetizedYouTube = true,
        ownerVerified = true
    )

    val DEFAULT_PROCEDURAL_SFX_LICENSE = AudioAssetLicenseSpec(
        assetKey = "sfx:procedural_slapstick_pack_v1",
        title = "Toon Pilot Procedural Slapstick SFX Pack",
        assetKind = "SFX",
        licenseType = "TOON_PILOT_ORIGINAL_CC0",
        author = "Toon Pilot Procedural Audio Synth Engine",
        sourceUrl = "app://toon-pilot/domain/cartoon/SilentComedyAudioEngine.kt",
        recordedDateIso = "2026-12-06",
        allowsMonetizedYouTube = true,
        ownerVerified = true
    )

    private val BANNED_LICENSE_TERMS = listOf(
        "ALL_RIGHTS_RESERVED",
        "COPYRIGHTED",
        "UNLICENSED",
        "NONE",
        "UNKNOWN",
        "RIPPED",
        "NONCOMMERCIAL",
        "CC-BY-NC"
    )

    fun verifyAudioLicenses(licenses: List<AudioAssetLicenseSpec>): AudioLicenseCheckResult {
        if (licenses.isEmpty()) {
            return AudioLicenseCheckResult(
                allowed = false,
                blockedReasons = listOf("کوئی میوزک یا SFX لائسنس ریکارڈ موجود نہیں — بغیر لائسنس اپلوڈ بلاک ہے۔")
            )
        }
        val reasons = mutableListOf<String>()
        val hasMusicTrack = licenses.any { it.assetKind.equals("MUSIC", ignoreCase = true) }
        if (!hasMusicTrack) {
            reasons.add("پسِ منظر میوزک ٹریک کا لائسنس موجود نہیں۔")
        }

        licenses.forEach { lic ->
            val keyLabel = lic.assetKey.ifBlank { lic.title.ifBlank { "unknown_track" } }
            val upperLic = lic.licenseType.trim().uppercase(Locale.ROOT)
            if (lic.licenseType.isBlank()) {
                reasons.add("$keyLabel: licenseType خالی ہے۔")
            } else if (BANNED_LICENSE_TERMS.any { upperLic.contains(it) }) {
                reasons.add("$keyLabel: غیر مجاز/کاپی رائٹ لائسنس '${lic.licenseType}' یوٹیوب مونیٹائزیشن کے لیے ممنوع ہے۔")
            }
            if (lic.author.isBlank()) reasons.add("$keyLabel: author نام درج نہیں۔")
            if (lic.sourceUrl.isBlank()) reasons.add("$keyLabel: source URL درج نہیں۔")
            if (lic.recordedDateIso.isBlank()) reasons.add("$keyLabel: تاریخ درج نہیں۔")
            if (!lic.ownerVerified) reasons.add("$keyLabel: لائسنس تصدیق شدہ (ownerVerified) نہیں ہے۔")
            if (!lic.allowsMonetizedYouTube) reasons.add("$keyLabel: یوٹیوب مونیٹائزیشن کی اجازت نہیں (allowsMonetizedYouTube=false)۔")
        }

        return AudioLicenseCheckResult(
            allowed = reasons.isEmpty(),
            blockedReasons = reasons
        )
    }
}

/**
 * Pure-JVM procedural music + slapstick SFX synthesizer & loudness-normalizing mixer.
 * Mixes background comedy music loops at ~ -18 LUFS underneath crisp SFX peaks, preventing clipping.
 */
object ComedyAudioMixer {
    const val SAMPLE_RATE = 44100

    fun synthesizeAndMix(
        script: SilentGagScriptJson,
        sampleRate: Int = SAMPLE_RATE
    ): Result<MixedComedyAudioResult> {
        val licCheck = MusicLicenseGuard.verifyAudioLicenses(script.allAudioLicenses())
        if (!licCheck.allowed) {
            return Result.failure(
                IllegalStateException("میوزک لائسنس چیک نے آڈیو/اپلوڈ بلاک کر دیا: ${licCheck.blockedReasons.joinToString(" | ")}")
            )
        }

        val totalSec = script.totalDurationSeconds().coerceAtLeast(6)
        val totalSamples = totalSec * sampleRate
        val musicBuf = FloatArray(totalSamples)
        val sfxBuf = FloatArray(totalSamples)

        // 1. Synthesize mood-specific comedic music per gag window
        var cursorSample = 0
        var sfxCount = 0
        script.gags.forEach { gag ->
            val gagDurSec = gag.durationSeconds.coerceIn(6, 15)
            val gagSamples = (gagDurSec * sampleRate).coerceAtMost(totalSamples - cursorSample)
            if (gagSamples > 0) {
                renderComedyMusicSegment(
                    out = musicBuf,
                    startSample = cursorSample,
                    lengthSamples = gagSamples,
                    mood = gag.musicMood,
                    sampleRate = sampleRate
                )
                // 2. Mix timestamped SFX cues within this gag
                gag.sfxCues.forEach { cue ->
                    val cueSample = cursorSample + (cue.offsetSec * sampleRate).toInt()
                    if (cueSample in 0 until totalSamples) {
                        overlaySfx(
                            out = sfxBuf,
                            startSample = cueSample,
                            sfx = cue.sfx,
                            volume = cue.volume,
                            sampleRate = sampleRate
                        )
                        sfxCount++
                    }
                }
                cursorSample += gagSamples
            }
        }

        // 3. Normalize Music Bed tightly to ~ -18 LUFS (-18 dBFS RMS ≈ 0.12589 linear)
        val rawMusicRms = computeRms(musicBuf)
        val targetMusicLinearRms = 0.12589 // 10^(-18 / 20)
        val musicGain = if (rawMusicRms > 1e-6) (targetMusicLinearRms / rawMusicRms).toFloat() else 0f
        for (i in 0 until totalSamples) {
            musicBuf[i] *= musicGain
        }
        val actualMusicDbfs = linearToDbfs(computeRms(musicBuf))

        // Normalize SFX peaks around ~ -3.5 dBFS (linear ~0.66) so SFX punch above -18 LUFS music
        val rawSfxPeak = computePeak(sfxBuf)
        val sfxGain = if (rawSfxPeak > 1e-5f) (0.66f / rawSfxPeak) else 0f
        for (i in 0 until totalSamples) {
            sfxBuf[i] *= sfxGain
        }
        val actualSfxPeakDbfs = linearToDbfs(computePeak(sfxBuf).toDouble())

        // 4. Sum Music + SFX with soft limiting & peak normalization (zero hard clipping)
        val mixedFloat = FloatArray(totalSamples)
        var maxAbsAfterSoft = 0f
        for (i in 0 until totalSamples) {
            val summed = (musicBuf[i] + sfxBuf[i]).toDouble()
            // Gentle headroom limiter so combined peaks never clip above 0.92
            val limited = if (abs(summed) > 0.78) {
                (tanh(summed / 0.90) * 0.90).toFloat()
            } else {
                summed.toFloat()
            }
            mixedFloat[i] = limited
            val a = abs(limited)
            if (a > maxAbsAfterSoft) maxAbsAfterSoft = a
        }

        val peakCeilingGain = if (maxAbsAfterSoft > 0.92f) 0.92f / maxAbsAfterSoft else 1.0f
        val pcm16 = ByteArray(totalSamples * 2)
        var peakFinal = 0.0
        var sumSqFinal = 0.0
        for (i in 0 until totalSamples) {
            val norm = (mixedFloat[i] * peakCeilingGain).coerceIn(-0.98f, 0.98f)
            val s = (norm * 32767.0).toInt().coerceIn(-32767, 32767)
            pcm16[i * 2] = (s and 0xFF).toByte()
            pcm16[i * 2 + 1] = ((s shr 8) and 0xFF).toByte()
            val d = abs(s / 32768.0)
            if (d > peakFinal) peakFinal = d
            sumSqFinal += d * d
        }
        val mixedRmsDbfs = linearToDbfs(if (totalSamples > 0) sqrt(sumSqFinal / totalSamples) else 0.0)

        return Result.success(
            MixedComedyAudioResult(
                pcm16Mono = pcm16,
                sampleRate = sampleRate,
                durationMs = (totalSamples * 1000L) / sampleRate,
                musicRmsDbfs = actualMusicDbfs,
                sfxPeakDbfs = actualSfxPeakDbfs,
                mixedRmsDbfs = mixedRmsDbfs,
                peakSampleAbs = peakFinal,
                clippingDetected = peakFinal >= 0.995,
                sfxCuesMixedCount = sfxCount,
                licenseCheck = licCheck
            )
        )
    }

    private fun renderComedyMusicSegment(
        out: FloatArray,
        startSample: Int,
        lengthSamples: Int,
        mood: MusicMood,
        sampleRate: Int
    ) {
        val melodyHz = when (mood) {
            MusicMood.UPBEAT_MARIMBA -> floatArrayOf(523.25f, 659.25f, 783.99f, 880.00f, 783.99f, 659.25f, 587.33f, 659.25f) // C major bouncy
            MusicMood.SNEAKY_PIZZICATO -> floatArrayOf(293.66f, 349.23f, 392.00f, 415.30f, 440.00f, 392.00f, 349.23f, 329.63f) // D minor/blues tiptoe
            MusicMood.CHASE_BRASSY -> floatArrayOf(587.33f, 698.46f, 880.00f, 987.77f, 880.00f, 698.46f, 659.25f, 783.99f)
            MusicMood.TENSE_TIPTOE -> floatArrayOf(329.63f, 0f, 349.23f, 0f, 392.00f, 329.63f, 311.13f, 0f)
            MusicMood.TRIUMPH_BOUNCY -> floatArrayOf(523.25f, 659.25f, 783.99f, 1046.50f, 880.00f, 783.99f, 659.25f, 523.25f)
        }
        val bassHz = when (mood) {
            MusicMood.SNEAKY_PIZZICATO, MusicMood.TENSE_TIPTOE -> floatArrayOf(146.83f, 110.00f, 164.81f, 110.00f)
            else -> floatArrayOf(130.81f, 98.00f, 110.00f, 87.31f)
        }
        val stepDurSec = when (mood) {
            MusicMood.CHASE_BRASSY -> 0.16f
            MusicMood.TENSE_TIPTOE -> 0.28f
            MusicMood.SNEAKY_PIZZICATO -> 0.24f
            else -> 0.20f
        }
        val stepSamples = (stepDurSec * sampleRate).toInt().coerceAtLeast(100)

        for (i in 0 until lengthSamples) {
            val stepIdx = i / stepSamples
            val posInStep = (i % stepSamples).toDouble() / stepSamples
            val freqM = melodyHz[stepIdx % melodyHz.size]
            val freqB = bassHz[(stepIdx / 2) % bassHz.size]

            // Plucked marimba/pizzicato envelope
            val envM = if (freqM > 0f) exp(-posInStep * 6.5) else 0.0
            val envB = exp(-((i % (stepSamples * 2)).toDouble() / (stepSamples * 2)) * 4.2)

            val t = i.toDouble() / sampleRate
            val marimba = if (freqM > 0f) {
                (0.75 * sin(2.0 * PI * freqM * t) + 0.22 * sin(2.0 * PI * (freqM * 2.0) * t)) * envM
            } else 0.0
            val bass = (0.65 * sin(2.0 * PI * freqB * t) + 0.15 * sin(2.0 * PI * (freqB * 2.0) * t)) * envB

            out[startSample + i] += ((marimba * 0.55 + bass * 0.45)).toFloat()
        }
    }

    private fun overlaySfx(
        out: FloatArray,
        startSample: Int,
        sfx: SfxType,
        volume: Float,
        sampleRate: Int
    ) {
        val durSec = when (sfx) {
            SfxType.POP -> 0.10
            SfxType.DING -> 0.42
            SfxType.BOING -> 0.45
            SfxType.SLIP -> 0.30
            SfxType.THUD -> 0.22
            SfxType.WHOOSH -> 0.26
            SfxType.CARTOON_FALL -> 0.65
            SfxType.GASP_CYMBAL -> 0.34
        }
        val len = (durSec * sampleRate).toInt().coerceAtMost(out.size - startSample)
        var phase = 0.0
        var lcg = 1337L + sfx.ordinal * 97L

        for (i in 0 until len) {
            val p = i.toDouble() / len.coerceAtLeast(1)
            val t = i.toDouble() / sampleRate
            val sampleVal: Double = when (sfx) {
                SfxType.POP -> {
                    val f = 240.0 + 760.0 * p
                    phase += 2.0 * PI * f / sampleRate
                    sin(phase) * sin(PI * p) * 0.95
                }
                SfxType.BOING -> {
                    val f = 190.0 + 230.0 * p + 55.0 * sin(2.0 * PI * 18.0 * t)
                    phase += 2.0 * PI * f / sampleRate
                    sin(phase) * exp(-p * 3.0) * 0.92
                }
                SfxType.SLIP -> {
                    val f = 360.0 + 1180.0 * p * p
                    phase += 2.0 * PI * f / sampleRate
                    sin(phase) * sin(PI * p) * 0.90
                }
                SfxType.CARTOON_FALL -> {
                    val f = 1350.0 - 1100.0 * p
                    phase += 2.0 * PI * f / sampleRate
                    (0.8 * sin(phase) + 0.2 * sin(phase * 2.0)) * (1.0 - 0.55 * p) * 0.90
                }
                SfxType.THUD -> {
                    val f = 145.0 - 100.0 * p
                    phase += 2.0 * PI * f / sampleRate
                    lcg = (lcg * 1103515245L + 12345L) and 0x7FFFFFFFL
                    val noise = ((lcg % 2000L) / 1000.0 - 1.0) * exp(-p * 12.0) * 0.35
                    (sin(phase) * exp(-p * 6.0) + noise) * 0.95
                }
                SfxType.WHOOSH -> {
                    lcg = (lcg * 1103515245L + 12345L) and 0x7FFFFFFFL
                    val noise = (lcg % 2000L) / 1000.0 - 1.0
                    val sweep = sin(2.0 * PI * (180.0 + 420.0 * sin(PI * p)) * t)
                    (noise * 0.6 + sweep * 0.4) * sin(PI * p) * 0.85
                }
                SfxType.DING -> {
                    (0.70 * sin(2.0 * PI * 1318.5 * t) + 0.30 * sin(2.0 * PI * 2637.0 * t)) * exp(-p * 5.2) * 0.90
                }
                SfxType.GASP_CYMBAL -> {
                    lcg = (lcg * 1103515245L + 12345L) and 0x7FFFFFFFL
                    val shimmer = (lcg % 2000L) / 1000.0 - 1.0
                    val sting = sin(2.0 * PI * 660.0 * t) + sin(2.0 * PI * 830.0 * t)
                    (sting * 0.4 + shimmer * 0.35) * exp(-p * 4.5)
                }
            }
            out[startSample + i] += (sampleVal * volume).toFloat()
        }
    }

    private fun computeRms(buf: FloatArray): Double {
        if (buf.isEmpty()) return 0.0
        var sumSq = 0.0
        for (v in buf) sumSq += v.toDouble() * v.toDouble()
        return sqrt(sumSq / buf.size)
    }

    private fun computePeak(buf: FloatArray): Float {
        var peak = 0f
        for (v in buf) {
            val a = abs(v)
            if (a > peak) peak = a
        }
        return peak
    }

    private fun linearToDbfs(linear: Double): Double {
        return if (linear <= 1e-7) -120.0 else 20.0 * log10(linear)
    }
}

/**
 * Pure-Kotlin RGBA PNG encoder (uses java.util.zip.Deflater; works cleanly in both pure JVM CI and Android).
 */
object PurePngEncoder {
    fun encodeArgbToPng(pixelsArgb: IntArray, width: Int, height: Int, outFile: File): File {
        outFile.parentFile?.mkdirs()
        val scanlines = ByteArray(height * (1 + width * 4))
        var dst = 0
        for (y in 0 until height) {
            scanlines[dst++] = 0 // Filter type 0 (None)
            val rowOff = y * width
            for (x in 0 until width) {
                val argb = pixelsArgb[rowOff + x]
                scanlines[dst++] = ((argb ushr 16) and 0xFF).toByte() // R
                scanlines[dst++] = ((argb ushr 8) and 0xFF).toByte()  // G
                scanlines[dst++] = (argb and 0xFF).toByte()          // B
                scanlines[dst++] = ((argb ushr 24) and 0xFF).toByte()// A
            }
        }

        val compressed = deflate(scanlines)
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))

        val ihdr = ByteArrayOutputStream()
        writeIntBe(ihdr, width)
        writeIntBe(ihdr, height)
        ihdr.write(8) // bit depth
        ihdr.write(6) // color type 6 = RGBA
        ihdr.write(0)
        ihdr.write(0)
        ihdr.write(0)
        writeChunk(out, "IHDR", ihdr.toByteArray())
        writeChunk(out, "IDAT", compressed)
        writeChunk(out, "IEND", ByteArray(0))

        outFile.writeBytes(out.toByteArray())
        return outFile
    }

    private fun deflate(raw: ByteArray): ByteArray {
        val deflater = Deflater(Deflater.BEST_SPEED)
        deflater.setInput(raw)
        deflater.finish()
        val out = ByteArrayOutputStream(raw.size / 2)
        val buf = ByteArray(16 * 1024)
        while (!deflater.finished()) {
            val n = deflater.deflate(buf)
            if (n > 0) out.write(buf, 0, n)
        }
        deflater.end()
        return out.toByteArray()
    }

    private fun writeChunk(out: ByteArrayOutputStream, type: String, data: ByteArray) {
        writeIntBe(out, data.size)
        val typeBytes = type.toByteArray(Charsets.US_ASCII)
        out.write(typeBytes)
        out.write(data)
        val crc = CRC32()
        crc.update(typeBytes)
        crc.update(data)
        writeIntBe(out, crc.value.toInt())
    }

    private fun writeIntBe(out: ByteArrayOutputStream, v: Int) {
        out.write((v ushr 24) and 0xFF)
        out.write((v ushr 16) and 0xFF)
        out.write((v ushr 8) and 0xFF)
        out.write(v and 0xFF)
    }
}
