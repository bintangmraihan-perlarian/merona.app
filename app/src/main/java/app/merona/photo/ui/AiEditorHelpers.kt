package app.merona.photo.ui

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.provider.MediaStore
import kotlin.math.max
import kotlin.math.roundToInt

internal fun sampleDepthAt(depth: Bitmap, nx: Float, ny: Float): Float {
    val w = depth.width
    val h = depth.height
    val cx = (nx.coerceIn(0f, 1f) * (w - 1)).roundToInt()
    val cy = (ny.coerceIn(0f, 1f) * (h - 1)).roundToInt()
    val values = ArrayList<Int>(9)
    for (dy in -1..1) for (dx in -1..1) {
        val x = (cx + dx).coerceIn(0, w - 1)
        val y = (cy + dy).coerceIn(0, h - 1)
        values.add(depth.getPixel(x, y) and 0xff)
    }
    values.sort()
    return values[values.size / 2] / 255f
}

/** Returns subject centroid (normalized) and median nearness (0..1, larger = nearer). */
internal fun subjectDepthInfo(matte: Bitmap, depth: Bitmap): Triple<Float, Float, Float>? {
    val w = minOf(matte.width, 256)
    val h = minOf(matte.height, 256)
    val m = if (matte.width == w && matte.height == h) matte else Bitmap.createScaledBitmap(matte, w, h, true)
    val d = if (depth.width == w && depth.height == h) depth else Bitmap.createScaledBitmap(depth, w, h, true)
    val mp = IntArray(w * h)
    val dp = IntArray(w * h)
    m.getPixels(mp, 0, w, 0, 0, w, h)
    d.getPixels(dp, 0, w, 0, 0, w, h)
    if (m !== matte) m.recycle()
    if (d !== depth) d.recycle()
    var cx = 0f
    var cy = 0f
    var count = 0f
    val depths = ArrayList<Float>()
    for (y in 0 until h) {
        for (x in 0 until w) {
            val i = y * w + x
            val a = ((mp[i] ushr 24) and 0xff) / 255f
            if (a > 0.5f) {
                cx += (x.toFloat() / (w - 1)) * a
                cy += (y.toFloat() / (h - 1)) * a
                count += a
                depths.add(((dp[i] and 0xff) / 255f))
            }
        }
    }
    if (count <= 0.001f || depths.isEmpty()) return null
    depths.sort()
    return Triple(cx / count, cy / count, depths[depths.size / 2])
}

internal fun skyFraction(mask: Bitmap): Float {
    val step = max(1, max(mask.width, mask.height) / 192)
    var sky = 0
    var total = 0
    var y = 0
    while (y < mask.height) {
        var x = 0
        while (x < mask.width) {
            val g = mask.getPixel(x, y) and 0xff
            if (g > 127) sky++
            total++
            x += step
        }
        y += step
    }
    return if (total > 0) sky.toFloat() / total else 0f
}

/** Returns median luma and highlight-clipped fraction on a small proxy. */
internal fun gradeStats(bitmap: Bitmap): Pair<Float, Float>? {
    return runCatching {
        val scale = minOf(1f, 96f / max(bitmap.width, bitmap.height))
        val w = (bitmap.width * scale).roundToInt().coerceAtLeast(1)
        val h = (bitmap.height * scale).roundToInt().coerceAtLeast(1)
        val proxy = if (w == bitmap.width && h == bitmap.height) bitmap
        else Bitmap.createScaledBitmap(bitmap, w, h, true)
        val px = IntArray(w * h)
        proxy.getPixels(px, 0, w, 0, 0, w, h)
        if (proxy !== bitmap) proxy.recycle()
        val luma = FloatArray(px.size)
        var clip = 0
        for (i in px.indices) {
            val p = px[i]
            val r = ((p shr 16) and 0xff) / 255f
            val g = ((p shr 8) and 0xff) / 255f
            val b = (p and 0xff) / 255f
            luma[i] = 0.2126f * r + 0.7152f * g + 0.0722f * b
            if (maxOf(r, g, b) >= 0.988f) clip++
        }
        luma.sort()
        val median = luma[(luma.size * 0.5f).toInt().coerceIn(0, luma.size - 1)]
        median to clip.toFloat() / luma.size
    }.getOrNull()
}

internal fun savePngToGallery(context: Context, bitmap: Bitmap, name: String): Boolean {
    return try {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Merona")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
        val stream = resolver.openOutputStream(uri) ?: return false
        stream.use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        }
        true
    } catch (_: Throwable) {
        false
    }
}
