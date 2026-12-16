package app.merona.photo.ui

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import android.os.Build
import android.os.SystemClock
import android.provider.MediaStore
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.automirrored.rounded.ShowChart
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.Camera
import androidx.compose.material.icons.rounded.ChangeHistory
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PhotoFilter
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Tonality
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.merona.photo.ai.AiEdits
import app.merona.photo.ai.AiEffects
import app.merona.photo.ai.AiPackCatalog
import app.merona.photo.ai.AiPackRepository
import app.merona.photo.ai.AiPackUiState
import app.merona.photo.ai.AiStore
import app.merona.photo.ai.EditRegion
import app.merona.photo.ai.LocalEdit
import app.merona.photo.ai.RegionEffects
import app.merona.photo.ai.RegionMasks
import app.merona.photo.ai.RegionStore
import app.merona.photo.ai.CleanDetailState
import app.merona.photo.ai.DepthStudioState
import app.merona.photo.ai.DetailState
import app.merona.photo.ai.GradeAssist
import app.merona.photo.ai.GradeSuggestion
import app.merona.photo.ai.InpaintModel
import app.merona.photo.ai.InpaintingEngine
import app.merona.photo.ai.ModelRepository
import app.merona.photo.ai.RegionStroke
import app.merona.photo.ai.RemovalOp
import app.merona.photo.ai.RemovalStore
import app.merona.photo.ai.SkyState
import app.merona.photo.ai.VisionEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.merona_core.EditParams
import uniffi.merona_core.EditSnapshot
import uniffi.merona_core.Image
import uniffi.merona_core.editLoadJson
import uniffi.merona_core.editPaste
import uniffi.merona_core.editSaveJson
import uniffi.merona_core.imageApplyPatch
import uniffi.merona_core.imageCrop
import uniffi.merona_core.imageFlip
import uniffi.merona_core.imageOpen
import uniffi.merona_core.imageRender
import uniffi.merona_core.imageResize
import uniffi.merona_core.imageRotate90
import uniffi.merona_core.presetExportSnapshotDng
import uniffi.merona_core.presetExportSnapshotXmp
import java.io.File
import java.nio.ByteBuffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private const val PREVIEW_MAX = 2560u
private const val PROXY_MAX = 800u
private const val EXPORT_MAX = 4096

private enum class Tool {
    None, Presets, Crop, Edit, Ai, RemoveObject,
    DepthStudio, Regions, Detail, CleanDetail, GradeAssist, Sky,
}

private fun isAiTool(tool: Tool): Boolean = when (tool) {
    Tool.Ai, Tool.RemoveObject, Tool.DepthStudio, Tool.Regions, Tool.Detail,
    Tool.CleanDetail, Tool.GradeAssist, Tool.Sky -> true
    else -> false
}

private data class HistoryEntry(
    val params: EditParams,
    val removals: List<RemovalOp>,
    val ai: AiEdits = AiEdits(),
    val regions: List<EditRegion> = emptyList(),
)

private data class MapsLoaded(
    val depth: Bitmap?,
    val matte: Bitmap?,
    val depthPreview: Bitmap?,
    val mattePreview: Bitmap?,
    val skyFraction: Float?,
)

/** A brush stroke in normalised source coordinates (0..1). */
private data class MaskStroke(val points: List<Offset>, val radius: Float)

private data class RemovalCandidate(
    val base: Image,
    val preview: Bitmap,
    val patch: Bitmap,
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int,
    val sourceWidth: Int,
    val sourceHeight: Int,
    val modelId: String,
)

private enum class EditCategory(val label: String, val icon: ImageVector) {
    Light("Light", Icons.Rounded.LightMode),
    Curve("Curve", Icons.AutoMirrored.Rounded.ShowChart),
    Color("Color", Icons.Rounded.Palette),
    Grading("Grading", Icons.Rounded.Tonality),
    Blur("Blur", Icons.Rounded.BlurOn),
    Effects("Effects", Icons.Rounded.AutoFixHigh),
    Detail("Detail", Icons.Rounded.ChangeHistory),
    Optics("Optics", Icons.Rounded.Camera),
}

private enum class PresetFilterTab(val label: String) { All("All"), Presets("Presets"), Imported("Imported") }
private val BLUR_MODES = listOf("Whole" to 0u, "Radial" to 1u, "Linear" to 2u, "Vignette" to 3u)

private enum class ColorSubTab(val label: String) { Basic("Basic"), Mix("Color Mix"), Calibration("Calibration") }
private enum class GradingBand(val label: String) { Shadows("Shadows"), Midtones("Midtones"), Highlights("Highlights") }
private enum class EffectsSubTab(val label: String) {
    General("General"), Vignette("Vignette"), Grain("Grain"), Glow("Glow")
}

private val HSL_SWATCHES = listOf(
    "Red" to Color(0xFFE5484D),
    "Orange" to Color(0xFFF76B15),
    "Yellow" to Color(0xFFFFC53D),
    "Green" to Color(0xFF30A46C),
    "Aqua" to Color(0xFF00A2C7),
    "Blue" to Color(0xFF3E63DD),
    "Purple" to Color(0xFF8E4EC6),
    "Magenta" to Color(0xFFD6409F),
)

private val GLOW_STYLES = listOf("Bloom", "Diffusion", "Halation", "Motion", "Streak")

private enum class ExportFormat(val label: String, val ext: String, val mime: String) {
    JPEG("JPEG · 98% Quality", "jpg", "image/jpeg"),
    PNG("PNG · Lossless", "png", "image/png"),
}

private data class Loaded(
    val base: Image,
    val working: Image,
    val proxy: Image,
    val thumbSrc: Image,
    val origWidth: Int,
    val origHeight: Int,
    val isUltraHdr: Boolean,
)

@Composable
fun EditorScreen(
    photo: GalleryPhoto?,
    presets: List<Preset>,
    library: List<GalleryPhoto> = emptyList(),
    onSwitchPhoto: (GalleryPhoto) -> Unit = {},
    onBack: () -> Unit,
    onEdited: (GalleryPhoto?) -> Unit,
    onThumbnailUpdated: () -> Unit = {},
    onPresetsChanged: () -> Unit = {},
    onOpenModelSettings: () -> Unit = {},
) {
    DarkroomSurface {
        EditorScreenContent(
            photo = photo,
            presets = presets,
            library = library,
            onSwitchPhoto = onSwitchPhoto,
            onBack = onBack,
            onEdited = onEdited,
            onThumbnailUpdated = onThumbnailUpdated,
            onPresetsChanged = onPresetsChanged,
            onOpenModelSettings = onOpenModelSettings,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EditorScreenContent(
    photo: GalleryPhoto?,
    presets: List<Preset>,
    library: List<GalleryPhoto>,
    onSwitchPhoto: (GalleryPhoto) -> Unit,
    onBack: () -> Unit,
    onEdited: (GalleryPhoto?) -> Unit,
    onThumbnailUpdated: () -> Unit,
    onPresetsChanged: () -> Unit,
    onOpenModelSettings: () -> Unit,
) {
    val palette = MeronaColors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val swipeOffsetX = remember { Animatable(0f) }
    val currentLibraryIndex = remember(photo?.uri, library) {
        if (photo == null) -1 else library.indexOfFirst { it.uri == photo.uri }
    }

    LaunchedEffect(Unit) {
        ModelRepository.init(context)
        AiPackRepository.init(context)
    }
    val modelState by ModelRepository.state.collectAsStateWithLifecycle()
    val packState by AiPackRepository.state.collectAsStateWithLifecycle()
    val aiPhotoName = photo?.name ?: "sample-photo.jpg"
    var loaded by remember { mutableStateOf<Loaded?>(null) }
    var useUltraHdr by remember { mutableStateOf(false) }
    var sidecarLoaded by remember { mutableStateOf(false) }
    var removalOps by remember { mutableStateOf<List<RemovalOp>>(emptyList()) }
    var aiEdits by remember { mutableStateOf(AiEdits()) }
    var regions by remember { mutableStateOf<List<EditRegion>>(emptyList()) }
    var regionsLoaded by remember { mutableStateOf(false) }
    var selectedRegionId by remember { mutableStateOf<String?>(null) }
    var regionMode by remember { mutableStateOf("mask") }
    var regionAdjustTab by remember { mutableStateOf("Light") }
    var regionBrushMode by remember { mutableStateOf("off") }
    var regionBrushSize by remember { mutableFloatStateOf(0.06f) }
    var regionBrushPreview by remember { mutableStateOf(false) }
    var aiSliderDragging by remember { mutableStateOf(false) }
    var regionMatteVisible by remember { mutableStateOf(true) }
    var regionAnalyzing by remember { mutableStateOf(false) }
    var regionPreview by remember { mutableStateOf<Bitmap?>(null) }
    var regionClipboard by remember { mutableStateOf<LocalEdit?>(null) }
    var regionLastChange by remember { mutableLongStateOf(0L) }
    var aiPreview by remember { mutableStateOf<Bitmap?>(null) }
    var aiMapsVersion by remember { mutableIntStateOf(0) }
    var analyzingAi by remember { mutableStateOf(false) }
    var aiDepthMapVisible by remember { mutableStateOf(false) }
    var aiMatteVisible by remember { mutableStateOf(false) }
    var aiBrushMode by remember { mutableStateOf("off") }
    var aiBrushSize by remember { mutableFloatStateOf(0.05f) }
    var aiActiveStroke by remember { mutableStateOf<RegionStroke?>(null) }
    var aiDepthRaw by remember { mutableStateOf<Bitmap?>(null) }
    var aiMatteRaw by remember { mutableStateOf<Bitmap?>(null) }
    var aiDepthPreviewBmp by remember { mutableStateOf<Bitmap?>(null) }
    var aiMattePreviewBmp by remember { mutableStateOf<Bitmap?>(null) }
    var aiSkyFound by remember { mutableStateOf(true) }
    var aiMapsReady by remember { mutableStateOf(false) }
    var aiLastChange by remember { mutableLongStateOf(0L) }
    var gradeSuggestions by remember { mutableStateOf<List<GradeSuggestion>>(emptyList()) }
    var gradeThumbs by remember { mutableStateOf<List<ImageBitmap?>>(emptyList()) }
    var gradeSelected by remember { mutableIntStateOf(0) }
    var gradeAmount by remember { mutableFloatStateOf(1f) }
    var gradePreviewParams by remember { mutableStateOf<EditParams?>(null) }
    var cleanDetailAnalysis by remember { mutableStateOf("") }
    var cleanDetailDarkEnough by remember { mutableStateOf(false) }
    var aiGeometryKey by remember { mutableStateOf<String?>(null) }
    val maskStrokes = remember { mutableStateListOf<MaskStroke>() }
    var activeStroke by remember { mutableStateOf<MaskStroke?>(null) }
    var brushSize by remember { mutableFloatStateOf(0.07f) }
    var brushPreview by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf(false) }
    var removalStage by remember { mutableStateOf("") }
    var candidate by remember { mutableStateOf<RemovalCandidate?>(null) }
    var activeAiModel by remember { mutableStateOf<InpaintModel?>(null) }
    var showModelPrompt by remember { mutableStateOf(false) }
    var showModelPicker by remember { mutableStateOf(false) }
    var params by remember { mutableStateOf(neutralParams()) }
    var currentName by remember { mutableStateOf("Original") }
    var activePresetBase by remember { mutableStateOf<EditParams?>(null) }
    var presetAmount by remember { mutableFloatStateOf(1f) }
    var preview by remember { mutableStateOf<Bitmap?>(null) }
    var originalPreview by remember { mutableStateOf<Bitmap?>(null) }
    var comparingOriginal by remember { mutableStateOf(false) }
    var presetThumbs by remember { mutableStateOf<List<ImageBitmap?>>(emptyList()) }
    var presetTab by remember { mutableStateOf(PresetFilterTab.All) }
    var tool by remember { mutableStateOf(Tool.None) }
    var category by remember { mutableStateOf(EditCategory.Light) }
    var colorSub by remember { mutableStateOf(ColorSubTab.Basic) }
    var hslBand by remember { mutableIntStateOf(0) }
    var gradingBand by remember { mutableStateOf(GradingBand.Shadows) }
    var curveChannel by remember { mutableStateOf(CurveChannel.White) }
    var effectsSub by remember { mutableStateOf(EffectsSubTab.General) }
    var selectedParamIndex by remember { mutableIntStateOf(0) }
    var dragging by remember { mutableStateOf(false) }
    var dragStartParams by remember { mutableStateOf<EditParams?>(null) }
    var cropDragging by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var statusIsError by remember { mutableStateOf(false) }

    // Crop & geometry state.
    var cropX by remember { mutableFloatStateOf(0f) }
    var cropY by remember { mutableFloatStateOf(0f) }
    var cropW by remember { mutableFloatStateOf(1f) }
    var cropH by remember { mutableFloatStateOf(1f) }
    var angle by remember { mutableFloatStateOf(0f) }
    var quarterTurns by remember { mutableIntStateOf(0) }
    var flipH by remember { mutableStateOf(false) }
    var flipV by remember { mutableStateOf(false) }
    var aspectLabel by remember { mutableStateOf("Free") }
    var lockedAspect by remember { mutableStateOf<Float?>(null) }

    var history by remember { mutableStateOf<List<HistoryEntry>>(emptyList()) }
    var redoStack by remember { mutableStateOf<List<HistoryEntry>>(emptyList()) }
    var clipboard by remember { mutableStateOf<EditSnapshot?>(null) }
    var showMenu by remember { mutableStateOf(false) }
    var showExportDialog by remember { mutableStateOf(false) }
    var showSavePresetDialog by remember { mutableStateOf(false) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var panX by remember { mutableFloatStateOf(0f) }
    var panY by remember { mutableFloatStateOf(0f) }

    fun notify(msg: String, error: Boolean = false) {
        statusIsError = error
        status = msg
    }

    LaunchedEffect(status) {
        if (status.isNotEmpty()) {
            delay(2600)
            status = ""
            statusIsError = false
        }
    }

    LaunchedEffect(category, effectsSub, colorSub, hslBand, gradingBand) {
        selectedParamIndex = 0
    }

    // Load photo (with Android 14+ Ultra HDR Gain Map headroom when enabled) + existing sidecar edits.
    LaunchedEffect(photo?.uri, useUltraHdr) {
        val result = withContext(Dispatchers.Default) {
            runCatching {
                val opened = BitmapLoader.openWorkingImage(
                    context = context,
                    uri = photo?.uri,
                    decodeMaxEdge = EXPORT_MAX,
                    workingMaxDim = PREVIEW_MAX,
                    useGainmap = useUltraHdr,
                )
                val sidecar = if (!sidecarLoaded) {
                    photo?.name?.let { name ->
                        val f = File(File(context.filesDir, "edits"), "$name.json")
                        if (f.exists()) runCatching { editLoadJson(f.readText()) }.getOrNull() else null
                    }
                } else {
                    null
                }
                val ops = if (!sidecarLoaded) {
                    photo?.name?.let { RemovalStore.load(context, it) } ?: emptyList()
                } else {
                    removalOps
                }
                val aiLoaded = if (!sidecarLoaded) {
                    photo?.name?.let { AiStore.loadEdits(context, it) } ?: AiEdits()
                } else {
                    aiEdits
                }
                val working = RemovalStore.applyTo(opened.image, ops)
                Loaded(
                    base = opened.image,
                    working = working,
                    proxy = imageResize(working, PROXY_MAX),
                    thumbSrc = imageResize(working, 144u),
                    origWidth = opened.origWidth,
                    origHeight = opened.origHeight,
                    isUltraHdr = opened.isUltraHdr,
                ) to Triple(sidecar, ops, aiLoaded)
            }
        }
        result.onSuccess { loadedPair ->
            val (l, rest) = loadedPair
            val (sidecar, ops, aiLoaded) = rest
            removalOps = ops
            loaded = l
            if (!sidecarLoaded) {
                aiEdits = aiLoaded
                val loadedParams = sidecar?.params ?: params
                if (ops.isNotEmpty()) {
                    history = ops.indices
                        .map { index -> HistoryEntry(loadedParams, ops.take(index), aiLoaded, regions) }
                        .takeLast(40)
                    redoStack = emptyList()
                }
            }
            if (sidecar != null && !sidecarLoaded) {
                params = sidecar.params
                currentName = sidecar.presetName.ifEmpty { "Original" }
                cropX = sidecar.cropX
                cropY = sidecar.cropY
                cropW = sidecar.cropWidth.coerceIn(0.08f, 1f)
                cropH = sidecar.cropHeight.coerceIn(0.08f, 1f)
                angle = sidecar.cropAngle
                flipH = sidecar.cropFlipH
                flipV = sidecar.cropFlipV
            }
            sidecarLoaded = true
            onEdited(photo)
        }.onFailure {
            notify("Could not open photo: ${it.message}", error = true)
        }
    }

    LaunchedEffect(photo?.uri) {
        val name = photo?.name
        val loadedRegions = if (name != null) withContext(Dispatchers.IO) { RegionStore.load(context, name) } else emptyList()
        regions = loadedRegions
        selectedRegionId = loadedRegions.firstOrNull()?.id
        regionsLoaded = true
    }

    // Persist regions independently from global edits and AI settings.
    LaunchedEffect(loaded, regionsLoaded, regions) {
        if (loaded == null || !regionsLoaded) return@LaunchedEffect
        val name = photo?.name ?: return@LaunchedEffect
        withContext(Dispatchers.IO) { RegionStore.save(context, name, regions) }
    }

    // Render live small thumbnails of the CURRENT photo across all presets when Presets tab opens.
    LaunchedEffect(loaded, presets, tool) {
        val l = loaded ?: return@LaunchedEffect
        if (tool != Tool.Presets || presetThumbs.size == presets.size) return@LaunchedEffect
        presetThumbs = withContext(Dispatchers.Default) {
            presets.map { preset ->
                runCatching { renderBitmap(l.thumbSrc, preset.toParams()).asImageBitmap() }.getOrNull()
            }
        }
    }

    // Persist sidecar per photo.
    LaunchedEffect(loaded, params, cropX, cropY, cropW, cropH, angle, flipH, flipV) {
        if (loaded == null) return@LaunchedEffect
        val name = photo?.name ?: return@LaunchedEffect
        withContext(Dispatchers.IO) {
            runCatching {
                val dir = File(context.filesDir, "edits").apply { mkdirs() }
                val snap = snapshotOf(currentName, params, cropX, cropY, cropW, cropH, angle, flipH, flipV)
                File(dir, "$name.json").writeText(editSaveJson(snap))
            }
        }
    }

    // Render unedited original for current geometry so press-and-hold Before/After is instant.
    LaunchedEffect(loaded, tool, cropX, cropY, cropW, cropH, angle, quarterTurns, flipH, flipV) {
        val l = loaded ?: return@LaunchedEffect
        if (tool == Tool.Crop || tool == Tool.RemoveObject) return@LaunchedEffect
        val orig = withContext(Dispatchers.Default) {
            runCatching {
                var img = if (quarterTurns % 4 != 0) imageRotate90(l.working, (quarterTurns % 4).toUInt()) else l.working
                if (flipH || flipV) img = imageFlip(img, flipH, flipV)
                val geom = imageCrop(img, cropX, cropY, cropW, cropH, angle)
                renderBitmap(geom, neutralParams())
            }.getOrNull()
        }
        if (orig != null) originalPreview = orig
    }

    // Persist the AI sidecar.
    LaunchedEffect(loaded, sidecarLoaded, aiEdits) {
        if (loaded == null || !sidecarLoaded) return@LaunchedEffect
        val name = photo?.name ?: return@LaunchedEffect
        withContext(Dispatchers.IO) { AiStore.saveEdits(context, name, aiEdits) }
    }

    // Invalidate analysis maps when geometry changes after load.
    LaunchedEffect(sidecarLoaded, cropX, cropY, cropW, cropH, angle, quarterTurns, flipH, flipV) {
        if (!sidecarLoaded) return@LaunchedEffect
        val key = "$cropX,$cropY,$cropW,$cropH,$angle,$quarterTurns,$flipH,$flipV"
        val prev = aiGeometryKey
        if (prev != null && prev != key) {
            withContext(Dispatchers.IO) {
                AiStore.cacheFile(context, aiPhotoName, AiStore.MATTE_AUTO).delete()
                AiStore.cacheFile(context, aiPhotoName, AiStore.DEPTH_MAP).delete()
                AiStore.cacheFile(context, aiPhotoName, AiStore.SKY_MAP).delete()
                regions.forEach { r ->
                    if (r.mask.source == "person" || r.mask.source == "object" || r.mask.source == "sky" || r.mask.source == "foreground" || r.mask.source == "select") {
                        RegionStore.autoFile(context, aiPhotoName, r.id, r.mask.source).delete()
                    }
                }
            }
            aiMapsVersion++
            aiMapsReady = false
        }
        aiGeometryKey = key
    }

    // Load cached AI maps and preview images.
    LaunchedEffect(loaded, sidecarLoaded, aiMapsVersion, aiEdits.matteStrokes, aiPhotoName) {
        if (loaded == null || !sidecarLoaded) return@LaunchedEffect
        val loadedMaps = withContext(Dispatchers.Default) {
            val depth = AiStore.loadBitmap(AiStore.cacheFile(context, aiPhotoName, AiStore.DEPTH_MAP))
            val matte = AiStore.loadMatteRefined(context, aiPhotoName, aiEdits)
            val depthPreview = depth?.let { AiEffects.depthPreview(it) }
            val mattePreview = matte?.let { AiEffects.mattePreview(it) }
            val sky = AiStore.loadBitmap(AiStore.cacheFile(context, aiPhotoName, AiStore.SKY_MAP))
            val skyFrac = sky?.let { skyFraction(it) }
            sky?.recycle()
            MapsLoaded(depth, matte, depthPreview, mattePreview, skyFrac)
        }
        aiDepthRaw = loadedMaps.depth
        aiMatteRaw = loadedMaps.matte
        aiDepthPreviewBmp = loadedMaps.depthPreview
        aiMattePreviewBmp = loadedMaps.mattePreview
        aiMapsReady = loadedMaps.depth != null && loadedMaps.matte != null
        loadedMaps.skyFraction?.let { aiSkyFound = it > 0.008f }
    }

    // Render main preview. Object removal works on the full source frame, with no crop.
    LaunchedEffect(
        loaded, params, gradePreviewParams, dragging, tool, candidate, cropX, cropY, cropW, cropH,
        angle, quarterTurns, flipH, flipV,
    ) {
        val l = loaded ?: return@LaunchedEffect
        if (tool == Tool.RemoveObject && candidate != null) return@LaunchedEffect
        val source = if (dragging) l.proxy else l.working
        val inCrop = tool == Tool.Crop
        val inRemoval = tool == Tool.RemoveObject
        val activeParams = gradePreviewParams ?: params
        val rendered = withContext(Dispatchers.Default) {
            runCatching {
                var img = source
                if (!inRemoval) {
                    if (quarterTurns % 4 != 0) img = imageRotate90(img, (quarterTurns % 4).toUInt())
                    if (flipH || flipV) img = imageFlip(img, flipH, flipV)
                }
                val geom = if (inCrop || inRemoval) img else imageCrop(img, cropX, cropY, cropW, cropH, angle)
                renderBitmap(geom, activeParams)
            }
        }
        rendered.onSuccess { preview = it }
            .onFailure { notify("Render failed: ${it.message}", error = true) }
    }

    // Apply the non-destructive AI stack to the preview. A conflated render loop keeps
    // the latest slider value without cancelling every in-flight frame; while dragging it
    // uses a reduced working copy so depth lighting and sky adjustments stay live.
    LaunchedEffect(preview, aiMapsVersion, aiPhotoName) {
        val source = preview ?: return@LaunchedEffect
        snapshotFlow { aiEdits to aiSliderDragging }.conflate().collect { (edits, dragging) ->
            if (!edits.isActive) {
                aiPreview = null
                return@collect
            }
            val long = maxOf(source.width, source.height)
            val base = if (dragging && long > 240) {
                val scale = 240f / long
                Bitmap.createScaledBitmap(source, (source.width * scale).roundToInt().coerceAtLeast(1), (source.height * scale).roundToInt().coerceAtLeast(1), true)
            } else source
            val result = withContext(Dispatchers.Default) {
                runCatching { AiEffects.apply(context, aiPhotoName, base, edits, forExport = false) }.getOrNull()
            }
            if (base !== source) base.recycle()
            aiPreview = result
        }
    }

    // Regions are applied after global edits and AI, in list order. This loop is also
    // conflated so a fast drag can never starve the live preview.
    LaunchedEffect(preview, aiPhotoName, aiMapsVersion) {
        snapshotFlow { Triple(aiPreview ?: preview, regions, aiSliderDragging) }
            .conflate()
            .collect { (source, regionList, dragging) ->
                if (source == null || regionList.none { it.visible && it.edit.isActive && it.opacity > 0.001f }) {
                    regionPreview = null
                    return@collect
                }
                val long = maxOf(source.width, source.height)
                val base = if (dragging && long > 240) {
                    val scale = 240f / long
                    Bitmap.createScaledBitmap(source, (source.width * scale).roundToInt().coerceAtLeast(1), (source.height * scale).roundToInt().coerceAtLeast(1), true)
                } else source
                val result = withContext(Dispatchers.Default) {
                    runCatching { RegionEffects.apply(context, aiPhotoName, base, regionList) }.getOrNull()
                }
                if (base !== source) base.recycle()
                regionPreview = if (result != null && result !== source) result else null
            }
    }

    // Save edited preview thumbnail to disk (debounced) so Home shows the latest edited look.
    LaunchedEffect(preview, aiPreview, regionPreview, dragging, tool, analyzingAi, regionAnalyzing) {
        val bmp = regionPreview ?: aiPreview ?: preview ?: return@LaunchedEffect
        val name = photo?.name ?: return@LaunchedEffect
        if (dragging || aiSliderDragging || analyzingAi || regionAnalyzing || tool == Tool.Crop || tool == Tool.RemoveObject) return@LaunchedEffect
        delay(350)
        withContext(Dispatchers.IO) {
            runCatching {
                saveEditedThumbnail(context, name, bmp)
            }
        }
        onThumbnailUpdated()
    }

    fun clearRemovalDraft() {
        maskStrokes.clear()
        activeStroke = null
        candidate = null
        brushPreview = false
    }

    fun setRemovalList(ops: List<RemovalOp>, persist: Boolean = true) {
        val l = loaded ?: return
        val next = runCatching { RemovalStore.applyTo(l.base, ops) }.getOrNull() ?: return
        loaded = l.copy(
            working = next,
            proxy = imageResize(next, PROXY_MAX),
            thumbSrc = imageResize(next, 144u),
        )
        removalOps = ops
        if (persist) {
            photo?.name?.let { name -> RemovalStore.save(context, name, ops) }
        }
    }

    fun push(p: EditParams) {
        if (dragging) {
            // While dragging a slider, coalesce intermediate ticks into one undo step.
            if (dragStartParams == null) dragStartParams = params
            params = p
            return
        }
        if (p != params) {
            history = (history + HistoryEntry(params, removalOps, aiEdits, regions)).takeLast(40)
            redoStack = emptyList()
            params = p
        }
    }

    fun onDragStateChanged(isDragging: Boolean) {
        if (isDragging && !dragging) {
            dragStartParams = params
        } else if (!isDragging && dragging) {
            val start = dragStartParams
            if (start != null && start != params) {
                history = (history + HistoryEntry(start, removalOps, aiEdits, regions)).takeLast(40)
                redoStack = emptyList()
            }
            dragStartParams = null
        }
        dragging = isDragging
    }

    fun resetAiView() {
        aiDepthMapVisible = false
        aiMatteVisible = false
        aiBrushMode = "off"
        aiActiveStroke = null
        aiSliderDragging = false
        regionBrushPreview = false
        gradePreviewParams = null
    }

    fun pushAi(next: AiEdits) {
        if (next == aiEdits) return
        val now = SystemClock.uptimeMillis()
        if (now - aiLastChange > 600L) {
            history = (history + HistoryEntry(params, removalOps, aiEdits, regions)).takeLast(40)
            redoStack = emptyList()
        }
        aiLastChange = now
        aiEdits = next
    }

    fun pushRegions(next: List<EditRegion>, force: Boolean = false) {
        if (next == regions) return
        val now = SystemClock.uptimeMillis()
        if (force || now - regionLastChange > 600L) {
            history = (history + HistoryEntry(params, removalOps, aiEdits, regions)).takeLast(40)
            redoStack = emptyList()
        }
        regionLastChange = now
        regions = next
    }

    fun analyzeMaps(
        needMatte: Boolean,
        needDepth: Boolean,
        needSky: Boolean,
        objectMask: Boolean = false,
        force: Boolean = false,
    ) {
        if (analyzingAi) return
        val base = preview ?: loaded?.let { renderBitmap(it.proxy, params) }
        if (base == null) {
            notify("Photo is not ready yet")
            return
        }
        if ((needMatte || needDepth) && !AiEffects.portraitPackReady()) {
            notify("Download the Portrait & Depth pack in Manage models", error = true)
            return
        }
        if (needMatte && objectMask && !AiEffects.objectPackReady()) {
            notify("Object mask file is missing from the pack", error = true)
            return
        }
        if (needSky && !AiEffects.skyPackReady()) {
            notify("Download the Sky Grade pack in Manage models", error = true)
            return
        }
        analyzingAi = true
        scope.launch {
            val result = runCatching {
                withContext(Dispatchers.Default) {
                    val maxSide = 1024
                    val long = maxOf(base.width, base.height)
                    val small = if (long > maxSide) {
                        Bitmap.createScaledBitmap(
                            base,
                            (base.width * maxSide / long).coerceAtLeast(1),
                            (base.height * maxSide / long).coerceAtLeast(1),
                            true,
                        )
                    } else base
                    val cache = AiStore.cacheDir(context, aiPhotoName)
                    if (needMatte) {
                        val file = if (objectMask) {
                            AiEffects.modelFile(AiPackCatalog.PORTRAIT_ID, AiPackCatalog.U2NETP_FILE)
                        } else {
                            AiEffects.modelFile(AiPackCatalog.PORTRAIT_ID, AiPackCatalog.MODNET_FILE)
                        } ?: error("Mask model is missing")
                        val matte = VisionEngine.generateMatte(small, file, !objectMask)
                        AiStore.saveBitmap(java.io.File(cache, AiStore.MATTE_AUTO), matte)
                        matte.recycle()
                    }
                    if (needDepth) {
                        val file = AiEffects.modelFile(AiPackCatalog.PORTRAIT_ID, AiPackCatalog.DEPTH_FILE)
                            ?: error("Depth model is missing")
                        val depth = VisionEngine.generateDepth(small, file)
                        AiStore.saveBitmap(java.io.File(cache, AiStore.DEPTH_MAP), depth)
                        depth.recycle()
                    }
                    if (needSky) {
                        val file = AiEffects.modelFile(AiPackCatalog.SKY_ID, AiPackCatalog.SKY_FILE)
                            ?: error("Sky model is missing")
                        val sky = VisionEngine.generateSky(small, file)
                        AiStore.saveBitmap(java.io.File(cache, AiStore.SKY_MAP), sky)
                        sky.recycle()
                    }
                    if (small !== base) small.recycle()
                    VisionEngine.close()
                }
            }
            result.onFailure { notify(it.message ?: "Analysis failed", error = true) }
            if (result.isSuccess) {
                if (needDepth) {
                    val matte = AiStore.loadMatteRefined(context, aiPhotoName, aiEdits)
                    val depth = AiStore.loadBitmap(AiStore.cacheFile(context, aiPhotoName, AiStore.DEPTH_MAP))
                    if (matte != null && depth != null) {
                        val info = subjectDepthInfo(matte, depth)
                        if (info != null) {
                            pushAi(
                                aiEdits.copy(
                                    depth = aiEdits.depth.copy(
                                        focusX = info.first,
                                        focusY = info.second,
                                        focusDepth = info.third,
                                    ),
                                ),
                            )
                        }
                    }
                    matte?.recycle()
                    depth?.recycle()
                }
                if (needSky) {
                    val sky = AiStore.loadBitmap(AiStore.cacheFile(context, aiPhotoName, AiStore.SKY_MAP))
                    if (sky != null) {
                        val fraction = skyFraction(sky)
                        aiSkyFound = fraction > 0.008f
                        sky.recycle()
                        if (!aiSkyFound) notify("No clear sky found")
                    }
                }
                aiMapsVersion++
                aiMapsReady = AiStore.cacheFile(context, aiPhotoName, AiStore.MATTE_AUTO).isFile &&
                    AiStore.cacheFile(context, aiPhotoName, AiStore.DEPTH_MAP).isFile
                if (needMatte || needDepth) notify("Subject and depth maps ready")
            }
            analyzingAi = false
        }
    }

    fun enterDepthStudio() {
        resetAiView()
        tool = Tool.DepthStudio
        val ready = AiStore.cacheFile(context, aiPhotoName, AiStore.MATTE_AUTO).isFile &&
            AiStore.cacheFile(context, aiPhotoName, AiStore.DEPTH_MAP).isFile
        aiMapsReady = ready
        if (!aiEdits.depth.focusEnabled) {
            pushAi(aiEdits.copy(depth = aiEdits.depth.copy(enabled = true, focusEnabled = true)))
        }
        if (!ready) analyzeMaps(true, true, false) else aiMapsVersion++
    }

    fun enterRegions() {
        resetAiView()
        tool = Tool.Regions
        regionMode = "mask"
        regionMatteVisible = true
        regionBrushPreview = false
        if (regions.isEmpty()) {
            val fresh = RegionStore.newRegion(1)
            regions = listOf(fresh)
            selectedRegionId = fresh.id
            regionBrushMode = "add"
        } else {
            if (selectedRegionId == null || regions.none { it.id == selectedRegionId }) {
                selectedRegionId = regions.first().id
            }
            regionBrushMode = if (regions.first { it.id == selectedRegionId }.mask.source == "brush") "add" else "off"
        }
    }

    fun generateRegionAuto(regionId: String, source: String) {
        if (regionAnalyzing) return
        val name = photo?.name ?: return
        val base = aiPreview ?: preview
        if (base == null) { notify("Photo is not ready yet"); return }
        val packOk = when (source) {
            "person", "object" -> AiEffects.portraitPackReady()
            "sky", "foreground" -> AiEffects.skyPackReady()
            "select" -> AiEffects.selectPackReady()
            else -> true
        }
        if (!packOk) {
            notify("Download the model pack in Manage models", error = true)
            return
        }
        regionAnalyzing = true
        scope.launch {
            val ok = runCatching {
                withContext(Dispatchers.Default) {
                    val long = maxOf(base.width, base.height)
                    val maxSide = 1024
                    val small = if (long > maxSide) Bitmap.createScaledBitmap(base, (base.width * maxSide / long).coerceAtLeast(1), (base.height * maxSide / long).coerceAtLeast(1), true) else base
                    val generated = when (source) {
                        "person" -> VisionEngine.generateMatte(small, AiEffects.modelFile(AiPackCatalog.PORTRAIT_ID, AiPackCatalog.MODNET_FILE) ?: error("MODNet is missing"), true)
                        "object" -> VisionEngine.generateMatte(small, AiEffects.modelFile(AiPackCatalog.PORTRAIT_ID, AiPackCatalog.U2NETP_FILE) ?: error("U2Netp is missing"), false)
                        "select" -> {
                            val region = regions.firstOrNull { it.id == regionId }
                            VisionEngine.selectObject(
                                base,
                                AiEffects.selectModelFile(false) ?: error("SlimSAM encoder is missing"),
                                AiEffects.selectModelFile(true) ?: error("SlimSAM decoder is missing"),
                                region?.mask?.selectX ?: 0.5f,
                                region?.mask?.selectY ?: 0.5f,
                            )
                        }
                        else -> VisionEngine.generateSky(small, AiEffects.modelFile(AiPackCatalog.SKY_ID, AiPackCatalog.SKY_FILE) ?: error("SkyWater is missing"))
                    }
                    val bmp = if (source == "foreground") {
                        val iw = generated.width; val ih = generated.height
                        val ip = IntArray(iw * ih)
                        generated.getPixels(ip, 0, iw, 0, 0, iw, ih)
                        val op = IntArray(iw * ih) { i ->
                            val q = ip[i]
                            val lum = (0.2126f * ((q shr 16) and 0xff) + 0.7152f * ((q shr 8) and 0xff) + 0.0722f * (q and 0xff)).roundToInt().coerceIn(0, 255)
                            val inv = (255 - lum).coerceIn(0, 255)
                            (0xff shl 24) or (inv shl 16) or (inv shl 8) or inv
                        }
                        val invBmp = Bitmap.createBitmap(op, iw, ih, Bitmap.Config.ARGB_8888)
                        generated.recycle(); invBmp
                    } else generated
                    val file = RegionStore.autoFile(context, name, regionId, source)
                    AiStore.saveBitmap(file, bmp)
                    bmp.recycle()
                    if (small !== base) small.recycle()
                    VisionEngine.close()
                }
                true
            }.getOrElse { notify(it.message ?: "Mask analysis failed", error = true); false }
            regionAnalyzing = false
            if (ok) {
                aiMapsVersion++
                notify("Region mask ready")
            }
        }
    }

    fun enterSky() {
        resetAiView()
        tool = Tool.Sky
        val ready = AiStore.cacheFile(context, aiPhotoName, AiStore.SKY_MAP).isFile
        if (!ready) analyzeMaps(false, false, true) else aiMapsVersion++
    }

    fun enterDetail() {
        resetAiView()
        tool = Tool.Detail
    }

    fun enterCleanDetail() {
        resetAiView()
        tool = Tool.CleanDetail
        val base = preview ?: loaded?.let { renderBitmap(it.proxy, params) }
        if (base != null) {
            val stats = gradeStats(base)
            val dark = stats != null && stats.first < 0.40f && stats.second < 0.08f
            cleanDetailDarkEnough = dark
            cleanDetailAnalysis = when {
                stats == null -> "Analyze after the photo finishes loading."
                dark -> "Median brightness is ${"%.0f".format(stats.first * 100)}%. Low-light " +
                    "recovery should help, with ${"%.1f".format(stats.second * 100)}% clipped highlights."
                else -> "Median brightness is ${"%.0f".format(stats.first * 100)}%. This photo " +
                    "is already reasonably bright."
            }
        }
    }

    fun enterGradeAssist() {
        resetAiView()
        tool = Tool.GradeAssist
        val base = preview ?: loaded?.let { renderBitmap(it.proxy, params) }
        if (base == null) {
            notify("Photo is not ready yet")
            return
        }
        gradeSuggestions = emptyList()
        gradeThumbs = emptyList()
        scope.launch {
            val result = withContext(Dispatchers.Default) {
                runCatching {
                    val sugg = GradeAssist.analyze(base)
                    val thumbSource = loaded?.thumbSrc
                    val thumbs = if (thumbSource != null) {
                        sugg.map { s -> renderBitmap(thumbSource, s.params).asImageBitmap() }
                    } else emptyList()
                    sugg to thumbs
                }.getOrNull()
            }
            if (result != null) {
                gradeSuggestions = result.first
                gradeThumbs = result.second
                gradeSelected = 0
                gradeAmount = 1f
                gradePreviewParams = GradeAssist.scale(result.first[0].params, 1f)
            }
        }
    }

    fun enterObjectRemover() {
        val default = ModelRepository.defaultModel()
        if (default == null) {
            if (modelState.installed.isEmpty()) {
                showModelPrompt = true
            } else {
                showModelPicker = true
            }
            return
        }
        activeAiModel = default
        clearRemovalDraft()
        tool = Tool.RemoveObject
        zoom = 1f
        panX = 0f
        panY = 0f
        comparingOriginal = false
    }

    fun startRemoval() {
        if (removing) return
        val model = activeAiModel ?: ModelRepository.defaultModel()
        if (model == null) {
            showModelPrompt = true
            return
        }
        val l = loaded ?: return
        if (maskStrokes.isEmpty()) {
            notify("Paint over the object first")
            return
        }
        val path = ModelRepository.modelPath(model.id)
        if (path == null) {
            notify("${model.name} files are missing. Open model settings.", error = true)
            return
        }
        removing = true
        candidate = null
        removalStage = "Preparing ${model.name}"
        scope.launch {
            val sourceW = l.working.width().toInt()
            val sourceH = l.working.height().toInt()
            runCatching {
                val sourceBmp = bitmapFromImage(l.working)
                val maskBmp = rasterizeMask(maskStrokes.toList(), sourceW, sourceH)
                removalStage = "Running ${model.name}"
                val patch = InpaintingEngine.inpaint(model, path, sourceBmp, maskBmp)
                removalStage = "Rendering the result"
                val next = imageApplyPatch(
                    l.working,
                    RemovalStore.bitmapToRgba(patch.bitmap),
                    patch.x.toUInt(),
                    patch.y.toUInt(),
                    patch.width.toUInt(),
                    patch.height.toUInt(),
                )
                RemovalCandidate(
                    base = next,
                    preview = renderBitmap(next, params),
                    patch = patch.bitmap,
                    x = patch.x,
                    y = patch.y,
                    width = patch.width,
                    height = patch.height,
                    sourceWidth = sourceW,
                    sourceHeight = sourceH,
                    modelId = model.id,
                )
            }.onSuccess {
                candidate = it
                zoom = 1f
                panX = 0f
                panY = 0f
                brushPreview = false
                notify("Check the result, then keep it or run again")
            }.onFailure {
                notify(it.message ?: "Removal failed", error = true)
            }
            removing = false
            removalStage = ""
        }
    }

    fun acceptCandidate() {
        if (removing) return
        val c = candidate ?: return
        val l = loaded ?: return
        val name = photo?.name ?: return
        removing = true
        scope.launch {
            val saved = runCatching {
                val (id, file) = withContext(Dispatchers.IO) {
                    RemovalStore.savePatch(context, name, c.patch)
                }
                val op = RemovalOp(
                    id = id,
                    x = c.x,
                    y = c.y,
                    width = c.width,
                    height = c.height,
                    sourceWidth = c.sourceWidth,
                    sourceHeight = c.sourceHeight,
                    modelId = c.modelId,
                    createdAt = System.currentTimeMillis(),
                    patchFile = file,
                )
                val nextOps = removalOps + op
                history = (history + HistoryEntry(params, removalOps, aiEdits, regions)).takeLast(40)
                redoStack = emptyList()
                loaded = l.copy(
                    working = c.base,
                    proxy = imageResize(c.base, PROXY_MAX),
                    thumbSrc = imageResize(c.base, 144u),
                )
                removalOps = nextOps
                withContext(Dispatchers.IO) {
                    RemovalStore.save(context, name, nextOps)
                    RemovalStore.cleanup(context, name, nextOps)
                }
                onThumbnailUpdated()
            }
            removing = false
            saved.onSuccess {
                candidate = null
                maskStrokes.clear()
                notify("Object removed")
            }.onFailure {
                notify("Could not save the removal: ${it.message}", error = true)
            }
        }
    }

    fun runExport(config: ExportConfig) {
        scope.launch {
            notify("Exporting ${config.format.label}…")
            val r = withContext(Dispatchers.Default) {
                runCatching {
                    exportPhotoWithConfig(
                        context = context,
                        photo = photo,
                        params = params,
                        cropX = cropX,
                        cropY = cropY,
                        cropW = cropW,
                        cropH = cropH,
                        angle = angle,
                        quarterTurns = quarterTurns,
                        flipH = flipH,
                        flipV = flipV,
                        removals = removalOps,
                        aiEdits = aiEdits,
                        regions = regions,
                        config = config,
                    )
                }
            }
            r.onSuccess { (name, dims) -> notify("Saved $name ($dims)") }
                .onFailure { notify("Export failed: ${it.message}", error = true) }
        }
    }

    GlassBackdropHost(
        modifier = Modifier.fillMaxSize().background(palette.canvas),
        background = {
            val mapPreview = when {
                tool == Tool.DepthStudio && aiDepthMapVisible -> aiDepthPreviewBmp
                tool == Tool.DepthStudio && aiMatteVisible -> aiMattePreviewBmp
                else -> null
            }
            val shown = when {
                tool == Tool.RemoveObject && candidate != null -> candidate!!.preview
                mapPreview != null -> mapPreview
                else -> regionPreview ?: aiPreview ?: preview
            }
            if (shown != null) {
                val topPad = if (tool == Tool.Crop) 68.dp else 0.dp
                val bottomPad = when (tool) {
                    Tool.Crop -> 208.dp
                    Tool.Edit -> 286.dp
                    Tool.Presets -> 200.dp
                    Tool.Ai -> 276.dp
                    Tool.RemoveObject -> 292.dp
                    Tool.DepthStudio -> 396.dp
                    Tool.Regions -> 392.dp
                    Tool.Detail -> 300.dp
                    Tool.CleanDetail -> 292.dp
                    Tool.GradeAssist -> 396.dp
                    Tool.Sky -> 396.dp
                    Tool.None -> 0.dp
                }
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .padding(
                            top = topPad,
                            bottom = bottomPad,
                            start = if (tool == Tool.Crop) 20.dp else 0.dp,
                            end = if (tool == Tool.Crop) 20.dp else 0.dp,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    val bmpAspect = shown.width.toFloat() / shown.height.toFloat().coerceAtLeast(1f)
                    val boxAspect = maxWidth.value / maxHeight.value.coerceAtLeast(1f)
                    val fittedW = if (bmpAspect > boxAspect) maxWidth else maxHeight * bmpAspect
                    val fittedH = if (bmpAspect > boxAspect) maxWidth / bmpAspect else maxHeight

                    if (tool == Tool.Crop) {
                        val rad = Math.toRadians(abs(angle).toDouble())
                        val cosA = cos(rad).toFloat()
                        val sinA = sin(rad).toFloat()
                        val fillScale = maxOf(
                            cosA + sinA / bmpAspect.coerceAtLeast(0.1f),
                            cosA + sinA * bmpAspect,
                        ).coerceAtLeast(1f)

                        Box(modifier = Modifier.size(fittedW, fittedH).clipToBounds()) {
                            Image(
                                bitmap = shown.asImageBitmap(),
                                contentDescription = "Photo to crop",
                                contentScale = ContentScale.FillBounds,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        rotationZ = angle
                                        scaleX = fillScale
                                        scaleY = fillScale
                                    },
                            )
                            CropFrame(
                                cropX = cropX,
                                cropY = cropY,
                                cropW = cropW,
                                cropH = cropH,
                                lockedAspect = lockedAspect,
                                imageAspect = bmpAspect,
                                onDragActiveChange = { cropDragging = it },
                                onChange = { x, y, w, h ->
                                    cropX = x; cropY = y; cropW = w; cropH = h
                                },
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    } else if (tool == Tool.Edit && category == EditCategory.Blur && (params.blurMode == 1u || params.blurMode == 2u)) {
                        Box(modifier = Modifier.size(fittedW, fittedH)) {
                            Image(
                                bitmap = shown.asImageBitmap(),
                                contentDescription = "Photo",
                                contentScale = ContentScale.FillBounds,
                                modifier = Modifier.fillMaxSize(),
                            )
                            BlurFocusOverlay(
                                blurMode = params.blurMode.toInt(),
                                cx = params.blurCx,
                                cy = params.blurCy,
                                inner = params.blurInner,
                                outer = params.blurOuter,
                                onChange = { cx, cy, inner, outer ->
                                    params = params.copy(
                                        blurCx = cx,
                                        blurCy = cy,
                                        blurInner = inner,
                                        blurOuter = outer,
                                        blur = if (params.blur < 0.05f) 0.45f else params.blur,
                                    )
                                },
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    } else if (tool == Tool.RemoveObject) {
                        Box(Modifier.fillMaxSize().clipToBounds()) {
                            Image(
                                bitmap = shown.asImageBitmap(),
                                contentDescription = "Object remover",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        scaleX = zoom
                                        scaleY = zoom
                                        translationX = panX
                                        translationY = panY
                                    },
                            )
                            if (candidate == null && !removing) {
                                MaskOverlay(
                                    strokes = maskStrokes.toList(),
                                    active = activeStroke,
                                    brushSize = brushSize,
                                    fittedW = fittedW,
                                    fittedH = fittedH,
                                    zoom = zoom,
                                    panX = panX,
                                    panY = panY,
                                    showBrushPreview = brushPreview,
                                    onActive = { activeStroke = it },
                                    onStroke = { stroke -> maskStrokes.add(stroke) },
                                    onTransform = { nextZoom, nextPanX, nextPanY ->
                                        zoom = nextZoom
                                        panX = nextPanX
                                        panY = nextPanY
                                    },
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                    } else {
                        val displayBmp = if (comparingOriginal && originalPreview != null) originalPreview!! else shown
                        Box(Modifier.fillMaxSize()) {
                            Image(
                                bitmap = displayBmp.asImageBitmap(),
                                contentDescription = "Photo",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        scaleX = zoom
                                        scaleY = zoom
                                        translationX = if (zoom > 1.02f) panX else swipeOffsetX.value
                                        translationY = if (zoom > 1.02f) panY else 0f
                                    }
                                    .pointerInput(tool, library, currentLibraryIndex) {
                                        val swipeThresholdPx = 88.dp.toPx()
                                        awaitEachGesture {
                                            awaitFirstDown(requireUnconsumed = false)
                                            var swiping = false
                                            var totalDx = 0f
                                            var totalDy = 0f
                                            var multiTouch = false
                                            do {
                                                val event = awaitPointerEvent()
                                                val pressedCount = event.changes.count { it.pressed }
                                                if (pressedCount >= 2) {
                                                    multiTouch = true
                                                    if (swiping) {
                                                        swiping = false
                                                        scope.launch { swipeOffsetX.snapTo(0f) }
                                                    }
                                                    val gestureZoom = event.calculateZoom()
                                                    val pan = event.calculatePan()
                                                    if (gestureZoom != 1f || zoom > 1f) {
                                                        comparingOriginal = false
                                                    }
                                                    zoom = (zoom * gestureZoom).coerceIn(1f, 6f)
                                                    if (zoom > 1f) {
                                                        panX += pan.x
                                                        panY += pan.y
                                                    } else {
                                                        panX = 0f; panY = 0f
                                                    }
                                                    event.changes.forEach { if (it.pressed) it.consume() }
                                                } else if (pressedCount == 1 && !multiTouch) {
                                                    val pan = event.calculatePan()
                                                    if (zoom > 1.02f) {
                                                        comparingOriginal = false
                                                        panX += pan.x
                                                        panY += pan.y
                                                        event.changes.forEach { if (it.pressed) it.consume() }
                                                    } else if (tool == Tool.None && library.size > 1 && currentLibraryIndex >= 0) {
                                                        totalDx += pan.x
                                                        totalDy += pan.y
                                                        if (!swiping && abs(totalDx) > 18f && abs(totalDx) > abs(totalDy) * 1.25f) {
                                                            swiping = true
                                                            comparingOriginal = false
                                                        }
                                                        if (swiping) {
                                                            val hasPrev = currentLibraryIndex > 0
                                                            val hasNext = currentLibraryIndex < library.lastIndex
                                                            val resistance = when {
                                                                totalDx > 0f && !hasPrev -> 0.22f
                                                                totalDx < 0f && !hasNext -> 0.22f
                                                                else -> 1f
                                                            }
                                                            scope.launch { swipeOffsetX.snapTo(totalDx * resistance) }
                                                            event.changes.forEach { if (it.pressed) it.consume() }
                                                        }
                                                    }
                                                }
                                            } while (event.changes.any { it.pressed })

                                            if (swiping) {
                                                val target = when {
                                                    totalDx < -swipeThresholdPx && currentLibraryIndex < library.lastIndex ->
                                                        library[currentLibraryIndex + 1]
                                                    totalDx > swipeThresholdPx && currentLibraryIndex > 0 ->
                                                        library[currentLibraryIndex - 1]
                                                    else -> null
                                                }
                                                if (target != null) {
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    onSwitchPhoto(target)
                                                } else {
                                                    scope.launch {
                                                        swipeOffsetX.animateTo(0f, spring(dampingRatio = 0.78f, stiffness = 500f))
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    .pointerInput(Unit) {
                                        detectTapGestures(
                                            onDoubleTap = {
                                                comparingOriginal = false
                                                if (zoom > 1.15f) {
                                                    zoom = 1f; panX = 0f; panY = 0f
                                                } else {
                                                    zoom = 2.5f; panX = 0f; panY = 0f
                                                }
                                            },
                                            onPress = {
                                                val job = scope.launch {
                                                    delay(180)
                                                    comparingOriginal = true
                                                }
                                                try {
                                                    tryAwaitRelease()
                                                } finally {
                                                    job.cancel()
                                                    comparingOriginal = false
                                                }
                                            },
                                        )
                                    },
                            )
                            if (!comparingOriginal) {
                                if (tool == Tool.DepthStudio && !aiDepthMapVisible && !aiMatteVisible) {
                                    if (aiBrushMode == "off") {
                                        DepthFocusOverlay(
                                            focusX = aiEdits.depth.focusX,
                                            focusY = aiEdits.depth.focusY,
                                            fittedW = fittedW,
                                            fittedH = fittedH,
                                            onTap = { nx, ny ->
                                                val raw = aiDepthRaw
                                                val sampled = raw?.let { sampleDepthAt(it, nx, ny) }
                                                    ?: aiEdits.depth.focusDepth
                                                pushAi(
                                                    aiEdits.copy(
                                                        depth = aiEdits.depth.copy(
                                                            enabled = true,
                                                            focusEnabled = true,
                                                            focusX = nx,
                                                            focusY = ny,
                                                            focusDepth = sampled,
                                                        ),
                                                    ),
                                                )
                                            },
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    } else {
                                        AiBrushOverlay(
                                            strokes = aiEdits.matteStrokes,
                                            active = aiActiveStroke,
                                            brushSize = aiBrushSize,
                                            fittedW = fittedW,
                                            fittedH = fittedH,
                                            addStroke = aiBrushMode == "add",
                                            onActive = { aiActiveStroke = it },
                                            onStroke = { stroke ->
                                                pushAi(
                                                    aiEdits.copy(
                                                        matteStrokes = aiEdits.matteStrokes + stroke,
                                                        depth = aiEdits.depth.copy(enabled = true),
                                                    ),
                                                )
                                                aiMapsVersion++
                                            },
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }
                                } else if (tool == Tool.Regions) {
                                    val regionBase = aiPreview ?: preview
                                    val selectedRegion = regions.firstOrNull { it.id == selectedRegionId } ?: regions.firstOrNull()
                                    if (regionBase != null && selectedRegion != null) {
                                        RegionMaskOverlay(
                                            region = selectedRegion,
                                            photoName = aiPhotoName,
                                            base = regionBase,
                                            matteVisible = regionMatteVisible,
                                            brushMode = if (regionMode == "mask") regionBrushMode else "off",
                                            brushSize = regionBrushSize,
                                            showBrushCursor = regionBrushPreview && regionMode == "mask" && regionBrushMode != "off",
                                            maskVersion = aiMapsVersion,
                                            fittedW = fittedW,
                                            fittedH = fittedH,
                                            zoom = zoom,
                                            panX = panX,
                                            panY = panY,
                                            onRegionChange = { updated ->
                                                pushRegions(regions.map { if (it.id == updated.id) updated else it })
                                            },
                                            onTransform = { z, px, py ->
                                                zoom = z; panX = px; panY = py
                                            },
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                Text(
                    text = status.ifEmpty { "Developing…" },
                    color = palette.muted,
                    style = MeronaType.body,
                    modifier = Modifier.align(Alignment.Center),
                )
            }
        },
        overlay = {

        // Top floating bar.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GlassIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back") { onBack() }
                if (loaded?.isUltraHdr == true) {
                    LiquidGlass(corner = 14.dp, shape = CircleShape) {
                        Text(
                            text = if (useUltraHdr) "HDR" else "SDR",
                            color = if (useUltraHdr) palette.accent else palette.muted,
                            style = MeronaType.numericSmall,
                            modifier = Modifier
                                .clickable {
                                    useUltraHdr = !useUltraHdr
                                    notify(if (useUltraHdr) "Ultra HDR headroom ON" else "Ultra HDR headroom OFF (SDR)")
                                }
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                GlassIconButton(
                    icon = Icons.AutoMirrored.Rounded.Undo,
                    contentDescription = "Undo",
                    enabled = (history.isNotEmpty() || candidate != null) && !removing,
                ) {
                    if (candidate != null) {
                        candidate = null
                        brushPreview = false
                    } else {
                        history.lastOrNull()?.let { prev ->
                            redoStack = (redoStack + HistoryEntry(params, removalOps, aiEdits, regions)).takeLast(40)
                            params = prev.params
                            aiEdits = prev.ai
                            regions = prev.regions
                            selectedRegionId = prev.regions.firstOrNull { it.id == selectedRegionId }?.id ?: prev.regions.firstOrNull()?.id
                            setRemovalList(prev.removals)
                            clearRemovalDraft()
                            gradePreviewParams = null
                            history = history.dropLast(1)
                        }
                    }
                }
                GlassIconButton(
                    icon = Icons.AutoMirrored.Rounded.Redo,
                    contentDescription = "Redo",
                    enabled = redoStack.isNotEmpty() && !removing && candidate == null,
                ) {
                    redoStack.lastOrNull()?.let { next ->
                        history = (history + HistoryEntry(params, removalOps, aiEdits, regions)).takeLast(40)
                        params = next.params
                        aiEdits = next.ai
                        regions = next.regions
                        selectedRegionId = next.regions.firstOrNull { it.id == selectedRegionId }?.id ?: next.regions.firstOrNull()?.id
                        setRemovalList(next.removals)
                        clearRemovalDraft()
                        gradePreviewParams = null
                        redoStack = redoStack.dropLast(1)
                    }
                }
                GlassIconButton(Icons.Rounded.Share, "Share") {
                    scope.launch {
                        notify("Preparing share…")
                        val r = withContext(Dispatchers.Default) {
                            runCatching {
                                val bmp = renderFullRes(
                                    context, photo, params, cropX, cropY, cropW, cropH,
                                    angle, quarterTurns, flipH, flipV,
                                    removals = removalOps, aiEdits = aiEdits, regions = regions, maxEdge = 2400,
                                )
                                val file = File(context.cacheDir, "merona-share.jpg")
                                file.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 96, it) }
                                file
                            }
                        }
                        r.onSuccess { file ->
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "image/jpeg"
                                putExtra(
                                    Intent.EXTRA_STREAM,
                                    FileProvider.getUriForFile(context, "${context.packageName}.files", file),
                                )
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            runCatching { context.startActivity(Intent.createChooser(intent, "Share photo")) }
                                .onFailure { notify("Share failed", error = true) }
                        }.onFailure {
                            notify("Share failed: ${it.message}", error = true)
                        }
                    }
                }
                // 1-tap quick JPEG export; long-press opens full Export Options sheet.
                LiquidGlass(
                    modifier = Modifier.size(42.dp),
                    corner = 21.dp,
                    shape = CircleShape,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .combinedClickable(
                                onClick = {
                                    showMenu = false
                                    runExport(ExportConfig())
                                },
                                onLongClick = {
                                    showMenu = false
                                    showExportDialog = true
                                },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = "Export (hold for options)",
                            tint = palette.text,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                GlassIconButton(
                    icon = Icons.Rounded.MoreVert,
                    contentDescription = "More options",
                    active = showMenu,
                ) {
                    showMenu = !showMenu
                }
            }
        }

        // Floating "Original" pill while press-and-hold Before/After is active.
        AnimatedVisibility(
            visible = comparingOriginal,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 64.dp),
        ) {
            LiquidGlass(corner = 18.dp, shape = CircleShape) {
                Text(
                    text = "Original",
                    color = palette.accent,
                    style = MeronaType.labelSmall,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                )
            }
        }

        // Overflow menu.
        if (showMenu) {
            Column(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(top = 66.dp, end = 12.dp),
            ) {
                LiquidGlass(
                    modifier = Modifier.width(232.dp),
                    corner = 20.dp,
                    tint = Color(0xE616161A),
                ) {
                    Column(Modifier.padding(vertical = 6.dp)) {
                        MenuItem("Export options…") {
                            showMenu = false
                            showExportDialog = true
                        }
                        MenuItem("Save as preset") {
                            showMenu = false
                            showSavePresetDialog = true
                        }
                        MenuItem("Export as DNG preset") {
                            showMenu = false
                            scope.launch {
                                val snap = snapshotOf(currentName, params, cropX, cropY, cropW, cropH, angle, flipH, flipV)
                                val stamp = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).format(Date())
                                val r = withContext(Dispatchers.IO) {
                                    runCatching {
                                        val dngBytes = presetExportSnapshotDng(snap, stamp)
                                        saveDngToDownloads(context, currentName, dngBytes)
                                    }
                                }
                                r.onSuccess { fileName -> notify("Saved $fileName to Downloads/Merona") }
                                    .onFailure { notify("DNG export failed: ${it.message}", error = true) }
                            }
                        }
                        HorizontalDivider(color = palette.hairline, modifier = Modifier.padding(horizontal = 12.dp))
                        MenuItem("Copy settings") {
                            val snap = snapshotOf(currentName, params, cropX, cropY, cropW, cropH, angle, flipH, flipV)
                            clipboard = snap
                            runCatching { copiedEdits = editSaveJson(snap) }
                            notify("Settings copied")
                            showMenu = false
                        }
                        MenuItem("Paste settings", enabled = clipboard != null) {
                            clipboard?.let { src ->
                                push(editPaste(snapshotOf(currentName, params, cropX, cropY, cropW, cropH, angle, flipH, flipV), src, false).params)
                                notify("Settings pasted")
                            }
                            showMenu = false
                        }
                        MenuItem("Photo info") {
                            val dims = loaded?.let { "${it.origWidth}×${it.origHeight}" } ?: "-"
                            notify("${photo?.name ?: "Sample"} · $dims")
                            showMenu = false
                        }
                        HorizontalDivider(color = palette.hairline, modifier = Modifier.padding(horizontal = 12.dp))
                        MenuItem("Reset all edits") {
                            push(neutralParams())
                            currentName = "Original"
                            activePresetBase = null
                            presetAmount = 1f
                            cropX = 0f; cropY = 0f; cropW = 1f; cropH = 1f; angle = 0f; quarterTurns = 0
                            flipH = false; flipV = false
                            aspectLabel = "Free"; lockedAspect = null
                            notify("Edits reset")
                            showMenu = false
                        }
                    }
                }
            }
        }

        // Bottom chrome stack.
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AnimatedVisibility(visible = status.isNotEmpty(), enter = fadeIn(), exit = fadeOut()) {
                GlassToast(text = status, isError = statusIsError)
            }

            when (tool) {
                Tool.Presets -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (activePresetBase != null && currentName != "Original") {
                        LiquidGlass(Modifier.fillMaxWidth(), corner = 20.dp, tint = Color(0xCC141418)) {
                            Box(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                                RulerSlider(
                                    label = "Strength",
                                    value = presetAmount,
                                    range = 0f..2f,
                                    defaultValue = 1f,
                                    display = { "${(it * 100).toInt()}%" },
                                    onDragging = { onDragStateChanged(it) },
                                    onChange = { amt ->
                                        presetAmount = amt
                                        activePresetBase?.let { base -> push(scalePresetParams(base, amt)) }
                                    },
                                )
                            }
                        }
                    }
                    PresetThumbnailRow(
                        presets = presets,
                        thumbs = presetThumbs,
                        current = currentName,
                        activeTab = presetTab,
                        onTab = { presetTab = it },
                    ) { preset ->
                        val base = preset.toParams()
                        if (preset.summary == null) {
                            activePresetBase = null
                            presetAmount = 1f
                        } else {
                            activePresetBase = base
                            presetAmount = 1f
                        }
                        push(base)
                        currentName = preset.name
                    }
                }

                Tool.Crop -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    AnimatedVisibility(
                        visible = !cropDragging,
                        enter = fadeIn(),
                        exit = fadeOut(),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            GlassIconButton(
                                icon = Icons.AutoMirrored.Rounded.RotateRight,
                                contentDescription = "Rotate 90 degrees",
                                size = 38.dp,
                            ) {
                                quarterTurns = (quarterTurns + 1) % 4
                                cropX = 0f; cropY = 0f; cropW = 1f; cropH = 1f
                                aspectLabel = "Free"; lockedAspect = null
                            }
                            GlassIconButton(
                                icon = Icons.Rounded.Flip,
                                contentDescription = "Flip horizontal",
                                active = flipH,
                                size = 38.dp,
                            ) {
                                flipH = !flipH
                            }
                            Box(Modifier.graphicsLayer { rotationZ = 90f }) {
                                GlassIconButton(
                                    icon = Icons.Rounded.Flip,
                                    contentDescription = "Flip vertical",
                                    active = flipV,
                                    size = 38.dp,
                                ) {
                                    flipV = !flipV
                                }
                            }
                            Box(Modifier.weight(1f)) {
                                AngleDial(angle = angle, onAngle = { angle = it })
                            }
                        }
                    }

                    AspectRow(
                        selectedLabel = aspectLabel,
                        isModified = cropX != 0f || cropY != 0f || cropW != 1f || cropH != 1f || angle != 0f || quarterTurns != 0 || flipH || flipV,
                        onReset = {
                            cropX = 0f; cropY = 0f; cropW = 1f; cropH = 1f; angle = 0f; quarterTurns = 0
                            flipH = false; flipV = false
                            aspectLabel = "Free"; lockedAspect = null
                        },
                    ) { label, want ->
                        aspectLabel = label
                        val wImg = (loaded?.working?.width()?.toFloat() ?: 1f)
                        val hImg = (loaded?.working?.height()?.toFloat() ?: 1f).coerceAtLeast(1f)
                        val ar = if (quarterTurns % 2 == 1) hImg / wImg else wImg / hImg
                        when {
                            want == null -> lockedAspect = null
                            want <= 0f -> {
                                lockedAspect = ar
                                cropW = 1f; cropH = 1f; cropX = 0f; cropY = 0f
                            }
                            else -> {
                                lockedAspect = want
                                val (w, h) = if (ar > want) (want / ar) to 1f else 1f to (ar / want)
                                cropW = w; cropH = h
                                cropX = (1f - w) / 2f; cropY = (1f - h) / 2f
                            }
                        }
                    }
                }

                Tool.Edit -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    EditControlsPanel(
                        category = category,
                        colorSub = colorSub,
                        hslBand = hslBand,
                        gradingBand = gradingBand,
                        curveChannel = curveChannel,
                        effectsSub = effectsSub,
                        selectedParamIndex = selectedParamIndex,
                        params = params,
                        onColorSub = { colorSub = it },
                        onHslBand = { hslBand = it },
                        onGradingBand = { gradingBand = it },
                        onCurveChannel = { curveChannel = it },
                        onEffectsSub = { effectsSub = it },
                        onSelectParam = { selectedParamIndex = it },
                        onChange = { push(it) },
                        onDragging = { onDragStateChanged(it) },
                    )
                    EditCategoryBar(
                        selected = category,
                        params = params,
                        onSelect = { category = it },
                    )
                }

                Tool.Ai -> AiStudioHub(
                    model = activeAiModel ?: ModelRepository.defaultModel(),
                    installedCount = modelState.installed.size,
                    packState = packState,
                    onObjectRemover = { enterObjectRemover() },
                    onDepthStudio = { enterDepthStudio() },
                    onRegions = { enterRegions() },
                    onDetail = { enterDetail() },
                    onCleanDetail = { enterCleanDetail() },
                    onGradeAssist = { enterGradeAssist() },
                    onSky = { enterSky() },
                    onManageModels = onOpenModelSettings,
                )

                Tool.RemoveObject -> ObjectRemovalPanel(
                    model = activeAiModel ?: ModelRepository.defaultModel(),
                    brushSize = brushSize,
                    onBrushSize = { brushSize = it },
                    onBrushDragging = { brushPreview = it },
                    imageShortSidePx = loaded?.let { min(it.origWidth, it.origHeight) } ?: 0,
                    strokeCount = maskStrokes.size,
                    removing = removing,
                    stage = removalStage,
                    hasCandidate = candidate != null,
                    onUndoStroke = { maskStrokes.removeLastOrNull() },
                    onClear = {
                        maskStrokes.clear()
                        activeStroke = null
                    },
                    onRemove = { startRemoval() },
                    onAccept = { acceptCandidate() },
                    onRunAgain = { startRemoval() },
                    onCancel = { candidate = null },
                    onManageModels = onOpenModelSettings,
                )

                Tool.DepthStudio -> CompositionLocalProvider(
                    LocalSliderDragging provides { aiSliderDragging = it },
                ) {
                  DepthStudioPanel(
                    state = aiEdits.depth,
                    mapsReady = aiMapsReady,
                    analyzing = analyzingAi,
                    depthMapVisible = aiDepthMapVisible,
                    matteVisible = aiMatteVisible,
                    brushMode = aiBrushMode,
                    brushSize = aiBrushSize,
                    strokeCount = aiEdits.matteStrokes.size,
                    packInstalled = AiEffects.portraitPackReady(),
                    onChange = { pushAi(aiEdits.copy(depth = it)) },
                    onAnalyze = { analyzeMaps(true, true, false, force = true) },
                    onDepthMapVisible = { aiDepthMapVisible = it },
                    onMatteVisible = { aiMatteVisible = it },
                    onBrushMode = { aiBrushMode = it },
                    onBrushSize = { aiBrushSize = it },
                    onClearStrokes = { pushAi(aiEdits.copy(matteStrokes = emptyList())) },
                    onSaveDepthMap = {
                        val depth = aiDepthRaw ?: AiStore.loadBitmap(AiStore.cacheFile(context, aiPhotoName, AiStore.DEPTH_MAP))
                        if (depth == null) {
                            notify("Analyze maps first", error = true)
                        } else {
                            scope.launch {
                                val ok = withContext(Dispatchers.Default) {
                                    savePngToGallery(context, depth, "merona-depth-${System.currentTimeMillis()}.png")
                                }
                                notify(if (ok) "Depth map saved to Pictures/Merona" else "Could not save depth map", error = !ok)
                            }
                        }
                    },
                    onManageModels = onOpenModelSettings,
                    onBack = { resetAiView(); tool = Tool.Ai },
                  )
                }

                Tool.Regions -> {
                    val selectedRegion = regions.firstOrNull { it.id == selectedRegionId } ?: regions.firstOrNull()
                    CompositionLocalProvider(LocalSliderDragging provides { aiSliderDragging = it }) {
                    RegionsWorkspacePanel(
                        regions = regions,
                        selectedId = selectedRegion?.id,
                        mode = regionMode,
                        adjustTab = regionAdjustTab,
                        analyzing = regionAnalyzing,
                        matteVisible = regionMatteVisible,
                        brushMode = regionBrushMode,
                        brushSize = regionBrushSize,
                        personReady = AiEffects.portraitPackReady(),
                        objectReady = AiEffects.portraitPackReady() && AiEffects.objectPackReady(),
                        skyReady = AiEffects.skyPackReady(),
                        selectReady = AiEffects.selectPackReady(),
                        hasCopiedEdit = regionClipboard != null,
                        onSelect = { id ->
                            selectedRegionId = id
                            val r = regions.firstOrNull { it.id == id }
                            regionBrushMode = if (r?.mask?.source == "brush") "add" else "off"
                        },
                        onAdd = {
                            val fresh = RegionStore.newRegion(regions.size + 1)
                            pushRegions(regions + fresh, force = true)
                            selectedRegionId = fresh.id
                            regionMode = "mask"; regionMatteVisible = true; regionBrushMode = "add"
                        },
                        onDuplicate = {
                            selectedRegion?.let { r ->
                                val idx = regions.indexOfFirst { it.id == r.id }
                                val copy = RegionStore.copyEdit(r, regions.size + 1)
                                val next = regions.toMutableList().apply { add((idx + 1).coerceAtMost(size), copy) }
                                pushRegions(next, force = true)
                                selectedRegionId = copy.id
                            }
                        },
                        onDelete = {
                            selectedRegion?.let { r ->
                                val next = regions.filterNot { it.id == r.id }
                                pushRegions(next, force = true)
                                selectedRegionId = next.firstOrNull()?.id
                            }
                        },
                        onMove = { dir ->
                            selectedRegion?.let { r ->
                                val idx = regions.indexOfFirst { it.id == r.id }
                                val to = (idx + dir).coerceIn(0, regions.lastIndex)
                                if (to != idx) {
                                    val next = regions.toMutableList()
                                    next.removeAt(idx); next.add(to, r)
                                    pushRegions(next, force = true)
                                }
                            }
                        },
                        onMode = { m ->
                            regionMode = m
                            regionMatteVisible = m == "mask"
                        },
                        onAdjustTab = { regionAdjustTab = it },
                        onChange = { updated ->
                            pushRegions(regions.map { if (it.id == updated.id) updated else it })
                        },
                        onBrushMode = { regionBrushMode = it },
                        onBrushSize = { regionBrushSize = it },
                        onBrushSizeDragging = { regionBrushPreview = it },
                        onMatteVisible = { regionMatteVisible = it },
                        onGenerateAuto = { source ->
                            selectedRegion?.let { generateRegionAuto(it.id, source) }
                        },
                        onCutout = {
                            val base = aiPreview ?: preview
                            if (base == null || selectedRegion == null) {
                                notify("Photo is not ready", error = true)
                            } else {
                                scope.launch {
                                    val ok = withContext(Dispatchers.Default) {
                                        val mask = RegionMasks.build(context, aiPhotoName, selectedRegion, base, base.width, base.height)
                                        if (mask == null) false else {
                                            val cut = AiEffects.cutout(base, mask)
                                            val saved = savePngToGallery(context, cut, "merona-cutout-${System.currentTimeMillis()}.png")
                                            cut.recycle(); mask.recycle()
                                            saved
                                        }
                                    }
                                    notify(if (ok) "Cutout saved to Pictures/Merona" else "Could not save cutout", error = !ok)
                                }
                            }
                        },
                        onOpenDepth = { enterDepthStudio() },
                        onCopyEdit = { selectedRegion?.let { regionClipboard = it.edit } },
                        onPasteEdit = {
                            val clip = regionClipboard
                            if (clip != null && selectedRegion != null) {
                                pushRegions(regions.map { if (it.id == selectedRegion.id) it.copy(edit = clip) else it }, force = true)
                            }
                        },
                        onBack = { resetAiView(); tool = Tool.None; zoom = 1f; panX = 0f; panY = 0f; regionBrushPreview = false },
                    )
                    }
                }

                Tool.Detail -> DetailPanel(
                    state = aiEdits.detail,
                    packInstalled = AiEffects.detailPackReady(),
                    baseWidth = preview?.width ?: loaded?.working?.width()?.toInt() ?: 0,
                    baseHeight = preview?.height ?: loaded?.working?.height()?.toInt() ?: 0,
                    onChange = { pushAi(aiEdits.copy(detail = it)) },
                    onManageModels = onOpenModelSettings,
                    onBack = { resetAiView(); tool = Tool.Ai },
                )

                Tool.CleanDetail -> CompositionLocalProvider(
                    LocalSliderDragging provides { aiSliderDragging = it },
                ) {
                  CleanDetailPanel(
                    state = aiEdits.cleanDetail,
                    packInstalled = AiEffects.cleanDetailPackReady(),
                    analysis = cleanDetailAnalysis,
                    darkEnough = cleanDetailDarkEnough,
                    onChange = { pushAi(aiEdits.copy(cleanDetail = it)) },
                    onManageModels = onOpenModelSettings,
                    onBack = { resetAiView(); tool = Tool.Ai },
                  )
                }

                Tool.GradeAssist -> GradeAssistPanel(
                    suggestions = gradeSuggestions,
                    thumbs = gradeThumbs,
                    selectedIndex = gradeSelected,
                    amount = gradeAmount,
                    onSelect = { idx, amt ->
                        gradeSelected = idx
                        gradeAmount = amt
                        gradePreviewParams = gradeSuggestions.getOrNull(idx)?.let { GradeAssist.scale(it.params, amt) }
                    },
                    onAmount = { amt ->
                        gradeAmount = amt
                        gradePreviewParams = gradeSuggestions.getOrNull(gradeSelected)?.let { GradeAssist.scale(it.params, amt) }
                    },
                    onApply = {
                        gradeSuggestions.getOrNull(gradeSelected)?.let { sugg ->
                            push(params)
                            params = GradeAssist.scale(sugg.params, gradeAmount)
                            currentName = sugg.name
                            activePresetBase = null
                            presetAmount = 1f
                            gradePreviewParams = null
                            notify("Applied ${sugg.name}")
                        }
                    },
                    onCancel = { gradePreviewParams = null },
                    onBack = { resetAiView(); tool = Tool.Ai },
                )

                Tool.Sky -> CompositionLocalProvider(
                    LocalSliderDragging provides { aiSliderDragging = it },
                ) {
                  SkyPanel(
                    state = aiEdits.sky,
                    packInstalled = AiEffects.skyPackReady(),
                    skyPlatesReady = AiPackCatalog.SKIES_ID in packState.installed,
                    analyzing = analyzingAi,
                    skyFound = aiSkyFound,
                    onChange = { pushAi(aiEdits.copy(sky = it)) },
                    onAnalyze = { analyzeMaps(false, false, true, force = true) },
                    onManageModels = onOpenModelSettings,
                    onBack = { resetAiView(); tool = Tool.Ai },
                  )
                }

                Tool.None -> Unit
            }

            // Primary bottom tool bar.
            LiquidGlass(Modifier.fillMaxWidth(), corner = 30.dp, shape = CircleShape) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ToolButton("Presets", Icons.Rounded.PhotoFilter, tool == Tool.Presets) {
                        if (isAiTool(tool)) {
                            if (tool == Tool.RemoveObject) clearRemovalDraft()
                            resetAiView()
                            zoom = 1f; panX = 0f; panY = 0f
                        }
                        tool = if (tool == Tool.Presets) Tool.None else Tool.Presets
                    }
                    ToolButton("Crop", Icons.Rounded.Crop, tool == Tool.Crop) {
                        if (isAiTool(tool)) {
                            if (tool == Tool.RemoveObject) clearRemovalDraft()
                            resetAiView()
                        }
                        tool = if (tool == Tool.Crop) Tool.None else Tool.Crop
                        zoom = 1f; panX = 0f; panY = 0f
                    }
                    ToolButton("Edit", Icons.Rounded.Tune, tool == Tool.Edit) {
                        if (isAiTool(tool)) {
                            if (tool == Tool.RemoveObject) clearRemovalDraft()
                            resetAiView()
                            zoom = 1f; panX = 0f; panY = 0f
                        }
                        tool = if (tool == Tool.Edit) Tool.None else Tool.Edit
                    }
                    ToolButton("Regions", Icons.Rounded.Brush, tool == Tool.Regions) {
                        if (tool == Tool.Regions) {
                            resetAiView()
                            tool = Tool.None
                        } else {
                            if (isAiTool(tool)) {
                                if (tool == Tool.RemoveObject) clearRemovalDraft()
                                zoom = 1f; panX = 0f; panY = 0f
                            }
                            enterRegions()
                        }
                    }
                    ToolButton(
                        "AI",
                        Icons.Rounded.AutoAwesome,
                        isAiTool(tool),
                    ) {
                        when {
                            tool == Tool.Ai -> {
                                resetAiView()
                                tool = Tool.None
                            }
                            tool == Tool.RemoveObject -> {
                                clearRemovalDraft()
                                resetAiView()
                                zoom = 1f; panX = 0f; panY = 0f
                                tool = Tool.Ai
                            }
                            isAiTool(tool) -> {
                                resetAiView()
                                tool = Tool.Ai
                            }
                            else -> {
                                resetAiView()
                                tool = Tool.Ai
                                zoom = 1f
                                panX = 0f
                                panY = 0f
                                activeAiModel = ModelRepository.defaultModel()
                            }
                        }
                    }
                }
            }
        }
        },
    )

    if (showExportDialog) {
        ExportOptionsDialog(
            title = "Export photo",
            onDismiss = { showExportDialog = false },
            onExport = { cfg ->
                showExportDialog = false
                runExport(cfg)
            },
        )
    }

    if (showModelPrompt) {
        LiquidGlassDialog(
            title = "No removal model",
            onDismiss = { showModelPrompt = false },
            actions = {
                TextButton(onClick = { showModelPrompt = false }) {
                    Text("Cancel", color = palette.muted, style = MeronaType.label)
                }
                TextButton(onClick = {
                    showModelPrompt = false
                    onOpenModelSettings()
                }) {
                    Text("Open settings", color = palette.accent, style = MeronaType.label)
                }
            },
        ) {
            Text(
                "Object removal needs a model downloaded on this phone. MI-GAN is 28 MB and " +
                    "is the best first choice. The weights are not included in the app.",
                color = palette.muted,
                style = MeronaType.body,
            )
        }
    }

    if (showModelPicker) {
        val installed = modelState.installed.mapNotNull { ModelRepository.model(it) }
        LiquidGlassDialog(
            title = "Choose a removal model",
            onDismiss = { showModelPicker = false },
            actions = {
                TextButton(onClick = {
                    showModelPicker = false
                    onOpenModelSettings()
                }) {
                    Text("Manage", color = palette.muted, style = MeronaType.label)
                }
            },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                installed.forEach { model ->
                    ModelChoiceRow(
                        model = model,
                        selected = model.id == modelState.defaultId,
                        onClick = {
                            ModelRepository.setDefault(model.id)
                            activeAiModel = model
                            showModelPicker = false
                            clearRemovalDraft()
                            tool = Tool.RemoveObject
                            zoom = 1f
                            panX = 0f
                            panY = 0f
                            comparingOriginal = false
                        },
                    )
                }
            }
        }
    }

    if (showSavePresetDialog) {
        val suggested = if (currentName == "Original") "My Look" else "$currentName Copy"
        PresetMetadataDialog(
            title = "Save as preset",
            initialName = suggested,
            initialTag = "CUSTOM",
            confirmLabel = "Save",
            onDismiss = { showSavePresetDialog = false },
            onConfirm = { customName, customTag ->
                showSavePresetDialog = false
                scope.launch {
                    val r = withContext(Dispatchers.IO) {
                        runCatching {
                            val snap = snapshotOf(customName, params, cropX, cropY, cropW, cropH, angle, flipH, flipV)
                            val xmp = presetExportSnapshotXmp(snap)
                            val safeBase = customName.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "preset" }
                            val fileName = "${safeBase}_${System.currentTimeMillis() % 100000}.xmp"
                            PresetStore.save(
                                context,
                                fileName,
                                xmp.toByteArray(Charsets.UTF_8),
                                PresetMeta(customName, customTag),
                            )
                        }
                    }
                    r.onSuccess {
                        onPresetsChanged()
                        notify("Saved preset \"$customName\"")
                    }.onFailure {
                        notify("Save preset failed: ${it.message}", error = true)
                    }
                }
            },
        )
    }
}

private data class RulerSpec(
    val label: String,
    val value: Float,
    val range: ClosedFloatingPointRange<Float>,
    val defaultValue: Float = 0f,
    val display: (Float) -> String,
    val apply: (EditParams, Float) -> EditParams,
)

@Composable
private fun EditControlsPanel(
    category: EditCategory,
    colorSub: ColorSubTab,
    hslBand: Int,
    gradingBand: GradingBand,
    curveChannel: CurveChannel,
    effectsSub: EffectsSubTab,
    selectedParamIndex: Int,
    params: EditParams,
    onColorSub: (ColorSubTab) -> Unit,
    onHslBand: (Int) -> Unit,
    onGradingBand: (GradingBand) -> Unit,
    onCurveChannel: (CurveChannel) -> Unit,
    onEffectsSub: (EffectsSubTab) -> Unit,
    onSelectParam: (Int) -> Unit,
    onChange: (EditParams) -> Unit,
    onDragging: (Boolean) -> Unit,
) {
    val palette = MeronaColors
    LiquidGlass(Modifier.fillMaxWidth(), corner = 24.dp, tint = Color(0xCC141418)) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            if (category == EditCategory.Curve) {
                val (xs, ys) = when (curveChannel) {
                    CurveChannel.White -> params.curveX to params.curveY
                    CurveChannel.Red -> params.curveRedX to params.curveRedY
                    CurveChannel.Green -> params.curveGreenX to params.curveGreenY
                    CurveChannel.Blue -> params.curveBlueX to params.curveBlueY
                }
                ToneCurveEditor(
                    channel = curveChannel,
                    onChannel = onCurveChannel,
                    xs = xs,
                    ys = ys,
                    onDragging = onDragging,
                    onChange = { nx, ny ->
                        val updated = when (curveChannel) {
                            CurveChannel.White -> params.copy(curveX = nx, curveY = ny)
                            CurveChannel.Red -> params.copy(curveRedX = nx, curveRedY = ny)
                            CurveChannel.Green -> params.copy(curveGreenX = nx, curveGreenY = ny)
                            CurveChannel.Blue -> params.copy(curveBlueX = nx, curveBlueY = ny)
                        }
                        onChange(updated)
                    },
                )
                return@Column
            }

            if (category == EditCategory.Optics) {
                OpticsToggleRow(
                    label = "Remove Chromatic Aberration",
                    checked = params.removeChromaticAberration,
                    onCheckedChange = { onChange(params.copy(removeChromaticAberration = it)) },
                )
                HorizontalDivider(color = palette.hairline, modifier = Modifier.padding(vertical = 4.dp))
                OpticsToggleRow(
                    label = "Enable Lens Corrections",
                    checked = params.lensCorrection,
                    onCheckedChange = { onChange(params.copy(lensCorrection = it)) },
                )
                return@Column
            }

            // Light header: 1-tap HDR dynamic range toggle (reference-style style).
            if (category == EditCategory.Light) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Tone", color = palette.muted, style = MeronaType.labelSmall)
                    val hdrOn = params.hdr > 0.01f
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (hdrOn) palette.accent.copy(alpha = 0.22f) else palette.surfaceRaised)
                            .clickable { onChange(params.copy(hdr = if (hdrOn) 0f else 0.45f)) }
                            .padding(horizontal = 11.dp, vertical = 5.dp),
                    ) {
                        Text(
                            text = if (hdrOn) "HDR ${(params.hdr * 100).toInt()}%" else "HDR",
                            color = if (hdrOn) palette.accent else palette.muted,
                            style = MeronaType.numericSmall,
                        )
                    }
                }
            }

            // Color sub-tabs (Basic | Color Mix) + B&W pill.
            if (category == EditCategory.Color) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ColorSubTab.entries.forEach { sub ->
                            val active = sub == colorSub
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(if (active) palette.glassActivePill else Color.Transparent)
                                    .clickable { onColorSub(sub) }
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                            ) {
                                Text(sub.label, color = if (active) palette.accent else palette.muted, style = MeronaType.labelSmall)
                            }
                        }
                    }
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (params.grayscale) palette.accent.copy(alpha = 0.22f) else palette.surfaceRaised)
                            .clickable { onChange(params.copy(grayscale = !params.grayscale)) }
                            .padding(horizontal = 11.dp, vertical = 5.dp),
                    ) {
                        Text("B&W", color = if (params.grayscale) palette.accent else palette.muted, style = MeronaType.labelSmall)
                    }
                }
                if (colorSub == ColorSubTab.Mix) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        HSL_SWATCHES.forEachIndexed { idx, (name, swatchColor) ->
                            val active = idx == hslBand
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(swatchColor)
                                    .then(if (active) Modifier.border(2.5.dp, Color.White, CircleShape) else Modifier)
                                    .clickable { onHslBand(idx) },
                            )
                        }
                    }
                }
            }

            // Grading band tabs (Shadows | Midtones | Highlights).
            if (category == EditCategory.Grading) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    GradingBand.entries.forEach { band ->
                        val active = band == gradingBand
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(if (active) palette.glassActivePill else Color.Transparent)
                                .clickable { onGradingBand(band) }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Text(band.label, color = if (active) palette.accent else palette.muted, style = MeronaType.labelSmall)
                        }
                    }
                }
            }

            if (category == EditCategory.Blur) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    BLUR_MODES.forEach { (label, modeId) ->
                        val active = params.blurMode == modeId
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(if (active) palette.glassActivePill else Color.Transparent)
                                .clickable {
                                    onChange(
                                        params.copy(
                                            blurMode = modeId,
                                            blur = if (params.blur < 0.05f) 0.45f else params.blur,
                                        ),
                                    )
                                }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = label,
                                color = if (active) palette.accent else palette.muted,
                                style = MeronaType.labelSmall,
                            )
                        }
                    }
                }
            }

            if (category == EditCategory.Effects) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    EffectsSubTab.entries.forEach { sub ->
                        val active = sub == effectsSub
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(if (active) palette.glassActivePill else Color.Transparent)
                                .clickable { onEffectsSub(sub) }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = sub.label,
                                color = if (active) palette.accent else palette.muted,
                                style = MeronaType.labelSmall,
                            )
                        }
                    }
                }
            }

            fun updateHsl(list: List<Float>, idx: Int, v: Float): List<Float> {
                val m = MutableList(8) { i -> list.getOrElse(i) { 0f } }
                m[idx] = v
                return m
            }

            val specs: List<RulerSpec> = when (category) {
                EditCategory.Light -> listOf(
                    RulerSpec("Exposure", params.exposure, -2f..2f, 0f, { if (abs(it) < 0.005f) "0" else "%+.2f".format(it) }) { p, v -> p.copy(exposure = v) },
                    RulerSpec("Contrast", params.contrast, -1f..1f, 0f, { "%+.0f".format(it * 100) }) { p, v -> p.copy(contrast = v) },
                    RulerSpec("Highlights", params.highlights, -1f..1f, 0f, { "%+.0f".format(it * 100) }) { p, v -> p.copy(highlights = v) },
                    RulerSpec("Shadows", params.shadows, -1f..1f, 0f, { "%+.0f".format(it * 100) }) { p, v -> p.copy(shadows = v) },
                    RulerSpec("Whites", params.whites, -1f..1f, 0f, { "%+.0f".format(it * 100) }) { p, v -> p.copy(whites = v) },
                    RulerSpec("Blacks", params.blacks, -1f..1f, 0f, { "%+.0f".format(it * 100) }) { p, v -> p.copy(blacks = v) },
                    RulerSpec("HDR", params.hdr, 0f..1f, 0f, { "%.0f".format(it * 100) }) { p, v -> p.copy(hdr = v) },
                )
                EditCategory.Color -> when (colorSub) {
                    ColorSubTab.Basic -> listOf(
                        RulerSpec("Temp", params.temperature, -1f..1f, 0f, { "%+.0f".format(it * 100) }) { p, v -> p.copy(temperature = v) },
                        RulerSpec("Tint", params.tint, -1f..1f, 0f, { "%+.0f".format(it * 100) }) { p, v -> p.copy(tint = v) },
                        RulerSpec("Vibrance", params.vibrance, -1f..1f, 0f, { "%+.0f".format(it * 100) }) { p, v -> p.copy(vibrance = v) },
                        RulerSpec("Saturation", params.saturation, -1f..1f, 0f, { "%+.0f".format(it * 100) }) { p, v -> p.copy(saturation = v) },
                    )
                    ColorSubTab.Mix -> {
                        val bandName = HSL_SWATCHES[hslBand].first
                        listOf(
                            RulerSpec("$bandName Hue", params.hslHue.getOrElse(hslBand) { 0f }, -1f..1f, 0f, { "%+.0f".format(it * 100) }) { p, v -> p.copy(hslHue = updateHsl(p.hslHue, hslBand, v)) },
                            RulerSpec("$bandName Sat", params.hslSaturation.getOrElse(hslBand) { 0f }, -1f..1f, 0f, { "%+.0f".format(it * 100) }) { p, v -> p.copy(hslSaturation = updateHsl(p.hslSaturation, hslBand, v)) },
                            RulerSpec("$bandName Lum", params.hslLuminance.getOrElse(hslBand) { 0f }, -1f..1f, 0f, { "%+.0f".format(it * 100) }) { p, v -> p.copy(hslLuminance = updateHsl(p.hslLuminance, hslBand, v)) },
                        )
                    }
                    ColorSubTab.Calibration -> listOf(
                        RulerSpec("Red Hue", params.calRedHue, -1f..1f, 0f, { "%+.0f".format(it * 100) }) { p, v -> p.copy(calRedHue = v) },
                        RulerSpec("Red Sat", params.calRedSat, -1f..1f, 0f, { "%+.0f".format(it * 100) }) { p, v -> p.copy(calRedSat = v) },
                        RulerSpec("Green Hue", params.calGreenHue, -1f..1f, 0f, { "%+.0f".format(it * 100) }) { p, v -> p.copy(calGreenHue = v) },
                        RulerSpec("Green Sat", params.calGreenSat, -1f..1f, 0f, { "%+.0f".format(it * 100) }) { p, v -> p.copy(calGreenSat = v) },
                        RulerSpec("Blue Hue", params.calBlueHue, -1f..1f, 0f, { "%+.0f".format(it * 100) }) { p, v -> p.copy(calBlueHue = v) },
                        RulerSpec("Blue Sat", params.calBlueSat, -1f..1f, 0f, { "%+.0f".format(it * 100) }) { p, v -> p.copy(calBlueSat = v) },
                    )
                }
                EditCategory.Grading -> when (gradingBand) {
                    GradingBand.Shadows -> listOf(
                        RulerSpec("Shadow Hue", params.splitShadowHue, 0f..360f, 0f, { "%.0f°".format(it) }) { p, v -> p.copy(splitShadowHue = v) },
                        RulerSpec("Shadow Sat", params.splitShadowSaturation, 0f..1f, 0f, { "%.0f".format(it * 100) }) { p, v -> p.copy(splitShadowSaturation = v) },
                        RulerSpec("Shadow Lum", params.gradeShadowLuminance, -1f..1f, 0f, { "%+.0f".format(it * 100) }) { p, v -> p.copy(gradeShadowLuminance = v) },
                    )
                    GradingBand.Midtones -> listOf(
                        RulerSpec("Midtone Hue", params.gradeMidtoneHue, 0f..360f, 0f, { "%.0f°".format(it) }) { p, v -> p.copy(gradeMidtoneHue = v) },
                        RulerSpec("Midtone Sat", params.gradeMidtoneSaturation, 0f..1f, 0f, { "%.0f".format(it * 100) }) { p, v -> p.copy(gradeMidtoneSaturation = v) },
                        RulerSpec("Midtone Lum", params.gradeMidtoneLuminance, -1f..1f, 0f, { "%+.0f".format(it * 100) }) { p, v -> p.copy(gradeMidtoneLuminance = v) },
                    )
                    GradingBand.Highlights -> listOf(
                        RulerSpec("Highlight Hue", params.splitHighlightHue, 0f..360f, 0f, { "%.0f°".format(it) }) { p, v -> p.copy(splitHighlightHue = v) },
                        RulerSpec("Highlight Sat", params.splitHighlightSaturation, 0f..1f, 0f, { "%.0f".format(it * 100) }) { p, v -> p.copy(splitHighlightSaturation = v) },
                        RulerSpec("Highlight Lum", params.gradeHighlightLuminance, -1f..1f, 0f, { "%+.0f".format(it * 100) }) { p, v -> p.copy(gradeHighlightLuminance = v) },
                    )
                }
                EditCategory.Blur -> buildList {
                    add(RulerSpec("Blur Amount", params.blur, 0f..1f, 0f, { "%.0f".format(it * 100) }) { p, v -> p.copy(blur = v) })
                    if (params.blurMode == 1u || params.blurMode == 2u) {
                        add(RulerSpec("Focus Size", params.blurInner, 0.06f..0.65f, 0.22f, { "%.0f".format(it * 100) }) { p, v ->
                            p.copy(blurInner = v, blurOuter = p.blurOuter.coerceAtLeast(v + 0.06f))
                        })
                        add(RulerSpec("Transition", params.blurOuter, 0.14f..0.95f, 0.52f, { "%.0f".format(it * 100) }) { p, v ->
                            p.copy(blurOuter = v.coerceAtLeast(p.blurInner + 0.06f))
                        })
                    }
                }
                EditCategory.Effects -> when (effectsSub) {
                    EffectsSubTab.General -> listOf(
                        RulerSpec("Texture", params.texture, -1f..1f, 0f, { "%+.0f".format(it * 100) }) { p, v -> p.copy(texture = v) },
                        RulerSpec("Clarity", params.clarity, -1f..1f, 0f, { "%+.0f".format(it * 100) }) { p, v -> p.copy(clarity = v) },
                        RulerSpec("Dehaze", params.dehaze, -1f..1f, 0f, { "%+.0f".format(it * 100) }) { p, v -> p.copy(dehaze = v) },
                    )
                    EffectsSubTab.Vignette -> listOf(
                        RulerSpec("Vignette", params.vignette, -1f..1f, 0f, { "%+.0f".format(it * 100) }) { p, v -> p.copy(vignette = v) },
                    )
                    EffectsSubTab.Grain -> listOf(
                        RulerSpec("Amount", params.grain, 0f..1f, 0f, { "%.0f".format(it * 100) }) { p, v -> p.copy(grain = v) },
                        RulerSpec("Size", params.grainSize, 0f..1f, 0.25f, { "%.0f".format(it * 100) }) { p, v -> p.copy(grainSize = v) },
                        RulerSpec("Roughness", params.grainRoughness, 0f..1f, 0.5f, { "%.0f".format(it * 100) }) { p, v -> p.copy(grainRoughness = v) },
                    )
                    EffectsSubTab.Glow -> listOf(
                        RulerSpec("Amount", params.glow, 0f..1f, 0f, { "%.0f".format(it * 100) }) { p, v -> p.copy(glow = v) },
                    )
                }
                EditCategory.Detail -> listOf(
                    RulerSpec("Sharpening", params.sharpening, 0f..1f, 0f, { "%.0f".format(it * 100) }) { p, v -> p.copy(sharpening = v) },
                    RulerSpec("Noise Reduction", params.noiseReduction, 0f..1f, 0f, { "%.0f".format(it * 100) }) { p, v -> p.copy(noiseReduction = v) },
                    RulerSpec("Color Noise", params.colorNoiseReduction, 0f..1f, 0f, { "%.0f".format(it * 100) }) { p, v -> p.copy(colorNoiseReduction = v) },
                )
                else -> emptyList()
            }

            if (category == EditCategory.Effects && effectsSub == EffectsSubTab.Glow) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(bottom = 8.dp),
                ) {
                    items(GLOW_STYLES.indices.toList()) { idx ->
                        val active = params.glowStyle.toInt() == idx
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(if (active) palette.accent.copy(alpha = 0.22f) else palette.surfaceRaised)
                                .clickable { onChange(params.copy(glowStyle = idx.toUInt())) }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = GLOW_STYLES[idx],
                                color = if (active) palette.accent else palette.muted,
                                style = MeronaType.labelSmall,
                            )
                        }
                    }
                }
            }

            if (specs.size > 1) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(bottom = 8.dp),
                ) {
                    items(specs.indices.toList()) { idx ->
                        val spec = specs[idx]
                        val active = idx == selectedParamIndex.coerceIn(0, specs.lastIndex)
                        val modified = abs(spec.value - spec.defaultValue) > 0.005f
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(if (active) palette.glassActivePill else Color.Transparent)
                                .clickable { onSelectParam(idx) }
                                .padding(horizontal = 11.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = spec.label,
                                color = if (active) palette.text else palette.muted,
                                style = MeronaType.labelSmall,
                            )
                            if (modified) {
                                Box(Modifier.size(5.dp).clip(CircleShape).background(palette.accent))
                            }
                        }
                    }
                }
            }

            val currentSpec = specs.getOrNull(selectedParamIndex.coerceIn(0, (specs.size - 1).coerceAtLeast(0)))
            if (currentSpec != null) {
                RulerSlider(
                    label = currentSpec.label,
                    value = currentSpec.value,
                    range = currentSpec.range,
                    defaultValue = currentSpec.defaultValue,
                    display = currentSpec.display,
                    onDragging = onDragging,
                    onChange = { v -> onChange(currentSpec.apply(params, v)) },
                )
            }
        }
    }
}

@Composable
private fun OpticsToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val palette = MeronaColors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 4.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = label, color = palette.text, style = MeronaType.body)
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = palette.onAccent,
                checkedTrackColor = palette.accent,
                uncheckedThumbColor = palette.text,
                uncheckedTrackColor = palette.surfaceRaised,
            ),
        )
    }
}

@Composable
private fun EditCategoryBar(
    selected: EditCategory,
    params: EditParams,
    onSelect: (EditCategory) -> Unit,
) {
    val palette = MeronaColors
    fun hasEdits(cat: EditCategory): Boolean = when (cat) {
        EditCategory.Light -> abs(params.exposure) > 0.005f || abs(params.contrast) > 0.005f ||
            abs(params.highlights) > 0.005f || abs(params.shadows) > 0.005f ||
            abs(params.whites) > 0.005f || abs(params.blacks) > 0.005f ||
            params.hdr > 0.005f
        EditCategory.Curve -> params.curveX.isNotEmpty() || params.curveRedX.isNotEmpty() ||
            params.curveGreenX.isNotEmpty() || params.curveBlueX.isNotEmpty()
        EditCategory.Color -> abs(params.temperature) > 0.005f || abs(params.tint) > 0.005f ||
            abs(params.vibrance) > 0.005f || abs(params.saturation) > 0.005f || params.grayscale ||
            params.hslHue.any { abs(it) > 0.005f } || params.hslSaturation.any { abs(it) > 0.005f } ||
            params.hslLuminance.any { abs(it) > 0.005f } ||
            abs(params.calRedHue) > 0.005f || abs(params.calRedSat) > 0.005f ||
            abs(params.calGreenHue) > 0.005f || abs(params.calGreenSat) > 0.005f ||
            abs(params.calBlueHue) > 0.005f || abs(params.calBlueSat) > 0.005f
        EditCategory.Grading -> params.splitShadowSaturation > 0.005f || params.gradeMidtoneSaturation > 0.005f ||
            params.splitHighlightSaturation > 0.005f || abs(params.gradeShadowLuminance) > 0.005f ||
            abs(params.gradeMidtoneLuminance) > 0.005f || abs(params.gradeHighlightLuminance) > 0.005f
        EditCategory.Blur -> params.blur > 0.005f
        EditCategory.Effects -> abs(params.texture) > 0.005f || abs(params.clarity) > 0.005f ||
            abs(params.dehaze) > 0.005f || abs(params.vignette) > 0.005f ||
            params.grain > 0.005f || params.glow > 0.005f
        EditCategory.Detail -> params.sharpening > 0.005f || params.noiseReduction > 0.005f ||
            params.colorNoiseReduction > 0.005f
        EditCategory.Optics -> params.removeChromaticAberration || params.lensCorrection
    }

    LiquidGlass(Modifier.fillMaxWidth(), corner = 22.dp) {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            items(EditCategory.entries) { cat ->
                val active = cat == selected
                val edited = hasEdits(cat)
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .defaultMinSize(minWidth = 58.dp, minHeight = 48.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (active) palette.glassActivePill else Color.Transparent)
                        .clickable { onSelect(cat) }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Icon(
                        imageVector = cat.icon,
                        contentDescription = cat.label,
                        tint = if (active) palette.accent else palette.text,
                        modifier = Modifier.size(19.dp),
                    )
                    Text(
                        text = cat.label,
                        color = if (active) palette.accent else palette.muted,
                        style = MeronaType.labelSmall,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                    if (edited) {
                        Spacer(Modifier.height(2.dp))
                        Box(Modifier.size(4.dp).clip(CircleShape).background(palette.accent))
                    }
                }
            }
        }
    }
}

/** Preset picker strip with All / Presets / Imported tabs + live image previews. */
@Composable
private fun PresetThumbnailRow(
    presets: List<Preset>,
    thumbs: List<ImageBitmap?>,
    current: String,
    activeTab: PresetFilterTab,
    onTab: (PresetFilterTab) -> Unit,
    onSelect: (Preset) -> Unit,
) {
    val palette = MeronaColors
    val filtered: List<Pair<Int, Preset>> = presets.mapIndexedNotNull { idx, p ->
        val keep = when (activeTab) {
            PresetFilterTab.All -> true
            PresetFilterTab.Presets -> p.storedFileName == null
            PresetFilterTab.Imported -> p.storedFileName != null
        }
        if (keep) idx to p else null
    }

    LiquidGlass(Modifier.fillMaxWidth(), corner = 24.dp, tint = Color(0xCC141418)) {
        Column(Modifier.padding(top = 8.dp, bottom = 10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                PresetFilterTab.entries.forEach { tab ->
                    val selected = tab == activeTab
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (selected) palette.glassActivePill else Color.Transparent)
                            .clickable { onTab(tab) }
                            .padding(horizontal = 12.dp, vertical = 5.dp),
                    ) {
                        Text(
                            text = tab.label,
                            color = if (selected) palette.accent else palette.muted,
                            style = MeronaType.labelSmall,
                        )
                    }
                }
            }
            if (filtered.isEmpty()) {
                Text(
                    text = "No imported presets yet. Import from the Filters tab.",
                    color = palette.muted,
                    style = MeronaType.bodySmall,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 22.dp),
                )
            } else {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(filtered, key = { (idx, p) -> "$idx-${p.name}" }) { (index, preset) ->
                        val active = preset.name == current
                        val thumb = thumbs.getOrNull(index)
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .width(66.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onSelect(preset) }
                                .padding(bottom = 2.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(62.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(palette.surfaceRaised)
                                    .then(
                                        if (active) Modifier.border(2.dp, palette.accent, RoundedCornerShape(10.dp))
                                        else Modifier.border(1.dp, palette.hairline, RoundedCornerShape(10.dp))
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (thumb != null) {
                                    Image(
                                        bitmap = thumb,
                                        contentDescription = preset.name,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                            }
                            Text(
                                text = preset.name,
                                color = if (active) palette.accent else palette.text,
                                style = MeronaType.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun saveDngToDownloads(context: Context, presetName: String, bytes: ByteArray): String {
    val safeName = presetName.replace(Regex("[^A-Za-z0-9._ -]"), "_").trim().ifEmpty { "merona-preset" }
    val fileName = "$safeName-${System.currentTimeMillis() % 10000}.dng"
    val values = ContentValues().apply {
        put(MediaStore.Downloads.DISPLAY_NAME, fileName)
        put(MediaStore.Downloads.MIME_TYPE, "image/x-adobe-dng")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            put(MediaStore.Downloads.RELATIVE_PATH, "Download/Merona")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
    }
    val resolver = context.contentResolver
    val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
        ?: error("MediaStore refused DNG insert")
    resolver.openOutputStream(uri)?.use { it.write(bytes) } ?: error("Could not write DNG")
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        values.clear()
        values.put(MediaStore.Downloads.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
    }
    return fileName
}

@Composable
private fun MenuItem(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    val palette = MeronaColors
    Text(
        text = label,
        color = if (enabled) palette.text else palette.subtle,
        style = MeronaType.body,
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 46.dp)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    )
}

@Composable
private fun ToolButton(
    label: String,
    icon: ImageVector,
    active: Boolean,
    soon: Boolean = false,
    onClick: () -> Unit,
) {
    val palette = MeronaColors
    val color = when {
        soon -> palette.subtle
        active -> palette.accent
        else -> palette.text
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .defaultMinSize(minWidth = 52.dp, minHeight = 48.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (active) palette.glassActivePill else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Icon(icon, contentDescription = label, tint = color, modifier = Modifier.size(20.dp))
        Text(
            text = label,
            color = if (active) palette.accent else if (soon) palette.subtle else palette.muted,
            style = MeronaType.labelSmall,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

@Composable
private fun AspectRow(
    selectedLabel: String,
    isModified: Boolean,
    onReset: () -> Unit,
    onPick: (String, Float?) -> Unit,
) {
    val palette = MeronaColors
    val ratios: List<Pair<String, Float?>> = listOf(
        "Free" to null,
        "Original" to 0f,
        "1:1" to 1f,
        "4:5" to 0.8f,
        "5:4" to 1.25f,
        "3:4" to 0.75f,
        "4:3" to 4f / 3f,
        "2:3" to 2f / 3f,
        "3:2" to 3f / 2f,
        "9:16" to 9f / 16f,
        "16:9" to 16f / 9f,
    )
    LiquidGlass(Modifier.fillMaxWidth(), corner = 22.dp) {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (isModified) {
                item {
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minHeight = 36.dp)
                            .clip(CircleShape)
                            .background(palette.accent.copy(alpha = 0.18f))
                            .clickable(onClick = onReset)
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("Reset", color = palette.accent, style = MeronaType.labelSmall)
                    }
                }
            }
            items(ratios) { (label, value) ->
                val active = label == selectedLabel
                Box(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 36.dp)
                        .clip(CircleShape)
                        .background(if (active) palette.glassActivePill else Color.Transparent)
                        .clickable { onPick(label, value) }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        color = if (active) palette.accent else palette.muted,
                        style = if (label.contains(':')) MeronaType.numericSmall else MeronaType.labelSmall,
                    )
                }
            }
        }
    }
}

fun saveEditedThumbnail(context: Context, photoName: String, bitmap: Bitmap) {
    val dir = File(context.filesDir, "thumbs").apply { mkdirs() }
    val maxEdge = 480
    val longest = maxOf(bitmap.width, bitmap.height)
    val scaled = if (longest > maxEdge) {
        val scale = maxEdge.toFloat() / longest.toFloat()
        Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * scale).toInt().coerceAtLeast(1),
            (bitmap.height * scale).toInt().coerceAtLeast(1),
            true,
        )
    } else {
        bitmap
    }
    File(dir, "$photoName.jpg").outputStream().use {
        scaled.compress(Bitmap.CompressFormat.JPEG, 88, it)
    }
}

private fun snapshotOf(
    name: String,
    params: EditParams,
    cropX: Float,
    cropY: Float,
    cropW: Float,
    cropH: Float,
    angle: Float,
    flipH: Boolean = false,
    flipV: Boolean = false,
) = EditSnapshot(
    presetName = name,
    params = params,
    cropX = cropX,
    cropY = cropY,
    cropWidth = cropW,
    cropHeight = cropH,
    cropAngle = angle,
    cropFlipH = flipH,
    cropFlipV = flipV,
)

@Composable
private fun AiToolsPanel(
    model: InpaintModel?,
    installedCount: Int,
    onObjectRemover: () -> Unit,
    onManageModels: () -> Unit,
) {
    val palette = MeronaColors
    LiquidGlass(Modifier.fillMaxWidth(), corner = 24.dp, tint = Color(0xCC141418)) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("AI tools", color = palette.muted, style = MeronaType.labelSmall)
                Text(
                    text = model?.name ?: if (installedCount > 0) "Choose" else "Set up",
                    color = if (model != null) palette.accent else palette.muted,
                    style = MeronaType.label,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(
                            onClick = if (model == null && installedCount > 0) {
                                onObjectRemover
                            } else {
                                onManageModels
                            },
                        )
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(palette.surfaceRaised)
                    .clickable(onClick = onObjectRemover)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = palette.accent,
                    modifier = Modifier.size(22.dp),
                )
                Column(Modifier.weight(1f)) {
                    Text("Object remover", color = palette.text, style = MeronaType.body)
                    Text(
                        text = if (model == null) {
                            "Download a model first"
                        } else {
                            "Brush over an object, then remove it"
                        },
                        color = palette.muted,
                        style = MeronaType.bodySmall,
                    )
                }
                Text("Open", color = palette.accent, style = MeronaType.label)
            }
            Text(
                "Runs on this phone. The photo is never uploaded.",
                color = palette.subtle,
                style = MeronaType.labelSmall,
                modifier = Modifier.padding(top = 8.dp, start = 2.dp),
            )
        }
    }
}

@Composable
private fun ObjectRemovalPanel(
    model: InpaintModel?,
    brushSize: Float,
    onBrushSize: (Float) -> Unit,
    onBrushDragging: (Boolean) -> Unit,
    imageShortSidePx: Int,
    strokeCount: Int,
    removing: Boolean,
    stage: String,
    hasCandidate: Boolean,
    onUndoStroke: () -> Unit,
    onClear: () -> Unit,
    onRemove: () -> Unit,
    onAccept: () -> Unit,
    onRunAgain: () -> Unit,
    onCancel: () -> Unit,
    onManageModels: () -> Unit,
) {
    val palette = MeronaColors
    LiquidGlass(Modifier.fillMaxWidth(), corner = 24.dp, tint = Color(0xCC141418)) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Object remover", color = palette.text, style = MeronaType.body)
                Text(
                    text = model?.name ?: "No model",
                    color = if (model != null) palette.accent else palette.danger,
                    style = MeronaType.label,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(onClick = onManageModels)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }

            when {
                removing -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 14.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            color = palette.accent,
                            strokeWidth = 2.dp,
                        )
                        Text(
                            stage.ifBlank { "Working" },
                            color = palette.muted,
                            style = MeronaType.bodySmall,
                        )
                    }
                }

                hasCandidate -> {
                    Text(
                        "Check the fill. Run again uses the same model and may return the same result.",
                        color = palette.muted,
                        style = MeronaType.bodySmall,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        RemovalAction("Cancel", primary = false, onClick = onCancel)
                        RemovalAction("Run again", primary = false, icon = Icons.Rounded.Refresh, onClick = onRunAgain)
                        Box(Modifier.weight(1f))
                        RemovalAction("Keep", primary = true, icon = Icons.Rounded.Check, onClick = onAccept)
                    }
                }

                else -> {
                    Text(
                        "One finger paints, two fingers zoom and drag. Big areas may look soft.",
                        color = palette.muted,
                        style = MeronaType.bodySmall,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                    RulerSlider(
                        label = "Brush size",
                        value = brushSize,
                        range = 0.02f..0.16f,
                        defaultValue = 0.07f,
                        display = {
                            "≈ ${(it * 2f * imageShortSidePx).roundToInt()} px"
                        },
                        onChange = onBrushSize,
                        onDragging = onBrushDragging,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            RemovalAction(
                                "Undo stroke",
                                primary = false,
                                enabled = strokeCount > 0,
                                icon = Icons.AutoMirrored.Rounded.Undo,
                                onClick = onUndoStroke,
                            )
                            RemovalAction(
                                "Clear",
                                primary = false,
                                enabled = strokeCount > 0,
                                icon = Icons.Rounded.Clear,
                                onClick = onClear,
                            )
                        }
                        RemovalAction(
                            "Remove",
                            primary = true,
                            enabled = strokeCount > 0 && model != null,
                            onClick = onRemove,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RemovalAction(
    text: String,
    primary: Boolean,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    onClick: () -> Unit,
) {
    val palette = MeronaColors
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(if (primary) palette.accent else palette.surfaceRaised)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (icon != null) {
            Icon(
                icon,
                contentDescription = null,
                tint = when {
                    !enabled -> palette.subtle
                    primary -> palette.onAccent
                    else -> palette.text
                },
                modifier = Modifier.size(15.dp),
            )
        }
        Text(
            text,
            color = when {
                !enabled -> palette.subtle
                primary -> palette.onAccent
                else -> palette.text
            },
            style = MeronaType.label,
        )
    }
}

@Composable
private fun MaskOverlay(
    strokes: List<MaskStroke>,
    active: MaskStroke?,
    brushSize: Float,
    fittedW: Dp,
    fittedH: Dp,
    zoom: Float,
    panX: Float,
    panY: Float,
    showBrushPreview: Boolean,
    onActive: (MaskStroke?) -> Unit,
    onStroke: (MaskStroke) -> Unit,
    onTransform: (Float, Float, Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val drawW = with(density) { fittedW.toPx() }
    val drawH = with(density) { fittedH.toPx() }
    val currentBrushSize by rememberUpdatedState(brushSize)
    val currentZoom by rememberUpdatedState(zoom)
    val currentPanX by rememberUpdatedState(panX)
    val currentPanY by rememberUpdatedState(panY)
    val currentOnTransform by rememberUpdatedState(onTransform)

    Canvas(
        modifier = modifier.pointerInput(drawW, drawH) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val imageLeft = (size.width - drawW) / 2f
                val imageTop = (size.height - drawH) / 2f
                val boxCenterX = size.width / 2f
                val boxCenterY = size.height / 2f
                var zoomValue = currentZoom
                var panValueX = currentPanX
                var panValueY = currentPanY

                fun map(position: Offset): Offset {
                    val localX = boxCenterX + (position.x - boxCenterX - panValueX) / zoomValue
                    val localY = boxCenterY + (position.y - boxCenterY - panValueY) / zoomValue
                    return Offset(
                        ((localX - imageLeft) / drawW).coerceIn(0f, 1f),
                        ((localY - imageTop) / drawH).coerceIn(0f, 1f),
                    )
                }

                fun applyTransform(gestureZoom: Float, pan: Offset) {
                    zoomValue = (zoomValue * gestureZoom).coerceIn(1f, 6f)
                    if (zoomValue <= 1.01f) {
                        zoomValue = 1f
                        panValueX = 0f
                        panValueY = 0f
                    } else {
                        val maxPanX = size.width * (zoomValue - 1f) / 2f
                        val maxPanY = size.height * (zoomValue - 1f) / 2f
                        panValueX = (panValueX + pan.x).coerceIn(-maxPanX, maxPanX)
                        panValueY = (panValueY + pan.y).coerceIn(-maxPanY, maxPanY)
                    }
                    currentOnTransform(zoomValue, panValueX, panValueY)
                }

                var stroke = MaskStroke(listOf(map(down.position)), currentBrushSize)
                var drawing = true
                var transformed = false
                onActive(stroke)
                down.consume()
                while (true) {
                    val event = awaitPointerEvent()
                    val pressedCount = event.changes.count { it.pressed }
                    if (pressedCount == 0) break
                    if (pressedCount >= 2) {
                        if (drawing) {
                            drawing = false
                            onActive(null)
                        }
                        transformed = true
                        applyTransform(event.calculateZoom(), event.calculatePan())
                        event.changes.forEach { if (it.pressed) it.consume() }
                    } else if (transformed) {
                        applyTransform(1f, event.calculatePan())
                        event.changes.forEach { if (it.pressed) it.consume() }
                    } else if (drawing) {
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        val point = map(change.position)
                        if ((point - stroke.points.last()).getDistance() > 0.002f) {
                            stroke = stroke.copy(points = stroke.points + point)
                            onActive(stroke)
                        }
                        change.consume()
                    }
                }
                if (drawing) onStroke(stroke)
                onActive(null)
            }
        },
    ) {
        val imageLeft = (size.width - drawW) / 2f
        val imageTop = (size.height - drawH) / 2f
        val imageCenter = Offset(size.width / 2f, size.height / 2f)
        val all = if (active != null) strokes + active else strokes
        withTransform({
            translate(panX, panY)
            scale(zoom, zoom, imageCenter)
        }) {
            all.forEach { stroke ->
                val strokeRadius = stroke.radius * min(drawW, drawH)
                val path = Path()
                stroke.points.forEachIndexed { index, point ->
                    val x = imageLeft + point.x * drawW
                    val y = imageTop + point.y * drawH
                    if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                if (stroke.points.size == 1) {
                    val point = stroke.points.first()
                    drawCircle(
                        color = Color(0xFFFF3B30).copy(alpha = 0.38f),
                        radius = strokeRadius,
                        center = Offset(imageLeft + point.x * drawW, imageTop + point.y * drawH),
                    )
                } else {
                    drawPath(
                        path = path,
                        color = Color(0xFFFF3B30).copy(alpha = 0.38f),
                        style = Stroke(
                            width = strokeRadius * 2f,
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round,
                        ),
                    )
                }
            }
        }
        if (showBrushPreview && active == null) {
            val previewCenter = Offset(imageCenter.x + panX, imageCenter.y + panY)
            val previewRadius = brushSize * min(drawW, drawH) * zoom
            drawCircle(
                color = Color.Black.copy(alpha = 0.55f),
                radius = previewRadius,
                center = previewCenter,
                style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round),
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.95f),
                radius = previewRadius,
                center = previewCenter,
                style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round),
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.95f),
                radius = 2.dp.toPx(),
                center = previewCenter,
            )
        }
    }
}

@Composable
private fun ModelChoiceRow(
    model: InpaintModel,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val palette = MeronaColors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (selected) palette.accent.copy(alpha = 0.14f) else palette.surfaceRaised,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(Modifier.weight(1f).padding(end = 10.dp)) {
            Text(model.name, color = palette.text, style = MeronaType.body)
            Text(model.summary, color = palette.muted, style = MeronaType.bodySmall)
        }
        Text(model.sizeLabel, color = palette.subtle, style = MeronaType.numericSmall)
    }
}

private fun bitmapFromImage(image: Image): Bitmap {
    val width = image.width().toInt()
    val height = image.height().toInt()
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    bitmap.copyPixelsFromBuffer(ByteBuffer.wrap(image.previewRgba()))
    return bitmap
}

private fun rasterizeMask(strokes: List<MaskStroke>, width: Int, height: Int): Bitmap {
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(bitmap)
    val minDim = min(width, height).toFloat()
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    val fill = Paint(paint).apply { style = Paint.Style.FILL }
    strokes.forEach { stroke ->
        paint.strokeWidth = stroke.radius * minDim * 2f
        if (stroke.points.size == 1) {
            val point = stroke.points.first()
            canvas.drawCircle(point.x * width, point.y * height, stroke.radius * minDim, fill)
        } else {
            val path = android.graphics.Path()
            stroke.points.forEachIndexed { index, point ->
                val x = point.x * width
                val y = point.y * height
                if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            canvas.drawPath(path, paint)
        }
    }
    return bitmap
}

private fun renderBitmap(image: Image, params: EditParams): Bitmap {
    val bytes = imageRender(image, params)
    val w = image.width().toInt()
    val h = image.height().toInt()
    val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    bitmap.copyPixelsFromBuffer(ByteBuffer.wrap(bytes))
    return bitmap
}

private fun renderFullRes(
    context: Context,
    photo: GalleryPhoto?,
    params: EditParams,
    cropX: Float,
    cropY: Float,
    cropW: Float,
    cropH: Float,
    angle: Float,
    quarterTurns: Int,
    flipH: Boolean = false,
    flipV: Boolean = false,
    removals: List<RemovalOp> = emptyList(),
    aiEdits: AiEdits? = null,
    regions: List<EditRegion>? = null,
    maxEdge: Int = EXPORT_MAX,
): Bitmap {
    var img = BitmapLoader.openWorkingImage(
        context = context,
        uri = photo?.uri,
        decodeMaxEdge = maxEdge,
        workingMaxDim = maxEdge.toUInt(),
    ).image
    img = RemovalStore.applyTo(img, removals)
    if (quarterTurns % 4 != 0) img = imageRotate90(img, (quarterTurns % 4).toUInt())
    if (flipH || flipV) img = imageFlip(img, flipH, flipV)
    val cropped = imageCrop(img, cropX, cropY, cropW, cropH, angle)
    val rendered = renderBitmap(cropped, params)
    val edits = aiEdits ?: photo?.name?.let { AiStore.loadEdits(context, it) } ?: AiEdits()
    val withAi = if (edits.isActive) {
        AiEffects.apply(context, photo?.name ?: "sample-photo.jpg", rendered, edits, forExport = true)
    } else {
        rendered
    }
    val local = regions ?: photo?.name?.let { RegionStore.load(context, it) } ?: emptyList()
    return if (local.any { it.visible && it.edit.isActive && it.opacity > 0.001f }) {
        RegionEffects.apply(context, photo?.name ?: "sample-photo.jpg", withAi, local)
    } else {
        withAi
    }
}
