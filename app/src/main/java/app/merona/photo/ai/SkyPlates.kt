package app.merona.photo.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** Decodes Poly Haven's CC0 Radiance HDR sky plates and caches a display-ready bitmap. */
object SkyPlates {
    fun fileFor(preset: String): String? = when (preset) {
        "clear" -> "kloofendal_48d_partly_cloudy_puresky_2k.hdr"
        "golden" -> "qwantani_sunset_puresky_2k.hdr"
        "dusk" -> "qwantani_dusk_2_puresky_2k.hdr"
        "storm" -> "kloofendal_overcast_puresky_2k.hdr"
        "night" -> "qwantani_night_puresky_2k.hdr"
        else -> null
    }

    fun load(context: Context, preset: String): Bitmap? {
        val name = fileFor(preset) ?: return null
        val src = AiEffects.modelFile(AiPackCatalog.SKIES_ID, name) ?: return null
        val cache = File(context.cacheDir, "sky-plate-v2-$preset.jpg")
        if (cache.isFile && cache.lastModified() >= src.lastModified()) {
            BitmapFactory.decodeFile(cache.absolutePath)?.let { return it }
        }
        val bmp = runCatching { decodeHdr(src.readBytes()) }.getOrNull() ?: return null
        runCatching {
            cache.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        }
        return bmp
    }

    private fun decodeHdr(data: ByteArray): Bitmap {
        var pos = 0
        // Header lines end with an empty line, followed by the resolution line.
        var headerEnd = -1
        for (i in 0 until data.size - 1) {
            if (data[i] == '\n'.code.toByte() && data[i + 1] == '\n'.code.toByte()) {
                headerEnd = i + 2
                break
            }
        }
        require(headerEnd > 0) { "HDR header is missing" }
        pos = headerEnd
        val lineEnd = indexOf(data, pos, '\n'.code.toByte())
        val resolution = String(data, pos, lineEnd - pos).trim()
        pos = lineEnd + 1
        val tokens = resolution.split(Regex("\\s+"))
        var width = 0; var height = 0
        var i = 0
        while (i + 1 < tokens.size) {
            when (tokens[i]) {
                "-Y" -> height = tokens[i + 1].toInt()
                "+Y" -> { height = tokens[i + 1].toInt(); }
                "+X" -> width = tokens[i + 1].toInt()
                "-X" -> width = tokens[i + 1].toInt()
            }
            i += 2
        }
        require(width > 0 && height > 0) { "HDR size is missing" }
        val rgbe = ByteArray(width * height * 4)
        for (y in 0 until height) {
            require(pos + 4 <= data.size) { "HDR ended early" }
            val b0 = data[pos].toInt() and 0xff
            val b1 = data[pos + 1].toInt() and 0xff
            val b2 = data[pos + 2].toInt() and 0xff
            val b3 = data[pos + 3].toInt() and 0xff
            if (width in 8..32767 && b0 == 2 && b1 == 2 && (b2 and 0x80) == 0) {
                pos += 4
                val rowStart = y * width * 4
                for (c in 0 until 4) {
                    var x = 0
                    while (x < width) {
                        val count = data[pos++].toInt() and 0xff
                        if (count > 128) {
                            val run = count - 128
                            val value = data[pos++]
                            repeat(run.coerceAtMost(width - x)) {
                                rgbe[rowStart + (x++) * 4 + c] = value
                            }
                        } else {
                            repeat(count.coerceAtMost(width - x)) {
                                rgbe[rowStart + (x++) * 4 + c] = data[pos++]
                            }
                        }
                    }
                }
            } else {
                val copy = min(width, (data.size - pos) / 4)
                System.arraycopy(data, pos, rgbe, y * width * 4, copy * 4)
                pos += copy * 4
            }
        }
        val count = width * height
        // Adaptive exposure from log-average luminance keeps each sky photographic.
        var logSum = 0.0
        for (p in 0 until count) {
            val e = (rgbe[p * 4 + 3].toInt() and 0xff) - 128
            if (e > -120) {
                val f = 2f.pow(e)
                val r = ((rgbe[p * 4].toInt() and 0xff) + 0.5f) / 256f * f
                val g = ((rgbe[p * 4 + 1].toInt() and 0xff) + 0.5f) / 256f * f
                val b = ((rgbe[p * 4 + 2].toInt() and 0xff) + 0.5f) / 256f * f
                val lum = 0.2126 * r + 0.7152 * g + 0.0722 * b
                logSum += ln((lum + 0.0001).toDouble())
            }
        }
        val logAvg = exp(logSum / max(1, count)).toFloat()
        val exposure = (0.16f / max(0.0001f, logAvg)).coerceIn(0.02f, 32f)
        val px = IntArray(count)
        for (p in 0 until count) {
            val e = (rgbe[p * 4 + 3].toInt() and 0xff) - 128
            if (e <= -120) { px[p] = 0xff101018.toInt(); continue }
            val f = 2f.pow(e)
            val r = ((rgbe[p * 4].toInt() and 0xff) + 0.5f) / 256f * f * exposure
            val g = ((rgbe[p * 4 + 1].toInt() and 0xff) + 0.5f) / 256f * f * exposure
            val b = ((rgbe[p * 4 + 2].toInt() and 0xff) + 0.5f) / 256f * f * exposure
            fun aces(x: Float): Int {
                val v = (x * (2.51f * x + 0.03f)) / (x * (2.43f * x + 0.59f) + 0.14f)
                val s = v.coerceIn(0f, 1f).pow(1f / 2.2f)
                return (s * 255f).roundToInt().coerceIn(0, 255)
            }
            px[p] = (0xff shl 24) or (aces(r) shl 16) or (aces(g) shl 8) or aces(b)
        }
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bmp.setPixels(px, 0, width, 0, 0, width, height)
        return bmp
    }

    private fun indexOf(data: ByteArray, from: Int, needle: Byte): Int {
        for (i in from until data.size) if (data[i] == needle) return i
        return data.size - 1
    }
}
