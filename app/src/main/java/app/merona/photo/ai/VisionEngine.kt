package app.merona.photo.ai

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.graphics.Bitmap
import android.graphics.Bitmap.Config
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** A scalar exposure correction map. One gain for all channels prevents colour casts. */
data class LowLightGain(
    val width: Int,
    val height: Int,
    val gain: FloatArray,
)

/** On-device inference for the vision features: matte, depth, sky, detail, low-light. */
object VisionEngine {
    private val environment: OrtEnvironment by lazy { OrtEnvironment.getEnvironment() }
    private var session: OrtSession? = null
    private var sessionPath: String? = null
    private var sessionOptions: OrtSession.SessionOptions? = null

    @Synchronized
    fun close() {
        runCatching { session?.close() }
        runCatching { sessionOptions?.close() }
        session = null
        sessionPath = null
        sessionOptions = null
    }

    @Synchronized
    private fun sessionFor(path: String): OrtSession {
        if (session != null && sessionPath == path) return session!!
        runCatching { session?.close() }
        runCatching { sessionOptions?.close() }
        val options = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(1, 4))
            setInterOpNumThreads(1)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }
        val created = environment.createSession(path, options)
        session = created
        sessionPath = path
        sessionOptions = options
        return created
    }

    private fun inputName(session: OrtSession): String = session.inputNames.first()

    @Synchronized
    private fun runFloats(
        session: OrtSession,
        buffer: FloatBuffer,
        shape: LongArray,
        expectedCount: Int,
        outputIndex: Int = 0,
    ): FloatArray {
        buffer.rewind()
        val name = inputName(session)
        OnnxTensor.createTensor(environment, buffer, shape).use { input ->
            session.run(mapOf(name to input)).use { result ->
                val tensor = result.get(outputIndex) as OnnxTensor
                val out = FloatArray(expectedCount)
                val floatBuffer = tensor.floatBuffer
                floatBuffer.rewind()
                floatBuffer.get(out)
                return out
            }
        }
    }

    private fun fitSize(width: Int, height: Int, anchor: Int, multiple: Int, longSide: Boolean): Pair<Int, Int> {
        val w = width.coerceAtLeast(1)
        val h = height.coerceAtLeast(1)
        val ratio = if (longSide) anchor.toFloat() / max(w, h) else anchor.toFloat() / min(w, h)
        fun roundMult(v: Float): Int = max(multiple, (v / multiple).roundToInt() * multiple)
        return roundMult(w * ratio) to roundMult(h * ratio)
    }

    private fun argbToRgbInput(
        bitmap: Bitmap,
        width: Int,
        height: Int,
        mean: FloatArray?,
        std: FloatArray?,
    ): FloatBuffer {
        val scaled = if (bitmap.width == width && bitmap.height == height) bitmap
        else Bitmap.createScaledBitmap(bitmap, width, height, true)
        val pixels = IntArray(width * height)
        scaled.getPixels(pixels, 0, width, 0, 0, width, height)
        val count = width * height
        val buffer = ByteBuffer.allocateDirect(count * 3 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        val values = FloatArray(count * 3)
        for (i in 0 until count) {
            val p = pixels[i]
            for (c in 0..2) {
                val shift = 16 - c * 8
                var v = ((p shr shift) and 0xff) / 255f
                if (mean != null && std != null) v = (v - mean[c]) / std[c]
                values[c * count + i] = v
            }
        }
        buffer.put(values)
        buffer.rewind()
        return buffer
    }

    private val imagenetMean = floatArrayOf(0.485f, 0.456f, 0.406f)
    private val imagenetStd = floatArrayOf(0.229f, 0.224f, 0.225f)
    private val halfMean = floatArrayOf(0.5f, 0.5f, 0.5f)
    private val halfStd = floatArrayOf(0.5f, 0.5f, 0.5f)

    /** MODNet portrait alpha or U2Netp object alpha, returned as white pixels with alpha coverage. */
    @Synchronized
    fun generateMatte(source: Bitmap, modelPath: File, portrait: Boolean): Bitmap {
        val w = source.width
        val h = source.height
        if (portrait) {
            val (tw, th) = fitSize(w, h, 512, 32, longSide = false)
            val session = sessionFor(modelPath.absolutePath)
            val count = tw * th
            val input = argbToRgbInput(source, tw, th, halfMean, halfStd)
            val out = runFloats(session, input, longArrayOf(1, 3, th.toLong(), tw.toLong()), count)
            val alpha = ByteArray(count) { i -> (out[i].coerceIn(0f, 1f) * 255f).roundToInt().toByte() }
            val alphaBitmap = Bitmap.createBitmap(tw, th, Config.ARGB_8888)
            val px = IntArray(count) { i -> ((alpha[i].toInt() and 0xff) shl 24) or 0x00ffffff }
            alphaBitmap.setPixels(px, 0, tw, 0, 0, tw, th)
            val scaled = Bitmap.createScaledBitmap(alphaBitmap, w, h, true)
            alphaBitmap.recycle()
            return scaled
        } else {
            val session = sessionFor(modelPath.absolutePath)
            val count = 320 * 320
            val input = argbToRgbInput(source, 320, 320, imagenetMean, imagenetStd)
            val out = runFloats(session, input, longArrayOf(1, 3, 320, 320), count)
            var lo = Float.MAX_VALUE
            var hi = -Float.MAX_VALUE
            for (v in out) {
                if (v < lo) lo = v
                if (v > hi) hi = v
            }
            val span = max(1e-5f, hi - lo)
            val px = IntArray(count) { i ->
                val a = ((out[i] - lo) / span).coerceIn(0f, 1f)
                val a8 = (a * 255f).roundToInt()
                (a8 shl 24) or 0x00ffffff
            }
            val small = Bitmap.createBitmap(px, 320, 320, Config.ARGB_8888)
            val scaled = Bitmap.createScaledBitmap(small, w, h, true)
            small.recycle()
            return scaled
        }
    }

    /** Relative depth map, grayscale with white = near. */
    @Synchronized
    fun generateDepth(source: Bitmap, modelPath: File): Bitmap {
        val w = source.width
        val h = source.height
        val (tw, th) = fitSize(w, h, 518, 14, longSide = true)
        val session = sessionFor(modelPath.absolutePath)
        val input = argbToRgbInput(source, tw, th, imagenetMean, imagenetStd)
        val count = tw * th
        val out = runFloats(session, input, longArrayOf(1, 3, th.toLong(), tw.toLong()), count)
        val sorted = out.copyOf()
        java.util.Arrays.sort(sorted)
        val lo = sorted[(sorted.size * 0.02f).toInt().coerceIn(0, sorted.size - 1)]
        val hi = sorted[(sorted.size * 0.98f).toInt().coerceIn(0, sorted.size - 1)]
        val span = max(1e-5f, hi - lo)
        val px = IntArray(count) { i ->
            val v = ((out[i] - lo) / span).coerceIn(0f, 1f)
            val g = (v * 255f).roundToInt()
            (0xff shl 24) or (g shl 16) or (g shl 8) or g
        }
        val small = Bitmap.createBitmap(px, tw, th, Config.ARGB_8888)
        val scaled = Bitmap.createScaledBitmap(small, w, h, true)
        small.recycle()
        return scaled
    }

    /** Sky probability, grayscale with white = sky. */
    @Synchronized
    fun generateSky(source: Bitmap, modelPath: File): Bitmap {
        val w = source.width
        val h = source.height
        val session = sessionFor(modelPath.absolutePath)
        val input = argbToRgbInput(source, 384, 384, imagenetMean, imagenetStd)
        val count = 384 * 384
        val out = runFloats(session, input, longArrayOf(1, 3, 384, 384), count * 4)
        val px = IntArray(count) { i ->
            val l0 = out[i]
            val l1 = out[count + i]
            val l2 = out[count * 2 + i]
            val l3 = out[count * 3 + i]
            val m = max(max(l0, l1), max(l2, l3))
            val e0 = Math.exp((l0 - m).toDouble())
            val e1 = Math.exp((l1 - m).toDouble())
            val e2 = Math.exp((l2 - m).toDouble())
            val e3 = Math.exp((l3 - m).toDouble())
            val p = (e1 / (e0 + e1 + e2 + e3)).toFloat().coerceIn(0f, 1f)
            val g = (p * 255f).roundToInt()
            (0xff shl 24) or (g shl 16) or (g shl 8) or g
        }
        val small = Bitmap.createBitmap(px, 384, 384, Config.ARGB_8888)
        val scaled = Bitmap.createScaledBitmap(small, w, h, true)
        small.recycle()
        return scaled
    }

    /** Real-ESRGAN 4x tile upscaling. scale is 1 for Detail Boost or 2 for Detail 2x. */
    @Synchronized
    fun upscale(source: Bitmap, modelPath: File, scale: Int): Bitmap {
        val session = sessionFor(modelPath.absolutePath)
        val outW = (source.width * scale).coerceAtLeast(1)
        val outH = (source.height * scale).coerceAtLeast(1)
        val accR = FloatArray(outW * outH)
        val accG = FloatArray(outW * outH)
        val accB = FloatArray(outW * outH)
        val accW = FloatArray(outW * outH)
        val tile = 384
        val overlap = 48
        val step = tile - overlap
        val scale4 = 4
        var x0 = 0
        while (x0 < source.width) {
            var y0 = 0
            while (y0 < source.height) {
                val rw = min(tile, source.width - x0)
                val rh = min(tile, source.height - y0)
                val region = if (rw == source.width && rh == source.height) source
                else Bitmap.createBitmap(source, x0, y0, rw, rh)
                val out = runEsrTile(session, region, rw, rh)
                if (region !== source) region.recycle()
                val destW = rw * scale
                val destH = rh * scale
                // Area-average the native 4x result. Bilinear downscaling discarded the new detail.
                val factor = scale4 / scale
                val spx = IntArray(destW * destH)
                for (dy in 0 until destH) {
                    for (dx in 0 until destW) {
                        var rr = 0f; var gg = 0f; var bb = 0f
                        for (sy in 0 until factor) {
                            val srcY = dy * factor + sy
                            for (sx in 0 until factor) {
                                val p = out[srcY * (rw * scale4) + dx * factor + sx]
                                rr += (p shr 16) and 0xff
                                gg += (p shr 8) and 0xff
                                bb += p and 0xff
                            }
                        }
                        val n = (factor * factor).toFloat()
                        spx[dy * destW + dx] = (0xff shl 24) or
                            ((rr / n).roundToInt().coerceIn(0, 255) shl 16) or
                            ((gg / n).roundToInt().coerceIn(0, 255) shl 8) or
                            (bb / n).roundToInt().coerceIn(0, 255)
                    }
                }
                val ramp = max(1, overlap * scale)
                for (dy in 0 until destH) {
                    val gy = y0 * scale + dy
                    val wy = when {
                        y0 == 0 && dy < ramp -> (dy + 1f) / ramp
                        y0 + rh >= source.height && dy >= destH - ramp -> (destH - dy).toFloat() / ramp
                        else -> 1f
                    }
                    for (dx in 0 until destW) {
                        val gx = x0 * scale + dx
                        val wx = when {
                            x0 == 0 && dx < ramp -> (dx + 1f) / ramp
                            x0 + rw >= source.width && dx >= destW - ramp -> (destW - dx).toFloat() / ramp
                            else -> 1f
                        }
                        val wgt = (wx * wy).coerceIn(0.0001f, 4f)
                        val p = spx[dy * destW + dx]
                        val di = gy * outW + gx
                        accR[di] += ((p shr 16) and 0xff) * wgt
                        accG[di] += ((p shr 8) and 0xff) * wgt
                        accB[di] += (p and 0xff) * wgt
                        accW[di] += wgt
                    }
                }
                y0 += step
            }
            x0 += step
        }
        val outPx = IntArray(outW * outH)
        for (i in outPx.indices) {
            val wgt = if (accW[i] > 0f) accW[i] else 1f
            val r = (accR[i] / wgt).roundToInt().coerceIn(0, 255)
            val g = (accG[i] / wgt).roundToInt().coerceIn(0, 255)
            val b = (accB[i] / wgt).roundToInt().coerceIn(0, 255)
            outPx[i] = (0xff shl 24) or (r shl 16) or (g shl 8) or b
        }
        return Bitmap.createBitmap(outPx, outW, outH, Config.ARGB_8888)
    }

    private fun runEsrTile(session: OrtSession, tile: Bitmap, rw: Int, rh: Int): IntArray {
        val input = argbToRgbInput(tile, rw, rh, null, null)
        val ow = rw * 4
        val oh = rh * 4
        val count = ow * oh
        val planes = runFloats(session, input, longArrayOf(1, 3, rh.toLong(), rw.toLong()), count * 3)
        val out = IntArray(count)
        for (i in 0 until count) {
            val r = (planes[i].coerceIn(0f, 1f) * 255f).roundToInt()
            val g = (planes[count + i].coerceIn(0f, 1f) * 255f).roundToInt()
            val b = (planes[count * 2 + i].coerceIn(0f, 1f) * 255f).roundToInt()
            out[i] = (0xff shl 24) or (r shl 16) or (g shl 8) or b
        }
        return out
    }

    /**
     * Runs Retinexformer on a small proxy and returns a smooth per-pixel RGB gain map.
     * Applying the gain map preserves the original high-frequency texture.
     */
    @Synchronized
    fun lowLightGain(source: Bitmap, modelPath: File): LowLightGain {
        val maxSide = 256
        val scale = min(1f, maxSide.toFloat() / max(source.width, source.height))
        var pw = max(4, (source.width * scale).roundToInt())
        var ph = max(4, (source.height * scale).roundToInt())
        pw = ((pw + 3) / 4) * 4
        ph = ((ph + 3) / 4) * 4
        val proxy = Bitmap.createScaledBitmap(source, pw, ph, true)
        val pixels = IntArray(pw * ph)
        proxy.getPixels(pixels, 0, pw, 0, 0, pw, ph)
        proxy.recycle()
        val count = pw * ph
        val inputArr = FloatArray(count * 3)
        for (i in 0 until count) {
            val p = pixels[i]
            inputArr[i] = ((p shr 16) and 0xff) / 255f
            inputArr[count + i] = ((p shr 8) and 0xff) / 255f
            inputArr[count * 2 + i] = (p and 0xff) / 255f
        }
        val buffer = ByteBuffer.allocateDirect(count * 3 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        buffer.put(inputArr)
        buffer.rewind()
        val session = sessionFor(modelPath.absolutePath)
        val out = runFloats(session, buffer, longArrayOf(1, 3, ph.toLong(), pw.toLong()), count * 3)
        // Use the model only as an illumination estimate. Equal RGB gains preserve the
        // source photo's colour and make a red or magenta cast impossible.
        val gain = FloatArray(count) { i ->
            val inLum = (0.2126f * inputArr[i] + 0.7152f * inputArr[count + i] + 0.0722f * inputArr[count * 2 + i])
                .coerceAtLeast(0.02f)
            val outLum = (0.2126f * out[i] + 0.7152f * out[count + i] + 0.0722f * out[count * 2 + i])
            (outLum / inLum).coerceIn(0.75f, 2.6f)
        }
        return LowLightGain(pw, ph, blurSmall(gain, pw, ph))
    }

    private fun blurSmall(src: FloatArray, w: Int, h: Int): FloatArray {
        val out = src.copyOf()
        val tmp = FloatArray(w * h)
        val r = 2
        for (y in 0 until h) {
            for (x in 0 until w) {
                var sum = 0f
                var n = 0
                for (k in -r..r) {
                    val xx = (x + k).coerceIn(0, w - 1)
                    sum += out[y * w + xx]
                    n++
                }
                tmp[y * w + x] = sum / n
            }
        }
        for (x in 0 until w) {
            for (y in 0 until h) {
                var sum = 0f
                var n = 0
                for (k in -r..r) {
                    val yy = (y + k).coerceIn(0, h - 1)
                    sum += tmp[yy * w + x]
                    n++
                }
                out[y * w + x] = sum / n
            }
        }
        return out
    }
}
