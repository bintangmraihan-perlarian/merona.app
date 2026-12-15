package app.merona.photo.ai

import android.graphics.Bitmap
import app.merona.photo.ui.neutralParams
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import uniffi.merona_core.EditParams

data class GradeSuggestion(
    val name: String,
    val reason: String,
    val params: EditParams,
)

object GradeAssist {
    private data class Stats(
        val median: Float,
        val p5: Float,
        val p95: Float,
        val clipHigh: Float,
        val deepShadow: Float,
        val avgR: Float,
        val avgG: Float,
        val avgB: Float,
        val sat: Float,
    )

    fun analyze(bitmap: Bitmap): List<GradeSuggestion> {
        val st = measure(bitmap)
        val spread = st.p95 - st.p5
        val exposure = when {
            st.median < 0.38f -> ((0.46f - st.median) * 1.35f).coerceIn(0.08f, 0.55f)
            st.median > 0.64f -> -((st.median - 0.58f) * 1.1f).coerceIn(0.05f, 0.3f)
            else -> 0f
        }
        val highlights = if (st.clipHigh > 0.015f) -(st.clipHigh * 5.5f).coerceIn(0.08f, 0.55f) else 0f
        val shadows = if (st.deepShadow > 0.10f) (st.deepShadow * 0.95f).coerceIn(0.08f, 0.45f) else 0f
        val natural = neutralParams().copy(
            exposure = exposure,
            highlights = highlights,
            shadows = shadows,
            whites = if (st.clipHigh > 0.05f) -0.1f else 0f,
            blacks = if (st.deepShadow > 0.25f) 0.04f else 0f,
            contrast = if (spread < 0.42f) 0.12f else if (spread > 0.82f) -0.08f else 0f,
            vibrance = if (st.sat < 0.18f) 0.12f else if (st.sat > 0.48f) -0.06f else 0.03f,
            clarity = if (spread < 0.35f) 0.08f else 0f,
        )
        val naturalReason = buildList {
            if (exposure > 0.02f) add("Photo is a little dark")
            if (highlights < -0.02f) add("Protects bright highlights")
            if (shadows > 0.02f) add("Opens deep shadows")
            if (isEmpty()) add("Exposure and contrast already look balanced")
        }.joinToString("; ")

        val bright = neutralParams().copy(
            exposure = (exposure + 0.18f).coerceIn(-0.2f, 0.75f),
            highlights = (highlights - 0.08f).coerceIn(-0.7f, 0f),
            shadows = (shadows + 0.28f).coerceIn(0f, 0.65f),
            whites = 0.06f,
            blacks = 0.05f,
            contrast = -0.12f,
            vibrance = 0.12f,
            clarity = -0.05f,
            temperature = -0.04f,
        )
        val brightReason = "Brighter exposure, lifted shadows, softer contrast"

        val rich = neutralParams().copy(
            exposure = (exposure * 0.65f).coerceIn(-0.1f, 0.35f),
            highlights = (highlights - 0.12f).coerceIn(-0.75f, 0f),
            shadows = (shadows * 0.5f).coerceIn(0f, 0.25f),
            contrast = 0.24f,
            blacks = -0.08f,
            whites = 0.04f,
            dehaze = 0.08f,
            clarity = 0.16f,
            vibrance = 0.12f,
            saturation = 0.04f,
        )
        val richReason = "Deeper contrast, clearer midtones, restrained colour lift"

        val warm = neutralParams().copy(
            exposure = (exposure * 0.8f).coerceIn(-0.1f, 0.4f),
            highlights = highlights,
            shadows = (shadows * 0.8f).coerceIn(0f, 0.35f),
            contrast = 0.08f,
            temperature = 0.10f,
            tint = 0.02f,
            vibrance = 0.08f,
            saturation = -0.03f,
            grain = 0.12f,
            grainSize = 0.35f,
            vignette = 0.16f,
        )
        val warmReason = "Gentle warmth, soft grain, and a light vignette"

        val list = mutableListOf(
            GradeSuggestion("Natural", naturalReason, natural),
            GradeSuggestion("Bright & Open", brightReason, bright),
            GradeSuggestion("Rich Contrast", richReason, rich),
        )
        if (st.median < 0.55f) list.add(GradeSuggestion("Warm Film", warmReason, warm))
        return list
    }

    fun scale(target: EditParams, amount: Float): EditParams {
        val n = neutralParams()
        val a = amount.coerceIn(0f, 1f)
        fun v(a0: Float, b0: Float) = a0 + (b0 - a0) * a
        return n.copy(
            exposure = v(n.exposure, target.exposure),
            contrast = v(n.contrast, target.contrast),
            highlights = v(n.highlights, target.highlights),
            shadows = v(n.shadows, target.shadows),
            whites = v(n.whites, target.whites),
            blacks = v(n.blacks, target.blacks),
            saturation = v(n.saturation, target.saturation),
            vibrance = v(n.vibrance, target.vibrance),
            temperature = v(n.temperature, target.temperature),
            tint = v(n.tint, target.tint),
            texture = v(n.texture, target.texture),
            clarity = v(n.clarity, target.clarity),
            dehaze = v(n.dehaze, target.dehaze),
            vignette = v(n.vignette, target.vignette),
            grain = v(n.grain, target.grain),
            grainSize = v(n.grainSize, target.grainSize),
            grainRoughness = v(n.grainRoughness, target.grainRoughness),
            sharpening = v(n.sharpening, target.sharpening),
            noiseReduction = v(n.noiseReduction, target.noiseReduction),
            colorNoiseReduction = v(n.colorNoiseReduction, target.colorNoiseReduction),
        )
    }

    private fun measure(bitmap: Bitmap): Stats {
        val maxSide = 160
        val scale = minOf(1f, maxSide.toFloat() / max(bitmap.width, bitmap.height))
        val w = (bitmap.width * scale).roundToInt().coerceAtLeast(1)
        val h = (bitmap.height * scale).roundToInt().coerceAtLeast(1)
        val proxy = if (w == bitmap.width && h == bitmap.height) bitmap
        else Bitmap.createScaledBitmap(bitmap, w, h, true)
        val px = IntArray(w * h)
        proxy.getPixels(px, 0, w, 0, 0, w, h)
        if (proxy !== bitmap) proxy.recycle()
        val count = px.size
        val luma = FloatArray(count)
        var rSum = 0f
        var gSum = 0f
        var bSum = 0f
        var satSum = 0f
        var clipHigh = 0
        var deep = 0
        for (i in 0 until count) {
            val p = px[i]
            val r = ((p shr 16) and 0xff) / 255f
            val g = ((p shr 8) and 0xff) / 255f
            val b = (p and 0xff) / 255f
            val l = 0.2126f * r + 0.7152f * g + 0.0722f * b
            luma[i] = l
            rSum += r; gSum += g; bSum += b
            val mx = maxOf(r, g, b)
            val mn = minOf(r, g, b)
            satSum += if (mx > 0.001f) (mx - mn) / mx else 0f
            if (mx >= 0.988f) clipHigh++
            if (l <= 0.045f) deep++
        }
        luma.sort()
        val median = luma[(count * 0.5f).toInt().coerceIn(0, count - 1)]
        val p5 = luma[(count * 0.05f).toInt().coerceIn(0, count - 1)]
        val p95 = luma[(count * 0.95f).toInt().coerceIn(0, count - 1)]
        return Stats(
            median = median,
            p5 = p5,
            p95 = p95,
            clipHigh = clipHigh.toFloat() / count,
            deepShadow = deep.toFloat() / count,
            avgR = rSum / count,
            avgG = gSum / count,
            avgB = bSum / count,
            sat = satSum / count,
        )
    }
}
