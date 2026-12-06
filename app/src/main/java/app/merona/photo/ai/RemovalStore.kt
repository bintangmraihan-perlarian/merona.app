package app.merona.photo.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.util.UUID
import kotlin.math.roundToInt
import org.json.JSONArray
import org.json.JSONObject
import uniffi.merona_core.Image
import uniffi.merona_core.imageApplyPatch

/**
 * One accepted object removal. Coordinates are in the working image the mask
 * was painted on; [sourceWidth] and [sourceHeight] let the patch scale to the
 * full-resolution export later.
 */
data class RemovalOp(
    val id: String,
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int,
    val sourceWidth: Int,
    val sourceHeight: Int,
    val modelId: String,
    val createdAt: Long,
    val patchFile: File,
)

object RemovalStore {
    private const val INDEX = "removals.json"

    fun load(context: Context, photoName: String): List<RemovalOp> {
        val dir = dir(context, photoName)
        val index = File(dir, INDEX)
        if (!index.isFile) return emptyList()
        return runCatching {
            val array = JSONArray(index.readText())
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    val id = obj.getString("id")
                    val patch = File(dir, "$id.png")
                    if (!patch.isFile) continue
                    add(
                        RemovalOp(
                            id = id,
                            x = obj.getInt("x"),
                            y = obj.getInt("y"),
                            width = obj.getInt("width"),
                            height = obj.getInt("height"),
                            sourceWidth = obj.optInt("sourceWidth", 0),
                            sourceHeight = obj.optInt("sourceHeight", 0),
                            modelId = obj.optString("modelId", ""),
                            createdAt = obj.optLong("createdAt", 0L),
                            patchFile = patch,
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun save(context: Context, photoName: String, ops: List<RemovalOp>) {
        val dir = dir(context, photoName).apply { mkdirs() }
        val array = JSONArray()
        ops.forEach { op ->
            array.put(
                JSONObject().apply {
                    put("id", op.id)
                    put("x", op.x)
                    put("y", op.y)
                    put("width", op.width)
                    put("height", op.height)
                    put("sourceWidth", op.sourceWidth)
                    put("sourceHeight", op.sourceHeight)
                    put("modelId", op.modelId)
                    put("createdAt", op.createdAt)
                },
            )
        }
        val temp = File(dir, "$INDEX.tmp")
        temp.writeText(array.toString())
        if (!temp.renameTo(File(dir, INDEX))) {
            File(dir, INDEX).writeText(array.toString())
            temp.delete()
        }
    }

    fun savePatch(context: Context, photoName: String, patch: Bitmap): Pair<String, File> {
        val dir = dir(context, photoName).apply { mkdirs() }
        val id = UUID.randomUUID().toString().take(8)
        val file = File(dir, "$id.png")
        file.outputStream().use { output ->
            if (!patch.compress(Bitmap.CompressFormat.PNG, 100, output)) {
                error("Could not store the removal patch")
            }
        }
        return id to file
    }

    fun deletePhoto(context: Context, photoName: String) {
        dir(context, photoName).deleteRecursively()
    }

    /** Removes patch files that are no longer referenced by the accepted list. */
    fun cleanup(context: Context, photoName: String, keep: List<RemovalOp>) {
        val dir = dir(context, photoName)
        if (!dir.isDirectory) return
        val keepIds = keep.map { it.id }.toSet()
        dir.listFiles()?.forEach { file ->
            if (file.name.endsWith(".png") && file.nameWithoutExtension !in keepIds) {
                file.delete()
            }
        }
    }

    /**
     * Applies stored patches in order to a freshly decoded image. The rect is
     * scaled when the decoded image is larger than the working copy that was
     * painted on, which is how a 2560 px edit lands on a 4096 px export.
     */
    fun applyTo(base: Image, ops: List<RemovalOp>): Image {
        if (ops.isEmpty()) return base
        val baseW = base.width().toInt()
        val baseH = base.height().toInt()
        if (baseW <= 0 || baseH <= 0) return base
        var current = base
        for (op in ops) {
            val patch = runCatching { BitmapFactory.decodeFile(op.patchFile.path) }.getOrNull() ?: continue
            val sourceW = op.sourceWidth.takeIf { it > 0 } ?: baseW
            val sourceH = op.sourceHeight.takeIf { it > 0 } ?: baseH
            val scaleX = baseW.toFloat() / sourceW.toFloat()
            val scaleY = baseH.toFloat() / sourceH.toFloat()
            val x = (op.x * scaleX).roundToInt().coerceIn(0, baseW - 1)
            val y = (op.y * scaleY).roundToInt().coerceIn(0, baseH - 1)
            val width = (op.width * scaleX).roundToInt().coerceIn(1, baseW - x)
            val height = (op.height * scaleY).roundToInt().coerceIn(1, baseH - y)
            val scaled = if (patch.width != width || patch.height != height) {
                Bitmap.createScaledBitmap(patch, width, height, true)
            } else {
                patch
            }
            current = runCatching {
                imageApplyPatch(
                    current,
                    bitmapToRgba(scaled),
                    x.toUInt(),
                    y.toUInt(),
                    width.toUInt(),
                    height.toUInt(),
                )
            }.getOrElse { current }
        }
        return current
    }

    /**
     * Straight (non-premultiplied) RGBA bytes. `copyPixelsToBuffer` would give
     * premultiplied values for a bitmap with alpha, which darkens feather edges
     * once the core multiplies by alpha again.
     */
    fun bitmapToRgba(bitmap: Bitmap): ByteArray {
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        val out = ByteArray(width * height * 4)
        var index = 0
        for (pixel in pixels) {
            out[index++] = ((pixel shr 16) and 0xff).toByte()
            out[index++] = ((pixel shr 8) and 0xff).toByte()
            out[index++] = (pixel and 0xff).toByte()
            out[index++] = (pixel ushr 24).toByte()
        }
        return out
    }

    private fun dir(context: Context, photoName: String): File {
        val safe = photoName.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "photo" }.take(96)
        return File(File(context.filesDir, "retouch"), safe)
    }
}
