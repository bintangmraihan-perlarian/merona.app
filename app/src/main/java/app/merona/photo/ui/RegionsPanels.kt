package app.merona.photo.ui

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.merona.photo.ai.EditRegion
import app.merona.photo.ai.LocalEdit
import app.merona.photo.ai.RegionMasks
import app.merona.photo.ai.RegionStroke
import app.merona.photo.ai.RegionStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private val SourceOptions = listOf(
    "brush" to "Brush", "linear" to "Linear", "radial" to "Radial",
    "person" to "Person", "object" to "Object", "sky" to "Sky", "foreground" to "Foreground",
    "select" to "Tap Select", "color" to "Colour", "luma" to "Luma",
)
private val LocalTabs = listOf(
    "Light" to "Light", "Curve" to "Curve", "Colour" to "Colour", "Grading" to "Grading",
    "Blur" to "Blur", "Effects" to "Effects", "Detail" to "Detail",
)
private val OverlayColors = listOf("#FF5A5F", "#5AC8FA", "#4CD964", "#FFCC00", "#BF5AF2", "#FF9F0A")

@Composable
fun RegionsWorkspacePanel(
    regions: List<EditRegion>,
    selectedId: String?,
    mode: String,
    adjustTab: String,
    analyzing: Boolean,
    matteVisible: Boolean,
    brushMode: String,
    brushSize: Float,
    personReady: Boolean,
    objectReady: Boolean,
    skyReady: Boolean,
    selectReady: Boolean,
    hasCopiedEdit: Boolean,
    onSelect: (String) -> Unit,
    onAdd: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
    onMove: (Int) -> Unit,
    onMode: (String) -> Unit,
    onAdjustTab: (String) -> Unit,
    onChange: (EditRegion) -> Unit,
    onBrushMode: (String) -> Unit,
    onBrushSize: (Float) -> Unit,
    onBrushSizeDragging: (Boolean) -> Unit,
    onMatteVisible: (Boolean) -> Unit,
    onGenerateAuto: (String) -> Unit,
    onCutout: () -> Unit,
    onOpenDepth: () -> Unit,
    onCopyEdit: () -> Unit,
    onPasteEdit: () -> Unit,
    onBack: () -> Unit,
) {
    val palette = MeronaColors
    val region = regions.firstOrNull { it.id == selectedId } ?: regions.firstOrNull()
    val selectedIndex = if (region != null) regions.indexOfFirst { it.id == region.id } else -1
    LiquidGlass(Modifier.fillMaxWidth(), corner = 22.dp, tint = Color(0xCC141418)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 372.dp)
                .padding(horizontal = 11.dp, vertical = 8.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Regions", color = palette.text, style = MeronaType.body)
                    Text(
                        when {
                            analyzing -> "Building mask..."
                            region == null -> "Create a region to start"
                            else -> "${region.name} · ${if (mode == "adjust") "local adjustments" else "mask"}"
                        },
                        color = palette.muted, style = MeronaType.labelSmall, maxLines = 2,
                    )
                }
                RAction("Done", primary = true, onClick = onBack)
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                regions.forEach { r ->
                    val active = r.id == region?.id
                    Row(
                        Modifier.clip(CircleShape)
                            .background(if (active) palette.surfaceRaised else Color.Transparent)
                            .border(1.dp, if (active) RColor(r.color) else palette.subtle.copy(alpha = 0.25f), CircleShape)
                            .clickable { onSelect(r.id) }
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(RColor(r.color)))
                        Spacer(Modifier.size(5.dp))
                        Text(r.name, color = if (active) palette.text else palette.muted, style = MeronaType.labelSmall)
                    }
                }
                RAction("+ Add", onClick = onAdd)
            }
            if (region != null) {
                Row(
                    Modifier.fillMaxWidth().padding(top = 5.dp).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    RAction("Mask", primary = mode == "mask") { onMode("mask") }
                    RAction("Adjust", primary = mode == "adjust") { onMode("adjust") }
                    RAction("Earlier", enabled = selectedIndex > 0) { onMove(-1) }
                    RAction("Later", enabled = selectedIndex in 0 until regions.lastIndex) { onMove(1) }
                    RAction("Duplicate", onClick = onDuplicate)
                    RAction("Delete", destructive = true, onClick = onDelete)
                }
                if (mode == "mask") {
                    Spacer(Modifier.height(5.dp))
                    RScrollPills(SourceOptions, region.mask.source) { src ->
                        onChange(region.copy(mask = region.mask.copy(source = src)))
                    }
                    when (region.mask.source) {
                        "person", "object", "sky", "foreground", "select" -> {
                            val ready = when (region.mask.source) {
                                "person" -> personReady
                                "object" -> objectReady
                                "select" -> selectReady
                                else -> skyReady
                            }
                            val label = when (region.mask.source) {
                                "person" -> "Run Auto Person"
                                "object" -> "Run Auto Object"
                                "foreground" -> "Build Foreground Mask"
                                "select" -> "Run Tap Select"
                                else -> "Run Sky Mask"
                            }
                            if (region.mask.source == "select") {
                                Text(
                                    "Tap the object on the photo first, then run Tap Select. Refine with the brush.",
                                    color = palette.muted, style = MeronaType.labelSmall,
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                            }
                            Row(Modifier.fillMaxWidth().padding(top = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                                RAction(
                                    label,
                                    primary = true,
                                    enabled = ready && !analyzing,
                                    onClick = { onGenerateAuto(region.mask.source) },
                                )
                                if (!ready) {
                                    Text(" Download the model pack in Manage models. Manual brush still works.", color = palette.muted, style = MeronaType.labelSmall, modifier = Modifier.padding(start = 6.dp))
                                }
                            }
                        }
                        "linear", "radial" -> Text(
                            "Drag on the photo to place the ${if (region.mask.source == "linear") "gradient" else "radial mask"}. Two fingers zoom and pan.",
                            color = palette.muted, style = MeronaType.labelSmall, modifier = Modifier.padding(top = 5.dp),
                        )
                        "color" -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(20.dp).clip(CircleShape).background(Color(region.mask.colorR, region.mask.colorG, region.mask.colorB)))
                                Text("  Tap the photo to pick a colour", color = palette.muted, style = MeronaType.labelSmall)
                            }
                            RSlider("Tolerance", region.mask.colorTolerance, 0.04f..0.8f, 0.28f, { "${(it * 100).roundToInt()}%" }) {
                                onChange(region.copy(mask = region.mask.copy(colorTolerance = it)))
                            }
                        }
                        "luma" -> {
                            RSlider("Low", region.mask.lumaLow, 0f..1f, 0f, { "${(it * 100).roundToInt()}" }) {
                                onChange(region.copy(mask = region.mask.copy(lumaLow = min(it, region.mask.lumaHigh))))
                            }
                            RSlider("High", region.mask.lumaHigh, 0f..1f, 1f, { "${(it * 100).roundToInt()}" }) {
                                onChange(region.copy(mask = region.mask.copy(lumaHigh = max(it, region.mask.lumaLow))))
                            }
                            RSlider("Softness", region.mask.lumaFeather, 0.02f..0.8f, 0.2f, { "${(it * 100).roundToInt()}%" }) {
                                onChange(region.copy(mask = region.mask.copy(lumaFeather = it)))
                            }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    RScrollPills(listOf("off" to "Off", "add" to "Brush add", "subtract" to "Brush erase"), brushMode, onBrushMode)
                    RSlider(
                        "Brush size", brushSize, 0.01f..0.25f, 0.06f,
                        { "${(it * 1000).roundToInt() / 10f}%" },
                        notifyEditor = false,
                        onDragging = onBrushSizeDragging,
                    ) { onBrushSize(it) }
                    RSlider("Mask strength", region.opacity, 0f..1f, 1f) {
                        onChange(region.copy(opacity = it))
                    }
                    RSlider("Feather", region.mask.feather, 0f..1f, 0.35f) {
                        onChange(region.copy(mask = region.mask.copy(feather = it)))
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        RSwitch("Invert", region.mask.invert) {
                            onChange(region.copy(mask = region.mask.copy(invert = it)))
                        }
                        RSwitch("Matte", matteVisible) { onMatteVisible(it) }
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("Matte colour", color = palette.muted, style = MeronaType.labelSmall)
                        Spacer(Modifier.size(6.dp))
                        OverlayColors.forEach { c ->
                            Box(
                                Modifier.padding(end = 5.dp).size(18.dp).clip(CircleShape)
                                    .background(RColor(c))
                                    .border(if (region.color == c) 2.dp else 0.dp, palette.text, CircleShape)
                                    .clickable { onChange(region.copy(color = c)) },
                            )
                        }
                    }
                    RSlider("Matte opacity", region.overlayAlpha, 0.05f..0.9f, 0.45f) {
                        onChange(region.copy(overlayAlpha = it))
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        RAction("Save cutout", primary = true, onClick = onCutout)
                        RAction("Open Depth Studio", onClick = onOpenDepth)
                        if (region.mask.strokes.isNotEmpty()) {
                            RAction("Clear brush") { onChange(region.copy(mask = region.mask.copy(strokes = emptyList()))) }
                        }
                    }
                } else {
                    Spacer(Modifier.height(5.dp))
                    RScrollPills(LocalTabs, adjustTab, onAdjustTab)
                    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        RAction("Copy adjust", onClick = onCopyEdit)
                        RAction("Paste adjust", enabled = hasCopiedEdit, onClick = onPasteEdit)
                        RAction("Reset") { onChange(region.copy(edit = LocalEdit())) }
                    }
                    LocalAdjustControls(adjustTab, region.edit) { edit -> onChange(region.copy(edit = edit)) }
                }
            } else {
                Text("Tap Add, then paint a mask. No model download is needed for manual regions.", color = palette.muted, style = MeronaType.bodySmall, modifier = Modifier.padding(top = 8.dp))
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) { RAction("Add region", primary = true, onClick = onAdd) }
            }
        }
    }
}

@Composable
private fun LocalAdjustControls(tab: String, e: LocalEdit, onChange: (LocalEdit) -> Unit) {
    when (tab) {
        "Light" -> {
            RSlider("Exposure", e.exposure, -1f..1f, 0f) { onChange(e.copy(exposure = it)) }
            RSlider("Contrast", e.contrast, -1f..1f, 0f) { onChange(e.copy(contrast = it)) }
            RSlider("Highlights", e.highlights, -1f..1f, 0f) { onChange(e.copy(highlights = it)) }
            RSlider("Shadows", e.shadows, -1f..1f, 0f) { onChange(e.copy(shadows = it)) }
            RSlider("Whites", e.whites, -1f..1f, 0f) { onChange(e.copy(whites = it)) }
            RSlider("Blacks", e.blacks, -1f..1f, 0f) { onChange(e.copy(blacks = it)) }
        }
        "Curve" -> {
            var channel by remember { mutableStateOf("white") }
            RScrollPills(listOf("white" to "RGB", "red" to "Red", "green" to "Green", "blue" to "Blue"), channel) { channel = it }
            val xs = when (channel) { "red" -> e.curveRedX; "green" -> e.curveGreenX; "blue" -> e.curveBlueX; else -> e.curveX }
            val ys = when (channel) { "red" -> e.curveRedY; "green" -> e.curveGreenY; "blue" -> e.curveBlueY; else -> e.curveY }
            ToneCurveEditor(
                channel = when (channel) { "red" -> CurveChannel.Red; "green" -> CurveChannel.Green; "blue" -> CurveChannel.Blue; else -> CurveChannel.White },
                onChannel = { channel = when (it) { CurveChannel.Red -> "red"; CurveChannel.Green -> "green"; CurveChannel.Blue -> "blue"; else -> "white" } },
                xs = xs, ys = ys,
                onChange = { nx, ny ->
                    when (channel) {
                        "red" -> onChange(e.copy(curveRedX = nx, curveRedY = ny))
                        "green" -> onChange(e.copy(curveGreenX = nx, curveGreenY = ny))
                        "blue" -> onChange(e.copy(curveBlueX = nx, curveBlueY = ny))
                        else -> onChange(e.copy(curveX = nx, curveY = ny))
                    }
                },
                onDragging = {},
            )
        }
        "Colour" -> {
            RSlider("Temperature", e.temperature, -1f..1f, 0f) { onChange(e.copy(temperature = it)) }
            RSlider("Tint", e.tint, -1f..1f, 0f) { onChange(e.copy(tint = it)) }
            RSlider("Vibrance", e.vibrance, -1f..1f, 0f) { onChange(e.copy(vibrance = it)) }
            RSlider("Saturation", e.saturation, -1f..1f, 0f) { onChange(e.copy(saturation = it)) }
            RSwitch("Black and white", e.grayscale) { onChange(e.copy(grayscale = it)) }
        }
        "Grading" -> {
            RSlider("Shadow hue", e.splitShadowHue, 0f..360f, 0f, { "${it.roundToInt()}°" }) { onChange(e.copy(splitShadowHue = it)) }
            RSlider("Shadow saturation", e.splitShadowSat, 0f..1f, 0f) { onChange(e.copy(splitShadowSat = it)) }
            RSlider("Highlight hue", e.splitHighlightHue, 0f..360f, 0f, { "${it.roundToInt()}°" }) { onChange(e.copy(splitHighlightHue = it)) }
            RSlider("Highlight saturation", e.splitHighlightSat, 0f..1f, 0f) { onChange(e.copy(splitHighlightSat = it)) }
            RSlider("Midtone hue", e.gradeMidtoneHue, 0f..360f, 0f, { "${it.roundToInt()}°" }) { onChange(e.copy(gradeMidtoneHue = it)) }
            RSlider("Midtone saturation", e.gradeMidtoneSat, 0f..1f, 0f) { onChange(e.copy(gradeMidtoneSat = it)) }
        }
        "Blur" -> {
            Text("Blur softens inside the mask. Invert the mask to blur the background.", color = MeronaColors.muted, style = MeronaType.labelSmall)
            RSlider("Blur", e.blur, 0f..1f, 0f) { onChange(e.copy(blur = it)) }
        }
        "Effects" -> {
            RSlider("Texture", e.texture, -1f..1f, 0f) { onChange(e.copy(texture = it)) }
            RSlider("Clarity", e.clarity, -1f..1f, 0f) { onChange(e.copy(clarity = it)) }
            RSlider("Dehaze", e.dehaze, -1f..1f, 0f) { onChange(e.copy(dehaze = it)) }
            RSlider("Glow", e.glow, 0f..1f, 0f) { onChange(e.copy(glow = it)) }
            RSlider("Grain", e.grain, 0f..1f, 0f) { onChange(e.copy(grain = it)) }
        }
        "Detail" -> {
            RSlider("Sharpening", e.sharpening, 0f..1f, 0f) { onChange(e.copy(sharpening = it)) }
            RSlider("Noise reduction", e.noiseReduction, 0f..1f, 0f) { onChange(e.copy(noiseReduction = it)) }
            RSlider("Colour noise", e.colorNoiseReduction, 0f..1f, 0f) { onChange(e.copy(colorNoiseReduction = it)) }
        }
    }
}

@Composable
private fun RSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    def: Float,
    display: (Float) -> String = { "%+.0f".format(it * 100) },
    notifyEditor: Boolean = true,
    onDragging: (Boolean) -> Unit = {},
    onChange: (Float) -> Unit,
) {
    val sharedDrag by rememberUpdatedState(LocalSliderDragging.current)
    RulerSlider(
        label = label, value = value, range = range, defaultValue = def,
        display = display, onChange = onChange,
        onDragging = { if (notifyEditor) sharedDrag(it); onDragging(it) },
    )
}

@Composable
private fun RAction(
    label: String,
    primary: Boolean = false,
    enabled: Boolean = true,
    destructive: Boolean = false,
    onClick: () -> Unit,
) {
    val palette = MeronaColors
    Text(
        label,
        color = when {
            !enabled -> palette.subtle
            primary -> palette.onAccent
            destructive -> Color(0xFFFF6B6B)
            else -> palette.text
        },
        style = MeronaType.label,
        maxLines = 1,
        softWrap = false,
        modifier = Modifier
            .clip(CircleShape)
            .background(if (primary) palette.accent else palette.surfaceRaised)
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 11.dp, vertical = 7.dp),
    )
}

@Composable
private fun RScrollPills(options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) {
    val palette = MeronaColors
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        options.forEach { (id, label) ->
            val active = id == selected
            Text(
                label,
                color = if (active) palette.onAccent else palette.muted,
                style = MeronaType.labelSmall,
                modifier = Modifier.clip(CircleShape).background(if (active) palette.accent else palette.surfaceRaised)
                    .clickable { onSelect(id) }.padding(horizontal = 9.dp, vertical = 5.dp),
            )
        }
    }
}

@Composable
private fun RSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = MeronaColors.text, style = MeronaType.bodySmall)
        Spacer(Modifier.size(5.dp))
        Switch(
            checked = checked, onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedThumbColor = MeronaColors.onAccent, checkedTrackColor = MeronaColors.accent),
        )
    }
}

private fun RColor(hex: String): Color = runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(Color(0xFFFF5A5F))

/** Draws the selected region matte and handles brush, gradient, colour sampling, and two-finger zoom/pan. */
@Composable
fun RegionMaskOverlay(
    region: EditRegion?,
    photoName: String,
    base: Bitmap,
    matteVisible: Boolean,
    brushMode: String,
    brushSize: Float,
    showBrushCursor: Boolean,
    maskVersion: Int,
    fittedW: Dp,
    fittedH: Dp,
    zoom: Float,
    panX: Float,
    panY: Float,
    onRegionChange: (EditRegion) -> Unit,
    onTransform: (Float, Float, Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val drawW = with(density) { fittedW.toPx() }
    val drawH = with(density) { fittedH.toPx() }
    var overlay by remember { mutableStateOf<ImageBitmap?>(null) }
    var activeStroke by remember { mutableStateOf<RegionStroke?>(null) }
    var pendingCommit by remember { mutableStateOf(false) }
    val currentRegion by rememberUpdatedState(region)
    val currentBrush by rememberUpdatedState(brushMode)
    val currentBrushSize by rememberUpdatedState(brushSize)
    val currentZoom by rememberUpdatedState(zoom)
    val currentPanX by rememberUpdatedState(panX)
    val currentPanY by rememberUpdatedState(panY)
    val currentOnChange by rememberUpdatedState(onRegionChange)
    val currentOnTransform by rememberUpdatedState(onTransform)

    LaunchedEffect(region?.id, region?.mask, region?.color, region?.overlayAlpha, region?.opacity, region?.visible, base, maskVersion) {
        val r = region
        if (r == null) { overlay = null; return@LaunchedEffect }
        val next = withContext(Dispatchers.Default) {
            val long = max(base.width, base.height)
            val mw = max(16, (base.width * min(1f, 640f / long)).roundToInt())
            val mh = max(16, (base.height * min(1f, 640f / long)).roundToInt())
            val mask = RegionMasks.build(context, photoName, r, base, mw, mh) ?: return@withContext null
            val px = IntArray(mw * mh)
            mask.getPixels(px, 0, mw, 0, 0, mw, mh)
            mask.recycle()
            val c = android.graphics.Color.parseColor(r.color)
            val cr = android.graphics.Color.red(c); val cg = android.graphics.Color.green(c); val cb = android.graphics.Color.blue(c)
            val out = IntArray(mw * mh)
            for (i in px.indices) {
                val a = (((px[i] ushr 24) and 0xff) * r.overlayAlpha * r.opacity).roundToInt().coerceIn(0, 255)
                out[i] = (a shl 24) or (cr shl 16) or (cg shl 8) or cb
            }
            Bitmap.createBitmap(out, mw, mh, Bitmap.Config.ARGB_8888).asImageBitmap()
        }
        overlay = next
        if (pendingCommit) {
            pendingCommit = false
            activeStroke = null
        }
    }

    Canvas(
        modifier = modifier.pointerInput(drawW, drawH) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val imageLeft = (size.width - drawW) / 2f
                val imageTop = (size.height - drawH) / 2f
                val boxCenterX = size.width / 2f
                val boxCenterY = size.height / 2f
                var z = currentZoom; var pX = currentPanX; var pY = currentPanY
                fun map(position: Offset): Pair<Float, Float> {
                    val lx = boxCenterX + (position.x - boxCenterX - pX) / z
                    val ly = boxCenterY + (position.y - boxCenterY - pY) / z
                    return ((lx - imageLeft) / drawW).coerceIn(0f, 1f) to ((ly - imageTop) / drawH).coerceIn(0f, 1f)
                }
                fun transform(gz: Float, pan: Offset) {
                    z = (z * gz).coerceIn(1f, 6f)
                    if (z <= 1.01f) { z = 1f; pX = 0f; pY = 0f } else {
                        val mx = size.width * (z - 1f) / 2f
                        val my = size.height * (z - 1f) / 2f
                        pX = (pX + pan.x).coerceIn(-mx, mx); pY = (pY + pan.y).coerceIn(-my, my)
                    }
                    currentOnTransform(z, pX, pY)
                }
                val r0 = currentRegion
                val mode = currentBrush
                var stroke: RegionStroke? = null
                var drawing = false
                var transformed = false
                var gradientStart: Pair<Float, Float>? = null
                var originalMask: app.merona.photo.ai.RegionMaskSpec? = null
                val downPt = map(down.position)
                if (r0 != null) {
                    when {
                        mode != "off" -> {
                            stroke = RegionStroke(listOf(downPt.first to downPt.second), currentBrushSize, mode == "add")
                            activeStroke = stroke
                            drawing = true
                        }
                        r0.mask.source == "linear" || r0.mask.source == "radial" -> {
                            originalMask = r0.mask
                            gradientStart = downPt.first to downPt.second
                            currentOnChange(r0.copy(mask = r0.mask.copy(gradX1 = downPt.first, gradY1 = downPt.second, gradX2 = downPt.first, gradY2 = downPt.second)))
                        }
                        r0.mask.source == "color" -> {
                            val bx = (downPt.first * (base.width - 1)).roundToInt().coerceIn(0, base.width - 1)
                            val by = (downPt.second * (base.height - 1)).roundToInt().coerceIn(0, base.height - 1)
                            val p = base.getPixel(bx, by)
                            currentOnChange(r0.copy(mask = r0.mask.copy(colorR = android.graphics.Color.red(p) / 255f, colorG = android.graphics.Color.green(p) / 255f, colorB = android.graphics.Color.blue(p) / 255f)))
                        }
                        r0.mask.source == "select" -> {
                            currentOnChange(r0.copy(mask = r0.mask.copy(selectX = downPt.first, selectY = downPt.second)))
                        }
                    }
                }
                down.consume()
                while (true) {
                    val event = awaitPointerEvent()
                    val pressed = event.changes.count { it.pressed }
                    if (pressed == 0) break
                    if (pressed >= 2) {
                        if (drawing) { drawing = false; stroke = null; activeStroke = null }
                        if (originalMask != null && r0 != null) {
                            currentOnChange(r0.copy(mask = originalMask!!)); originalMask = null
                        }
                        transformed = true
                        transform(event.calculateZoom(), event.calculatePan())
                        event.changes.forEach { if (it.pressed) it.consume() }
                    } else if (transformed) {
                        transform(1f, event.calculatePan())
                        event.changes.forEach { if (it.pressed) it.consume() }
                    } else {
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        val pt = map(change.position)
                        if (drawing && stroke != null) {
                            if (hypot(pt.first - stroke!!.points.last().first, pt.second - stroke!!.points.last().second) > 0.002f) {
                                stroke = stroke!!.copy(points = stroke!!.points + (pt.first to pt.second))
                                activeStroke = stroke
                            }
                        } else if (gradientStart != null && r0 != null) {
                            currentOnChange(r0.copy(mask = r0.mask.copy(gradX2 = pt.first, gradY2 = pt.second)))
                        }
                        change.consume()
                    }
                }
                val r = currentRegion
                if (drawing && stroke != null && r != null && stroke!!.points.isNotEmpty()) {
                    activeStroke = stroke
                    pendingCommit = true
                    currentOnChange(r.copy(mask = r.mask.copy(strokes = r.mask.strokes + stroke!!)))
                }
            }
        },
    ) {
        val imageLeft = (size.width - drawW) / 2f
        val imageTop = (size.height - drawH) / 2f
        val center = Offset(size.width / 2f, size.height / 2f)
        val r = region
        withTransform({ translate(panX, panY); scale(zoom, zoom, center) }) {
            if (matteVisible && overlay != null) {
                drawImage(overlay!!, dstOffset = IntOffset(imageLeft.roundToInt(), imageTop.roundToInt()), dstSize = IntSize(drawW.roundToInt(), drawH.roundToInt()))
            }
            val liveStroke = activeStroke
            if (liveStroke != null && r != null) {
                val liveColor = RColor(r.color).copy(alpha = max(0.32f, r.overlayAlpha))
                val radius = liveStroke.radius * min(drawW, drawH)
                if (liveStroke.points.size == 1) {
                    val pt = liveStroke.points.first()
                    drawCircle(liveColor, radius, Offset(imageLeft + pt.first * drawW, imageTop + pt.second * drawH))
                } else {
                    val path = Path()
                    liveStroke.points.forEachIndexed { idx, pt ->
                        val x = imageLeft + pt.first * drawW
                        val y = imageTop + pt.second * drawH
                        if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    drawPath(path, liveColor, style = Stroke(radius * 2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
            if (r != null && (r.mask.source == "linear" || r.mask.source == "radial")) {
                val x1 = imageLeft + r.mask.gradX1 * drawW; val y1 = imageTop + r.mask.gradY1 * drawH
                val x2 = imageLeft + r.mask.gradX2 * drawW; val y2 = imageTop + r.mask.gradY2 * drawH
                drawLine(Color.White, Offset(x1, y1), Offset(x2, y2), strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
                drawLine(Color.Black.copy(alpha = 0.6f), Offset(x1, y1), Offset(x2, y2), strokeWidth = 1.dp.toPx(), cap = StrokeCap.Round)
                drawCircle(Color.White, 8.dp.toPx(), Offset(x1, y1), style = Stroke(2.dp.toPx()))
                drawCircle(Color.White, 8.dp.toPx(), Offset(x2, y2), style = Stroke(2.dp.toPx()))
            }
        }
        if (showBrushCursor && brushMode != "off") {
            val rr = brushSize * min(drawW, drawH) * zoom
            val c = Offset(center.x + panX, center.y + panY)
            drawCircle(Color.Black.copy(alpha = 0.55f), rr, c, style = Stroke(4.dp.toPx()))
            drawCircle(Color.White, rr, c, style = Stroke(2.dp.toPx()))
        }
    }
}
