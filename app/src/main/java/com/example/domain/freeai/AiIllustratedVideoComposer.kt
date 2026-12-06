package com.example.domain.freeai

import com.example.domain.cartoon.PurePngEncoder
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.zip.Inflater
import kotlin.math.abs

data class PixelRichnessStats(
    val width: Int,
    val height: Int,
    val colorBucketCount: Int,
    val edgeDensity: Double,
    val lumaSpread: Int,
    val looksFlatOrPrimitive: Boolean,
    val reason: String = ""
)

data class VerifiedAiAssetInfo(
    val file: File,
    val kind: String, // IMAGE or VIDEO
    val sizeBytes: Long,
    val sha256: String,
    val pixelRichness: PixelRichnessStats? = null
)

data class FreshAiAssetVerification(
    val valid: Boolean,
    val verifiedAssets: List<VerifiedAiAssetInfo>,
    val distinctImageHashes: Int,
    val blockingReasons: List<String>
)

/**
 * Pure-Kotlin AI visual verification & Contact Sheet composer for Z-Image-Turbo & Wan 2.2 outputs.
 * - Verifies downloaded PNG/JPEG/WEBP/MP4 binary headers & file sizes
 * - Enforces unique SHA-256 hashes per image so stale/reused cached frames are rejected
 * - Performs pure-JVM pixel richness analysis (color buckets + gradient edge density + luma spread)
 *   to reject solid geometric placeholders, flat blank backgrounds, or stick-figure stubs
 * - Renders a 4x3 Contact Sheet PNG strictly from genuine AI-generated frames (zero vector fallback)
 */
object AiIllustratedVideoComposer {

    fun sha256Bytes(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun sha256File(file: File): String = sha256Bytes(file.readBytes())

    fun hasValidImageMagic(bytes: ByteArray): Boolean {
        if (bytes.size < 12) return false
        val isPng = bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte()
        val isJpeg = (bytes[0].toInt() and 0xFF) == 0xFF &&
            (bytes[1].toInt() and 0xFF) == 0xD8 &&
            (bytes[2].toInt() and 0xFF) == 0xFF
        val isWebp = bytes[0] == 'R'.code.toByte() && bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() && bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() && bytes[9] == 'E'.code.toByte() &&
            bytes[10] == 'B'.code.toByte() && bytes[11] == 'P'.code.toByte()
        return isPng || isJpeg || isWebp
    }

    fun hasValidMp4Magic(bytes: ByteArray): Boolean {
        if (bytes.size < 12) return false
        // ISO Base Media File Format: size (4 bytes) + "ftyp" (bytes 4..7)
        return bytes[4] == 'f'.code.toByte() &&
            bytes[5] == 't'.code.toByte() &&
            bytes[6] == 'y'.code.toByte() &&
            bytes[7] == 'p'.code.toByte()
    }

    fun verifyFreshAiAssets(
        imageFiles: List<File>,
        videoFiles: List<File>,
        requireNonPrimitivePixels: Boolean = true
    ): FreshAiAssetVerification {
        val reasons = mutableListOf<String>()
        val verified = mutableListOf<VerifiedAiAssetInfo>()
        val seenImageHashes = mutableMapOf<String, String>()

        if (imageFiles.isEmpty()) {
            reasons.add("No AI-generated keyframe or background PNGs provided.")
        }

        imageFiles.forEach { file ->
            if (!file.exists() || !file.isFile) {
                reasons.add("Missing AI image asset: ${file.name}")
                return@forEach
            }
            if (file.length() < 512L) {
                reasons.add("AI image asset too small / placeholder (${file.name}: ${file.length()} bytes)")
                return@forEach
            }
            val bytes = file.readBytes()
            if (!hasValidImageMagic(bytes)) {
                reasons.add("Invalid image binary header for ${file.name}")
                return@forEach
            }
            val hash = sha256Bytes(bytes)
            val prevName = seenImageHashes[hash]
            if (prevName != null) {
                reasons.add("Duplicate/reused frame detected: ${file.name} has identical SHA-256 to $prevName")
            } else {
                seenImageHashes[hash] = file.name
            }

            var richness: PixelRichnessStats? = null
            if (requireNonPrimitivePixels && isPngBytes(bytes)) {
                val decoded = decodePngToArgb(bytes)
                if (decoded != null) {
                    val (w, h, pixels) = decoded
                    richness = analyzePixelRichness(pixels, w, h)
                    if (richness.looksFlatOrPrimitive) {
                        reasons.add("Image '${file.name}' rejected as flat/primitive placeholder: ${richness.reason}")
                    }
                }
            }

            verified.add(
                VerifiedAiAssetInfo(
                    file = file,
                    kind = "IMAGE",
                    sizeBytes = file.length(),
                    sha256 = hash,
                    pixelRichness = richness
                )
            )
        }

        if (videoFiles.isEmpty()) {
            reasons.add("No AI-generated Wan 2.2 / video clip (.mp4) downloaded.")
        } else {
            videoFiles.forEach { vf ->
                if (!vf.exists() || !vf.isFile) {
                    reasons.add("Missing AI video clip: ${vf.name}")
                    return@forEach
                }
                if (vf.length() < 1024L) {
                    reasons.add("AI video clip too small (${vf.name}: ${vf.length()} bytes)")
                    return@forEach
                }
                val bytes = vf.readBytes()
                if (!hasValidMp4Magic(bytes)) {
                    reasons.add("Invalid MP4 header (missing 'ftyp' atom) in ${vf.name}")
                    return@forEach
                }
                verified.add(
                    VerifiedAiAssetInfo(
                        file = vf,
                        kind = "VIDEO",
                        sizeBytes = vf.length(),
                        sha256 = sha256Bytes(bytes)
                    )
                )
            }
        }

        return FreshAiAssetVerification(
            valid = reasons.isEmpty(),
            verifiedAssets = verified,
            distinctImageHashes = seenImageHashes.size,
            blockingReasons = reasons
        )
    }

    /**
     * Analyzes ARGB pixel complexity to ensure frames look like richly shaded/textured AI art,
     * rejecting solid fills, 2-tone blocks, blank rectangles, or stick-figure placeholders.
     */
    fun analyzePixelRichness(pixelsArgb: IntArray, width: Int, height: Int): PixelRichnessStats {
        if (width <= 0 || height <= 0 || pixelsArgb.size < width * height) {
            return PixelRichnessStats(width, height, 0, 0.0, 0, true, "Empty pixel buffer")
        }
        val buckets = HashSet<Int>(256)
        var minL = 255
        var maxL = 0
        var edgeAccum = 0.0
        var edgeSamples = 0

        val stepX = (width / 64).coerceAtLeast(1)
        val stepY = (height / 64).coerceAtLeast(1)

        var y = 0
        while (y < height) {
            val rowOff = y * width
            var x = 0
            while (x < width) {
                val p = pixelsArgb[rowOff + x]
                val r = (p ushr 16) and 0xFF
                val g = (p ushr 8) and 0xFF
                val b = p and 0xFF
                val luma = (r + g + b) / 3
                if (luma < minL) minL = luma
                if (luma > maxL) maxL = luma

                val bucket = ((r ushr 4) shl 8) or ((g ushr 4) shl 4) or (b ushr 4)
                buckets.add(bucket)

                if (x + stepX < width) {
                    val pRight = pixelsArgb[rowOff + x + stepX]
                    val dr = abs(r - ((pRight ushr 16) and 0xFF))
                    val dg = abs(g - ((pRight ushr 8) and 0xFF))
                    val db = abs(b - (pRight and 0xFF))
                    edgeAccum += (dr + dg + db)
                    edgeSamples++
                }
                if (y + stepY < height) {
                    val pDown = pixelsArgb[(y + stepY) * width + x]
                    val dr = abs(r - ((pDown ushr 16) and 0xFF))
                    val dg = abs(g - ((pDown ushr 8) and 0xFF))
                    val db = abs(b - (pDown and 0xFF))
                    edgeAccum += (dr + dg + db)
                    edgeSamples++
                }
                x += stepX
            }
            y += stepY
        }

        val lumaSpread = (maxL - minL).coerceAtLeast(0)
        val avgEdge = if (edgeSamples > 0) edgeAccum / edgeSamples.toDouble() else 0.0
        val colorBuckets = buckets.size

        val flat = colorBuckets < 14 || avgEdge < 5.0 || lumaSpread < 25
        val reason = if (flat) {
            "colorBuckets=$colorBuckets (<14), edgeDensity=${"%.1f".format(avgEdge)} (<5.0), lumaSpread=$lumaSpread (<25)"
        } else {
            "Rich illustrated texture (buckets=$colorBuckets, edge=${"%.1f".format(avgEdge)}, luma=$lumaSpread)"
        }

        return PixelRichnessStats(
            width = width,
            height = height,
            colorBucketCount = colorBuckets,
            edgeDensity = avgEdge,
            lumaSpread = lumaSpread,
            looksFlatOrPrimitive = flat,
            reason = reason
        )
    }

    /**
     * Pure-JVM 4x3 Contact Sheet generator directly from AI-generated PNG images.
     */
    fun buildPureJvmContactSheetFromPngs(
        pngFiles: List<File>,
        outFile: File,
        isPortrait: Boolean = true
    ): File? {
        val decodedFrames = pngFiles.mapNotNull { file ->
            if (!file.exists()) null else decodePngToArgb(file.readBytes())
        }
        if (decodedFrames.isEmpty()) return null

        val tileW = if (isPortrait) 135 else 240
        val tileH = if (isPortrait) 240 else 135
        val sheetW = tileW * 4
        val sheetH = tileH * 3
        val sheetBuf = IntArray(sheetW * sheetH) { 0xFF10141D.toInt() }

        for (slot in 0 until 12) {
            val (srcW, srcH, srcPixels) = decodedFrames[slot % decodedFrames.size]
            val col = slot % 4
            val row = slot / 4
            val dstX0 = col * tileW
            val dstY0 = row * tileH
            for (ty in 0 until tileH) {
                val sy = (ty * srcH) / tileH
                val srcRow = sy * srcW
                val dstRow = (dstY0 + ty) * sheetW + dstX0
                for (tx in 0 until tileW) {
                    val sx = (tx * srcW) / tileW
                    sheetBuf[dstRow + tx] = srcPixels[srcRow + sx]
                }
            }
        }

        return PurePngEncoder.encodeArgbToPng(sheetBuf, sheetW, sheetH, outFile)
    }

    fun isPngBytes(bytes: ByteArray): Boolean {
        return bytes.size >= 8 &&
            bytes[0] == 0x89.toByte() &&
            bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() &&
            bytes[3] == 0x47.toByte()
    }

    /**
     * Lightweight pure-JVM PNG decoder supporting 8-bit RGB (colorType=2) and RGBA (colorType=6)
     * across PNG scanline filters 0..4.
     */
    fun decodePngToArgb(bytes: ByteArray): Triple<Int, Int, IntArray>? {
        if (!isPngBytes(bytes)) return null
        return try {
            var pos = 8
            var width = 0
            var height = 0
            var bitDepth = 0
            var colorType = 0
            val idatStream = ByteArrayOutputStream()

            while (pos + 8 <= bytes.size) {
                val len = readIntBe(bytes, pos)
                val type = String(bytes, pos + 4, 4, Charsets.US_ASCII)
                val dataStart = pos + 8
                if (len < 0 || dataStart + len > bytes.size) break

                when (type) {
                    "IHDR" -> {
                        if (len >= 13) {
                            width = readIntBe(bytes, dataStart)
                            height = readIntBe(bytes, dataStart + 4)
                            bitDepth = bytes[dataStart + 8].toInt() and 0xFF
                            colorType = bytes[dataStart + 9].toInt() and 0xFF
                        }
                    }
                    "IDAT" -> {
                        idatStream.write(bytes, dataStart, len)
                    }
                    "IEND" -> break
                }
                pos = dataStart + len + 4 // skip 4-byte CRC
            }

            if (width <= 0 || height <= 0 || bitDepth != 8 || (colorType != 2 && colorType != 6)) {
                return null
            }

            val bpp = if (colorType == 6) 4 else 3
            val stride = width * bpp
            val rawExpected = height * (1 + stride)
            val compressed = idatStream.toByteArray()
            val raw = ByteArray(rawExpected)

            val inflater = Inflater()
            inflater.setInput(compressed)
            var offset = 0
            while (!inflater.finished() && offset < raw.size) {
                val count = inflater.inflate(raw, offset, raw.size - offset)
                if (count == 0 && inflater.needsInput()) break
                offset += count
            }
            inflater.end()
            if (offset < rawExpected) return null

            val reconstructed = ByteArray(height * stride)
            val pixels = IntArray(width * height)

            for (y in 0 until height) {
                val srcRow = y * (1 + stride)
                val filter = raw[srcRow].toInt() and 0xFF
                val dstRow = y * stride
                val prevRow = (y - 1) * stride

                for (x in 0 until stride) {
                    val rawVal = raw[srcRow + 1 + x].toInt() and 0xFF
                    val a = if (x >= bpp) reconstructed[dstRow + x - bpp].toInt() and 0xFF else 0
                    val b = if (y > 0) reconstructed[prevRow + x].toInt() and 0xFF else 0
                    val c = if (y > 0 && x >= bpp) reconstructed[prevRow + x - bpp].toInt() and 0xFF else 0
                    val recon = when (filter) {
                        0 -> rawVal
                        1 -> (rawVal + a) and 0xFF
                        2 -> (rawVal + b) and 0xFF
                        3 -> (rawVal + ((a + b) ushr 1)) and 0xFF
                        4 -> (rawVal + paethPredictor(a, b, c)) and 0xFF
                        else -> rawVal
                    }
                    reconstructed[dstRow + x] = recon.toByte()
                }

                val pxOff = y * width
                for (px in 0 until width) {
                    val pIdx = dstRow + px * bpp
                    val r = reconstructed[pIdx].toInt() and 0xFF
                    val g = reconstructed[pIdx + 1].toInt() and 0xFF
                    val b = reconstructed[pIdx + 2].toInt() and 0xFF
                    val a = if (bpp == 4) reconstructed[pIdx + 3].toInt() and 0xFF else 255
                    pixels[pxOff + px] = (a shl 24) or (r shl 16) or (g shl 8) or b
                }
            }

            Triple(width, height, pixels)
        } catch (_: Exception) {
            null
        }
    }

    private fun paethPredictor(a: Int, b: Int, c: Int): Int {
        val p = a + b - c
        val pa = abs(p - a)
        val pb = abs(p - b)
        val pc = abs(p - c)
        return when {
            pa <= pb && pa <= pc -> a
            pb <= pc -> b
            else -> c
        }
    }

    private fun readIntBe(bytes: ByteArray, offset: Int): Int {
        return ((bytes[offset].toInt() and 0xFF) shl 24) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
            (bytes[offset + 3].toInt() and 0xFF)
    }
}
