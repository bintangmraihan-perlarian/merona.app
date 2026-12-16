package app.merona.photo.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import org.json.JSONArray
import org.json.JSONObject
import uniffi.merona_core.imageOpen
import uniffi.merona_core.imageRender
import app.merona.photo.ui.editFromLocal
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class RegionMaskSpec(
    val source: String = "brush",
    val strokes: List<RegionStroke> = emptyList(),
    val gradX1: Float = 0.3f,
    val gradY1: Float = 0.2f,
    val gradX2: Float = 0.7f,
    val gradY2: Float = 0.8f,
    val colorR: Float = 0.35f,
    val colorG: Float = 0.55f,
    val colorB: Float = 0.85f,
    val colorTolerance: Float = 0.28f,
    val lumaLow: Float = 0f,
    val lumaHigh: Float = 1f,
    val lumaFeather: Float = 0.2f,
    val selectX: Float = 0.5f,
    val selectY: Float = 0.5f,
    val invert: Boolean = false,
    val feather: Float = 0.35f,
)

data class LocalEdit(
    val exposure: Float = 0f,
    val contrast: Float = 0f,
    val highlights: Float = 0f,
    val shadows: Float = 0f,
    val whites: Float = 0f,
    val blacks: Float = 0f,
    val temperature: Float = 0f,
    val tint: Float = 0f,
    val vibrance: Float = 0f,
    val saturation: Float = 0f,
    val grayscale: Boolean = false,
    val splitShadowHue: Float = 0f,
    val splitShadowSat: Float = 0f,
    val splitHighlightHue: Float = 0f,
    val splitHighlightSat: Float = 0f,
    val gradeMidtoneHue: Float = 0f,
    val gradeMidtoneSat: Float = 0f,
    val texture: Float = 0f,
    val clarity: Float = 0f,
    val dehaze: Float = 0f,
    val glow: Float = 0f,
    val grain: Float = 0f,
    val grainSize: Float = 0.25f,
    val grainRoughness: Float = 0.5f,
    val sharpening: Float = 0f,
    val noiseReduction: Float = 0f,
    val colorNoiseReduction: Float = 0f,
    val blur: Float = 0f,
    val hslHue: List<Float> = List(8) { 0f },
    val hslSat: List<Float> = List(8) { 0f },
    val hslLum: List<Float> = List(8) { 0f },
    val curveX: List<Float> = emptyList(),
    val curveY: List<Float> = emptyList(),
    val curveRedX: List<Float> = emptyList(),
    val curveRedY: List<Float> = emptyList(),
    val curveGreenX: List<Float> = emptyList(),
    val curveGreenY: List<Float> = emptyList(),
    val curveBlueX: List<Float> = emptyList(),
    val curveBlueY: List<Float> = emptyList(),
) {
    val isActive: Boolean
        get() = listOf(
            exposure, contrast, highlights, shadows, whites, blacks, temperature, tint,
            vibrance, saturation, splitShadowHue, splitShadowSat, splitHighlightHue,
            splitHighlightSat, gradeMidtoneHue, gradeMidtoneSat, texture, clarity, dehaze,
            glow, grain, sharpening, noiseReduction, colorNoiseReduction, blur,
        ).any { kotlin.math.abs(it) > 0.0005f } || grayscale ||
            hslHue.any { it != 0f } || hslSat.any { it != 0f } || hslLum.any { it != 0f } ||
            curveX.isNotEmpty() || curveRedX.isNotEmpty() || curveGreenX.isNotEmpty() || curveBlueX.isNotEmpty()
}

data class EditRegion(
    val id: String,
    val name: String,
    val color: String = "#FF5A5F",
    val overlayAlpha: Float = 0.45f,
    val visible: Boolean = true,
    val opacity: Float = 1f,
    val mask: RegionMaskSpec = RegionMaskSpec(),
    val edit: LocalEdit = LocalEdit(),
)

private val RegionColors = listOf("#FF5A5F", "#5AC8FA", "#4CD964", "#FFCC00", "#BF5AF2", "#FF9F0A")

object RegionStore {
    private const val DIR = "regions"

    fun safeName(photoName: String): String = AiStore.safeName(photoName)

    fun file(context: Context, photoName: String): File =
        File(File(context.filesDir, DIR).apply { mkdirs() }, "${safeName(photoName)}.json")

    fun load(context: Context, photoName: String): List<EditRegion> {
        val f = file(context, photoName)
        if (!f.isFile) return emptyList()
        return runCatching { parse(JSONArray(f.readText())) }.getOrDefault(emptyList())
    }

    fun save(context: Context, photoName: String, regions: List<EditRegion>) {
        runCatching { file(context, photoName).writeText(encode(regions).toString()) }
    }

    fun newRegion(index: Int): EditRegion = EditRegion(
        id = "r${System.currentTimeMillis().toString(36)}${index}",
        name = "Region $index",
        color = RegionColors[(index - 1).coerceAtLeast(0) % RegionColors.size],
    )

    fun autoFile(context: Context, photoName: String, regionId: String, source: String): File =
        File(AiStore.cacheDir(context, photoName), "region_${AiStore.safeName(regionId)}_$source.png")

    fun copyEdit(src: EditRegion, index: Int): EditRegion = src.copy(
        id = "r${System.currentTimeMillis().toString(36)}$index",
        name = "${src.name} copy",
        color = RegionColors[(index - 1).coerceAtLeast(0) % RegionColors.size],
        mask = src.mask.copy(strokes = emptyList()),
    )
}

private fun encode(regions: List<EditRegion>): JSONArray {
    val arr = JSONArray()
    regions.forEach { r ->
        val o = JSONObject()
        o.put("id", r.id); o.put("name", r.name); o.put("color", r.color)
        o.put("overlayAlpha", r.overlayAlpha.toDouble()); o.put("visible", r.visible)
        o.put("opacity", r.opacity.toDouble())
        val m = r.mask
        val mo = JSONObject()
        mo.put("source", m.source); mo.put("gradX1", m.gradX1.toDouble())
        mo.put("gradY1", m.gradY1.toDouble()); mo.put("gradX2", m.gradX2.toDouble())
        mo.put("gradY2", m.gradY2.toDouble()); mo.put("colorR", m.colorR.toDouble())
        mo.put("colorG", m.colorG.toDouble()); mo.put("colorB", m.colorB.toDouble())
        mo.put("colorTolerance", m.colorTolerance.toDouble()); mo.put("lumaLow", m.lumaLow.toDouble())
        mo.put("lumaHigh", m.lumaHigh.toDouble()); mo.put("lumaFeather", m.lumaFeather.toDouble())
        mo.put("selectX", m.selectX.toDouble()); mo.put("selectY", m.selectY.toDouble())
        mo.put("invert", m.invert); mo.put("feather", m.feather.toDouble())
        val sa = JSONArray()
        m.strokes.forEach { s ->
            val so = JSONObject(); so.put("radius", s.radius.toDouble()); so.put("add", s.add)
            val pts = JSONArray()
            s.points.forEach { pts.put(JSONArray().put(it.first.toDouble()).put(it.second.toDouble())) }
            so.put("points", pts); sa.put(so)
        }
        mo.put("strokes", sa); o.put("mask", mo)
        o.put("edit", editToJson(r.edit))
        arr.put(o)
    }
    return arr
}

private fun parse(arr: JSONArray): List<EditRegion> {
    val out = ArrayList<EditRegion>()
    for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        val mo = o.optJSONObject("mask") ?: JSONObject()
        val strokes = ArrayList<RegionStroke>()
        val sa = mo.optJSONArray("strokes") ?: JSONArray()
        for (j in 0 until sa.length()) {
            val so = sa.optJSONObject(j) ?: continue
            val pts = ArrayList<Pair<Float, Float>>()
            val pa = so.optJSONArray("points") ?: JSONArray()
            for (k in 0 until pa.length()) {
                val p = pa.optJSONArray(k) ?: continue
                pts.add(p.optDouble(0, 0.0).toFloat() to p.optDouble(1, 0.0).toFloat())
            }
            strokes.add(RegionStroke(pts, so.optDouble("radius", 0.05).toFloat(), so.optBoolean("add", true)))
        }
        val mask = RegionMaskSpec(
            source = mo.optString("source", "brush"),
            strokes = strokes,
            gradX1 = mo.optDouble("gradX1", 0.3).toFloat(),
            gradY1 = mo.optDouble("gradY1", 0.2).toFloat(),
            gradX2 = mo.optDouble("gradX2", 0.7).toFloat(),
            gradY2 = mo.optDouble("gradY2", 0.8).toFloat(),
            colorR = mo.optDouble("colorR", 0.35).toFloat(),
            colorG = mo.optDouble("colorG", 0.55).toFloat(),
            colorB = mo.optDouble("colorB", 0.85).toFloat(),
            colorTolerance = mo.optDouble("colorTolerance", 0.28).toFloat(),
            lumaLow = mo.optDouble("lumaLow", 0.0).toFloat(),
            lumaHigh = mo.optDouble("lumaHigh", 1.0).toFloat(),
            lumaFeather = mo.optDouble("lumaFeather", 0.2).toFloat(),
            selectX = mo.optDouble("selectX", 0.5).toFloat(),
            selectY = mo.optDouble("selectY", 0.5).toFloat(),
            invert = mo.optBoolean("invert", false),
            feather = mo.optDouble("feather", 0.35).toFloat(),
        )
        out.add(
            EditRegion(
                id = o.optString("id", "r$i"),
                name = o.optString("name", "Region ${i + 1}"),
                color = o.optString("color", RegionColors[i % RegionColors.size]),
                overlayAlpha = o.optDouble("overlayAlpha", 0.45).toFloat(),
                visible = o.optBoolean("visible", true),
                opacity = o.optDouble("opacity", 1.0).toFloat(),
                mask = mask,
                edit = editFromJson(o.optJSONObject("edit") ?: JSONObject()),
            ),
        )
    }
    return out
}

private fun editToJson(e: LocalEdit): JSONObject = JSONObject().apply {
    put("exposure", e.exposure.toDouble()); put("contrast", e.contrast.toDouble())
    put("highlights", e.highlights.toDouble()); put("shadows", e.shadows.toDouble())
    put("whites", e.whites.toDouble()); put("blacks", e.blacks.toDouble())
    put("temperature", e.temperature.toDouble()); put("tint", e.tint.toDouble())
    put("vibrance", e.vibrance.toDouble()); put("saturation", e.saturation.toDouble())
    put("grayscale", e.grayscale)
    put("splitShadowHue", e.splitShadowHue.toDouble()); put("splitShadowSat", e.splitShadowSat.toDouble())
    put("splitHighlightHue", e.splitHighlightHue.toDouble()); put("splitHighlightSat", e.splitHighlightSat.toDouble())
    put("gradeMidtoneHue", e.gradeMidtoneHue.toDouble()); put("gradeMidtoneSat", e.gradeMidtoneSat.toDouble())
    put("texture", e.texture.toDouble()); put("clarity", e.clarity.toDouble())
    put("dehaze", e.dehaze.toDouble()); put("glow", e.glow.toDouble())
    put("grain", e.grain.toDouble()); put("grainSize", e.grainSize.toDouble())
    put("grainRoughness", e.grainRoughness.toDouble()); put("sharpening", e.sharpening.toDouble())
    put("noiseReduction", e.noiseReduction.toDouble()); put("colorNoiseReduction", e.colorNoiseReduction.toDouble())
    put("blur", e.blur.toDouble())
    put("hslHue", JSONArray(e.hslHue)); put("hslSat", JSONArray(e.hslSat)); put("hslLum", JSONArray(e.hslLum))
    put("curveX", JSONArray(e.curveX)); put("curveY", JSONArray(e.curveY))
    put("curveRedX", JSONArray(e.curveRedX)); put("curveRedY", JSONArray(e.curveRedY))
    put("curveGreenX", JSONArray(e.curveGreenX)); put("curveGreenY", JSONArray(e.curveGreenY))
    put("curveBlueX", JSONArray(e.curveBlueX)); put("curveBlueY", JSONArray(e.curveBlueY))
}

private fun floatList(a: JSONArray?): List<Float> {
    if (a == null) return emptyList()
    return List(a.length()) { a.optDouble(it, 0.0).toFloat() }
}

private fun editFromJson(o: JSONObject): LocalEdit = LocalEdit(
    exposure = o.optDouble("exposure", 0.0).toFloat(),
    contrast = o.optDouble("contrast", 0.0).toFloat(),
    highlights = o.optDouble("highlights", 0.0).toFloat(),
    shadows = o.optDouble("shadows", 0.0).toFloat(),
    whites = o.optDouble("whites", 0.0).toFloat(),
    blacks = o.optDouble("blacks", 0.0).toFloat(),
    temperature = o.optDouble("temperature", 0.0).toFloat(),
    tint = o.optDouble("tint", 0.0).toFloat(),
    vibrance = o.optDouble("vibrance", 0.0).toFloat(),
    saturation = o.optDouble("saturation", 0.0).toFloat(),
    grayscale = o.optBoolean("grayscale", false),
    splitShadowHue = o.optDouble("splitShadowHue", 0.0).toFloat(),
    splitShadowSat = o.optDouble("splitShadowSat", 0.0).toFloat(),
    splitHighlightHue = o.optDouble("splitHighlightHue", 0.0).toFloat(),
    splitHighlightSat = o.optDouble("splitHighlightSat", 0.0).toFloat(),
    gradeMidtoneHue = o.optDouble("gradeMidtoneHue", 0.0).toFloat(),
    gradeMidtoneSat = o.optDouble("gradeMidtoneSat", 0.0).toFloat(),
    texture = o.optDouble("texture", 0.0).toFloat(),
    clarity = o.optDouble("clarity", 0.0).toFloat(),
    dehaze = o.optDouble("dehaze", 0.0).toFloat(),
    glow = o.optDouble("glow", 0.0).toFloat(),
    grain = o.optDouble("grain", 0.0).toFloat(),
    grainSize = o.optDouble("grainSize", 0.25).toFloat(),
    grainRoughness = o.optDouble("grainRoughness", 0.5).toFloat(),
    sharpening = o.optDouble("sharpening", 0.0).toFloat(),
    noiseReduction = o.optDouble("noiseReduction", 0.0).toFloat(),
    colorNoiseReduction = o.optDouble("colorNoiseReduction", 0.0).toFloat(),
    blur = o.optDouble("blur", 0.0).toFloat(),
    hslHue = floatList(o.optJSONArray("hslHue")).ifEmpty { List(8) { 0f } },
    hslSat = floatList(o.optJSONArray("hslSat")).ifEmpty { List(8) { 0f } },
    hslLum = floatList(o.optJSONArray("hslLum")).ifEmpty { List(8) { 0f } },
    curveX = floatList(o.optJSONArray("curveX")), curveY = floatList(o.optJSONArray("curveY")),
    curveRedX = floatList(o.optJSONArray("curveRedX")), curveRedY = floatList(o.optJSONArray("curveRedY")),
    curveGreenX = floatList(o.optJSONArray("curveGreenX")), curveGreenY = floatList(o.optJSONArray("curveGreenY")),
    curveBlueX = floatList(o.optJSONArray("curveBlueX")), curveBlueY = floatList(o.optJSONArray("curveBlueY")),
)

object RegionMasks {
    fun build(
        context: Context,
        photoName: String,
        region: EditRegion,
        base: Bitmap,
        outW: Int,
        outH: Int,
    ): Bitmap? {
        val long = max(outW, outH)
        val mw = max(16, (outW * min(1f, 1024f / long)).roundToInt())
        val mh = max(16, (outH * min(1f, 1024f / long)).roundToInt())
        val small = if (base.width == mw && base.height == mh) base else Bitmap.createScaledBitmap(base, mw, mh, true)
        val spec = region.mask
        val cov = FloatArray(mw * mh)
        when (spec.source) {
            "linear" -> {
                val dx = spec.gradX2 - spec.gradX1
                val dy = spec.gradY2 - spec.gradY1
                val len2 = max(0.0001f, dx * dx + dy * dy)
                for (y in 0 until mh) for (x in 0 until mw) {
                    val nx = x / (mw - 1f)
                    val ny = y / (mh - 1f)
                    val t = (((nx - spec.gradX1) * dx + (ny - spec.gradY1) * dy) / len2).coerceIn(0f, 1f)
                    cov[y * mw + x] = t * t * (3f - 2f * t)
                }
            }
            "radial" -> {
                val rx = max(0.01f, spec.gradX2 - spec.gradX1)
                val ry = max(0.01f, spec.gradY2 - spec.gradY1)
                val aspect = mw.toFloat() / mh.toFloat()
                for (y in 0 until mh) for (x in 0 until mw) {
                    val dx = ((x / (mw - 1f)) - spec.gradX1) * aspect / (rx * aspect)
                    val dy = ((y / (mh - 1f)) - spec.gradY1) / ry
                    val d = sqrt(dx * dx + dy * dy)
                    cov[y * mw + x] = 1f - (d * d * (3f - 2f * d)).coerceIn(0f, 1f)
                }
            }
            "person", "object", "sky", "foreground", "select" -> {
                val f = RegionStore.autoFile(context, photoName, region.id, spec.source)
                if (f.isFile) {
                    val src = BitmapFactory.decodeFile(f.absolutePath)
                    if (src != null) {
                        val scaled = if (src.width == mw && src.height == mh) src else Bitmap.createScaledBitmap(src, mw, mh, true)
                        val px = IntArray(mw * mh)
                        scaled.getPixels(px, 0, mw, 0, 0, mw, mh)
                        for (i in px.indices) {
                            val p = px[i]
                            val a = ((p ushr 24) and 0xff) / 255f
                            val lum = (0.2126f * ((p shr 16) and 0xff) + 0.7152f * ((p shr 8) and 0xff) + 0.0722f * (p and 0xff)) / 255f
                            cov[i] = if (a > 0.01f) lum * a else 0f
                        }
                        if (scaled !== src) scaled.recycle()
                        src.recycle()
                    }
                }
            }
            "color" -> {
                val px = IntArray(mw * mh)
                small.getPixels(px, 0, mw, 0, 0, mw, mh)
                val tol = spec.colorTolerance.coerceIn(0.03f, 0.9f)
                for (i in px.indices) {
                    val p = px[i]
                    val r = ((p shr 16) and 0xff) / 255f
                    val g = ((p shr 8) and 0xff) / 255f
                    val b = (p and 0xff) / 255f
                    val d = sqrt((r - spec.colorR) * (r - spec.colorR) + (g - spec.colorG) * (g - spec.colorG) + (b - spec.colorB) * (b - spec.colorB))
                    val t = ((d - tol * 0.35f) / (tol * 0.65f)).coerceIn(0f, 1f)
                    cov[i] = 1f - t * t * (3f - 2f * t)
                }
            }
            "luma" -> {
                val px = IntArray(mw * mh)
                small.getPixels(px, 0, mw, 0, 0, mw, mh)
                val f = spec.lumaFeather.coerceIn(0.01f, 0.8f) * 0.5f
                val lo = spec.lumaLow; val hi = spec.lumaHigh
                for (i in px.indices) {
                    val p = px[i]
                    val l = (0.2126f * ((p shr 16) and 0xff) + 0.7152f * ((p shr 8) and 0xff) + 0.0722f * (p and 0xff)) / 255f
                    val a = ((l - (lo - f)) / max(0.001f, 2f * f)).coerceIn(0f, 1f)
                    val b = (1f - ((l - (hi - f)) / max(0.001f, 2f * f))).coerceIn(0f, 1f)
                    val sa = a * a * (3f - 2f * a); val sb = b * b * (3f - 2f * b)
                    cov[i] = sa * sb
                }
            }
        }
        if (small !== base) small.recycle()
        val mask = Bitmap.createBitmap(mw, mh, Bitmap.Config.ARGB_8888)
        val px = IntArray(mw * mh)
        for (i in px.indices) {
            val a = (cov[i].coerceIn(0f, 1f) * 255f).roundToInt()
            px[i] = (a shl 24) or 0x00ffffff
        }
        mask.setPixels(px, 0, mw, 0, 0, mw, mh)
        val mutable = mask.copy(Bitmap.Config.ARGB_8888, true)
        mask.recycle()
        if (spec.strokes.isNotEmpty()) {
            val canvas = Canvas(mutable)
            val minDim = min(mw, mh).toFloat()
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }
            val fill = Paint(p).apply { style = Paint.Style.FILL }
            spec.strokes.forEach { s ->
                p.xfermode = if (s.add) null else PorterDuffXfermode(PorterDuff.Mode.CLEAR)
                fill.xfermode = p.xfermode
                val w = s.radius * minDim * 2f
                p.strokeWidth = w
                if (s.points.size == 1) {
                    val pt = s.points[0]
                    canvas.drawCircle(pt.first * mw, pt.second * mh, s.radius * minDim, fill)
                } else {
                    val path = android.graphics.Path()
                    s.points.forEachIndexed { idx, pt ->
                        if (idx == 0) path.moveTo(pt.first * mw, pt.second * mh) else path.lineTo(pt.first * mw, pt.second * mh)
                    }
                    canvas.drawPath(path, p)
                }
            }
            p.xfermode = null
        }
        val pix = IntArray(mw * mh)
        mutable.getPixels(pix, 0, mw, 0, 0, mw, mh)
        val alpha = FloatArray(mw * mh) { ((pix[it] ushr 24) and 0xff) / 255f }
        var finalAlpha = alpha
        if (spec.feather > 0.005f) {
            val r = max(1, (spec.feather * 0.12f * min(mw, mh)).roundToInt())
            finalAlpha = boxBlur(finalAlpha, mw, mh, r, 2)
        }
        if (spec.invert) for (i in finalAlpha.indices) finalAlpha[i] = 1f - finalAlpha[i]
        val outPx = IntArray(mw * mh) { i ->
            val a = (finalAlpha[i].coerceIn(0f, 1f) * 255f).roundToInt()
            (a shl 24) or 0x00ffffff
        }
        mutable.setPixels(outPx, 0, mw, 0, 0, mw, mh)
        val scaled = if (mw == outW && mh == outH) mutable else {
            val b = Bitmap.createScaledBitmap(mutable, outW, outH, true)
            mutable.recycle()
            b
        }
        return scaled
    }

    private fun boxBlur(src: FloatArray, w: Int, h: Int, radius: Int, passes: Int): FloatArray {
        var cur = src.copyOf()
        val tmp = FloatArray(w * h)
        var out = FloatArray(w * h)
        val r = radius.coerceAtLeast(1)
        repeat(passes) {
            for (y in 0 until h) {
                var sum = 0f
                val row = y * w
                for (i in -r..r) sum += cur[row + i.coerceIn(0, w - 1)]
                for (x in 0 until w) {
                    tmp[row + x] = sum / (2 * r + 1)
                    sum += cur[row + (x + r + 1).coerceIn(0, w - 1)] - cur[row + (x - r).coerceIn(0, w - 1)]
                }
            }
            for (x in 0 until w) {
                var sum = 0f
                for (i in -r..r) sum += tmp[i.coerceIn(0, h - 1) * w + x]
                for (y in 0 until h) {
                    out[y * w + x] = sum / (2 * r + 1)
                    sum += tmp[(y + r + 1).coerceIn(0, h - 1) * w + x] - tmp[(y - r).coerceIn(0, h - 1) * w + x]
                }
            }
            cur = out.copyOf()
        }
        return cur
    }
}

private fun renderLocal(base: Bitmap, edit: LocalEdit): Bitmap? {
    if (!edit.isActive) return null
    val w = base.width; val h = base.height
    val buf = ByteBuffer.allocate(w * h * 4)
    base.copyPixelsToBuffer(buf)
    val img = imageOpen(buf.array(), w.toUInt(), h.toUInt(), max(w, h).toUInt())
    val bytes = imageRender(img, editFromLocal(edit))
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    bmp.copyPixelsFromBuffer(ByteBuffer.wrap(bytes))
    return bmp
}

private fun blendMasked(base: Bitmap, local: Bitmap, mask: Bitmap, opacity: Float): Bitmap {
    val w = base.width; val h = base.height
    val bp = IntArray(w * h); val lp = IntArray(w * h); val mp = IntArray(w * h)
    base.getPixels(bp, 0, w, 0, 0, w, h)
    local.getPixels(lp, 0, w, 0, 0, w, h)
    mask.getPixels(mp, 0, w, 0, 0, w, h)
    val out = IntArray(w * h)
    for (i in out.indices) {
        val m = ((mp[i] ushr 24) and 0xff) / 255f * opacity
        val a = bp[i]; val b = lp[i]
        val r = (((a shr 16) and 0xff) * (1 - m) + ((b shr 16) and 0xff) * m).roundToInt()
        val g = (((a shr 8) and 0xff) * (1 - m) + ((b shr 8) and 0xff) * m).roundToInt()
        val bl = ((a and 0xff) * (1 - m) + (b and 0xff) * m).roundToInt()
        out[i] = (0xff shl 24) or (r shl 16) or (g shl 8) or bl
    }
    return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
}

object RegionEffects {
    fun apply(
        context: Context,
        photoName: String,
        base: Bitmap,
        regions: List<EditRegion>,
    ): Bitmap {
        var current = base
        var owned = false
        for (r in regions) {
            if (!r.visible || r.opacity <= 0.001f) continue
            if (!r.edit.isActive && r.mask.strokes.isEmpty() && r.mask.source != "brush") {
                // An empty mask cannot change pixels, but a mask-only region still has no effect.
            }
            if (!r.edit.isActive) continue
            val mask = RegionMasks.build(context, photoName, r, current, current.width, current.height) ?: continue
            val local = renderLocal(current, r.edit) ?: run { mask.recycle(); continue }
            val next = blendMasked(current, local, mask, r.opacity)
            mask.recycle(); local.recycle()
            if (owned) current.recycle()
            current = next; owned = true
        }
        return current
    }
}
