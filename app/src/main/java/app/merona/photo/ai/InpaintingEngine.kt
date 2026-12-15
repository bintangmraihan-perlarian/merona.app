package app.merona.photo.ai

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.graphics.Bitmap
import android.graphics.Bitmap.Config
import android.graphics.Matrix
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A model result plus the source rectangle it belongs to. */
data class InpaintPatch(
    val bitmap: Bitmap,
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int,
)

/**
 * Runs the downloaded inpainting graph on a single crop around the painted
 * area. Pixel blending back into the linear working image happens in Rust;
 * this class only handles model input and output.
 */
object InpaintingEngine {
    private const val TILE = 512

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

    suspend fun inpaint(
        model: InpaintModel,
        modelPath: File,
        source: Bitmap,
        mask: Bitmap,
        variant: Int = 0,
    ): InpaintPatch = withContext(Dispatchers.Default) {
        if (!modelPath.isFile) {
            throw IllegalStateException("${model.name} is not installed")
        }
        if (min(source.width, source.height) < 64) {
            throw IllegalStateException("This photo is too small for object removal")
        }
        val bounds = maskBounds(mask)
            ?: throw IllegalStateException("Paint over the object first")
        val crop = cropAround(source, bounds)
        val turns = ((variant % 4) + 4) % 4

        val sourceCrop = Bitmap.createBitmap(source, crop.x, crop.y, crop.size, crop.size)
        val maskCrop = Bitmap.createBitmap(mask, crop.x, crop.y, crop.size, crop.size)
        val rotatedSource = rotate(sourceCrop, turns * 90f)
        val rotatedMask = rotate(maskCrop, turns * 90f)

        val painted = try {
            when (model.runtime) {
                InpaintRuntime.MIGAN_PIPELINE -> runMigan(
                    sessionFor(modelPath.absolutePath),
                    rotatedSource,
                    rotatedMask,
                )

                InpaintRuntime.LAMA_512 -> runFloat(
                    sessionFor(modelPath.absolutePath),
                    rotatedSource,
                    rotatedMask,
                    model.outputScale,
                )
            }
        } catch (error: OutOfMemoryError) {
            close()
            throw IllegalStateException(
                "Not enough memory for ${model.name}. Try a smaller selection or MI-GAN.",
                error,
            )
        } catch (error: Exception) {
            throw IllegalStateException("${model.name} could not run: ${error.message}", error)
        }

        val upright = rotate(painted, -(turns * 90f))
        val scaled = if (upright.width != crop.size || upright.height != crop.size) {
            Bitmap.createScaledBitmap(upright, crop.size, crop.size, true)
        } else {
            upright
        }
        val feather = featherAlpha(maskCrop)
        val pixels = IntArray(crop.size * crop.size)
        scaled.getPixels(pixels, 0, crop.size, 0, 0, crop.size, crop.size)
        for (i in pixels.indices) {
            val alpha = feather[i].toInt() and 0xff
            pixels[i] = (pixels[i] and 0x00ffffff) or (alpha shl 24)
        }
        val patch = Bitmap.createBitmap(pixels, crop.size, crop.size, Config.ARGB_8888)
        InpaintPatch(patch, crop.x, crop.y, crop.size, crop.size)
    }

    private data class Crop(val x: Int, val y: Int, val size: Int)

    private data class Bounds(val left: Int, val top: Int, val right: Int, val bottom: Int)

    private fun maskBounds(mask: Bitmap): Bounds? {
        val width = mask.width
        val height = mask.height
        val pixels = IntArray(width * height)
        mask.getPixels(pixels, 0, width, 0, 0, width, height)
        var left = width
        var top = height
        var right = -1
        var bottom = -1
        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                val alpha = pixels[row + x] ushr 24
                if (alpha > 24) {
                    if (x < left) left = x
                    if (x > right) right = x
                    if (y < top) top = y
                    if (y > bottom) bottom = y
                }
            }
        }
        if (right < left || bottom < top) return null
        return Bounds(left, top, right, bottom)
    }

    private fun cropAround(source: Bitmap, bounds: Bounds): Crop {
        val objectW = bounds.right - bounds.left + 1
        val objectH = bounds.bottom - bounds.top + 1
        val margin = max(32, (max(objectW, objectH) * 0.35f).toInt())
        val limit = min(source.width, source.height)
        var size = min(max(objectW, objectH) + margin * 2, limit)
        size = max(64, size)
        val centerX = bounds.left + objectW / 2
        val centerY = bounds.top + objectH / 2
        val x = (centerX - size / 2).coerceIn(0, source.width - size)
        val y = (centerY - size / 2).coerceIn(0, source.height - size)
        return Crop(x, y, size)
    }

    private fun rotate(bitmap: Bitmap, degrees: Float): Bitmap {
        if (degrees == 0f) return bitmap
        val matrix = Matrix().apply { postRotate(degrees) }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    private fun runMigan(session: OrtSession, source: Bitmap, mask: Bitmap): Bitmap {
        val resized = Bitmap.createScaledBitmap(source, TILE, TILE, true)
        val maskResized = Bitmap.createScaledBitmap(mask, TILE, TILE, true)
        val pixels = IntArray(TILE * TILE)
        resized.getPixels(pixels, 0, TILE, 0, 0, TILE, TILE)
        val maskPixels = IntArray(TILE * TILE)
        maskResized.getPixels(maskPixels, 0, TILE, 0, 0, TILE, TILE)

        val count = TILE * TILE
        val imageBuffer = ByteBuffer.allocateDirect(count * 3).order(ByteOrder.nativeOrder())
        for (channel in 0..2) {
            val shift = 16 - channel * 8
            for (i in 0 until count) {
                imageBuffer.put(((pixels[i] shr shift) and 0xff).toByte())
            }
        }
        imageBuffer.rewind()

        val maskBuffer = ByteBuffer.allocateDirect(count).order(ByteOrder.nativeOrder())
        for (i in 0 until count) {
            maskBuffer.put(if ((maskPixels[i] ushr 24) > 96) 255.toByte() else 0)
        }
        maskBuffer.rewind()

        val shape = longArrayOf(1, 3, TILE.toLong(), TILE.toLong())
        val maskShape = longArrayOf(1, 1, TILE.toLong(), TILE.toLong())
        OnnxTensor.createTensor(environment, imageBuffer, shape, OnnxJavaType.UINT8).use { imageTensor ->
            OnnxTensor.createTensor(environment, maskBuffer, maskShape, OnnxJavaType.UINT8).use { maskTensor ->
                session.run(mapOf("image" to imageTensor, "mask" to maskTensor)).use { result ->
                    val output = result.get(0) as OnnxTensor
                    val buffer: ByteBuffer = output.getByteBuffer()
                    buffer.rewind()
                    // The graph returns NCHW: one full R plane, then G, then B.
                    val planes = ByteArray(count * 3)
                    buffer.get(planes)
                    val out = IntArray(count)
                    for (i in 0 until count) {
                        val r = planes[i].toInt() and 0xff
                        val g = planes[count + i].toInt() and 0xff
                        val b = planes[count * 2 + i].toInt() and 0xff
                        out[i] = (0xff shl 24) or (r shl 16) or (g shl 8) or b
                    }
                    return Bitmap.createBitmap(out, TILE, TILE, Config.ARGB_8888)
                }
            }
        }
    }

    private fun runFloat(
        session: OrtSession,
        source: Bitmap,
        mask: Bitmap,
        outputScale: Float,
    ): Bitmap {
        val resized = Bitmap.createScaledBitmap(source, TILE, TILE, true)
        val maskResized = Bitmap.createScaledBitmap(mask, TILE, TILE, true)
        val pixels = IntArray(TILE * TILE)
        resized.getPixels(pixels, 0, TILE, 0, 0, TILE, TILE)
        val maskPixels = IntArray(TILE * TILE)
        maskResized.getPixels(maskPixels, 0, TILE, 0, 0, TILE, TILE)

        val count = TILE * TILE
        val imageBuffer: FloatBuffer = ByteBuffer.allocateDirect(count * 3 * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
        for (channel in 0..2) {
            val shift = 16 - channel * 8
            for (i in 0 until count) {
                imageBuffer.put(((pixels[i] shr shift) and 0xff) / 255f)
            }
        }
        imageBuffer.rewind()

        val maskBuffer: FloatBuffer = ByteBuffer.allocateDirect(count * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
        for (i in 0 until count) {
            maskBuffer.put(if ((maskPixels[i] ushr 24) > 96) 1f else 0f)
        }
        maskBuffer.rewind()

        val shape = longArrayOf(1, 3, TILE.toLong(), TILE.toLong())
        val maskShape = longArrayOf(1, 1, TILE.toLong(), TILE.toLong())
        OnnxTensor.createTensor(environment, imageBuffer, shape).use { imageTensor ->
            OnnxTensor.createTensor(environment, maskBuffer, maskShape).use { maskTensor ->
                session.run(mapOf("image" to imageTensor, "mask" to maskTensor)).use { result ->
                    val output = result.get(0) as OnnxTensor
                    val buffer: FloatBuffer = output.getFloatBuffer()
                    buffer.rewind()
                    // The graph returns NCHW: one full R plane, then G, then B.
                    val planes = FloatArray(count * 3)
                    buffer.get(planes)
                    val out = IntArray(count)
                    for (i in 0 until count) {
                        val r = (planes[i] * outputScale).coerceIn(0f, 255f).toInt()
                        val g = (planes[count + i] * outputScale).coerceIn(0f, 255f).toInt()
                        val b = (planes[count * 2 + i] * outputScale).coerceIn(0f, 255f).toInt()
                        out[i] = (0xff shl 24) or (r shl 16) or (g shl 8) or b
                    }
                    return Bitmap.createBitmap(out, TILE, TILE, Config.ARGB_8888)
                }
            }
        }
    }

    /**
     * Softens the painted mask so the patch edge does not leave a hard seam.
     * Inside the mask stays opaque; a short blur is allowed to spill a few
     * pixels outside, which is what hides the crop boundary.
     */
    private fun featherAlpha(mask: Bitmap): ByteArray {
        val width = mask.width
        val height = mask.height
        val count = width * height
        val pixels = IntArray(count)
        mask.getPixels(pixels, 0, width, 0, 0, width, height)
        val src = IntArray(count) { if ((pixels[it] ushr 24) > 96) 255 else 0 }
        val radius = (min(width, height) / 160).coerceIn(2, 16)
        val kernel = radius * 2 + 1
        val temp = IntArray(count)

        for (y in 0 until height) {
            val row = y * width
            var sum = 0
            for (i in -radius until width + radius) {
                val add = i + radius
                if (add in 0 until width) sum += src[row + add]
                val remove = i - radius - 1
                if (remove in 0 until width) sum -= src[row + remove]
                if (i in 0 until width) temp[row + i] = sum / kernel
            }
        }

        val alpha = ByteArray(count)
        for (x in 0 until width) {
            var sum = 0
            for (i in -radius until height + radius) {
                val add = i + radius
                if (add in 0 until height) sum += temp[add * width + x]
                val remove = i - radius - 1
                if (remove in 0 until height) sum -= temp[remove * width + x]
                if (i in 0 until height) {
                    val index = i * width + x
                    val v = sum / kernel
                    alpha[index] = max(src[index], v).toByte()
                }
            }
        }
        return alpha
    }
}
