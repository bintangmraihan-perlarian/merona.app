package app.merona.photo.ui

import android.content.Context
import uniffi.merona_core.CurvePointF
import uniffi.merona_core.EditParams
import uniffi.merona_core.PresetSummary
import uniffi.merona_core.presetImport

/** The eight HSL channels, in the standard order. */
private val HSL_CHANNELS =
    listOf("Red", "Orange", "Yellow", "Green", "Aqua", "Blue", "Purple", "Magenta")

/**
 * A preset as the UI sees it: curated or imported name, parsed summary,
 * and full translation into GPU renderer parameters.
 */
data class Preset(
    val name: String,
    val summary: PresetSummary?,
    val badge: String? = null,
    val storedFileName: String? = null,
) {
    fun toParams(): EditParams {
        if (summary == null) return neutralParams()

        val values = summary.settings.associate { it.key to it.value }
        fun v(key: String): Float = values[key]?.toFloatOrNull() ?: 0f
        fun vOr(primary: String, fallback: String): Float =
            values[primary]?.toFloatOrNull() ?: values[fallback]?.toFloatOrNull() ?: 0f

        val isBw = values["Treatment"]?.equals("Black & White", ignoreCase = true) == true ||
            values["Treatment"]?.equals("Monochrome", ignoreCase = true) == true ||
            values["ConvertToGrayscale"]?.equals("True", ignoreCase = true) == true

        // The XMP <crs:Look> block names a baseline profile. The parser stores that name as
        // LookName so it cannot overwrite the preset's own name. Match by suffix so both
        // third-party profile names and Merona's neutral labels ("Standard", "Vivid",
        // "Monochrome") map to the same profile; presets with no Look stay at 0.
        val lookName = values["LookName"]?.trim()?.lowercase()
        val lookProfile = when {
            lookName == null -> 0u
            lookName.endsWith("vivid") -> 2u
            lookName.endsWith("monochrome") -> 3u
            lookName == "standard" || lookName.endsWith("color") ||
                lookName.endsWith("colour") -> 1u
            else -> 0u
        }

        val grainAmt = v("GrainAmount") / 100f
        val grainSz = values["GrainSize"]?.toFloatOrNull()?.div(100f) ?: 0.25f
        val grainRough = (values["GrainRoughness"] ?: values["GrainFrequency"])?.toFloatOrNull()?.div(100f) ?: 0.5f

        return EditParams(
            exposure = v("Exposure2012"),
            contrast = v("Contrast2012") / 100f,
            highlights = v("Highlights2012") / 100f,
            shadows = v("Shadows2012") / 100f,
            whites = v("Whites2012") / 100f,
            blacks = v("Blacks2012") / 100f,
            saturation = v("Saturation") / 100f,
            vibrance = v("Vibrance") / 100f,
            temperature = vOr("IncrementalTemperature", "Temperature") / 100f,
            tint = vOr("IncrementalTint", "Tint") / 100f,
            hslHue = HSL_CHANNELS.map { v("HueAdjustment$it") / 100f },
            hslSaturation = HSL_CHANNELS.map { v("SaturationAdjustment$it") / 100f },
            hslLuminance = HSL_CHANNELS.map { v("LuminanceAdjustment$it") / 100f },
            // Colour grading: match the reference editor's preset importer exactly, measured with
            // isolation exports (2026-12-01). Mobile reads the legacy SplitToning* keys for the
            // shadow/highlight tints and ColorGradeMidtone* for the midtone tint, and *drops*
            // ColorGradeShadowHue/Sat and ColorGradeHighlightHue/Sat (the applied preset's own
            // export records SplitToning*=0 and no ColorGradeShadowHue at all). The film presets
            // only declare the ColorGrade* pair, which is why their references carry no grading;
            // presets from mobile or from Merona itself use SplitToning* and do apply.
            splitShadowHue = v("SplitToningShadowHue"),
            splitShadowSaturation = (v("SplitToningShadowSaturation") / 100f).coerceIn(0f, 1f),
            splitHighlightHue = v("SplitToningHighlightHue"),
            splitHighlightSaturation = (v("SplitToningHighlightSaturation") / 100f).coerceIn(0f, 1f),
            gradeMidtoneHue = v("ColorGradeMidtoneHue"),
            gradeMidtoneSaturation = (v("ColorGradeMidtoneSat") / 100f).coerceIn(0f, 1f),
            gradeShadowLuminance = (v("ColorGradeShadowLum") / 100f).coerceIn(-1f, 1f),
            gradeMidtoneLuminance = (v("ColorGradeMidtoneLum") / 100f).coerceIn(-1f, 1f),
            gradeHighlightLuminance = (v("ColorGradeHighlightLum") / 100f).coerceIn(-1f, 1f),
            grayscale = isBw,
            grayMix = HSL_CHANNELS.map { (v("GrayMixer$it") / 100f).coerceIn(-1f, 1f) },
            texture = v("Texture") / 100f,
            clarity = v("Clarity2012") / 100f,
            dehaze = v("Dehaze") / 100f,
            vignette = (-v("PostCropVignetteAmount") / 100f).coerceIn(-1f, 1f),
            grain = grainAmt.coerceIn(0f, 1f),
            grainSize = grainSz.coerceIn(0f, 1f),
            grainRoughness = grainRough.coerceIn(0f, 1f),
            glow = 0f,
            glowStyle = 0u,
            blur = 0f,
            blurMode = 0u,
            blurCx = 0.5f,
            blurCy = 0.5f,
            blurInner = 0.22f,
            blurOuter = 0.52f,
            sharpening = (v("Sharpness") / 150f).coerceIn(0f, 1f),
            noiseReduction = (v("LuminanceSmoothing") / 100f).coerceIn(0f, 1f),
            colorNoiseReduction = (v("ColorNoiseReduction") / 100f).coerceIn(0f, 1f),
            removeChromaticAberration = values["AutoLateralCA"] == "1" || values["AutoLateralCA"]?.equals("True", true) == true,
            lensCorrection = values["LensProfileEnable"] == "1" || values["LensProfileEnable"]?.equals("True", true) == true,
            calRedHue = (v("RedHue") / 100f).coerceIn(-1f, 1f),
            calRedSat = (v("RedSaturation") / 100f).coerceIn(-1f, 1f),
            calGreenHue = (v("GreenHue") / 100f).coerceIn(-1f, 1f),
            calGreenSat = (v("GreenSaturation") / 100f).coerceIn(-1f, 1f),
            calBlueHue = (v("BlueHue") / 100f).coerceIn(-1f, 1f),
            calBlueSat = (v("BlueSaturation") / 100f).coerceIn(-1f, 1f),
            hdr = if (values["HDREditMode"] == "1" || values["HDREditMode"]?.equals("True", true) == true) 0.35f else 0f,
            look = lookProfile,
            curveX = summary.curve.map(CurvePointF::x),
            curveY = summary.curve.map(CurvePointF::y),
            curveRedX = summary.curveRed.map(CurvePointF::x),
            curveRedY = summary.curveRed.map(CurvePointF::y),
            curveGreenX = summary.curveGreen.map(CurvePointF::x),
            curveGreenY = summary.curveGreen.map(CurvePointF::y),
            curveBlueX = summary.curveBlue.map(CurvePointF::x),
            curveBlueY = summary.curveBlue.map(CurvePointF::y),
        )
    }
}

/** Neutral preset: the original, unedited photo. */
fun neutralPreset(): Preset = Preset(name = "Original", summary = null, badge = "BASE")

private data class CuratedPreset(val asset: String, val displayName: String, val category: String)

private val CURATED_PRESETS = listOf(
    CuratedPreset("presets/film-1.xmp", "Film 1", "FILM"),
    CuratedPreset("presets/film-2.xmp", "Film 2", "FILM"),
    CuratedPreset("presets/film-3.xmp", "Film 3", "FILM"),
    CuratedPreset("presets/film-4.xmp", "Film 4", "FILM"),
    CuratedPreset("presets/film-5.xmp", "Film 5", "FILM"),
    CuratedPreset("presets/film-6.xmp", "Film 6", "FILM"),
    CuratedPreset("presets/slide-1.xmp", "Slide 1", "SLIDE"),
    CuratedPreset("presets/slide-2.xmp", "Slide 2", "SLIDE"),
    CuratedPreset("presets/slide-3.xmp", "Slide 3", "SLIDE"),
    CuratedPreset("presets/bw-1.xmp", "BW 1", "B&W"),
    CuratedPreset("presets/bw-2.xmp", "BW 2", "B&W"),
    CuratedPreset("presets/bw-3.xmp", "BW 3", "B&W"),
    CuratedPreset("presets/bw-4.xmp", "BW 4", "B&W"),
    CuratedPreset("presets/cinema-1.xmp", "Cinema 1", "CINEMA"),
    CuratedPreset("presets/cinema-2.xmp", "Cinema 2", "CINEMA"),
    CuratedPreset("presets/vintage-1.xmp", "Vintage 1", "VINTAGE"),
)

/** Load Merona's curated preset templates (XMP/DNG/lrtemplate user imports load alongside). */
fun bundledPresets(context: Context): List<Preset> {
    val loaded = CURATED_PRESETS.mapNotNull { item ->
        runCatching {
            val bytes = context.assets.open(item.asset).use { it.readBytes() }
            val summary = presetImport(item.asset, bytes)
            Preset(name = item.displayName, summary = summary, badge = item.category)
        }.getOrNull()
    }
    return listOf(neutralPreset()) + loaded
}

/** Neutral parameters, so the renderer has an explicit no-op state. */
fun neutralParams(): EditParams = EditParams(
    exposure = 0f,
    contrast = 0f,
    highlights = 0f,
    shadows = 0f,
    whites = 0f,
    blacks = 0f,
    saturation = 0f,
    vibrance = 0f,
    temperature = 0f,
    tint = 0f,
    hslHue = List(8) { 0f },
    hslSaturation = List(8) { 0f },
    hslLuminance = List(8) { 0f },
    splitShadowHue = 0f,
    splitShadowSaturation = 0f,
    splitHighlightHue = 0f,
    splitHighlightSaturation = 0f,
    gradeMidtoneHue = 0f,
    gradeMidtoneSaturation = 0f,
    gradeShadowLuminance = 0f,
    gradeMidtoneLuminance = 0f,
    gradeHighlightLuminance = 0f,
    grayscale = false,
    grayMix = List(8) { 0f },
    texture = 0f,
    clarity = 0f,
    dehaze = 0f,
    vignette = 0f,
    grain = 0f,
    grainSize = 0.25f,
    grainRoughness = 0.5f,
    glow = 0f,
    glowStyle = 0u,
    blur = 0f,
    blurMode = 0u,
    blurCx = 0.5f,
    blurCy = 0.5f,
    blurInner = 0.22f,
    blurOuter = 0.52f,
    sharpening = 0f,
    noiseReduction = 0f,
    colorNoiseReduction = 0f,
    removeChromaticAberration = false,
    lensCorrection = false,
    calRedHue = 0f,
    calRedSat = 0f,
    calGreenHue = 0f,
    calGreenSat = 0f,
    calBlueHue = 0f,
    calBlueSat = 0f,
    hdr = 0f,
    look = 0u,
    curveX = emptyList(),
    curveY = emptyList(),
    curveRedX = emptyList(),
    curveRedY = emptyList(),
    curveGreenX = emptyList(),
    curveGreenY = emptyList(),
    curveBlueX = emptyList(),
    curveBlueY = emptyList(),
)

/**
 * Scales a preset's [EditParams] by [amount] (0f = neutral Original, 1f = full preset,
 * up to 2f = reference-style overdrive). Tone curves blend relative to the identity diagonal.
 */
fun scalePresetParams(base: EditParams, amount: Float): EditParams {
    val s = amount.coerceIn(0f, 2f)
    if (s == 0f) return neutralParams()
    if (kotlin.math.abs(s - 1f) < 0.002f) return base
    fun blendCurve(xs: List<Float>, ys: List<Float>): List<Float> =
        xs.zip(ys).map { (x, y) -> (x + (y - x) * s).coerceIn(0f, 255f) }
    return base.copy(
        exposure = (base.exposure * s).coerceIn(-5f, 5f),
        contrast = (base.contrast * s).coerceIn(-1f, 1f),
        highlights = (base.highlights * s).coerceIn(-1f, 1f),
        shadows = (base.shadows * s).coerceIn(-1f, 1f),
        whites = (base.whites * s).coerceIn(-1f, 1f),
        blacks = (base.blacks * s).coerceIn(-1f, 1f),
        saturation = (base.saturation * s).coerceIn(-1f, 1f),
        vibrance = (base.vibrance * s).coerceIn(-1f, 1f),
        temperature = (base.temperature * s).coerceIn(-1f, 1f),
        tint = (base.tint * s).coerceIn(-1f, 1f),
        hslHue = base.hslHue.map { (it * s).coerceIn(-1f, 1f) },
        hslSaturation = base.hslSaturation.map { (it * s).coerceIn(-1f, 1f) },
        hslLuminance = base.hslLuminance.map { (it * s).coerceIn(-1f, 1f) },
        splitShadowSaturation = (base.splitShadowSaturation * s).coerceIn(0f, 1f),
        splitHighlightSaturation = (base.splitHighlightSaturation * s).coerceIn(0f, 1f),
        gradeMidtoneSaturation = (base.gradeMidtoneSaturation * s).coerceIn(0f, 1f),
        gradeShadowLuminance = (base.gradeShadowLuminance * s).coerceIn(-1f, 1f),
        gradeMidtoneLuminance = (base.gradeMidtoneLuminance * s).coerceIn(-1f, 1f),
        gradeHighlightLuminance = (base.gradeHighlightLuminance * s).coerceIn(-1f, 1f),
        texture = (base.texture * s).coerceIn(-1f, 1f),
        clarity = (base.clarity * s).coerceIn(-1f, 1f),
        dehaze = (base.dehaze * s).coerceIn(-1f, 1f),
        vignette = (base.vignette * s).coerceIn(-1f, 1f),
        grain = (base.grain * s).coerceIn(0f, 1f),
        glow = (base.glow * s).coerceIn(0f, 1f),
        blur = (base.blur * s).coerceIn(0f, 1f),
        sharpening = (base.sharpening * s).coerceIn(0f, 1f),
        noiseReduction = (base.noiseReduction * s).coerceIn(0f, 1f),
        colorNoiseReduction = (base.colorNoiseReduction * s).coerceIn(0f, 1f),
        calRedHue = (base.calRedHue * s).coerceIn(-1f, 1f),
        calRedSat = (base.calRedSat * s).coerceIn(-1f, 1f),
        calGreenHue = (base.calGreenHue * s).coerceIn(-1f, 1f),
        calGreenSat = (base.calGreenSat * s).coerceIn(-1f, 1f),
        calBlueHue = (base.calBlueHue * s).coerceIn(-1f, 1f),
        calBlueSat = (base.calBlueSat * s).coerceIn(-1f, 1f),
        hdr = (base.hdr * s).coerceIn(0f, 1f),
        curveY = blendCurve(base.curveX, base.curveY),
        curveRedY = blendCurve(base.curveRedX, base.curveRedY),
        curveGreenY = blendCurve(base.curveGreenX, base.curveGreenY),
        curveBlueY = blendCurve(base.curveBlueX, base.curveBlueY),
    )
}

/** Maps a region's local controls to a full neutral render pass. */
fun editFromLocal(e: app.merona.photo.ai.LocalEdit): EditParams = neutralParams().copy(
    exposure = e.exposure,
    contrast = e.contrast,
    highlights = e.highlights,
    shadows = e.shadows,
    whites = e.whites,
    blacks = e.blacks,
    temperature = e.temperature,
    tint = e.tint,
    vibrance = e.vibrance,
    saturation = e.saturation,
    grayscale = e.grayscale,
    splitShadowHue = e.splitShadowHue,
    splitShadowSaturation = e.splitShadowSat,
    splitHighlightHue = e.splitHighlightHue,
    splitHighlightSaturation = e.splitHighlightSat,
    gradeMidtoneHue = e.gradeMidtoneHue,
    gradeMidtoneSaturation = e.gradeMidtoneSat,
    texture = e.texture,
    clarity = e.clarity,
    dehaze = e.dehaze,
    glow = e.glow,
    grain = e.grain,
    grainSize = e.grainSize,
    grainRoughness = e.grainRoughness,
    sharpening = e.sharpening,
    noiseReduction = e.noiseReduction,
    colorNoiseReduction = e.colorNoiseReduction,
    blur = e.blur,
    blurMode = 0u,
    hslHue = e.hslHue,
    hslSaturation = e.hslSat,
    hslLuminance = e.hslLum,
    curveX = e.curveX,
    curveY = e.curveY,
    curveRedX = e.curveRedX,
    curveRedY = e.curveRedY,
    curveGreenX = e.curveGreenX,
    curveGreenY = e.curveGreenY,
    curveBlueX = e.curveBlueX,
    curveBlueY = e.curveBlueY,
)
