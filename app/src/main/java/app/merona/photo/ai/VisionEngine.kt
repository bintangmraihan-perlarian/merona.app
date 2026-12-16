package app.merona.photo.ai

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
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


    /** SlimSAM promptable object selection from a normalized tap point. */
    @Synchronized
    fun selectObject(source: Bitmap, encoderPath: File, decoderPath: File, nx: Float, ny: Float): Bitmap {
        val w = source.width; val h = source.height
        val scale = 1024f / max(w, h)
        val nw = (w * scale).roundToInt().coerceAtLeast(1)
        val nh = (h * scale).roundToInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(source, nw, nh, true)
        val pixels = IntArray(nw * nh)
        scaled.getPixels(pixels, 0, nw, 0, 0, nw, nh)
        if (scaled !== source) scaled.recycle()
        val mean = floatArrayOf(0.485f, 0.456f, 0.406f)
        val std = floatArrayOf(0.229f, 0.224f, 0.225f)
        val count = 1024 * 1024
        val buffer = ByteBuffer.allocateDirect(count * 3 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        val vals = FloatArray(count * 3)
        val padVals = floatArrayOf(-mean[0] / std[0], -mean[1] / std[1], -mean[2] / std[2])
        for (y in 0 until 1024) {
            for (x in 0 until 1024) {
                val i = y * 1024 + x
                if (x < nw && y < nh) {
                    val p = pixels[y * nw + x]
                    vals[i] = (((p shr 16) and 0xff) / 255f - mean[0]) / std[0]
                    vals[count + i] = (((p shr 8) and 0xff) / 255f - mean[1]) / std[1]
                    vals[count * 2 + i] = ((p and 0xff) / 255f - mean[2]) / std[2]
                } else {
                    vals[i] = padVals[0]; vals[count + i] = padVals[1]; vals[count * 2 + i] = padVals[2]
                }
            }
        }
        buffer.put(vals); buffer.rewind()
        val encoder = sessionFor(encoderPath.absolutePath)
        val encInputName = encoder.inputNames.first()
        val embedCount = 256 * 64 * 64
        lateinit var emb: FloatArray
        lateinit var pos: FloatArray
        OnnxTensor.createTensor(environment, buffer, longArrayOf(1, 3, 1024, 1024)).use { input ->
            encoder.run(mapOf(encInputName to input)).use { res ->
                (res.get(0) as OnnxTensor).floatBuffer.also { it.rewind(); emb = FloatArray(embedCount); it.get(emb) }
                (res.get(1) as OnnxTensor).floatBuffer.also { it.rewind(); pos = FloatArray(embedCount); it.get(pos) }
            }
        }
        val decoder = sessionFor(decoderPath.absolutePath)
        val ptX = nx.coerceIn(0f, 1f) * w * scale
        val ptY = ny.coerceIn(0f, 1f) * h * scale
        val ptsBuf = ByteBuffer.allocateDirect(8).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(ptX); put(ptY); rewind() }
        val labBuf = ByteBuffer.allocateDirect(8).order(ByteOrder.nativeOrder()).asLongBuffer().apply { put(1L); rewind() }
        val pts = OnnxTensor.createTensor(environment, ptsBuf, longArrayOf(1, 1, 1, 2))
        val labels = OnnxTensor.createTensor(environment, labBuf, longArrayOf(1, 1, 1))
        val embBuf = ByteBuffer.allocateDirect(embedCount * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(emb); rewind() }
        val posBuf = ByteBuffer.allocateDirect(embedCount * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(pos); rewind() }
        val embT = OnnxTensor.createTensor(environment, embBuf, longArrayOf(1, 256, 64, 64))
        val posT = OnnxTensor.createTensor(environment, posBuf, longArrayOf(1, 256, 64, 64))
        try {
            decoder.run(mapOf(
                "input_points" to pts,
                "input_labels" to labels,
                "image_embeddings" to embT,
                "image_positional_embeddings" to posT,
            )).use { res ->
                val scores = (res.get(0) as OnnxTensor).floatBuffer.let { fb -> fb.rewind(); FloatArray(3).also { fb.get(it) } }
                val maskCount = 3 * 256 * 256
                val logits = (res.get(1) as OnnxTensor).floatBuffer.let { fb -> fb.rewind(); FloatArray(maskCount).also { fb.get(it) } }
                var best = 0
                for (k in 1..2) if (scores[k] > scores[best]) best = k
                val px = IntArray(256 * 256) { i ->
                    val v = logits[best * 65536 + i]
                    val a = ((v.coerceIn(-6f, 6f) / 6f + 0.5f) * 255f).roundToInt().coerceIn(0, 255)
                    (a shl 24) or 0x00ffffff
                }
                val mask = Bitmap.createBitmap(px, 256, 256, Config.ARGB_8888)
                val cropW = max(1, (nw / 1024f * 256f).roundToInt()).coerceAtMost(256)
                val cropH = max(1, (nh / 1024f * 256f).roundToInt()).coerceAtMost(256)
                val crop = Bitmap.createBitmap(mask, 0, 0, cropW, cropH)
                mask.recycle()
                val out = Bitmap.createScaledBitmap(crop, w, h, true)
                crop.recycle()
                return out
            }
        } finally {
            pts.close(); labels.close(); embT.close(); posT.close()
        }
    }

    /** Real-ESRGAN tiled upscaling. scale is the requested output scale, modelScale is native. */
    @Synchronized
    fun upscale(source: Bitmap, modelPath: File, scale: Int, modelScale: Int = 4): Bitmap {
        val session = sessionFor(modelPath.absolutePath)
        val outW = (source.width * scale).coerceAtLeast(1)
        val outH = (source.height * scale).coerceAtLeast(1)
        val outBmp = Bitmap.createBitmap(outW, outH, Config.ARGB_8888)
        val canvas = AndroidCanvas(outBmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val tile = if (modelScale == 2) 256 else 384
        val overlap = if (modelScale == 2) 32 else 48
        val step = tile - overlap
        var x0 = 0
        while (x0 < source.width) {
            var y0 = 0
            while (y0 < source.height) {
                val rw = min(tile, source.width - x0)
                val rh = min(tile, source.height - y0)
                val region = if (rw == source.width && rh == source.height) source
                else Bitmap.createBitmap(source, x0, y0, rw, rh)
                val native = runEsrTile(session, region, rw, rh, modelScale)
                if (region !== source) region.recycle()
                val destW = rw * scale
                val destH = rh * scale
                val factor = modelScale / scale
                val spx = IntArray(destW * destH)
                for (dy in 0 until destH) {
                    for (dx in 0 until destW) {
                        var rr = 0f; var gg = 0f; var bb = 0f
                        for (sy in 0 until factor) {
                            val srcY = dy * factor + sy
                            for (sx in 0 until factor) {
                                val p = native[srcY * (rw * modelScale) + dx * factor + sx]
                                rr += (p shr 16) and 0xff
                                gg += (p shr 8) and 0xff
                                bb += p and 0xff
                            }
                        }
                        val n = (factor * factor).toFloat()
                        spx[dy * destW + dx] = (255 shl 24) or
                            ((rr / n).roundToInt().coerceIn(0, 255) shl 16) or
                            ((gg / n).roundToInt().coerceIn(0, 255) shl 8) or
                            (bb / n).roundToInt().coerceIn(0, 255)
                    }
                }
                // Draw each new tile over the opaque previous image, feathered only on the
                // left and top overlapping edges. Memory stays bounded to one tile.
                val ramp = max(1, overlap * scale)
                if (x0 > 0 || y0 > 0) {
                    for (dy in 0 until destH) {
                        val wy = if (y0 > 0 && dy < ramp) (dy + 1f) / ramp else 1f
                        for (dx in 0 until destW) {
                            val wx = if (x0 > 0 && dx < ramp) (dx + 1f) / ramp else 1f
                            val a = (wx * wy).coerceIn(0f, 1f)
                            val i = dy * destW + dx
                            val p = spx[i]
                            spx[i] = (((a * 255f).roundToInt().coerceIn(0, 255)) shl 24) or (p and 0x00ffffff)
                        }
                    }
                }
                val tileBmp = Bitmap.createBitmap(spx, destW, destH, Config.ARGB_8888)
                canvas.drawBitmap(tileBmp, (x0 * scale).toFloat(), (y0 * scale).toFloat(), paint)
                tileBmp.recycle()
                y0 += step
            }
            x0 += step
        }
        return outBmp
    }

    private fun runEsrTile(session: OrtSession, tile: Bitmap, rw: Int, rh: Int, modelScale: Int): IntArray {
        val input = argbToRgbInput(tile, rw, rh, null, null)
        val ow = rw * modelScale
        val oh = rh * modelScale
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
