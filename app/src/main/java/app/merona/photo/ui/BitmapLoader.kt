package app.merona.photo.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import uniffi.merona_core.Image
import uniffi.merona_core.imageOpen
import uniffi.merona_core.imageOpenHdr
import java.io.File
import java.nio.ByteBuffer

/** Result of decoding a photo into Merona's linear working buffer. */
data class OpenedPhoto(
    val image: Image,
    val origWidth: Int,
    val origHeight: Int,
    val isUltraHdr: Boolean,
)

/**
 * Decodes images with full 32-bit ARGB_8888 precision, automatic EXIF orientation,
 * and Android 14+ Ultra HDR Gain Map extraction when present.
 */
object BitmapLoader {

    fun openWorkingImage(
        context: Context,
        uri: Uri?,
        decodeMaxEdge: Int,
        workingMaxDim: UInt,
        useGainmap: Boolean = false,
    ): OpenedPhoto {
        val raw = if (uri != null) {
            val source = if (uri.scheme == "file") {
                val path = uri.path ?: error("Invalid file URI")
                ImageDecoder.createSource(File(path))
            } else {
                ImageDecoder.createSource(context.contentResolver, uri)
            }
            decodeSourceRaw(source, decodeMaxEdge)
        } else {
            decodeAsset(context, "sample-photo.jpg")
        }

        val origW = raw.width
        val origH = raw.height
        val sdrBmp = toSoftwareArgb8888(raw)
        val baseBuf = ByteBuffer.allocate(sdrBmp.byteCount)
        sdrBmp.copyPixelsToBuffer(baseBuf)

        val hasGm = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && raw.hasGainmap()

        // On Android 14+ (API 34+), read the embedded Ultra HDR Gain Map if present & enabled
        // so Merona's linear float GPU pipeline gets true highlight headroom (> 1.0).
        if (hasGm && useGainmap && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val gm = raw.gainmap
            if (gm != null) {
                val openedHdr = runCatching {
                    val gmRaw = extractGainmapRgba(gm.gainmapContents)
                    imageOpenHdr(
                        raw = baseBuf.array(),
                        width = origW.toUInt(),
                        height = origH.toUInt(),
                        gmRaw = gmRaw,
                        gmWidth = gm.gainmapContents.width.toUInt(),
                        gmHeight = gm.gainmapContents.height.toUInt(),
                        ratioMin = gm.ratioMin.toList(),
                        ratioMax = gm.ratioMax.toList(),
                        gamma = gm.gamma.toList(),
                        epsilonSdr = gm.epsilonSdr.toList(),
                        epsilonHdr = gm.epsilonHdr.toList(),
                        maxDim = workingMaxDim,
                    )
                }.getOrNull()
                if (openedHdr != null) {
                    return OpenedPhoto(openedHdr, origW, origH, isUltraHdr = true)
                }
            }
        }

        val sdrImage = imageOpen(
            raw = baseBuf.array(),
            width = origW.toUInt(),
            height = origH.toUInt(),
            maxDim = workingMaxDim,
        )
        return OpenedPhoto(sdrImage, origW, origH, isUltraHdr = hasGm)
    }

    /**
     * Converts a Gainmap bitmap to RGBA8 bytes. Most Android Ultra HDR gain maps are
     * single-channel ALPHA_8 — drawing ALPHA_8 onto a Canvas leaves RGB = 0, so we
     * expand ALPHA_8 bytes directly into (v, v, v, 255) RGBA!
     */
    private fun extractGainmapRgba(gmBmp: Bitmap): ByteArray {
        val soft = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && gmBmp.config == Bitmap.Config.HARDWARE) {
            gmBmp.copy(Bitmap.Config.ALPHA_8, false) ?: gmBmp.copy(Bitmap.Config.ARGB_8888, false)
        } else {
            gmBmp
        }
        if (soft.config == Bitmap.Config.ALPHA_8) {
            val w = soft.width
            val h = soft.height
            val alphaBuf = ByteBuffer.allocate(soft.byteCount)
            soft.copyPixelsToBuffer(alphaBuf)
            val src = alphaBuf.array()
            val rowBytes = soft.rowBytes
            val out = ByteArray(w * h * 4)
            var dst = 0
            for (y in 0 until h) {
                val rowStart = y * rowBytes
                for (x in 0 until w) {
                    val v = src[rowStart + x]
                    out[dst++] = v
                    out[dst++] = v
                    out[dst++] = v
                    out[dst++] = 0xFF.toByte()
                }
            }
            return out
        }
        val argb = toSoftwareArgb8888(soft)
        val buf = ByteBuffer.allocate(argb.byteCount)
        argb.copyPixelsToBuffer(buf)
        return buf.array()
    }

    private fun toSoftwareArgb8888(bmp: Bitmap): Bitmap {
        if (bmp.config == Bitmap.Config.ARGB_8888) return bmp
        // Works cleanly for ALPHA_8 (single-channel gain maps), RGB_565, RGBA_F16, etc.
        val out = Bitmap.createBitmap(bmp.width, bmp.height, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(bmp, 0f, 0f, null)
        return out
    }

    fun decodeUri(context: Context, uri: Uri, maxEdge: Int? = null): Bitmap {
        val source = if (uri.scheme == "file") {
            val path = uri.path ?: error("Invalid file URI")
            ImageDecoder.createSource(File(path))
        } else {
            ImageDecoder.createSource(context.contentResolver, uri)
        }
        return decodeSource(source, maxEdge)
    }

    fun decodeFile(file: File, maxEdge: Int? = null): Bitmap =
        decodeSource(ImageDecoder.createSource(file), maxEdge)

    fun decodeAsset(context: Context, assetName: String): Bitmap {
        val opts = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return context.assets.open(assetName).use {
            BitmapFactory.decodeStream(it, null, opts)
        } ?: error("Could not decode asset $assetName")
    }

    private fun decodeSourceRaw(source: ImageDecoder.Source, maxEdge: Int?): Bitmap {
        return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.isMutableRequired = false
            if (maxEdge != null && maxEdge > 0) {
                val w = info.size.width
                val h = info.size.height
                val longest = maxOf(w, h)
                if (longest > maxEdge) {
                    val scale = maxEdge.toFloat() / longest.toFloat()
                    decoder.setTargetSize(
                        (w * scale).toInt().coerceAtLeast(1),
                        (h * scale).toInt().coerceAtLeast(1),
                    )
                }
            }
        }
    }

    private fun decodeSource(source: ImageDecoder.Source, maxEdge: Int?): Bitmap =
        toSoftwareArgb8888(decodeSourceRaw(source, maxEdge))
}
