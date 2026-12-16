package app.merona.photo.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tonality
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.Image
import app.merona.photo.ai.AiEdits
import app.merona.photo.ai.AiEffects
import app.merona.photo.ai.AiPackCatalog
import app.merona.photo.ai.AiPackRepository
import app.merona.photo.ai.AiPackUiState
import app.merona.photo.ai.CleanDetailState
import app.merona.photo.ai.DepthStudioState
import app.merona.photo.ai.DetailState
import app.merona.photo.ai.GradeSuggestion
import app.merona.photo.ai.InpaintModel
import app.merona.photo.ai.RegionStroke
import app.merona.photo.ai.SkyState
import app.merona.photo.ai.formatBytes

/** Notifies the editor that an AI slider is being dragged so it can use a fast live preview. */
val LocalSliderDragging = staticCompositionLocalOf<(Boolean) -> Unit> { {} }

private val DepthCards = listOf(
    "none" to "None",
    "atelier" to "Atelier",
    "rim" to "Rim",
    "beam" to "Beam",
    "daybreak" to "Daybreak",
    "torch" to "Torch",
)
private val SkyPresets = listOf(
    "clear" to "Clear Day",
    "golden" to "Golden Hour",
    "dusk" to "Dusk",
    "storm" to "Storm",
    "night" to "Night",
)

@Composable
fun AiStudioHub(
    model: InpaintModel?,
    installedCount: Int,
    packState: AiPackUiState,
    onObjectRemover: () -> Unit,
    onDepthStudio: () -> Unit,
    onRegions: () -> Unit,
    onDetail: () -> Unit,
    onCleanDetail: () -> Unit,
    onGradeAssist: () -> Unit,
    onSky: () -> Unit,
    onManageModels: () -> Unit,
) {
    val palette = MeronaColors
    LiquidGlass(Modifier.fillMaxWidth(), corner = 24.dp, tint = Color(0xCC141418)) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("AI tools", color = palette.muted, style = MeronaType.labelSmall)
                Text(
                    "Manage models",
                    color = palette.accent,
                    style = MeronaType.label,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(onClick = onManageModels)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
            val portraitReady = AiPackCatalog.PORTRAIT_ID in packState.installed
            val detailReady = AiPackCatalog.DETAIL_ID in packState.installed
            val cleanReady = AiPackCatalog.LOWLIGHT_ID in packState.installed
            val skyReady = AiPackCatalog.SKY_ID in packState.installed
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.weight(1f)) {
                    HubCard(
                        "Object remover",
                        if (model == null) "Download a model" else "Brush and remove",
                        installedCount > 0,
                        Icons.Rounded.AutoAwesome,
                        onObjectRemover,
                    )
                }
                Box(Modifier.weight(1f)) {
                    HubCard(
                        "Depth Studio",
                        if (portraitReady) "Focus, light, depth" else "Portrait & Depth pack",
                        portraitReady,
                        Icons.Rounded.LightMode,
                        onDepthStudio,
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.weight(1f)) {
                    HubCard(
                        "Regions",
                        "Manual masks and cutout",
                        true,
                        Icons.Rounded.Brush,
                        onRegions,
                    )
                }
                Box(Modifier.weight(1f)) {
                    HubCard(
                        "Detail 2x",
                        if (detailReady) "Boost or 2x export" else "Detail pack",
                        detailReady,
                        Icons.Rounded.Tune,
                        onDetail,
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.weight(1f)) {
                    HubCard(
                        "Clean Detail",
                        if (cleanReady) "Low-light rescue" else "Clean Detail pack",
                        cleanReady,
                        Icons.Rounded.Tonality,
                        onCleanDetail,
                    )
                }
                Box(Modifier.weight(1f)) {
                    HubCard(
                        "Grade Assist",
                        "Suggested starting grades",
                        true,
                        Icons.Rounded.Palette,
                        onGradeAssist,
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.weight(1f)) {
                    HubCard(
                        "Sky Grade",
                        if (skyReady) "Grade and sky swap" else "Sky pack",
                        skyReady,
                        Icons.Rounded.AutoAwesome,
                        onSky,
                    )
                }
                Box(Modifier.weight(1f)) {
                    HubCard(
                        "Model packs",
                        if (packState.installed.isEmpty()) "Download on demand"
                        else "${packState.installed.size} packs ready",
                        true,
                        Icons.Rounded.Download,
                        onManageModels,
                    )
                }
            }
            Text(
                "Runs on this phone. Nothing is uploaded.",
                color = palette.subtle,
                style = MeronaType.labelSmall,
                modifier = Modifier.padding(top = 6.dp, start = 2.dp),
            )
        }
    }
}

@Composable
private fun HubCard(
    title: String,
    subtitle: String,
    ready: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
) {
    val palette = MeronaColors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(palette.surfaceRaised)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(icon, contentDescription = null, tint = if (ready) palette.accent else palette.muted, modifier = Modifier.size(17.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = palette.text, style = MeronaType.label, maxLines = 1)
            Text(
                subtitle,
                color = if (ready) palette.muted else palette.subtle,
                style = MeronaType.labelSmall,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun PanelHeader(title: String, status: String, onBack: () -> Unit) {
    val palette = MeronaColors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = palette.text, style = MeronaType.body)
            if (status.isNotEmpty()) {
                Text(status, color = palette.muted, style = MeronaType.labelSmall, maxLines = 2)
            }
        }
        Text(
            "Done",
            color = palette.accent,
            style = MeronaType.label,
            modifier = Modifier
                .clip(CircleShape)
                .clickable(onClick = onBack)
                .padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun PillRow(
    options: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit,
) {
    val palette = MeronaColors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        options.forEach { (id, label) ->
            val active = id == selected
            Text(
                label,
                color = if (active) palette.onAccent else palette.muted,
                style = MeronaType.label,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (active) palette.accent else palette.surfaceRaised)
                    .clickable { onSelect(id) }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun ToggleLine(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val palette = MeronaColors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = palette.text, style = MeronaType.bodySmall)
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = palette.onAccent,
                checkedTrackColor = palette.accent,
            ),
        )
    }
}

@Composable
private fun AiSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    defaultValue: Float,
    display: (Float) -> String = { "${(it * 100).toInt()}%" },
    onChange: (Float) -> Unit,
) {
    val onDrag by rememberUpdatedState(LocalSliderDragging.current)
    RulerSlider(
        label = label,
        value = value,
        range = range,
        defaultValue = defaultValue,
        display = display,
        onChange = onChange,
        onDragging = { onDrag(it) },
    )
}

@Composable
private fun ActionText(
    label: String,
    primary: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val palette = MeronaColors
    Text(
        label,
        color = if (!enabled) palette.subtle else if (primary) palette.onAccent else palette.text,
        style = MeronaType.label,
        modifier = Modifier
            .clip(CircleShape)
            .background(if (primary) palette.accent else palette.surfaceRaised)
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 11.dp, vertical = 7.dp),
    )
}

@Composable
fun DepthStudioPanel(
    state: DepthStudioState,
    mapsReady: Boolean,
    analyzing: Boolean,
    depthMapVisible: Boolean,
    matteVisible: Boolean,
    brushMode: String,
    brushSize: Float,
    strokeCount: Int,
    packInstalled: Boolean,
    onChange: (DepthStudioState) -> Unit,
    onAnalyze: () -> Unit,
    onDepthMapVisible: (Boolean) -> Unit,
    onMatteVisible: (Boolean) -> Unit,
    onBrushMode: (String) -> Unit,
    onBrushSize: (Float) -> Unit,
    onClearStrokes: () -> Unit,
    onSaveDepthMap: () -> Unit,
    onManageModels: () -> Unit,
    onBack: () -> Unit,
) {
    val palette = MeronaColors
    var tab by remember { mutableIntStateOf(0) }
    LiquidGlass(Modifier.fillMaxWidth(), corner = 22.dp, tint = Color(0xCC141418)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 345.dp)
                .padding(horizontal = 12.dp, vertical = 9.dp),
        ) {
            PanelHeader(
                "Depth Studio",
                when {
                    !packInstalled -> "Download the Portrait & Depth pack"
                    analyzing -> "Analyzing subject and depth..."
                    !mapsReady -> "Tap Analyze to build maps"
                    else -> "Subject and depth maps ready"
                },
                onBack,
            )
            if (!packInstalled) {
                Text(
                    "Depth Studio needs the Portrait & Depth model pack. It is downloaded on demand.",
                    color = palette.muted,
                    style = MeronaType.bodySmall,
                    modifier = Modifier.padding(top = 6.dp),
                )
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
                    ActionText("Manage models", primary = true, onClick = onManageModels)
                }
                return@Column
            }
            Spacer(Modifier.height(6.dp))
            PillRow(
                listOf("0" to "Focus", "1" to "Light", "2" to "Depth"),
                tab.toString(),
            ) { tab = it.toInt() }
            Spacer(Modifier.height(4.dp))
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
            ) {
                when (tab) {
                    0 -> {
                        ToggleLine("Drift depth blur", state.focusEnabled) {
                            onChange(state.copy(focusEnabled = it, enabled = true))
                        }
                        AiSlider("Amount", state.focusAmount, 0f..1f, 0.65f) {
                            onChange(state.copy(focusEnabled = true, enabled = true, focusAmount = it))
                        }
                        AiSlider("Blur", state.blur, 0.05f..1f, 0.55f) {
                            onChange(state.copy(focusEnabled = true, enabled = true, blur = it))
                        }
                        AiSlider("Depth of field", state.depthOfField, 0.02f..0.9f, 0.35f) {
                            onChange(state.copy(focusEnabled = true, enabled = true, depthOfField = it))
                        }
                        AiSlider("Bokeh glow", state.bokehGlow, 0f..1f, 0.35f) {
                            onChange(state.copy(focusEnabled = true, enabled = true, bokehGlow = it))
                        }
                        AiSlider("Focus plane (far to near)", state.focusDepth, 0f..1f, 0.65f) {
                            onChange(state.copy(focusEnabled = true, enabled = true, focusDepth = it))
                        }
                        AiSlider("Background blur (subject protected)", state.backgroundBlur, 0f..1f, 0f) {
                            onChange(state.copy(backgroundBlur = it))
                        }
                        ToggleLine("Keep everyone sharp", state.keepEveryoneSharp) {
                            onChange(state.copy(keepEveryoneSharp = it))
                        }
                    }
                    1 -> {
                        PillRow(DepthCards, state.lightCard) {
                            onChange(state.copy(lightCard = it, enabled = true))
                        }
                        if (state.lightCard != "none" || state.graphite) {
                            AiSlider("Light amount", state.lightAmount, 0f..1f, 0.7f) {
                                onChange(state.copy(lightCard = if (state.lightCard == "none") "atelier" else state.lightCard, enabled = true, lightAmount = it))
                            }
                            AiSlider("Light X", state.lightX, 0.05f..0.95f, 0.35f) {
                                onChange(state.copy(enabled = true, lightX = it))
                            }
                            AiSlider("Light Y", state.lightY, 0.05f..0.95f, 0.3f) {
                                onChange(state.copy(enabled = true, lightY = it))
                            }
                            AiSlider("Power", state.lightPower, 0f..1f, 0.55f) {
                                onChange(state.copy(enabled = true, lightPower = it))
                            }
                            AiSlider("Softness", state.lightSoftness, 0f..1f, 0.5f) {
                                onChange(state.copy(enabled = true, lightSoftness = it))
                            }
                            AiSlider("Warmth", state.lightWarmth, -1f..1f, 0f, { "%+.0f".format(it * 100) }) {
                                onChange(state.copy(enabled = true, lightWarmth = it))
                            }
                            AiSlider("Background light", state.backgroundLight, -1f..1f, -0.15f, { "%+.0f".format(it * 100) }) {
                                onChange(state.copy(enabled = true, backgroundLight = it))
                            }
                            AiSlider("Background warmth", state.backgroundTint, -1f..1f, 0f, { "%+.0f".format(it * 100) }) {
                                onChange(state.copy(enabled = true, backgroundTint = it))
                            }
                            when (state.lightCard) {
                                "atelier" -> AiSlider("Fill", state.fill, 0f..1f, 0.35f) {
                                    onChange(state.copy(fill = it))
                                }
                                "rim" -> AiSlider("Rim width", state.rimWidth, 0f..1f, 0.4f) {
                                    onChange(state.copy(rimWidth = it))
                                }
                                "beam", "torch" -> {
                                    AiSlider("Spot size", state.spotSize, 0.1f..1f, 0.55f) {
                                        onChange(state.copy(spotSize = it))
                                    }
                                    AiSlider("Falloff", state.falloff, 0f..1f, 0.5f) {
                                        onChange(state.copy(falloff = it))
                                    }
                                }
                                "daybreak" -> {
                                    AiSlider("Brightness", state.dayBrightness, 0f..1f, 0.55f) {
                                        onChange(state.copy(dayBrightness = it))
                                    }
                                    AiSlider("Air", state.dayAir, 0f..1f, 0.5f) {
                                        onChange(state.copy(dayAir = it))
                                    }
                                }
                            }
                        }
                        ToggleLine("Graphite monochrome finish", state.graphite) {
                            onChange(state.copy(graphite = it, enabled = true))
                        }
                    }
                    else -> {
                        Text(
                            if (mapsReady) "Tap the photo to set focus, or refine the subject with the brush."
                            else "Run Analyze to generate the subject matte and depth map.",
                            color = palette.muted,
                            style = MeronaType.bodySmall,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            ActionText(if (analysisNeeded(mapsReady)) "Analyze" else "Refresh maps", primary = !mapsReady, enabled = !analyzing, onClick = onAnalyze)
                            ActionText("Save depth PNG", enabled = mapsReady, onClick = onSaveDepthMap)
                        }
                        Spacer(Modifier.height(4.dp))
                        ToggleLine("Show depth map", depthMapVisible) {
                            onDepthMapVisible(it)
                            if (it) onMatteVisible(false)
                        }
                        ToggleLine("Show matte", matteVisible) {
                            onMatteVisible(it)
                            if (it) onDepthMapVisible(false)
                        }
                        Spacer(Modifier.height(4.dp))
                        Text("Refine subject", color = palette.text, style = MeronaType.bodySmall)
                        PillRow(
                            listOf("off" to "Off", "add" to "Add", "subtract" to "Subtract"),
                            brushMode,
                            onBrushMode,
                        )
                        AiSlider("Brush size", brushSize, 0.01f..0.25f, 0.06f, display = { "${(it * 100).toInt()}%" }) {
                            onBrushSize(it)
                        }
                        if (strokeCount > 0) {
                            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.End) {
                                ActionText("Clear refine strokes", onClick = onClearStrokes)
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun analysisNeeded(mapsReady: Boolean): Boolean = !mapsReady

@Composable
fun RegionsPanel(
    edits: AiEdits,
    packInstalled: Boolean,
    analyzing: Boolean,
    matteVisible: Boolean,
    brushMode: String,
    onChange: (AiEdits) -> Unit,
    onGenerate: (Boolean) -> Unit,
    onMatteVisible: (Boolean) -> Unit,
    onBrushMode: (String) -> Unit,
    onCutout: () -> Unit,
    onSendDepthStudio: () -> Unit,
    onManageModels: () -> Unit,
    onBack: () -> Unit,
) {
    val palette = MeronaColors
    LiquidGlass(Modifier.fillMaxWidth(), corner = 22.dp, tint = Color(0xCC141418)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 330.dp)
                .padding(horizontal = 12.dp, vertical = 9.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            PanelHeader(
                "Regions",
                when {
                    !packInstalled -> "Download the Portrait & Depth pack"
                    analyzing -> "Finding the subject..."
                    else -> "Mask model: ${if (edits.matteModel == "object") "U2Netp object" else "MODNet portrait"}"
                },
                onBack,
            )
            if (!packInstalled) {
                Text(
                    "Regions needs the Portrait & Depth model pack. Download it once and run offline.",
                    color = palette.muted,
                    style = MeronaType.bodySmall,
                    modifier = Modifier.padding(top = 6.dp),
                )
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
                    ActionText("Manage models", primary = true, onClick = onManageModels)
                }
                return@Column
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ActionText("Auto Person", primary = edits.matteModel != "object", enabled = !analyzing) {
                    onChange(edits.copy(matteModel = "portrait", matteStrokes = emptyList()))
                    onGenerate(false)
                }
                ActionText("Auto Object", primary = edits.matteModel == "object", enabled = !analyzing) {
                    onChange(edits.copy(matteModel = "object", matteStrokes = emptyList()))
                    onGenerate(true)
                }
            }
            Spacer(Modifier.height(4.dp))
            ToggleLine("Show matte", matteVisible) { onMatteVisible(it) }
            Text("Refine mask", color = palette.text, style = MeronaType.bodySmall)
            PillRow(
                listOf("off" to "Off", "add" to "Add", "subtract" to "Subtract"),
                brushMode,
                onBrushMode,
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ActionText("Save cutout PNG", primary = true, onClick = onCutout)
                ActionText("Open Depth Studio", onClick = onSendDepthStudio)
                if (edits.matteStrokes.isNotEmpty()) {
                    ActionText("Clear refine", onClick = { onChange(edits.copy(matteStrokes = emptyList())) })
                }
            }
            Text(
                "Portrait matte handles hair and shoulders. Object mask is a light single-object fallback; refine with the brush.",
                color = palette.muted,
                style = MeronaType.labelSmall,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

@Composable
fun DetailPanel(
    state: DetailState,
    packInstalled: Boolean,
    baseWidth: Int,
    baseHeight: Int,
    onChange: (DetailState) -> Unit,
    onManageModels: () -> Unit,
    onBack: () -> Unit,
) {
    val palette = MeronaColors
    val pixels = baseWidth.toLong() * baseHeight.toLong()
    LiquidGlass(Modifier.fillMaxWidth(), corner = 22.dp, tint = Color(0xCC141418)) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
            PanelHeader(
                "Detail 2x",
                when {
                    !packInstalled -> "Download the Detail 2x pack"
                    state.enabled -> "Non-destructive · export uses AI detail"
                    else -> "Turn on to enhance detail"
                },
                onBack,
            )
            if (!packInstalled) {
                Text(
                    "Detail 2x uses Real-ESRGAN General x4v3. About 14.6 MB total for three texture levels.",
                    color = palette.muted,
                    style = MeronaType.bodySmall,
                    modifier = Modifier.padding(top = 6.dp),
                )
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
                    ActionText("Manage models", primary = true, onClick = onManageModels)
                }
                return@Column
            }
            Spacer(Modifier.height(6.dp))
            ToggleLine("Enable Detail", state.enabled) {
                onChange(state.copy(enabled = it))
            }
            if (state.enabled) {
                Text("Mode", color = palette.muted, style = MeronaType.labelSmall)
                PillRow(
                    listOf("boost" to "Detail Boost (same size)", "x2" to "Detail 2x (double size)"),
                    state.mode,
                ) { onChange(state.copy(mode = it)) }
                Spacer(Modifier.height(4.dp))
                Text("Texture", color = palette.muted, style = MeronaType.labelSmall)
                PillRow(
                    listOf("balanced" to "Balanced", "texture" to "Keep texture", "clean" to "Strong cleanup"),
                    state.variant,
                ) { onChange(state.copy(variant = it)) }
                val outW = if (state.mode == "x2") baseWidth * 2 else baseWidth
                val outH = if (state.mode == "x2") baseHeight * 2 else baseHeight
                Text(
                    "Preview runs the AI pass before export: $baseWidth×$baseHeight -> $outW×$outH. " +
                        "Full export can reach ${AiEffects.MAX_DETAIL_OUTPUT_PIXELS / 1_000_000} MP output.",
                    color = palette.muted,
                    style = MeronaType.bodySmall,
                    modifier = Modifier.padding(top = 6.dp),
                )
                if (pixels > 12_000_000 && state.mode == "x2") {
                    Text(
                        "Very large 2x exports may exceed available memory. Crop first if export runs out of memory.",
                        color = palette.danger,
                        style = MeronaType.bodySmall,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                } else {
                    Text(
                        "Runs in the background on export with progress. Larger photos take longer.",
                        color = palette.subtle,
                        style = MeronaType.labelSmall,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun CleanDetailPanel(
    state: CleanDetailState,
    packInstalled: Boolean,
    analysis: String,
    darkEnough: Boolean,
    onChange: (CleanDetailState) -> Unit,
    onManageModels: () -> Unit,
    onBack: () -> Unit,
) {
    val palette = MeronaColors
    LiquidGlass(Modifier.fillMaxWidth(), corner = 22.dp, tint = Color(0xCC141418)) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
            PanelHeader(
                "Clean Detail",
                when {
                    !packInstalled -> "Download the Clean Detail pack"
                    state.enabled -> "Lifting low-light exposure and colour"
                    darkEnough -> "Auto gate suggests low-light rescue"
                    else -> "Photo is already bright"
                },
                onBack,
            )
            if (!packInstalled) {
                Text(
                    "Clean Detail uses a low-light model, gated for dark photos and blended over " +
                        "the original texture. Also available in Camera as a capture-time step.",
                    color = palette.muted,
                    style = MeronaType.bodySmall,
                    modifier = Modifier.padding(top = 6.dp),
                )
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
                    ActionText("Manage models", primary = true, onClick = onManageModels)
                }
                return@Column
            }
            Spacer(Modifier.height(4.dp))
            Text(analysis, color = palette.muted, style = MeronaType.bodySmall)
            if (!darkEnough) {
                Text(
                    "Clean Detail is conservative on well-exposed photos. You can still turn it on manually.",
                    color = palette.subtle,
                    style = MeronaType.labelSmall,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            ToggleLine("Enable Clean Detail", state.enabled) {
                onChange(state.copy(enabled = it))
            }
            if (state.enabled) {
                AiSlider("Strength", state.strength, 0.1f..1f, 0.6f) {
                    onChange(state.copy(strength = it))
                }
                Text(
                    "Highlight protection is on. The original stays intact in the sidecar and export " +
                        "re-renders at full resolution.",
                    color = palette.subtle,
                    style = MeronaType.labelSmall,
                )
            }
        }
    }
}

@Composable
fun GradeAssistPanel(
    suggestions: List<GradeSuggestion>,
    thumbs: List<ImageBitmap?>,
    selectedIndex: Int,
    amount: Float,
    onSelect: (Int, Float) -> Unit,
    onAmount: (Float) -> Unit,
    onApply: () -> Unit,
    onCancel: () -> Unit,
    onBack: () -> Unit,
) {
    val palette = MeronaColors
    LiquidGlass(Modifier.fillMaxWidth(), corner = 22.dp, tint = Color(0xCC141418)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 345.dp)
                .padding(horizontal = 12.dp, vertical = 9.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            PanelHeader("Grade Assist", "Pick a direction, adjust amount, then apply", onBack)
            if (suggestions.isEmpty()) {
                Text("Analyzing the photo...", color = palette.muted, style = MeronaType.bodySmall, modifier = Modifier.padding(top = 8.dp))
                return@Column
            }
            suggestions.forEachIndexed { index, suggestion ->
                val active = index == selectedIndex
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (active) palette.accent.copy(alpha = 0.16f) else palette.surfaceRaised)
                        .border(1.dp, if (active) palette.accent.copy(alpha = 0.4f) else Color.Transparent, RoundedCornerShape(14.dp))
                        .clickable { onSelect(index, amount) }
                        .padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val thumb = thumbs.getOrNull(index)
                    if (thumb != null) {
                        Image(
                            bitmap = thumb,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(46.dp).clip(RoundedCornerShape(9.dp)),
                        )
                    }
                    Column(Modifier.weight(1f)) {
                        Text(suggestion.name, color = palette.text, style = MeronaType.label)
                        Text(suggestion.reason, color = palette.muted, style = MeronaType.labelSmall)
                    }
                    if (active) {
                        Icon(Icons.Rounded.Check, contentDescription = null, tint = palette.accent, modifier = Modifier.size(18.dp))
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            AiSlider("Amount", amount, 0f..1f, 1f) { onAmount(it) }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            ) {
                ActionText("Cancel", onClick = onCancel)
                ActionText("Apply grade", primary = true, onClick = onApply)
            }
        }
    }
}

@Composable
fun SkyPanel(
    state: SkyState,
    packInstalled: Boolean,
    skyPlatesReady: Boolean,
    analyzing: Boolean,
    skyFound: Boolean,
    onChange: (SkyState) -> Unit,
    onAnalyze: () -> Unit,
    onManageModels: () -> Unit,
    onBack: () -> Unit,
) {
    val palette = MeronaColors
    var tab by remember { mutableIntStateOf(0) }
    LiquidGlass(Modifier.fillMaxWidth(), corner = 22.dp, tint = Color(0xCC141418)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 345.dp)
                .padding(horizontal = 12.dp, vertical = 9.dp),
        ) {
            PanelHeader(
                "Sky Grade",
                when {
                    !packInstalled -> "Download the Sky Grade pack"
                    analyzing -> "Finding the sky..."
                    !skyFound -> "No clear sky found"
                    else -> "Sky mask ready · grade or swap"
                },
                onBack,
            )
            if (!packInstalled) {
                Text(
                    "Sky Grade uses SkyWater SegFormer B2 to separate sky from buildings, trees, water, and people.",
                    color = palette.muted,
                    style = MeronaType.bodySmall,
                    modifier = Modifier.padding(top = 6.dp),
                )
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
                    ActionText("Manage models", primary = true, onClick = onManageModels)
                }
                return@Column
            }
            if (!skyFound && !analyzing) {
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ActionText("Analyze sky", primary = true, onClick = onAnalyze)
                    Text("Try a photo with visible sky.", color = palette.muted, style = MeronaType.labelSmall)
                }
                return@Column
            }
            Spacer(Modifier.height(5.dp))
            PillRow(listOf("0" to "Grade", "1" to "Sky Swap"), tab.toString()) { tab = it.toInt() }
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
            ) {
                if (tab == 0) {
                    ToggleLine("Enable Sky Grade", state.gradeEnabled) {
                        onChange(state.copy(gradeEnabled = it))
                    }
                    if (state.gradeEnabled) {
                        AiSlider("Exposure", state.exposure, -1f..1f, 0.05f, { "%+.0f".format(it * 100) }) {
                            onChange(state.copy(exposure = it))
                        }
                        AiSlider("Highlights", state.highlights, -1f..1f, -0.2f, { "%+.0f".format(it * 100) }) {
                            onChange(state.copy(highlights = it))
                        }
                        AiSlider("Dehaze", state.dehaze, 0f..1f, 0.15f) { onChange(state.copy(dehaze = it)) }
                        AiSlider("Clarity", state.clarity, 0f..1f, 0.1f) { onChange(state.copy(clarity = it)) }
                        AiSlider("Contrast", state.contrast, -1f..1f, 0.05f, { "%+.0f".format(it * 100) }) {
                            onChange(state.copy(contrast = it))
                        }
                        AiSlider("Saturation", state.saturation, -1f..1f, 0.12f, { "%+.0f".format(it * 100) }) {
                            onChange(state.copy(saturation = it))
                        }
                        AiSlider("Temperature", state.temperature, -1f..1f, 0f, { "%+.0f".format(it * 100) }) {
                            onChange(state.copy(temperature = it))
                        }
                    }
                } else {
                    if (!skyPlatesReady) {
                        Text("Sky Swap uses the photographic Merona Skies pack. Download it once in Settings.", color = palette.muted, style = MeronaType.bodySmall)
                        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.End) {
                            ActionText("Download Merona Skies", primary = true, onClick = onManageModels)
                        }
                    } else {
                    ToggleLine("Enable Sky Swap", state.swapEnabled) {
                        onChange(state.copy(swapEnabled = it))
                    }
                    if (state.swapEnabled) {
                        Text("Merona Skies (CC0 photographic HDR skies)", color = palette.muted, style = MeronaType.labelSmall)
                        PillRow(SkyPresets, state.skyPreset) { onChange(state.copy(skyPreset = it)) }
                        AiSlider("Scale", state.skyScale, 0.5f..2f, 1f, { "%.2fx".format(it) }) {
                            onChange(state.copy(skyScale = it))
                        }
                        AiSlider("Position X", state.skyX, -0.5f..0.5f, 0f, { "%+.2f".format(it) }) {
                            onChange(state.copy(skyX = it))
                        }
                        AiSlider("Position Y", state.skyY, -0.5f..0.5f, 0f, { "%+.2f".format(it) }) {
                            onChange(state.copy(skyY = it))
                        }
                        AiSlider("Rotation", state.skyRotation, -45f..45f, 0f, { "%.0f°".format(it) }) {
                            onChange(state.copy(skyRotation = it))
                        }
                        AiSlider("Blend", state.skyBlend, 0.1f..1f, 0.85f) { onChange(state.copy(skyBlend = it)) }
                        ToggleLine("Match scene light", state.matchLight) { onChange(state.copy(matchLight = it)) }
                        ToggleLine("Match scene to sky", state.relightEnabled) { onChange(state.copy(relightEnabled = it)) }
                        if (state.relightEnabled) {
                            AiSlider("Scene match strength", state.relightStrength, 0f..1f, 0.7f) {
                                onChange(state.copy(relightStrength = it))
                            }
                            AiSlider("Foreground exposure", state.relightExposure, -1f..1f, 0f, { "%+.0f".format(it * 100) }) {
                                onChange(state.copy(relightExposure = it))
                            }
                            AiSlider("Ambient warmth", state.relightWarmth, -1f..1f, 0f, { "%+.0f".format(it * 100) }) {
                                onChange(state.copy(relightWarmth = it))
                            }
                            AiSlider("Light X", state.relightLightX, 0f..1f, 0.72f) {
                                onChange(state.copy(relightLightX = it))
                            }
                            AiSlider("Light Y", state.relightLightY, 0f..1f, 0.22f) {
                                onChange(state.copy(relightLightY = it))
                            }
                            AiSlider("Haze", state.relightHaze, 0f..1f, 0.3f) {
                                onChange(state.copy(relightHaze = it))
                            }
                            AiSlider("Edge light wrap", state.relightEdgeWrap, 0f..1f, 0.35f) {
                                onChange(state.copy(relightEdgeWrap = it))
                            }
                            ToggleLine("Protect skin tones", state.protectSkin) {
                                onChange(state.copy(protectSkin = it))
                            }
                        }
                    }
                    }
                    Text(
                        "Sky Swap blends a Merona sky behind the detected mask. Complex reflections " +
                            "and fine branches may need mask refinement.",
                        color = palette.subtle,
                        style = MeronaType.labelSmall,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                if (!skyFound) {
                    Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ActionText("Analyze sky", enabled = !analyzing, onClick = onAnalyze)
                    }
                }
            }
        }
    }
}

/** Compact brush overlay for refining Regions/Depth masks. One finger paints; two fingers pan the image. */
@Composable
fun DepthFocusOverlay(
    focusX: Float,
    focusY: Float,
    fittedW: Dp,
    fittedH: Dp,
    onTap: (Float, Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val drawW = with(density) { fittedW.toPx() }
    val drawH = with(density) { fittedH.toPx() }
    val currentOnTap by androidx.compose.runtime.rememberUpdatedState(onTap)
    Canvas(
        modifier = modifier.pointerInput(Unit) {
            detectTapGestures { pos ->
                val left = (size.width - drawW) / 2f
                val top = (size.height - drawH) / 2f
                val nx = ((pos.x - left) / drawW).coerceIn(0f, 1f)
                val ny = ((pos.y - top) / drawH).coerceIn(0f, 1f)
                currentOnTap(nx, ny)
            }
        },
    ) {
        val left = (size.width - drawW) / 2f
        val top = (size.height - drawH) / 2f
        val cx = left + focusX.coerceIn(0f, 1f) * drawW
        val cy = top + focusY.coerceIn(0f, 1f) * drawH
        drawCircle(Color.Black.copy(alpha = 0.55f), 16.dp.toPx(), Offset(cx, cy), style = Stroke(4.dp.toPx()))
        drawCircle(Color.White.copy(alpha = 0.95f), 16.dp.toPx(), Offset(cx, cy), style = Stroke(2.dp.toPx()))
        drawCircle(Color.White.copy(alpha = 0.95f), 2.5.dp.toPx(), Offset(cx, cy))
    }
}

@Composable
fun AiBrushOverlay(
    strokes: List<RegionStroke>,
    active: RegionStroke?,
    brushSize: Float,
    fittedW: Dp,
    fittedH: Dp,
    addStroke: Boolean = true,
    onActive: (RegionStroke?) -> Unit,
    onStroke: (RegionStroke) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val drawW = with(density) { fittedW.toPx() }
    val drawH = with(density) { fittedH.toPx() }
    val currentBrush by androidx.compose.runtime.rememberUpdatedState(brushSize)
    val currentAdd by androidx.compose.runtime.rememberUpdatedState(addStroke)
    Canvas(
        modifier = modifier.pointerInput(drawW, drawH) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val left = (size.width - drawW) / 2f
                val top = (size.height - drawH) / 2f
                fun map(pos: Offset): Pair<Float, Float> = Pair(
                    ((pos.x - left) / drawW).coerceIn(0f, 1f),
                    ((pos.y - top) / drawH).coerceIn(0f, 1f),
                )
                var stroke = RegionStroke(listOf(map(down.position)), currentBrush, currentAdd)
                var drawing = true
                onActive(stroke)
                down.consume()
                while (true) {
                    val event = awaitPointerEvent()
                    val pressed = event.changes.count { it.pressed }
                    if (pressed == 0) break
                    if (pressed >= 2) {
                        if (drawing) {
                            drawing = false
                            onActive(null)
                        }
                        event.changes.forEach { if (it.pressed) it.consume() }
                    } else if (drawing) {
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        val pt = map(change.position)
                        if ((pt.first - stroke.points.last().first).let { abs(it) } > 0.001f ||
                            (pt.second - stroke.points.last().second).let { abs(it) } > 0.001f
                        ) {
                            stroke = stroke.copy(points = stroke.points + pt)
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
        val left = (size.width - drawW) / 2f
        val top = (size.height - drawH) / 2f
        val minDim = minOf(drawW, drawH)
        val all = if (active != null) strokes + active else strokes
        all.forEach { stroke ->
            val path = Path()
            stroke.points.forEachIndexed { i, pt ->
                val x = left + pt.first * drawW
                val y = top + pt.second * drawH
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            val color = if (stroke.add) Color(0xFF3CE07A).copy(alpha = 0.28f) else Color(0xFFFF3B30).copy(alpha = 0.28f)
            if (stroke.points.size == 1) {
                val pt = stroke.points.first()
                drawCircle(color, stroke.radius * minDim, Offset(left + pt.first * drawW, top + pt.second * drawH))
            } else {
                drawPath(
                    path,
                    color,
                    style = Stroke(stroke.radius * minDim * 2f, cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
            }
        }
    }
}

private fun abs(v: Float): Float = if (v < 0) -v else v
