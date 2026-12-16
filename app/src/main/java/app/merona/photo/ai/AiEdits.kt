package app.merona.photo.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import java.io.File
import kotlin.math.min
import org.json.JSONArray
import org.json.JSONObject

data class RegionStroke(
    val points: List<Pair<Float, Float>>,
    val radius: Float,
    val add: Boolean,
)

data class DepthStudioState(
    val enabled: Boolean = false,
    val focusEnabled: Boolean = false,
    val focusAmount: Float = 0.65f,
    val focusX: Float = 0.5f,
    val focusY: Float = 0.55f,
    val focusDepth: Float = 0.65f,
    val depthOfField: Float = 0.35f,
    val blur: Float = 0.55f,
    val bokehGlow: Float = 0.35f,
    val backgroundBlur: Float = 0f,
    val keepEveryoneSharp: Boolean = true,
    val lightCard: String = "none",
    val graphite: Boolean = false,
    val lightAmount: Float = 0.7f,
    val lightX: Float = 0.35f,
    val lightY: Float = 0.3f,
    val lightPower: Float = 0.55f,
    val lightSoftness: Float = 0.5f,
    val lightWarmth: Float = 0f,
    val backgroundLight: Float = -0.15f,
    val backgroundTint: Float = 0f,
    val fill: Float = 0.35f,
    val rimWidth: Float = 0.4f,
    val spotSize: Float = 0.55f,
    val falloff: Float = 0.5f,
    val dayBrightness: Float = 0.55f,
    val dayAir: Float = 0.5f,
) {
    val isActive: Boolean get() = focusEnabled || backgroundBlur > 0.001f || lightCard != "none" || graphite
}

data class DetailState(
    val enabled: Boolean = false,
    val mode: String = "x2",
    val variant: String = "balanced",
)

data class CleanDetailState(
    val enabled: Boolean = false,
    val strength: Float = 0.6f,
)

data class SkyState(
    val gradeEnabled: Boolean = false,
    val swapEnabled: Boolean = false,
    val exposure: Float = 0.05f,
    val highlights: Float = -0.2f,
    val dehaze: Float = 0.15f,
    val clarity: Float = 0.1f,
    val contrast: Float = 0.05f,
    val saturation: Float = 0.12f,
    val temperature: Float = 0f,
    val skyPreset: String = "clear",
    val skyScale: Float = 1f,
    val skyX: Float = 0f,
    val skyY: Float = 0f,
    val skyRotation: Float = 0f,
    val skyBlend: Float = 0.85f,
    val matchLight: Boolean = true,
    val relightEnabled: Boolean = true,
    val relightStrength: Float = 0.7f,
    val relightExposure: Float = 0f,
    val relightWarmth: Float = 0f,
    val relightLightX: Float = 0.72f,
    val relightLightY: Float = 0.22f,
    val relightHaze: Float = 0.3f,
    val relightEdgeWrap: Float = 0.35f,
    val protectSkin: Boolean = true,
) {
    val isActive: Boolean get() = gradeEnabled || swapEnabled
}

data class AiEdits(
    val depth: DepthStudioState = DepthStudioState(),
    val detail: DetailState = DetailState(),
    val cleanDetail: CleanDetailState = CleanDetailState(),
    val sky: SkyState = SkyState(),
    val matteStrokes: List<RegionStroke> = emptyList(),
    val matteModel: String = "portrait",
) {
    val isActive: Boolean
        get() = depth.isActive || detail.enabled || cleanDetail.enabled || sky.isActive
}

object AiStore {
    private const val EDITS_DIR = "ai-edits"
    private const val CACHE_DIR = "ai-cache"
    const val MATTE_AUTO = "matte_auto.png"
    const val MATTE_REFINED = "matte.png"
    const val DEPTH_MAP = "depth.png"
    const val SKY_MAP = "sky.png"

    fun safeName(photoName: String): String =
        photoName.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "photo" }.take(96)

    fun sidecarFile(context: Context, photoName: String): File =
        File(File(context.filesDir, EDITS_DIR).apply { mkdirs() }, "${safeName(photoName)}.json")

    fun cacheDir(context: Context, photoName: String): File =
        File(File(context.filesDir, CACHE_DIR), safeName(photoName)).apply { mkdirs() }

    fun cacheFile(context: Context, photoName: String, name: String): File =
        File(cacheDir(context, photoName), name)

    fun loadEdits(context: Context, photoName: String): AiEdits {
        val file = sidecarFile(context, photoName)
        if (!file.isFile) return AiEdits()
        return runCatching { parse(JSONObject(file.readText())) }.getOrDefault(AiEdits())
    }

    fun saveEdits(context: Context, photoName: String, edits: AiEdits) {
        runCatching {
            sidecarFile(context, photoName).writeText(encode(edits).toString())
        }
    }

    fun deletePhoto(context: Context, photoName: String) {
        runCatching { sidecarFile(context, photoName).delete() }
        runCatching {
            File(File(context.filesDir, CACHE_DIR), safeName(photoName)).deleteRecursively()
        }
    }

    fun saveBitmap(file: File, bitmap: Bitmap): Boolean = runCatching {
        file.parentFile?.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        true
    }.getOrDefault(false)

    fun loadBitmap(file: File): Bitmap? {
        if (!file.isFile) return null
        return runCatching { BitmapFactory.decodeFile(file.path) }.getOrNull()
    }

    fun loadMatteRefined(context: Context, photoName: String, edits: AiEdits): Bitmap? {
        val auto = loadBitmap(cacheFile(context, photoName, MATTE_AUTO)) ?: return null
        if (edits.matteStrokes.isEmpty()) return auto
        val copy = auto.copy(Bitmap.Config.ARGB_8888, true) ?: return auto
        auto.recycle()
        val canvas = Canvas(copy)
        val w = copy.width.toFloat()
        val h = copy.height.toFloat()
        val minDim = min(w, h)
        edits.matteStrokes.forEach { stroke ->
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.WHITE
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                strokeWidth = stroke.radius * minDim * 2f
                if (!stroke.add) xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
            }
            if (stroke.points.size == 1) {
                val pt = stroke.points.first()
                canvas.drawCircle(
                    pt.first * w,
                    pt.second * h,
                    stroke.radius * minDim,
                    Paint(paint).apply { style = Paint.Style.FILL },
                )
            } else {
                val path = android.graphics.Path()
                stroke.points.forEachIndexed { index, pt ->
                    if (index == 0) path.moveTo(pt.first * w, pt.second * h)
                    else path.lineTo(pt.first * w, pt.second * h)
                }
                canvas.drawPath(path, paint)
            }
        }
        return copy
    }

    fun saveRefinedMatteSnapshot(context: Context, photoName: String, edits: AiEdits): Boolean {
        val refined = loadMatteRefined(context, photoName, edits) ?: return false
        val ok = saveBitmap(cacheFile(context, photoName, MATTE_REFINED), refined)
        refined.recycle()
        return ok
    }

    private fun encode(e: AiEdits): JSONObject {
        val root = JSONObject()
        root.put("version", 1)
        root.put("matteModel", e.matteModel)
        root.put("depth", JSONObject().apply {
            put("enabled", e.depth.enabled)
            put("focusEnabled", e.depth.focusEnabled)
            put("focusAmount", e.depth.focusAmount.toDouble())
            put("focusX", e.depth.focusX.toDouble())
            put("focusY", e.depth.focusY.toDouble())
            put("focusDepth", e.depth.focusDepth.toDouble())
            put("depthOfField", e.depth.depthOfField.toDouble())
            put("blur", e.depth.blur.toDouble())
            put("bokehGlow", e.depth.bokehGlow.toDouble())
            put("backgroundBlur", e.depth.backgroundBlur.toDouble())
            put("keepEveryoneSharp", e.depth.keepEveryoneSharp)
            put("lightCard", e.depth.lightCard)
            put("graphite", e.depth.graphite)
            put("lightAmount", e.depth.lightAmount.toDouble())
            put("lightX", e.depth.lightX.toDouble())
            put("lightY", e.depth.lightY.toDouble())
            put("lightPower", e.depth.lightPower.toDouble())
            put("lightSoftness", e.depth.lightSoftness.toDouble())
            put("lightWarmth", e.depth.lightWarmth.toDouble())
            put("backgroundLight", e.depth.backgroundLight.toDouble())
            put("backgroundTint", e.depth.backgroundTint.toDouble())
            put("fill", e.depth.fill.toDouble())
            put("rimWidth", e.depth.rimWidth.toDouble())
            put("spotSize", e.depth.spotSize.toDouble())
            put("falloff", e.depth.falloff.toDouble())
            put("dayBrightness", e.depth.dayBrightness.toDouble())
            put("dayAir", e.depth.dayAir.toDouble())
        })
        root.put("detail", JSONObject().apply {
            put("enabled", e.detail.enabled)
            put("mode", e.detail.mode)
            put("variant", e.detail.variant)
        })
        root.put("cleanDetail", JSONObject().apply {
            put("enabled", e.cleanDetail.enabled)
            put("strength", e.cleanDetail.strength.toDouble())
        })
        root.put("sky", JSONObject().apply {
            put("gradeEnabled", e.sky.gradeEnabled)
            put("swapEnabled", e.sky.swapEnabled)
            put("exposure", e.sky.exposure.toDouble())
            put("highlights", e.sky.highlights.toDouble())
            put("dehaze", e.sky.dehaze.toDouble())
            put("clarity", e.sky.clarity.toDouble())
            put("contrast", e.sky.contrast.toDouble())
            put("saturation", e.sky.saturation.toDouble())
            put("temperature", e.sky.temperature.toDouble())
            put("skyPreset", e.sky.skyPreset)
            put("skyScale", e.sky.skyScale.toDouble())
            put("skyX", e.sky.skyX.toDouble())
            put("skyY", e.sky.skyY.toDouble())
            put("skyRotation", e.sky.skyRotation.toDouble())
            put("skyBlend", e.sky.skyBlend.toDouble())
            put("matchLight", e.sky.matchLight)
            put("relightEnabled", e.sky.relightEnabled)
            put("relightStrength", e.sky.relightStrength.toDouble())
            put("relightExposure", e.sky.relightExposure.toDouble())
            put("relightWarmth", e.sky.relightWarmth.toDouble())
            put("relightLightX", e.sky.relightLightX.toDouble())
            put("relightLightY", e.sky.relightLightY.toDouble())
            put("relightHaze", e.sky.relightHaze.toDouble())
            put("relightEdgeWrap", e.sky.relightEdgeWrap.toDouble())
            put("protectSkin", e.sky.protectSkin)
        })
        val strokes = JSONArray()
        e.matteStrokes.forEach { stroke ->
            val pts = JSONArray()
            stroke.points.forEach { (x, y) ->
                pts.put(JSONArray().put(x.toDouble()).put(y.toDouble()))
            }
            strokes.put(
                JSONObject().apply {
                    put("radius", stroke.radius.toDouble())
                    put("add", stroke.add)
                    put("points", pts)
                },
            )
        }
        root.put("matteStrokes", strokes)
        return root
    }

    private fun parse(root: JSONObject): AiEdits {
        val d = root.optJSONObject("depth") ?: JSONObject()
        val detailObj = root.optJSONObject("detail") ?: JSONObject()
        val cleanObj = root.optJSONObject("cleanDetail") ?: JSONObject()
        val skyObj = root.optJSONObject("sky") ?: JSONObject()
        val strokes = mutableListOf<RegionStroke>()
        root.optJSONArray("matteStrokes")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val ptsArr = o.optJSONArray("points") ?: continue
                val pts = mutableListOf<Pair<Float, Float>>()
                for (j in 0 until ptsArr.length()) {
                    val p = ptsArr.optJSONArray(j) ?: continue
                    pts.add(p.optDouble(0, 0.0).toFloat() to p.optDouble(1, 0.0).toFloat())
                }
                strokes.add(
                    RegionStroke(
                        points = pts,
                        radius = o.optDouble("radius", 0.04).toFloat(),
                        add = o.optBoolean("add", true),
                    ),
                )
            }
        }
        return AiEdits(
            depth = DepthStudioState(
                enabled = d.optBoolean("enabled", false),
                focusEnabled = d.optBoolean("focusEnabled", false),
                focusAmount = d.optDouble("focusAmount", 0.65).toFloat(),
                focusX = d.optDouble("focusX", 0.5).toFloat(),
                focusY = d.optDouble("focusY", 0.55).toFloat(),
                focusDepth = d.optDouble("focusDepth", 0.65).toFloat(),
                depthOfField = d.optDouble("depthOfField", 0.35).toFloat(),
                blur = d.optDouble("blur", 0.55).toFloat(),
                bokehGlow = d.optDouble("bokehGlow", 0.35).toFloat(),
                backgroundBlur = d.optDouble("backgroundBlur", 0.0).toFloat(),
                keepEveryoneSharp = d.optBoolean("keepEveryoneSharp", true),
                lightCard = d.optString("lightCard", "none"),
                graphite = d.optBoolean("graphite", false),
                lightAmount = d.optDouble("lightAmount", 0.7).toFloat(),
                lightX = d.optDouble("lightX", 0.35).toFloat(),
                lightY = d.optDouble("lightY", 0.3).toFloat(),
                lightPower = d.optDouble("lightPower", 0.55).toFloat(),
                lightSoftness = d.optDouble("lightSoftness", 0.5).toFloat(),
                lightWarmth = d.optDouble("lightWarmth", 0.0).toFloat(),
                backgroundLight = d.optDouble("backgroundLight", -0.15).toFloat(),
                backgroundTint = d.optDouble("backgroundTint", 0.0).toFloat(),
                fill = d.optDouble("fill", 0.35).toFloat(),
                rimWidth = d.optDouble("rimWidth", 0.4).toFloat(),
                spotSize = d.optDouble("spotSize", 0.55).toFloat(),
                falloff = d.optDouble("falloff", 0.5).toFloat(),
                dayBrightness = d.optDouble("dayBrightness", 0.55).toFloat(),
                dayAir = d.optDouble("dayAir", 0.5).toFloat(),
            ),
            detail = DetailState(
                enabled = detailObj.optBoolean("enabled", false),
                mode = detailObj.optString("mode", "x2"),
                variant = detailObj.optString("variant", "balanced"),
            ),
            cleanDetail = CleanDetailState(
                enabled = cleanObj.optBoolean("enabled", false),
                strength = cleanObj.optDouble("strength", 0.6).toFloat(),
            ),
            sky = SkyState(
                gradeEnabled = skyObj.optBoolean("gradeEnabled", false),
                swapEnabled = skyObj.optBoolean("swapEnabled", false),
                exposure = skyObj.optDouble("exposure", 0.05).toFloat(),
                highlights = skyObj.optDouble("highlights", -0.2).toFloat(),
                dehaze = skyObj.optDouble("dehaze", 0.15).toFloat(),
                clarity = skyObj.optDouble("clarity", 0.1).toFloat(),
                contrast = skyObj.optDouble("contrast", 0.05).toFloat(),
                saturation = skyObj.optDouble("saturation", 0.12).toFloat(),
                temperature = skyObj.optDouble("temperature", 0.0).toFloat(),
                skyPreset = skyObj.optString("skyPreset", "clear"),
                skyScale = skyObj.optDouble("skyScale", 1.0).toFloat(),
                skyX = skyObj.optDouble("skyX", 0.0).toFloat(),
                skyY = skyObj.optDouble("skyY", 0.0).toFloat(),
                skyRotation = skyObj.optDouble("skyRotation", 0.0).toFloat(),
                skyBlend = skyObj.optDouble("skyBlend", 0.85).toFloat(),
                matchLight = skyObj.optBoolean("matchLight", true),
                relightEnabled = skyObj.optBoolean("relightEnabled", true),
                relightStrength = skyObj.optDouble("relightStrength", 0.7).toFloat(),
                relightExposure = skyObj.optDouble("relightExposure", 0.0).toFloat(),
                relightWarmth = skyObj.optDouble("relightWarmth", 0.0).toFloat(),
                relightLightX = skyObj.optDouble("relightLightX", 0.72).toFloat(),
                relightLightY = skyObj.optDouble("relightLightY", 0.22).toFloat(),
                relightHaze = skyObj.optDouble("relightHaze", 0.3).toFloat(),
                relightEdgeWrap = skyObj.optDouble("relightEdgeWrap", 0.35).toFloat(),
                protectSkin = skyObj.optBoolean("protectSkin", true),
            ),
            matteStrokes = strokes,
            matteModel = root.optString("matteModel", "portrait"),
        )
    }
}
