package app.merona.photo.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Bitmap.Config
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Applies the non-destructive AI stack to a rendered bitmap. Preview and export use the
 * same code path so what the user sees matches the exported photo.
 */
object AiEffects {
    const val MAX_DETAIL_OUTPUT_PIXELS = 48_000_000

    private const val LUT_SIZE = 4096
    private const val LIN_MAX = 4.0f
    private val srgbToLinear = FloatArray(256) { i ->
        val c = i / 255f
        if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)
    }
    private val linearToSrgb = IntArray(LUT_SIZE + 1) { i ->
        val v = i.toFloat() / LUT_SIZE * LIN_MAX
        val c = if (v <= 0.0031308f) v * 12.92f else 1.055f * v.pow(1f / 2.4f) - 0.055f
        (c.coerceIn(0f, 1f) * 255f).roundToInt()
    }

    private fun lin(p: Int) = srgbToLinear[(p shr 16) and 0xff]
    private fun linG(p: Int) = srgbToLinear[(p shr 8) and 0xff]
    private fun linB(p: Int) = srgbToLinear[p and 0xff]
    private fun toSrgb(v: Float): Int {
        if (v.isNaN()) return 0
        val idx = ((v.coerceIn(0f, LIN_MAX) / LIN_MAX) * LUT_SIZE).roundToInt().coerceIn(0, LUT_SIZE)
        return linearToSrgb[idx]
    }

    private fun argb(r: Int, g: Int, b: Int): Int =
        (0xff shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)

    fun modelFile(packId: String, fileName: String): java.io.File? =
        AiPackRepository.file(packId, fileName)

    fun detailModelFile(variant: String): java.io.File? = when (variant) {
        "x2" -> modelFile(AiPackCatalog.DETAIL_ID, AiPackCatalog.DETAIL_X2_FILE)
        "texture" -> modelFile(AiPackCatalog.DETAIL_ID, AiPackCatalog.DETAIL_WDN_FILE)
        "clean" -> modelFile(AiPackCatalog.DETAIL_ID, AiPackCatalog.DETAIL_X4V3_FILE)
        else -> modelFile(AiPackCatalog.DETAIL_ID, AiPackCatalog.DETAIL_DN50_FILE)
    }

    fun selectPackReady(): Boolean =
        modelFile(AiPackCatalog.SELECT_ID, AiPackCatalog.SELECT_ENCODER_FILE) != null &&
            modelFile(AiPackCatalog.SELECT_ID, AiPackCatalog.SELECT_DECODER_FILE) != null

    fun selectModelFile(decoder: Boolean): java.io.File? = modelFile(
        AiPackCatalog.SELECT_ID,
        if (decoder) AiPackCatalog.SELECT_DECODER_FILE else AiPackCatalog.SELECT_ENCODER_FILE,
    )

    fun cleanDetailModelFile(): java.io.File? =
        modelFile(AiPackCatalog.LOWLIGHT_ID, AiPackCatalog.LOWLIGHT_FILE)

    fun portraitPackReady(): Boolean =
        modelFile(AiPackCatalog.PORTRAIT_ID, AiPackCatalog.MODNET_FILE) != null &&
            modelFile(AiPackCatalog.PORTRAIT_ID, AiPackCatalog.DEPTH_FILE) != null

    fun objectPackReady(): Boolean =
        modelFile(AiPackCatalog.PORTRAIT_ID, AiPackCatalog.U2NETP_FILE) != null

    fun skyPackReady(): Boolean =
        modelFile(AiPackCatalog.SKY_ID, AiPackCatalog.SKY_FILE) != null

    fun detailPackReady(): Boolean = detailModelFile("balanced") != null && detailModelFile("x2") != null

    fun cleanDetailPackReady(): Boolean = cleanDetailModelFile() != null

    /**
     * Generates cached maps needed by the enabled features. Returns true when something was written.
     * In preview/strict modes this throws only when strict is true and the pack is missing.
     */
    fun ensureMaps(
        context: Context,
        photoName: String,
        base: Bitmap,
        needMatte: Boolean,
        needDepth: Boolean,
        needSky: Boolean,
        strict: Boolean,
    ): Boolean {
        var wrote = false
        val cache = AiStore.cacheDir(context, photoName)
        if (needMatte) {
            val matteFile = java.io.File(cache, AiStore.MATTE_AUTO)
            if (!matteFile.isFile) {
                val modnet = modelFile(AiPackCatalog.PORTRAIT_ID, AiPackCatalog.MODNET_FILE)
                if (modnet == null) {
                    if (strict) throw IllegalStateException("Download the Portrait & Depth pack first")
                } else {
                    val bmp = VisionEngine.generateMatte(base, modnet, true)
                    AiStore.saveBitmap(matteFile, bmp)
                    bmp.recycle()
                    wrote = true
                }
            }
        }
        if (needDepth) {
            val depthFile = java.io.File(cache, AiStore.DEPTH_MAP)
            if (!depthFile.isFile) {
                val depth = modelFile(AiPackCatalog.PORTRAIT_ID, AiPackCatalog.DEPTH_FILE)
                if (depth == null) {
                    if (strict) throw IllegalStateException("Download the Portrait & Depth pack first")
                } else {
                    val bmp = VisionEngine.generateDepth(base, depth)
                    AiStore.saveBitmap(depthFile, bmp)
                    bmp.recycle()
                    wrote = true
                }
            }
        }
        if (needSky) {
            val skyFile = java.io.File(cache, AiStore.SKY_MAP)
            if (!skyFile.isFile) {
                val sky = modelFile(AiPackCatalog.SKY_ID, AiPackCatalog.SKY_FILE)
                if (sky == null) {
                    if (strict) throw IllegalStateException("Download the Sky Grade pack first")
                } else {
                    val bmp = VisionEngine.generateSky(base, sky)
                    AiStore.saveBitmap(skyFile, bmp)
                    bmp.recycle()
                    wrote = true
                }
            }
        }
        return wrote
    }

    fun generateMatte(
        context: Context,
        photoName: String,
        base: Bitmap,
        objectMask: Boolean,
    ): Bitmap? {
        val file = if (objectMask) {
            modelFile(AiPackCatalog.PORTRAIT_ID, AiPackCatalog.U2NETP_FILE)
        } else {
            modelFile(AiPackCatalog.PORTRAIT_ID, AiPackCatalog.MODNET_FILE)
        } ?: return null
        val matte = VisionEngine.generateMatte(base, file, !objectMask)
        AiStore.saveBitmap(java.io.File(AiStore.cacheDir(context, photoName), AiStore.MATTE_AUTO), matte)
        return matte
    }

    fun generateDepthMap(context: Context, photoName: String, base: Bitmap): Bitmap? {
        val file = modelFile(AiPackCatalog.PORTRAIT_ID, AiPackCatalog.DEPTH_FILE) ?: return null
        val depth = VisionEngine.generateDepth(base, file)
        AiStore.saveBitmap(java.io.File(AiStore.cacheDir(context, photoName), AiStore.DEPTH_MAP), depth)
        return depth
    }

    fun generateSkyMap(context: Context, photoName: String, base: Bitmap): Bitmap? {
        val file = modelFile(AiPackCatalog.SKY_ID, AiPackCatalog.SKY_FILE) ?: return null
        val sky = VisionEngine.generateSky(base, file)
        AiStore.saveBitmap(java.io.File(AiStore.cacheDir(context, photoName), AiStore.SKY_MAP), sky)
        return sky
    }

    fun apply(context: Context, photoName: String, base: Bitmap, edits: AiEdits, forExport: Boolean): Bitmap {
        if (!edits.isActive) return base
        var out = base
        if (edits.cleanDetail.enabled) {
            val model = cleanDetailModelFile()
            if (model == null) {
                if (forExport) throw IllegalStateException("Download the Clean Detail pack first")
            } else {
                out = applyCleanDetail(photoName, out, edits.cleanDetail, model, forExport)
            }
        }
        if (edits.sky.isActive) {
            if (forExport) ensureMaps(context, photoName, out, false, false, true, true)
            val sky = AiStore.loadBitmap(AiStore.cacheFile(context, photoName, AiStore.SKY_MAP))
            var plate: Bitmap? = null
            if (edits.sky.swapEnabled) {
                plate = SkyPlates.load(context, edits.sky.skyPreset)
                if (plate == null && forExport) throw IllegalStateException("Download the Merona Skies pack first")
            }
            if (sky != null) {
                val next = applySky(out, sky, edits.sky, plate)
                sky.recycle(); plate?.recycle()
                if (next !== out) { out = next }
            } else if (forExport) {
                throw IllegalStateException("Sky map is not available")
            }
        }
        if (edits.depth.isActive) {
            if (forExport) ensureMaps(context, photoName, out, true, true, false, true)
            val matte = AiStore.loadMatteRefined(context, photoName, edits)
            val depth = AiStore.loadBitmap(AiStore.cacheFile(context, photoName, AiStore.DEPTH_MAP))
            if (matte != null && depth != null) {
                val next = applyDepthStudio(out, matte, depth, edits.depth)
                matte.recycle()
                depth.recycle()
                if (next !== out) { out = next }
            } else if (forExport) {
                throw IllegalStateException("Portrait maps are not available")
            }
        }
        if (edits.detail.enabled) {
            val nativeX2 = edits.detail.mode == "x2" && edits.detail.variant == "balanced"
            val model = detailModelFile(if (nativeX2) "x2" else edits.detail.variant)
            if (model == null) {
                if (forExport) throw IllegalStateException("Download the updated Detail 2x pack first")
            } else if (forExport) {
                val scale = if (edits.detail.mode == "x2") 2 else 1
                val outPixels = out.width.toLong() * out.height.toLong() * scale * scale
                if (outPixels > MAX_DETAIL_OUTPUT_PIXELS) {
                    throw IllegalStateException(
                        "Detail export is too large (${outPixels / 1_000_000} MP output). Crop the photo first.",
                    )
                }
                out = VisionEngine.upscale(out, model, scale, if (nativeX2) 2 else 4)
            } else {
                out = applyDetailPreview(photoName, out, edits.detail, model, if (nativeX2) 2 else 4)
            }
        }
        return out
    }

    // ---------------------------------------------------------------- Clean Detail

    private var cleanCacheBase: Bitmap? = null
    private var cleanCacheKey: String? = null
    private var cleanCacheGain: LowLightGain? = null

    private fun applyCleanDetail(
        photoName: String,
        base: Bitmap,
        state: CleanDetailState,
        model: java.io.File,
        forExport: Boolean,
    ): Bitmap {
        if (state.strength <= 0.001f) return base
        val key = "$photoName:${base.width}x${base.height}:${model.lastModified()}:${model.length()}"
        val sameBase = cleanCacheBase?.let { it === base && cleanCacheKey == key } == true
        val gain = if (!forExport && sameBase) cleanCacheGain!! else {
            val g = VisionEngine.lowLightGain(base, model)
            if (!forExport) {
                cleanCacheBase = base
                cleanCacheKey = key
                cleanCacheGain = g
            }
            g
        }
        return applyGain(base, gain, state.strength)
    }

    private fun applyGain(base: Bitmap, gain: LowLightGain, strength: Float): Bitmap {
        val w = base.width
        val h = base.height
        val src = IntArray(w * h)
        base.getPixels(src, 0, w, 0, 0, w, h)
        val out = IntArray(w * h)
        val gw = gain.width
        val gh = gain.height
        for (y in 0 until h) {
            val gy = y.toFloat() / max(1, h - 1) * (gh - 1)
            val y0 = gy.toInt().coerceIn(0, gh - 1)
            val y1 = (y0 + 1).coerceAtMost(gh - 1)
            val fy = gy - y0
            for (x in 0 until w) {
                val gx = x.toFloat() / max(1, w - 1) * (gw - 1)
                val x0 = gx.toInt().coerceIn(0, gw - 1)
                val x1 = (x0 + 1).coerceAtMost(gw - 1)
                val fx = gx - x0
                val i00 = y0 * gw + x0
                val i10 = y0 * gw + x1
                val i01 = y1 * gw + x0
                val i11 = y1 * gw + x1
                fun bil(arr: FloatArray): Float =
                    (arr[i00] * (1 - fx) + arr[i10] * fx) * (1 - fy) +
                        (arr[i01] * (1 - fx) + arr[i11] * fx) * fy
                val gScalar = (1f + strength * (bil(gain.gain) - 1f)).coerceIn(0.7f, 2.6f)
                val gLinear = gScalar.pow(2.2f)
                val p = src[y * w + x]
                var r = lin(p) * gLinear
                var g = linG(p) * gLinear
                var b = linB(p) * gLinear
                // Soft highlight roll-off in linear light. Equal channel gain keeps original chroma.
                if (r > 0.75f) r = 0.75f + (r - 0.75f) * 0.55f
                if (g > 0.75f) g = 0.75f + (g - 0.75f) * 0.55f
                if (b > 0.75f) b = 0.75f + (b - 0.75f) * 0.55f
                out[y * w + x] = argb(toSrgb(r), toSrgb(g), toSrgb(b))
            }
        }
        return Bitmap.createBitmap(out, w, h, Config.ARGB_8888)
    }

    // ---------------------------------------------------------------- Sky Grade / Swap

    private fun applySky(base: Bitmap, mask: Bitmap, state: SkyState, plate: Bitmap?): Bitmap {
        val w = base.width
        val h = base.height
        val src = IntArray(w * h)
        base.getPixels(src, 0, w, 0, 0, w, h)
        val mapW = mask.width
        val mapH = mask.height
        val mapPx = IntArray(mapW * mapH)
        mask.getPixels(mapPx, 0, mapW, 0, 0, mapW, mapH)
        val alphaMap = FloatArray(mapW * mapH) { ((mapPx[it] and 0xff) / 255f) }
        val out = IntArray(w * h)

        // Stats of the original sky, including its colour balance and horizon row.
        var skyLumSum = 0.0; var skyRSum = 0.0; var skyGSum = 0.0; var skyBSum = 0.0
        var skyWeight = 0.0
        var lastSkyRow = -1
        for (y in 0 until h) {
            val my = (y.toFloat() / max(1, h - 1) * (mapH - 1)).roundToInt().coerceIn(0, mapH - 1)
            var rowWeight = 0f
            for (x in 0 until w) {
                val mx = (x.toFloat() / max(1, w - 1) * (mapW - 1)).roundToInt().coerceIn(0, mapW - 1)
                val m = alphaMap[my * mapW + mx]
                if (m > 0.05f) {
                    val p = src[y * w + x]
                    val r = ((p shr 16) and 0xff) / 255.0
                    val g = ((p shr 8) and 0xff) / 255.0
                    val b = (p and 0xff) / 255.0
                    skyRSum += r * m; skyGSum += g * m; skyBSum += b * m
                    skyLumSum += (0.2126 * r + 0.7152 * g + 0.0722 * b) * m
                    skyWeight += m; rowWeight += m
                }
            }
            if (rowWeight > w * 0.025f) lastSkyRow = y
        }
        val skyAverage = (skyLumSum / max(0.001, skyWeight)).toFloat().coerceIn(0.05f, 0.95f)
        val origSkyR = (skyRSum / max(0.001, skyWeight)).toFloat().coerceIn(0.02f, 0.98f)
        val origSkyG = (skyGSum / max(0.001, skyWeight)).toFloat().coerceIn(0.02f, 0.98f)
        val origSkyB = (skyBSum / max(0.001, skyWeight)).toFloat().coerceIn(0.02f, 0.98f)
        val horizonV = if (lastSkyRow >= 0) {
            (lastSkyRow.toFloat() / max(1, h - 1)).coerceIn(0.18f, 0.78f)
        } else 0.35f

        val pw = plate?.width ?: 0
        val ph = plate?.height ?: 0
        val platePx = if (plate != null) IntArray(pw * ph).also { plate.getPixels(it, 0, pw, 0, 0, pw, ph) } else null

        // Average colour of the new plate's sky so the foreground can be relit to match it.
        var plateR = 0f; var plateG = 0f; var plateB = 0f; var plateCount = 0
        if (platePx != null && pw > 0 && ph > 0) {
            var py = 0
            val pyEnd = (ph * 0.46f).toInt().coerceAtLeast(1)
            val stepY = max(4, ph / 64)
            val stepX = max(4, pw / 128)
            while (py < pyEnd) {
                var px = 0
                while (px < pw) {
                    val c = platePx[py * pw + px]
                    plateR += ((c shr 16) and 0xff) / 255f
                    plateG += ((c shr 8) and 0xff) / 255f
                    plateB += (c and 0xff) / 255f
                    plateCount++; px += stepX
                }
                py += stepY
            }
        }
        val newSkyR = if (plateCount > 0) (plateR / plateCount).coerceIn(0.03f, 0.97f) else origSkyR
        val newSkyG = if (plateCount > 0) (plateG / plateCount).coerceIn(0.03f, 0.97f) else origSkyG
        val newSkyB = if (plateCount > 0) (plateB / plateCount).coerceIn(0.03f, 0.97f) else origSkyB
        val newSkyLum = max(0.04f, 0.2126f * newSkyR + 0.7152f * newSkyG + 0.0722f * newSkyB)
        val origLum = max(0.04f, 0.2126f * origSkyR + 0.7152f * origSkyG + 0.0722f * origSkyB)
        val brightnessDelta = (kotlin.math.ln((newSkyLum / origLum).toDouble()) / kotlin.math.ln(2.4)).toFloat().coerceIn(-1.5f, 1.5f)

        // Curated time-of-day light profiles for the foreground.
        val profile = when (state.skyPreset) {
            "golden" -> floatArrayOf(-0.24f, 0.28f, 1.05f, 0.035f, -0.015f)
            "dusk" -> floatArrayOf(-0.38f, 0.14f, 0.95f, 0.045f, 0.04f)
            "storm" -> floatArrayOf(-0.22f, -0.12f, 0.84f, -0.02f, 0.015f)
            "night" -> floatArrayOf(-1.35f, -0.28f, 0.72f, -0.03f, 0.09f)
            else -> floatArrayOf(-0.04f, 0.0f, 1.0f, 0f, 0f)
        }
        val relightStrength = if (state.swapEnabled && state.relightEnabled) state.relightStrength.coerceIn(0f, 1.2f) else 0f
        val relightEv = profile[0] + brightnessDelta * 0.35f + state.relightExposure
        val relightWarm = profile[1] + state.relightWarmth + ((newSkyR - newSkyB) - (origSkyR - origSkyB)) * 0.45f
        val relightSat = profile[2]
        val relightTintR = profile[3]
        val relightTintB = profile[4]
        val lightX = state.relightLightX.coerceIn(0f, 1f)
        val lightY = state.relightLightY.coerceIn(0f, 1f)
        val hazeStrength = state.relightHaze.coerceIn(0f, 1f)
        val wrapStrength = state.relightEdgeWrap.coerceIn(0f, 1f)
        val proxRadius = max(2, min(mapW, mapH) / 40)
        val proximity = if (relightStrength > 0.001f && (hazeStrength > 0.001f || wrapStrength > 0.001f)) {
            boxBlurFloat(alphaMap.copyOf(), mapW, mapH, proxRadius)
        } else null

        fun skinAmount(r: Float, g: Float, b: Float): Float {
            if (!state.protectSkin) return 0f
            val maxC = max(r, max(g, b)); val minC = min(r, min(g, b))
            if (maxC < 0.18f || maxC - minC < 0.045f) return 0f
            val warm = r > g * 0.98f && g > b * 0.98f && r > b
            if (!warm) return 0f
            val h = (r - g) / max(0.001f, r - b)
            val hw = if (h in 0.12f..0.78f) 1f else 0f
            return hw
        }

        for (y in 0 until h) {
            val gy = y.toFloat() / max(1, h - 1) * (mapH - 1)
            val y0 = gy.toInt().coerceIn(0, mapH - 1)
            val y1 = (y0 + 1).coerceAtMost(mapH - 1)
            val fy = gy - y0
            val v = y.toFloat() / max(1, h - 1)
            for (x in 0 until w) {
                val gx = x.toFloat() / max(1, w - 1) * (mapW - 1)
                val x0 = gx.toInt().coerceIn(0, mapW - 1)
                val x1 = (x0 + 1).coerceAtMost(mapW - 1)
                val fx = gx - x0
                val a00 = mapPx[y0 * mapW + x0] and 0xff
                val a10 = mapPx[y0 * mapW + x1] and 0xff
                val a01 = mapPx[y1 * mapW + x0] and 0xff
                val a11 = mapPx[y1 * mapW + x1] and 0xff
                val m = (((a00 * (1 - fx) + a10 * fx) * (1 - fy) + (a01 * (1 - fx) + a11 * fx) * fy) / 255f).coerceIn(0f, 1f)
                val p = src[y * w + x]
                var br = ((p shr 16) and 0xff) / 255f
                var bg = ((p shr 8) and 0xff) / 255f
                var bb = (p and 0xff) / 255f

                // Scene Match relights the non-sky foreground toward the new sky's light.
                if (relightStrength > 0.001f && m < 0.999f) {
                    val prox = if (proximity != null) {
                        val px = proximity[y0 * mapW + x0] * (1 - fx) + proximity[y0 * mapW + x1] * fx
                        val py = proximity[y1 * mapW + x0] * (1 - fx) + proximity[y1 * mapW + x1] * fx
                        (px * (1 - fy) + py * fy).coerceIn(0f, 1f)
                    } else 0f
                    val skin = skinAmount(br, bg, bb)
                    val skinGuard = 1f - skin * 0.5f
                    val u = x.toFloat() / max(1, w - 1)
                    val dir = (((u - 0.5f) * (lightX - 0.5f) + (v - 0.42f) * (lightY - 0.42f)) * 3.2f).coerceIn(-1f, 1f)
                    val fw = (1f - m) * relightStrength
                    val ev = (relightEv + dir * 0.16f) * fw * (0.55f + 0.45f * skinGuard)
                    val gain = 2f.pow(ev)
                    val warm = relightWarm * fw * skinGuard
                    br *= gain * (1f + warm * 0.24f + relightTintR * fw * skinGuard)
                    bg *= gain * (1f + relightTintR * 0.3f * fw)
                    bb *= gain * (1f - warm * 0.22f + relightTintB * fw * skinGuard)
                    val l = 0.2126f * br + 0.7152f * bg + 0.0722f * bb
                    val sat = 1f + (relightSat - 1f) * fw
                    br = l + (br - l) * sat
                    bg = l + (bg - l) * sat
                    bb = l + (bb - l) * sat
                    // Atmospheric haze and edge light wrap from the new sky.
                    val edge = (prox * (1f - m) * fw).coerceIn(0f, 1f)
                    val haze = (edge * hazeStrength * 0.42f).coerceIn(0f, 0.45f)
                    if (haze > 0.0005f) {
                        br = br * (1 - haze) + newSkyR * haze
                        bg = bg * (1 - haze) + newSkyG * haze
                        bb = bb * (1 - haze) + newSkyB * haze
                    }
                    val wrap = edge * wrapStrength * 0.3f
                    if (wrap > 0.0005f) {
                        br += newSkyR * wrap
                        bg += newSkyG * wrap
                        bb += newSkyB * wrap
                    }
                    br = br.coerceIn(0f, 1f); bg = bg.coerceIn(0f, 1f); bb = bb.coerceIn(0f, 1f)
                }

                if (m <= 0.004f) {
                    out[y * w + x] = argb((br * 255f).roundToInt(), (bg * 255f).roundToInt(), (bb * 255f).roundToInt())
                    continue
                }
                val skyPixel = if (state.swapEnabled) {
                    val generated = if (platePx != null && pw > 0 && ph > 0) {
                        plateSky(platePx, pw, ph, state, x.toFloat() / max(1, w - 1), v, skyAverage, w.toFloat() / max(1, h), horizonV)
                    } else {
                        floatArrayOf(br, bg, bb)
                    }
                    if (state.gradeEnabled) gradeSky(generated[0], generated[1], generated[2], state)
                    else generated
                } else {
                    gradeSky(br, bg, bb, state)
                }
                val blend = (m * (if (state.swapEnabled) state.skyBlend else 1f)).coerceIn(0f, 1f)
                val r = br * (1 - blend) + skyPixel[0] * blend
                val g = bg * (1 - blend) + skyPixel[1] * blend
                val b = bb * (1 - blend) + skyPixel[2] * blend
                out[y * w + x] = argb((r * 255f).roundToInt(), (g * 255f).roundToInt(), (b * 255f).roundToInt())
            }
        }
        return Bitmap.createBitmap(out, w, h, Config.ARGB_8888)
    }

    private fun gradeSky(r: Float, g: Float, b: Float, s: SkyState): FloatArray {
        var cr = r
        var cg = g
        var cb = b
        var lum = 0.2126f * cr + 0.7152f * cg + 0.0722f * cb
        val exposure = 2f.pow(s.exposure * 1.4f)
        cr *= exposure; cg *= exposure; cb *= exposure
        // highlights: positive brightens, negative recovers cloud detail
        lum = 0.2126f * cr + 0.7152f * cg + 0.0722f * cb
        val hlFactor = 1f + s.highlights * 0.45f
        if (lum > 0.55f) {
            val w = ((lum - 0.55f) / 0.45f).coerceIn(0f, 1f)
            val f = 1f + (hlFactor - 1f) * w
            cr *= f; cg *= f; cb *= f
        }
        val sat = 1f + s.saturation + s.dehaze * 0.35f + s.clarity * 0.15f
        lum = 0.2126f * cr + 0.7152f * cg + 0.0722f * cb
        cr = lum + (cr - lum) * sat
        cg = lum + (cg - lum) * sat
        cb = lum + (cb - lum) * sat
        val con = 1f + s.contrast * 0.55f + s.dehaze * 0.35f + s.clarity * 0.25f
        cr = 0.5f + (cr - 0.5f) * con
        cg = 0.5f + (cg - 0.5f) * con
        cb = 0.5f + (cb - 0.5f) * con
        val temp = s.temperature
        cr *= 1f + 0.16f * temp
        cb *= 1f - 0.16f * temp
        return floatArrayOf(cr.coerceIn(0f, 1f), cg.coerceIn(0f, 1f), cb.coerceIn(0f, 1f))
    }

    private fun plateSky(
        px: IntArray,
        pw: Int,
        ph: Int,
        s: SkyState,
        u: Float,
        v: Float,
        avg: Float,
        aspect: Float,
        horizonV: Float = 0.35f,
    ): FloatArray {
        // Perspective projection onto a spherical sky plate. This keeps the plate's
        // 360-degree horizontal layout and its zenith-to-horizon vertical structure,
        // so pan and zoom never collapse the sky into flat colour bands or vertical streaks.
        val scale = s.skyScale.coerceIn(0.35f, 2.5f)
        val tanHalfV = 0.58f / scale
        val sx = (u - 0.5f) * 2f * tanHalfV * aspect
        val sy = (horizonV - v) * 2f * tanHalfV * 1.35f
        val rad = Math.toRadians(s.skyRotation.toDouble()).toFloat()
        val cs = cos(rad); val sn = sin(rad)
        val rx = sx * cs - sy * sn
        val ry = sx * sn + sy * cs
        val lon = atan2(rx, 1f) + Math.toRadians((s.skyX * 180f).toDouble()).toFloat()
        val lat = (atan2(ry, sqrt(rx * rx + 1f)) + Math.toRadians((s.skyY * 25f).toDouble()).toFloat())
            .coerceIn(0f, 1.5f)
        var tu = lon / (2f * Math.PI.toFloat()) + 0.5f
        tu -= kotlin.math.floor(tu)
        val tv = (0.5f - lat / Math.PI.toFloat()).coerceIn(0.01f, 0.499f)
        val fx = tu * (pw - 1)
        val fy = tv * (ph - 1)
        val x0 = fx.toInt().coerceIn(0, pw - 1)
        val x1 = (x0 + 1).coerceAtMost(pw - 1)
        val y0 = fy.toInt().coerceIn(0, ph - 1)
        val y1 = (y0 + 1).coerceAtMost(ph - 1)
        val ax = fx - x0; val ay = fy - y0
        fun ch(shift: Int): Float {
            val p00 = ((px[y0 * pw + x0] shr shift) and 0xff) / 255f
            val p10 = ((px[y0 * pw + x1] shr shift) and 0xff) / 255f
            val p01 = ((px[y1 * pw + x0] shr shift) and 0xff) / 255f
            val p11 = ((px[y1 * pw + x1] shr shift) and 0xff) / 255f
            return (p00 * (1 - ax) + p10 * ax) * (1 - ay) + (p01 * (1 - ax) + p11 * ax) * ay
        }
        var r = ch(16); var g = ch(8); var b = ch(0)
        if (s.matchLight) {
            val target = (avg * 1.02f).coerceIn(0.26f, 0.88f)
            val lum = 0.2126f * r + 0.7152f * g + 0.0722f * b
            val f = (target / max(0.16f, lum)).coerceIn(0.5f, 1.18f)
            r *= f; g *= f; b *= f
        }
        return floatArrayOf(r.coerceIn(0f, 1f), g.coerceIn(0f, 1f), b.coerceIn(0f, 1f))
    }

    // ---------------------------------------------------------------- Detail 2x

    private var detailCacheBase: Bitmap? = null
    private var detailCacheKey: String? = null
    private var detailCacheResult: Bitmap? = null

    private fun applyDetailPreview(
        photoName: String,
        base: Bitmap,
        state: DetailState,
        model: java.io.File,
        modelScale: Int = 4,
    ): Bitmap {
        val key = "$photoName:${base.width}x${base.height}:${state.mode}:${state.variant}:${model.lastModified()}"
        if (detailCacheBase?.let { it === base } == true && detailCacheKey == key) {
            detailCacheResult?.let { return it }
        }
        val maxSide = 800
        val scale = min(1f, maxSide.toFloat() / max(base.width, base.height))
        val pw = max(16, (base.width * scale).roundToInt())
        val ph = max(16, (base.height * scale).roundToInt())
        val proxy = Bitmap.createScaledBitmap(base, pw, ph, true)
        val outScale = if (state.mode == "x2") 2 else 1
        val enhanced = VisionEngine.upscale(proxy, model, outScale, modelScale)
        proxy.recycle()
        val result = Bitmap.createScaledBitmap(enhanced, base.width, base.height, true)
        enhanced.recycle()
        detailCacheBase = base
        detailCacheKey = key
        detailCacheResult = result
        return result
    }

    // ---------------------------------------------------------------- Depth Studio

    private class Plate(val w: Int, val h: Int, val r: FloatArray, val g: FloatArray, val b: FloatArray, val glow: FloatArray)

    private fun applyDepthStudio(base: Bitmap, matte: Bitmap, depth: Bitmap, state: DepthStudioState): Bitmap {
        val w = base.width
        val h = base.height
        val src = IntArray(w * h)
        base.getPixels(src, 0, w, 0, 0, w, h)

        val mw = matte.width
        val mh = matte.height
        val mapPx = IntArray(mw * mh)
        matte.getPixels(mapPx, 0, mw, 0, 0, mw, mh)

        val dw = depth.width
        val dh = depth.height
        val depthPx = IntArray(dw * dh)
        depth.getPixels(depthPx, 0, dw, 0, 0, dw, dh)

        // Subject centroid and a small alpha map for rim/edge lighting.
        var cxSum = 0f
        var cySum = 0f
        var cxCount = 0f
        val lrSize = 96
        val alphaLow = FloatArray(lrSize * lrSize)
        for (ly in 0 until lrSize) {
            val v = ly.toFloat() / (lrSize - 1)
            val my = v * (mh - 1)
            val y0 = my.toInt().coerceIn(0, mh - 1)
            val y1 = (y0 + 1).coerceAtMost(mh - 1)
            val fy = my - y0
            for (lx in 0 until lrSize) {
                val u = lx.toFloat() / (lrSize - 1)
                val mx = u * (mw - 1)
                val x0 = mx.toInt().coerceIn(0, mw - 1)
                val x1 = (x0 + 1).coerceAtMost(mw - 1)
                val fx = mx - x0
                fun a(idx: Int) = ((mapPx[idx] ushr 24) and 0xff).toFloat() / 255f
                val av = (a(y0 * mw + x0) * (1 - fx) + a(y0 * mw + x1) * fx) * (1 - fy) +
                    (a(y1 * mw + x0) * (1 - fx) + a(y1 * mw + x1) * fx) * fy
                alphaLow[ly * lrSize + lx] = av
                if (av > 0.5f) {
                    cxSum += u * av
                    cySum += v * av
                    cxCount += av
                }
            }
        }
        val subjCx = if (cxCount > 0.001f) cxSum / cxCount else 0.5f
        val subjCy = if (cxCount > 0.001f) cySum / cxCount else 0.5f
        val rimRadius = (1 + state.rimWidth * 10f).roundToInt().coerceIn(1, 16)
        val alphaBlur = boxBlurFloat(alphaLow, lrSize, lrSize, rimRadius)

        // Build small linear image and blur plates.
        val smallMax = 768
        val smallScale = min(1f, smallMax.toFloat() / max(w, h))
        val sw = max(8, (w * smallScale).roundToInt())
        val sh = max(8, (h * smallScale).roundToInt())
        val smallBmp = if (sw == w && sh == h) base else Bitmap.createScaledBitmap(base, sw, sh, true)
        val smallPx = IntArray(sw * sh)
        smallBmp.getPixels(smallPx, 0, sw, 0, 0, sw, sh)
        if (smallBmp !== base) smallBmp.recycle()
        val planeCount = sw * sh
        val sr = FloatArray(planeCount) { lin(smallPx[it]) }
        val sg = FloatArray(planeCount) { linG(smallPx[it]) }
        val sb = FloatArray(planeCount) { linB(smallPx[it]) }
        val lightR = max(1, (min(sw, sh) * 0.012f * state.blur).roundToInt())
        val heavyR = max(lightR + 1, (min(sw, sh) * 0.055f * state.blur).roundToInt())
        val pLight = Plate(
            sw, sh,
            boxBlurFloat(sr.copyOf(), sw, sh, lightR),
            boxBlurFloat(sg.copyOf(), sw, sh, lightR),
            boxBlurFloat(sb.copyOf(), sw, sh, lightR),
            FloatArray(0),
        )
        val heavyRgb = Plate(
            sw, sh,
            boxBlurFloat(sr.copyOf(), sw, sh, heavyR),
            boxBlurFloat(sg.copyOf(), sw, sh, heavyR),
            boxBlurFloat(sb.copyOf(), sw, sh, heavyR),
            FloatArray(0),
        )
        // Bright highlight glow plate for bokeh.
        val glowSeed = FloatArray(planeCount)
        for (i in 0 until planeCount) {
            val lum = 0.2126f * sr[i] + 0.7152f * sg[i] + 0.0722f * sb[i]
            glowSeed[i] = max(0f, lum - 0.55f)
        }
        val glow = Plate(sw, sh, FloatArray(0), FloatArray(0), FloatArray(0), boxBlurFloat(glowSeed, sw, sh, heavyR.coerceAtLeast(1)))

        val out = IntArray(w * h)
        val focusDepth = state.focusDepth.coerceIn(0f, 1f)
        val halfBand = 0.02f + state.depthOfField * 0.22f
        val focusFar = max(focusDepth, 1f - focusDepth)
        val focusSpan = max(0.03f, focusFar - halfBand)
        val lx = state.lightX.coerceIn(0f, 1f)
        val ly = state.lightY.coerceIn(0f, 1f)
        val lightCard = state.lightCard
        val lightAmount = state.lightAmount.coerceIn(0f, 1f)
        val lightPower = state.lightPower
        val warmth = state.lightWarmth
        val warmR = 1f + 0.18f * warmth
        val warmB = 1f - 0.18f * warmth
        val bgLight = state.backgroundLight
        val bgTint = state.backgroundTint
        val spotRadius = 0.22f + state.spotSize * 0.62f
        val softness = state.lightSoftness.coerceIn(0f, 1f)
        val dayBoost = state.dayBrightness
        val dayAir = state.dayAir
        val subjDx = lx - subjCx
        val subjDy = ly - subjCy
        val subjLen = max(0.001f, sqrt(subjDx * subjDx + subjDy * subjDy))

        for (y in 0 until h) {
            val v = y.toFloat() / max(1, h - 1)
            val my = v * (mh - 1)
            val my0 = my.toInt().coerceIn(0, mh - 1)
            val my1 = (my0 + 1).coerceAtMost(mh - 1)
            val mfy = my - my0
            val dy = v * (dh - 1)
            val dy0 = dy.toInt().coerceIn(0, dh - 1)
            val dy1 = (dy0 + 1).coerceAtMost(dh - 1)
            val dfy = dy - dy0
            for (x in 0 until w) {
                val u = x.toFloat() / max(1, w - 1)
                val mx = u * (mw - 1)
                val mx0 = mx.toInt().coerceIn(0, mw - 1)
                val mx1 = (mx0 + 1).coerceAtMost(mw - 1)
                val mfx = mx - mx0
                fun ma(idx: Int) = ((mapPx[idx] ushr 24) and 0xff) / 255f
                val alpha = ((ma(my0 * mw + mx0) * (1 - mfx) + ma(my0 * mw + mx1) * mfx) * (1 - mfy) +
                    (ma(my1 * mw + mx0) * (1 - mfx) + ma(my1 * mw + mx1) * mfx) * mfy).coerceIn(0f, 1f)

                val dxm = u * (dw - 1)
                val dx0 = dxm.toInt().coerceIn(0, dw - 1)
                val dx1 = (dx0 + 1).coerceAtMost(dw - 1)
                val dfx = dxm - dx0
                fun dv(idx: Int) = (depthPx[idx] and 0xff) / 255f
                val near = ((dv(dy0 * dw + dx0) * (1 - dfx) + dv(dy0 * dw + dx1) * dfx) * (1 - dfy) +
                    (dv(dy1 * dw + dx0) * (1 - dfx) + dv(dy1 * dw + dx1) * dfx) * dfy).coerceIn(0f, 1f)

                val p = src[y * w + x]
                var br = lin(p)
                var bg = linG(p)
                var bb = linB(p)

                // Drift depth blur plus an optional matte-backed background blur.
                var depthMix = 0f
                var coc = 0f
                if (state.focusEnabled && state.focusAmount > 0.001f) {
                    val dist = abs(near - focusDepth)
                    coc = if (dist <= halfBand) 0f else ((dist - halfBand) / focusSpan).coerceIn(0f, 1f)
                    depthMix = coc * state.focusAmount
                    if (state.keepEveryoneSharp) depthMix *= (1f - alpha * 0.98f)
                }
                // When the subject is protected with Keep everyone sharp, blur the rest of
                // the frame too. This covers depth-map misses such as water or distant walls.
                val protectedBackground = if (state.focusEnabled && state.keepEveryoneSharp) {
                    state.focusAmount.coerceIn(0f, 1f) * 0.65f
                } else 0f
                val backgroundStrength = max(state.backgroundBlur.coerceIn(0f, 1f), protectedBackground)
                val backgroundMix = if (backgroundStrength > 0.001f) {
                    backgroundStrength * (1f - alpha)
                } else 0f
                val mix = max(depthMix, backgroundMix)
                if (mix > 0.001f) {
                    val lr = samplePlane(pLight.r, sw, sh, u, v)
                    val lg = samplePlane(pLight.g, sw, sh, u, v)
                    val lb = samplePlane(pLight.b, sw, sh, u, v)
                    val hr = samplePlane(heavyRgb.r, sw, sh, u, v)
                    val hg = samplePlane(heavyRgb.g, sw, sh, u, v)
                    val hb = samplePlane(heavyRgb.b, sw, sh, u, v)
                    val useBackground = backgroundMix >= depthMix
                    val blurR = if (useBackground) hr else lr + (hr - lr) * coc
                    val blurG = if (useBackground) hg else lg + (hg - lg) * coc
                    val blurB = if (useBackground) hb else lb + (hb - lb) * coc
                    br = br + (blurR - br) * mix
                    bg = bg + (blurG - bg) * mix
                    bb = bb + (blurB - bb) * mix
                    if (state.bokehGlow > 0.01f) {
                        val gv = samplePlane(glow.glow, sw, sh, u, v) * state.bokehGlow * mix * 1.6f
                        br += gv * 1.05f
                        bg += gv
                        bb += gv * 0.88f
                    }
                }

                // Lighting cards.
                var evSubject = 0f
                var evBackground = bgLight * lightAmount
                var rimAdd = 0f
                var dayLift = 0f
                if (lightCard != "none" && lightAmount > 0.001f) {
                    val dx = u - lx
                    val dyv = v - ly
                    val dist = sqrt(dx * dx + dyv * dyv)
                    when (lightCard) {
                        "atelier" -> {
                            val dir = ((lx - 0.5f) * (u - 0.5f) + (ly - 0.5f) * (v - 0.5f)) * 2f
                            val key = (0.62f + dir * 1.1f).coerceIn(0.12f, 1f)
                            val fill = state.fill.coerceIn(0f, 1f)
                            evSubject = lightAmount * lightPower * 1.25f * (key + fill * (1f - key))
                            evBackground = (bgLight - 0.1f) * lightAmount
                        }
                        "rim" -> {
                            val rimA = samplePlane(alphaBlur, lrSize, lrSize, u, v)
                            val band = ((alpha - rimA * 0.98f).coerceAtLeast(0f) * alpha).coerceIn(0f, 1f)
                            val px = u - subjCx
                            val py = v - subjCy
                            val plen = max(0.001f, sqrt(px * px + py * py))
                            val face = (0.5f + 0.5f * (px * subjDx + py * subjDy) / (plen * subjLen)).coerceIn(0f, 1f)
                            rimAdd = (band * (0.18f + face * 0.82f) * lightAmount * lightPower * 1.35f).coerceIn(0f, 0.32f)
                            evSubject = lightAmount * lightPower * 0.18f * (0.4f + face)
                            evBackground = bgLight * lightAmount
                        }
                        "beam" -> {
                            val spot = spot(dist, spotRadius, softness, state.falloff, true)
                            evSubject = lightAmount * lightPower * 1.55f * spot
                            evBackground = bgLight * lightAmount - lightAmount * 0.9f * (1f - spot)
                        }
                        "torch" -> {
                            val spot = spot(dist, spotRadius * 1.12f, softness * 0.8f + 0.15f, state.falloff * 0.6f, false)
                            evSubject = lightAmount * lightPower * 1.35f * (0.15f + 0.85f * spot)
                            evBackground = bgLight * lightAmount - lightAmount * 0.5f * (1f - spot)
                        }
                        "daybreak" -> {
                            evSubject = lightAmount * (0.35f + 0.9f * dayBoost)
                            evBackground = lightAmount * (0.25f + 0.7f * dayBoost) + bgLight * 0.4f
                            dayLift = lightAmount * dayAir * 0.55f
                        }
                    }
                }
                val evMain = evSubject * alpha + evBackground * (1f - alpha)
                if (abs(evMain) > 0.0001f || abs(dayLift) > 0.0001f) {
                    val gain = 2f.pow(evMain)
                    br *= gain
                    bg *= gain
                    bb *= gain
                    if (rimAdd > 0.0001f) {
                        br += rimAdd * 1.15f
                        bg += rimAdd * 1.0f
                        bb += rimAdd * 0.82f
                    }
                    if (lightCard == "daybreak" && dayLift > 0.0001f) {
                        val lr = 0.2126f * br + 0.7152f * bg + 0.0722f * bb
                        br += (0.55f - lr) * dayLift * 0.45f * (1f - alpha * 0.5f)
                        bg += (0.55f - lr) * dayLift * 0.45f * (1f - alpha * 0.5f)
                        bb += (0.55f - lr) * dayLift * 0.45f * (1f - alpha * 0.5f)
                    }
                    br *= warmR
                    bb *= warmB
                }
                // Background tint and global warmth on background.
                if (abs(bgTint) > 0.001f) {
                    val bgW = (1f - alpha) * 0.12f * bgTint
                    br *= 1f + bgW
                    bb *= 1f - bgW
                }
                // Soft highlight shoulder.
                br = shoulder(br)
                bg = shoulder(bg)
                bb = shoulder(bb)

                if (state.graphite) {
                    val lum = 0.2126f * br + 0.7152f * bg + 0.0722f * bb
                    val y = (lum - 0.18f) * 1.08f + 0.18f
                    br = y; bg = y; bb = y
                }
                out[y * w + x] = argb(toSrgb(br), toSrgb(bg), toSrgb(bb))
            }
        }
        return Bitmap.createBitmap(out, w, h, Config.ARGB_8888)
    }

    private fun shoulder(v: Float): Float {
        if (v <= 0.82f) return v.coerceAtLeast(0f)
        val x = (v - 0.82f) / 1.15f
        return 0.82f + 1.15f * (x / (1f + x))
    }

    private fun spot(dist: Float, radius: Float, softness: Float, falloff: Float, hard: Boolean): Float {
        val r = max(0.05f, radius)
        val t = (dist / r).coerceIn(0f, 1.6f)
        val inner = max(0.02f, 0.15f + softness * 0.65f)
        var s = if (t <= inner) 1f else ((1.6f - t) / (1.6f - inner)).coerceIn(0f, 1f)
        s = s * s * (3f - 2f * s)
        if (hard) s = s.pow(1f + falloff * 1.8f)
        else s = s.pow(1f + falloff * 0.8f)
        return s
    }

    private fun samplePlane(plane: FloatArray, w: Int, h: Int, u: Float, v: Float): Float {
        if (plane.isEmpty()) return 0f
        val fx = u * (w - 1)
        val fy = v * (h - 1)
        val x0 = fx.toInt().coerceIn(0, w - 1)
        val y0 = fy.toInt().coerceIn(0, h - 1)
        val x1 = (x0 + 1).coerceAtMost(w - 1)
        val y1 = (y0 + 1).coerceAtMost(h - 1)
        val tx = fx - x0
        val ty = fy - y0
        return (plane[y0 * w + x0] * (1 - tx) + plane[y0 * w + x1] * tx) * (1 - ty) +
            (plane[y1 * w + x0] * (1 - tx) + plane[y1 * w + x1] * tx) * ty
    }

    private fun boxBlurFloat(src: FloatArray, w: Int, h: Int, radius: Int): FloatArray {
        if (radius <= 0) return src.copyOf()
        val tmp = FloatArray(w * h)
        val out = FloatArray(w * h)
        val r = radius.coerceAtMost(max(w, h))
        for (y in 0 until h) {
            var sum = 0f
            var count = 0
            for (x in -r..r) {
                if (x in 0 until w) { sum += src[y * w + x]; count++ }
            }
            for (x in 0 until w) {
                tmp[y * w + x] = sum / count
                val remove = x - r
                if (remove in 0 until w) { sum -= src[y * w + remove]; count-- }
                val add = x + r + 1
                if (add in 0 until w) { sum += src[y * w + add]; count++ }
            }
        }
        for (x in 0 until w) {
            var sum = 0f
            var count = 0
            for (y in -r..r) {
                if (y in 0 until h) { sum += tmp[y * w + x]; count++ }
            }
            for (y in 0 until h) {
                out[y * w + x] = sum / count
                val remove = y - r
                if (remove in 0 until h) { sum -= tmp[remove * w + x]; count-- }
                val add = y + r + 1
                if (add in 0 until h) { sum += tmp[add * w + x]; count++ }
            }
        }
        return out
    }

    // ---------------------------------------------------------------- Cutout

    fun cutout(subject: Bitmap, matte: Bitmap): Bitmap {
        val w = subject.width
        val h = subject.height
        val src = IntArray(w * h)
        subject.getPixels(src, 0, w, 0, 0, w, h)
        val mw = matte.width
        val mh = matte.height
        val mp = IntArray(mw * mh)
        matte.getPixels(mp, 0, mw, 0, 0, mw, mh)
        val out = IntArray(w * h)
        for (y in 0 until h) {
            val my = y.toFloat() / max(1, h - 1) * (mh - 1)
            val y0 = my.toInt().coerceIn(0, mh - 1)
            val y1 = (y0 + 1).coerceAtMost(mh - 1)
            val fy = my - y0
            for (x in 0 until w) {
                val mx = x.toFloat() / max(1, w - 1) * (mw - 1)
                val x0 = mx.toInt().coerceIn(0, mw - 1)
                val x1 = (x0 + 1).coerceAtMost(mw - 1)
                val fx = mx - x0
                fun a(idx: Int) = (mp[idx] ushr 24) and 0xff
                val av = ((a(y0 * mw + x0) * (1 - fx) + a(y0 * mw + x1) * fx) * (1 - fy) +
                    (a(y1 * mw + x0) * (1 - fx) + a(y1 * mw + x1) * fx) * fy).roundToInt().coerceIn(0, 255)
                val p = src[y * w + x]
                out[y * w + x] = (av shl 24) or (p and 0x00ffffff)
            }
        }
        return Bitmap.createBitmap(out, w, h, Config.ARGB_8888)
    }

    /** Depth preview colors: near = warm white, far = deep blue. */
    fun depthPreview(depth: Bitmap): Bitmap {
        val w = depth.width
        val h = depth.height
        val px = IntArray(w * h)
        depth.getPixels(px, 0, w, 0, 0, w, h)
        val out = IntArray(w * h) { i ->
            val d = (px[i] and 0xff) / 255f
            val r = (20 + 230 * d).roundToInt().coerceIn(0, 255)
            val g = (25 + 205 * d).roundToInt().coerceIn(0, 255)
            val b = (60 + 130 * d).roundToInt().coerceIn(0, 255)
            argb(r, g, b)
        }
        return Bitmap.createBitmap(out, w, h, Config.ARGB_8888)
    }

    fun mattePreview(matte: Bitmap): Bitmap {
        val w = matte.width
        val h = matte.height
        val px = IntArray(w * h)
        matte.getPixels(px, 0, w, 0, 0, w, h)
        val out = IntArray(w * h) { i ->
            val a = ((px[i] ushr 24) and 0xff) / 255f
            val r = (245 * a + 20 * (1 - a)).roundToInt()
            val g = (245 * a + 24 * (1 - a)).roundToInt()
            val b = (245 * a + 32 * (1 - a)).roundToInt()
            argb(r, g, b)
        }
        return Bitmap.createBitmap(out, w, h, Config.ARGB_8888)
    }
}
