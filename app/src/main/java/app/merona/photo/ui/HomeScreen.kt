package app.merona.photo.ui

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.merona.photo.ai.RemovalStore
import kotlin.math.hypot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.merona_core.EditSnapshot
import uniffi.merona_core.editLoadJson
import uniffi.merona_core.editSaveJson
import uniffi.merona_core.imageCrop
import uniffi.merona_core.imageFlip
import uniffi.merona_core.imageOpen
import uniffi.merona_core.imageRender
import java.io.File
import java.nio.ByteBuffer

/** Selective categories for Copy / Paste Edits (Crop & Rotate unchecked by default). */
data class CopyMask(
    val light: Boolean = true,
    val curve: Boolean = true,
    val color: Boolean = true,
    val grading: Boolean = true,
    val blur: Boolean = true,
    val effects: Boolean = true,
    val detail: Boolean = true,
    val optics: Boolean = true,
    val cropAndRotate: Boolean = false,
)

/** Process-scoped edit clipboard + selective mask. */
var copiedEdits: String? = null
var copiedMask: CopyMask = CopyMask()

/** Merge only the categories selected in [mask] from [source] onto [target]. */
private fun mergeSnapshot(target: EditSnapshot, source: EditSnapshot, mask: CopyMask): EditSnapshot {
    val tp = target.params
    val sp = source.params
    val mergedParams = tp.copy(
        exposure = if (mask.light) sp.exposure else tp.exposure,
        contrast = if (mask.light) sp.contrast else tp.contrast,
        highlights = if (mask.light) sp.highlights else tp.highlights,
        shadows = if (mask.light) sp.shadows else tp.shadows,
        whites = if (mask.light) sp.whites else tp.whites,
        blacks = if (mask.light) sp.blacks else tp.blacks,
        hdr = if (mask.light) sp.hdr else tp.hdr,
        curveX = if (mask.curve) sp.curveX else tp.curveX,
        curveY = if (mask.curve) sp.curveY else tp.curveY,
        curveRedX = if (mask.curve) sp.curveRedX else tp.curveRedX,
        curveRedY = if (mask.curve) sp.curveRedY else tp.curveRedY,
        curveGreenX = if (mask.curve) sp.curveGreenX else tp.curveGreenX,
        curveGreenY = if (mask.curve) sp.curveGreenY else tp.curveGreenY,
        curveBlueX = if (mask.curve) sp.curveBlueX else tp.curveBlueX,
        curveBlueY = if (mask.curve) sp.curveBlueY else tp.curveBlueY,
        temperature = if (mask.color) sp.temperature else tp.temperature,
        tint = if (mask.color) sp.tint else tp.tint,
        vibrance = if (mask.color) sp.vibrance else tp.vibrance,
        saturation = if (mask.color) sp.saturation else tp.saturation,
        hslHue = if (mask.color) sp.hslHue else tp.hslHue,
        hslSaturation = if (mask.color) sp.hslSaturation else tp.hslSaturation,
        hslLuminance = if (mask.color) sp.hslLuminance else tp.hslLuminance,
        grayscale = if (mask.color) sp.grayscale else tp.grayscale,
        splitShadowHue = if (mask.grading) sp.splitShadowHue else tp.splitShadowHue,
        splitShadowSaturation = if (mask.grading) sp.splitShadowSaturation else tp.splitShadowSaturation,
        splitHighlightHue = if (mask.grading) sp.splitHighlightHue else tp.splitHighlightHue,
        splitHighlightSaturation = if (mask.grading) sp.splitHighlightSaturation else tp.splitHighlightSaturation,
        gradeMidtoneHue = if (mask.grading) sp.gradeMidtoneHue else tp.gradeMidtoneHue,
        gradeMidtoneSaturation = if (mask.grading) sp.gradeMidtoneSaturation else tp.gradeMidtoneSaturation,
        gradeShadowLuminance = if (mask.grading) sp.gradeShadowLuminance else tp.gradeShadowLuminance,
        gradeMidtoneLuminance = if (mask.grading) sp.gradeMidtoneLuminance else tp.gradeMidtoneLuminance,
        gradeHighlightLuminance = if (mask.grading) sp.gradeHighlightLuminance else tp.gradeHighlightLuminance,
        blur = if (mask.blur) sp.blur else tp.blur,
        blurMode = if (mask.blur) sp.blurMode else tp.blurMode,
        blurCx = if (mask.blur) sp.blurCx else tp.blurCx,
        blurCy = if (mask.blur) sp.blurCy else tp.blurCy,
        blurInner = if (mask.blur) sp.blurInner else tp.blurInner,
        blurOuter = if (mask.blur) sp.blurOuter else tp.blurOuter,
        texture = if (mask.effects) sp.texture else tp.texture,
        clarity = if (mask.effects) sp.clarity else tp.clarity,
        dehaze = if (mask.effects) sp.dehaze else tp.dehaze,
        vignette = if (mask.effects) sp.vignette else tp.vignette,
        grain = if (mask.effects) sp.grain else tp.grain,
        grainSize = if (mask.effects) sp.grainSize else tp.grainSize,
        grainRoughness = if (mask.effects) sp.grainRoughness else tp.grainRoughness,
        glow = if (mask.effects) sp.glow else tp.glow,
        glowStyle = if (mask.effects) sp.glowStyle else tp.glowStyle,
        sharpening = if (mask.detail) sp.sharpening else tp.sharpening,
        noiseReduction = if (mask.detail) sp.noiseReduction else tp.noiseReduction,
        colorNoiseReduction = if (mask.detail) sp.colorNoiseReduction else tp.colorNoiseReduction,
        removeChromaticAberration = if (mask.optics) sp.removeChromaticAberration else tp.removeChromaticAberration,
        lensCorrection = if (mask.optics) sp.lensCorrection else tp.lensCorrection,
        calRedHue = if (mask.color) sp.calRedHue else tp.calRedHue,
        calRedSat = if (mask.color) sp.calRedSat else tp.calRedSat,
        calGreenHue = if (mask.color) sp.calGreenHue else tp.calGreenHue,
        calGreenSat = if (mask.color) sp.calGreenSat else tp.calGreenSat,
        calBlueHue = if (mask.color) sp.calBlueHue else tp.calBlueHue,
        calBlueSat = if (mask.color) sp.calBlueSat else tp.calBlueSat,
    )
    return EditSnapshot(
        presetName = source.presetName,
        params = mergedParams,
        cropX = if (mask.cropAndRotate) source.cropX else target.cropX,
        cropY = if (mask.cropAndRotate) source.cropY else target.cropY,
        cropWidth = if (mask.cropAndRotate) source.cropWidth else target.cropWidth,
        cropHeight = if (mask.cropAndRotate) source.cropHeight else target.cropHeight,
        cropAngle = if (mask.cropAndRotate) source.cropAngle else target.cropAngle,
        cropFlipH = if (mask.cropAndRotate) source.cropFlipH else target.cropFlipH,
        cropFlipV = if (mask.cropAndRotate) source.cropFlipV else target.cropFlipV,
    )
}

/** Home: library of edited & captured media with edited preview thumbnails and selective batch copy/paste. */
@Composable
fun HomeScreen(
    edited: List<GalleryPhoto>,
    thumbVersion: Int = 0,
    onOpen: (GalleryPhoto) -> Unit,
    onPicked: (List<Uri>) -> Unit,
    onDelete: (List<GalleryPhoto>) -> Unit,
    onSelectionChange: (Int) -> Unit,
    onThumbnailsChanged: () -> Unit = {},
) {
    val palette = MeronaColors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var toast by remember { mutableStateOf("") }
    var copyCandidateJson by remember { mutableStateOf<String?>(null) }
    var draftMask by remember { mutableStateOf(CopyMask()) }
    var batchExportTargets by remember { mutableStateOf<List<GalleryPhoto>?>(null) }
    var showImportMenu by remember { mutableStateOf(false) }
    val gridState = rememberLazyGridState()

    fun runBatchExport(targets: List<GalleryPhoto>, config: ExportConfig) {
        val photos = targets.filterNot { it.name.endsWith(".mp4", ignoreCase = true) }
        if (photos.isEmpty()) {
            toast = "No photos selected to export"
            return
        }
        selected = emptySet()
        scope.launch {
            toast = "Exporting ${photos.size} ${if (photos.size == 1) "photo" else "photos"}…"
            val exported = withContext(Dispatchers.Default) {
                var count = 0
                photos.forEach { photo ->
                    runCatching {
                        val snap = readSidecar(context, photo)?.let { runCatching { editLoadJson(it) }.getOrNull() }
                        exportPhotoWithConfig(
                            context = context,
                            photo = photo,
                            params = snap?.params ?: neutralParams(),
                            cropX = snap?.cropX ?: 0f,
                            cropY = snap?.cropY ?: 0f,
                            cropW = snap?.cropWidth ?: 1f,
                            cropH = snap?.cropHeight ?: 1f,
                            angle = snap?.cropAngle ?: 0f,
                            flipH = snap?.cropFlipH ?: false,
                            flipV = snap?.cropFlipV ?: false,
                            removals = RemovalStore.load(context, photo.name),
                            config = config,
                        )
                        count++
                    }
                }
                count
            }
            toast = if (exported > 0) {
                "Exported $exported ${config.format.label} to Pictures/Merona"
            } else {
                "Batch export failed"
            }
        }
    }

    BackHandler(enabled = selected.isNotEmpty()) {
        selected = emptySet()
    }

    LaunchedEffect(selected.size) { onSelectionChange(selected.size) }
    LaunchedEffect(toast) {
        if (toast.isNotEmpty()) {
            delay(2400)
            toast = ""
        }
    }

    val galleryPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(),
    ) { uris -> if (uris.isNotEmpty()) onPicked(uris) }

    val filePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris -> if (uris.isNotEmpty()) onPicked(uris) }

    fun openImportMenu() {
        showImportMenu = true
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            if (selected.isNotEmpty()) {
                ScreenHeader(
                    title = "${selected.size} Selected",
                    subtitle = "Tap or long-press & drag to select",
                    leading = {
                        GlassIconButton(
                            icon = Icons.Rounded.Close,
                            contentDescription = "Clear selection",
                        ) { selected = emptySet() }
                    },
                )
            } else {
                ScreenHeader(
                    title = "Home",
                    subtitle = when (edited.size) {
                        0 -> "Library"
                        1 -> "1 item"
                        else -> "${edited.size} items"
                    },
                    trailing = {
                        GlassIconButton(
                            icon = Icons.Rounded.Add,
                            contentDescription = "Import photos",
                        ) { openImportMenu() }
                    },
                )
            }

            if (edited.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 32.dp)
                        .padding(bottom = 96.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            modifier = Modifier
                                .size(64.dp)
                                .clip(RoundedCornerShape(20.dp))
                                .background(palette.surface),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PhotoLibrary,
                                contentDescription = null,
                                tint = palette.muted,
                                modifier = Modifier.size(28.dp),
                            )
                        }
                        Spacer(Modifier.height(16.dp))
                        Text(
                            text = "No edits yet",
                            color = palette.text,
                            style = MeronaType.sectionTitle,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Import a photo or shoot with Camera to start developing.",
                            color = palette.muted,
                            style = MeronaType.bodySmall,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(20.dp))
                        LiquidGlass(
                            corner = 24.dp,
                            shape = CircleShape,
                            tint = palette.accent.copy(alpha = if (palette.isDark) 0.22f else 0.14f),
                        ) {
                            Row(
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .clickable { openImportMenu() }
                                    .padding(horizontal = 20.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = null,
                                    tint = palette.accent,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = "Import photo",
                                    color = palette.accent,
                                    style = MeronaType.label,
                                )
                            }
                        }
                    }
                }
            } else {
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Fixed(3),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .gridDragSelect(
                            gridState = gridState,
                            keys = edited.map { it.uri.toString() },
                            selected = selected,
                            onSelectedChange = { selected = it },
                        ),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 112.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(edited, key = { it.uri.toString() }) { photo ->
                        val key = photo.uri.toString()
                        val isSelected = key in selected
                        PhotoCell(
                            photo = photo,
                            thumbVersion = thumbVersion,
                            selected = isSelected,
                            selecting = selected.isNotEmpty(),
                            onClick = {
                                if (selected.isNotEmpty()) {
                                    selected = if (isSelected) selected - key else selected + key
                                } else if (photo.name.endsWith(".mp4", ignoreCase = true)) {
                                    toast = "Saved in Movies/Merona"
                                } else {
                                    onOpen(photo)
                                }
                            },
                        )
                    }
                }
            }
        }

        if (selected.isNotEmpty()) {
            val chosen = edited.filter { it.uri.toString() in selected }
            SelectionBar(
                onOrganize = { toast = "Folders & albums coming soon" },
                onCopy = {
                    val src = chosen.firstOrNull()
                    val raw = src?.let { readSidecar(context, it) }
                    if (raw == null) {
                        toast = "No edits on selected photo yet"
                        selected = emptySet()
                    } else {
                        draftMask = CopyMask()
                        copyCandidateJson = raw
                    }
                },
                onPaste = {
                    val json = copiedEdits
                    if (json == null) {
                        toast = "Copy edits or a filter first"
                        selected = emptySet()
                    } else {
                        val targets = chosen.filterNot { it.name.endsWith(".mp4", ignoreCase = true) }
                        val activeMask = copiedMask
                        selected = emptySet()
                        scope.launch {
                            withContext(Dispatchers.Default) {
                                val srcSnap = runCatching { editLoadJson(json) }.getOrNull() ?: return@withContext
                                targets.forEach { target ->
                                    val existing = readSidecar(context, target)?.let { runCatching { editLoadJson(it) }.getOrNull() }
                                        ?: EditSnapshot("Original", neutralParams(), 0f, 0f, 1f, 1f, 0f, false, false)
                                    val merged = mergeSnapshot(existing, srcSnap, activeMask)
                                    runCatching { writeSidecar(context, target, editSaveJson(merged)) }
                                    runCatching {
                                        val bmp = BitmapLoader.decodeUri(context, target.uri, maxEdge = 480)
                                        val buf = ByteBuffer.allocate(bmp.byteCount)
                                        bmp.copyPixelsToBuffer(buf)
                                        var img = imageOpen(buf.array(), bmp.width.toUInt(), bmp.height.toUInt(), 480u)
                                        if (merged.cropFlipH || merged.cropFlipV) {
                                            img = imageFlip(img, merged.cropFlipH, merged.cropFlipV)
                                        }
                                        val geom = imageCrop(img, merged.cropX, merged.cropY, merged.cropWidth, merged.cropHeight, merged.cropAngle)
                                        val outBytes = imageRender(geom, merged.params)
                                        val outBmp = Bitmap.createBitmap(geom.width().toInt(), geom.height().toInt(), Bitmap.Config.ARGB_8888)
                                        outBmp.copyPixelsFromBuffer(ByteBuffer.wrap(outBytes))
                                        saveEditedThumbnail(context, target.name, outBmp)
                                    }
                                }
                            }
                            onThumbnailsChanged()
                            toast = "Applied to ${targets.size} ${if (targets.size == 1) "photo" else "photos"}"
                        }
                    }
                },
                onExport = { runBatchExport(chosen, ExportConfig()) },
                onExportOptions = { batchExportTargets = chosen },
                onDelete = {
                    onDelete(chosen)
                    selected = emptySet()
                },
                toast = toast,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        } else if (toast.isNotEmpty()) {
            GlassToast(
                text = toast,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 96.dp),
            )
        }
    }

    // Selective "Choose edits to copy" Liquid Glass dialog.
    copyCandidateJson?.let { rawJson ->
        LiquidGlassDialog(
            title = "Choose edits to copy",
            onDismiss = { copyCandidateJson = null },
            actions = {
                TextButton(onClick = { copyCandidateJson = null }) {
                    Text("Cancel", color = palette.muted, style = MeronaType.label)
                }
                TextButton(onClick = {
                    copiedEdits = rawJson
                    copiedMask = draftMask
                    copyCandidateJson = null
                    selected = emptySet()
                    toast = if (draftMask.cropAndRotate) "Edits & crop copied" else "Edits copied (crop excluded)"
                }) {
                    Text("Copy", color = palette.accent, style = MeronaType.label)
                }
            },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                MaskCheckRow("Light (Exposure, Tone)", draftMask.light) { draftMask = draftMask.copy(light = it) }
                MaskCheckRow("Tone Curve (RGB)", draftMask.curve) { draftMask = draftMask.copy(curve = it) }
                MaskCheckRow("Color & Color Mix", draftMask.color) { draftMask = draftMask.copy(color = it) }
                MaskCheckRow("Color Grading", draftMask.grading) { draftMask = draftMask.copy(grading = it) }
                MaskCheckRow("Blur", draftMask.blur) { draftMask = draftMask.copy(blur = it) }
                MaskCheckRow("Effects (Grain, Glow, Vignette)", draftMask.effects) { draftMask = draftMask.copy(effects = it) }
                MaskCheckRow("Detail (Sharpening, NR)", draftMask.detail) { draftMask = draftMask.copy(detail = it) }
                MaskCheckRow("Optics", draftMask.optics) { draftMask = draftMask.copy(optics = it) }
                MaskCheckRow("Crop & Rotate", draftMask.cropAndRotate) { draftMask = draftMask.copy(cropAndRotate = it) }
            }
        }
    }

    batchExportTargets?.let { targets ->
        ExportOptionsDialog(
            title = "Export ${targets.size} ${if (targets.size == 1) "photo" else "photos"}",
            confirmLabel = "Export all",
            onDismiss = { batchExportTargets = null },
            onExport = { cfg ->
                batchExportTargets = null
                runBatchExport(targets, cfg)
            },
        )
    }

    if (showImportMenu) {
        LiquidGlassDialog(
            title = "Import photos",
            onDismiss = { showImportMenu = false },
            actions = {
                TextButton(onClick = { showImportMenu = false }) {
                    Text("Cancel", color = palette.muted, style = MeronaType.label)
                }
            },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ImportSourceOption(
                    icon = Icons.Rounded.PhotoLibrary,
                    title = "Photo Gallery",
                    subtitle = "Pick one or multiple photos at once",
                    onClick = {
                        showImportMenu = false
                        galleryPicker.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                        )
                    },
                )
                ImportSourceOption(
                    icon = Icons.Rounded.FolderOpen,
                    title = "File Manager",
                    subtitle = "Browse folders, SD card, or multiple files",
                    onClick = {
                        showImportMenu = false
                        filePicker.launch(arrayOf("image/*"))
                    },
                )
            }
        }
    }
}

@Composable
private fun ImportSourceOption(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    val palette = MeronaColors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(palette.surfaceRaised.copy(alpha = if (palette.isDark) 0.55f else 0.72f))
            .border(1.dp, palette.hairline, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(palette.accent.copy(alpha = if (palette.isDark) 0.22f else 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = palette.accent, modifier = Modifier.size(20.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = palette.text, style = MeronaType.label)
            Text(subtitle, color = palette.muted, style = MeronaType.bodySmall)
        }
    }
}

/**
 * Phone-gallery style long-press + swipe range multi-select for any [LazyVerticalGrid].
 * Long-press any item to toggle it and start dragging; sweeping across items selects (or
 * deselects) the entire contiguous range and auto-scrolls smoothly near the top/bottom edge.
 */
internal fun <K : Any> Modifier.gridDragSelect(
    gridState: LazyGridState,
    keys: List<K>,
    selected: Set<K>,
    onSelectedChange: (Set<K>) -> Unit,
): Modifier = composed {
    val currentKeys by rememberUpdatedState(keys)
    val currentSelected by rememberUpdatedState(selected)
    val currentOnChange by rememberUpdatedState(onSelectedChange)
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current

    var autoScrollSpeed by remember { mutableFloatStateOf(0f) }
    var dragStartIndex by remember { mutableStateOf<Int?>(null) }
    var dragLastIndex by remember { mutableStateOf<Int?>(null) }
    var dragTargetSelect by remember { mutableStateOf(true) }
    var dragBaseSelection by remember { mutableStateOf<Set<K>>(emptySet()) }
    var lastPointerPos by remember { mutableStateOf(Offset.Zero) }

    fun findItemIndexAt(pos: Offset): Int? {
        val info = gridState.layoutInfo
        if (info.visibleItemsInfo.isEmpty()) return null
        val x = pos.x.toInt()
        val y = pos.y.toInt() + info.viewportStartOffset
        info.visibleItemsInfo.firstOrNull { item ->
            x in item.offset.x..(item.offset.x + item.size.width) &&
                y in item.offset.y..(item.offset.y + item.size.height)
        }?.let { return it.index }
        // Fall back to nearest visible cell when finger passes over a grid gap.
        val maxGapPx = with(density) { 28.dp.toPx() }
        var bestIdx: Int? = null
        var bestDist = maxGapPx
        for (item in info.visibleItemsInfo) {
            val cx = x.coerceIn(item.offset.x, item.offset.x + item.size.width)
            val cy = y.coerceIn(item.offset.y, item.offset.y + item.size.height)
            val dist = hypot((x - cx).toFloat(), (y - cy).toFloat())
            if (dist < bestDist) {
                bestDist = dist
                bestIdx = item.index
            }
        }
        return bestIdx
    }

    fun applyRangeTo(endIdx: Int) {
        val startIdx = dragStartIndex ?: return
        if (endIdx == dragLastIndex) return
        val keyList = currentKeys
        if (startIdx !in keyList.indices || endIdx !in keyList.indices) return
        dragLastIndex = endIdx
        val lo = minOf(startIdx, endIdx)
        val hi = maxOf(startIdx, endIdx)
        val rangeKeys = keyList.subList(lo, hi + 1)
        val updated = if (dragTargetSelect) {
            dragBaseSelection + rangeKeys
        } else {
            dragBaseSelection - rangeKeys.toSet()
        }
        currentOnChange(updated)
    }

    LaunchedEffect(autoScrollSpeed) {
        if (autoScrollSpeed == 0f) return@LaunchedEffect
        while (autoScrollSpeed != 0f) {
            gridState.scrollBy(autoScrollSpeed)
            findItemIndexAt(lastPointerPos)?.let { applyRangeTo(it) }
            delay(16)
        }
    }

    pointerInput(gridState) {
        val edgeZonePx = with(density) { 72.dp.toPx() }
        val maxScrollPx = with(density) { 18.dp.toPx() }
        detectDragGesturesAfterLongPress(
            onDragStart = { offset ->
                lastPointerPos = offset
                val idx = findItemIndexAt(offset) ?: return@detectDragGesturesAfterLongPress
                val keyList = currentKeys
                val key = keyList.getOrNull(idx) ?: return@detectDragGesturesAfterLongPress
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                val wasSelected = key in currentSelected
                dragStartIndex = idx
                dragLastIndex = idx
                dragTargetSelect = !wasSelected
                dragBaseSelection = currentSelected
                currentOnChange(if (wasSelected) currentSelected - key else currentSelected + key)
            },
            onDragEnd = {
                autoScrollSpeed = 0f
                dragStartIndex = null
                dragLastIndex = null
            },
            onDragCancel = {
                autoScrollSpeed = 0f
                dragStartIndex = null
                dragLastIndex = null
            },
            onDrag = { change, _ ->
                if (dragStartIndex == null) return@detectDragGesturesAfterLongPress
                change.consume()
                val pos = change.position
                lastPointerPos = pos
                val h = size.height.toFloat()
                autoScrollSpeed = when {
                    pos.y < edgeZonePx -> -maxScrollPx * ((edgeZonePx - pos.y) / edgeZonePx).coerceIn(0.15f, 1f)
                    pos.y > h - edgeZonePx -> maxScrollPx * ((pos.y - (h - edgeZonePx)) / edgeZonePx).coerceIn(0.15f, 1f)
                    else -> 0f
                }
                findItemIndexAt(pos)?.let { hitIdx ->
                    if (hitIdx != dragLastIndex) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        applyRangeTo(hitIdx)
                    }
                }
            },
        )
    }
}

@Composable
private fun MaskCheckRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val palette = MeronaColors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable { onChange(!checked) }
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = onChange,
            colors = CheckboxDefaults.colors(
                checkedColor = palette.accent,
                checkmarkColor = palette.onAccent,
                uncheckedColor = palette.muted,
            ),
        )
        Text(text = label, color = palette.text, style = MeronaType.bodySmall)
    }
}

private fun sidecarFile(context: Context, photo: GalleryPhoto) =
    File(File(context.filesDir, "edits"), "${photo.name}.json")

private fun readSidecar(context: Context, photo: GalleryPhoto): String? =
    sidecarFile(context, photo).let { if (it.exists()) it.readText() else null }

private fun writeSidecar(context: Context, photo: GalleryPhoto, json: String) {
    runCatching {
        val dir = File(context.filesDir, "edits").apply { mkdirs() }
        File(dir, "${photo.name}.json").writeText(json)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SelectionBar(
    onOrganize: () -> Unit,
    onCopy: () -> Unit,
    onPaste: () -> Unit,
    onExport: () -> Unit,
    onExportOptions: () -> Unit,
    onDelete: () -> Unit,
    toast: String,
    modifier: Modifier = Modifier,
) {
    val palette = MeronaColors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AnimatedVisibility(visible = toast.isNotEmpty(), enter = fadeIn(), exit = fadeOut()) {
            GlassToast(text = toast, modifier = Modifier.padding(bottom = 10.dp))
        }
        LiquidGlass(
            modifier = Modifier.fillMaxWidth().height(68.dp),
            corner = 34.dp,
            shape = CircleShape,
        ) {
            Row(
                modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SelAction("Organize", Icons.Rounded.FolderOpen, soon = true, onClick = onOrganize)
                SelAction("Copy", Icons.Rounded.ContentCopy, onClick = onCopy)
                SelAction("Paste", Icons.Rounded.ContentPaste, onClick = onPaste)
                SelAction("Export", Icons.Rounded.Download, onClick = onExport, onLongClick = onExportOptions)
                SelAction("Delete", Icons.Rounded.DeleteOutline, tint = palette.danger, onClick = onDelete)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SelAction(
    label: String,
    icon: ImageVector,
    tint: Color? = null,
    soon: Boolean = false,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
) {
    val palette = MeronaColors
    val color = tint ?: if (soon) palette.subtle else palette.text
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .clip(RoundedCornerShape(14.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 6.dp, vertical = 4.dp),
    ) {
        Icon(icon, contentDescription = label, tint = color, modifier = Modifier.size(20.dp))
        Text(
            text = label,
            color = if (soon) palette.subtle else (tint ?: palette.muted),
            style = MeronaType.labelSmall,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

@Composable
fun PhotoCell(
    photo: GalleryPhoto,
    thumbVersion: Int = 0,
    onClick: () -> Unit,
    selected: Boolean = false,
    selecting: Boolean = false,
) {
    val palette = MeronaColors
    val context = LocalContext.current
    var thumb by remember(photo.uri, thumbVersion) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(photo.uri, thumbVersion) { thumb = GalleryRepository.thumbnail(context, photo) }

    Box(
        modifier = Modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(12.dp))
            .background(palette.surface)
            .then(
                if (selected) Modifier.border(2.dp, palette.accent, RoundedCornerShape(12.dp))
                else Modifier
            )
            .clickable(onClick = onClick),
    ) {
        thumb?.let {
            Image(
                bitmap = it,
                contentDescription = photo.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (photo.name.endsWith(".mp4", ignoreCase = true) && !selecting) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(Color(0x99000000)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = "Video", tint = Color.White, modifier = Modifier.size(16.dp))
            }
        }
        if (selecting) {
            if (selected) {
                Box(Modifier.fillMaxSize().background(Color(0x33000000)))
            }
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(if (selected) palette.accent else Color(0x88000000))
                    .border(1.5.dp, Color.White, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (selected) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = "Selected",
                        tint = palette.onAccent,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }
    }
}

/** Consistent top screen header respecting status bar insets. */
@Composable
fun ScreenHeader(
    title: String,
    subtitle: String? = null,
    leading: @Composable (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null,
) {
    val palette = MeronaColors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(start = 20.dp, end = 16.dp, top = 16.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            leading?.invoke()
            Column {
                Text(
                    text = title,
                    color = palette.text,
                    style = MeronaType.screenTitle,
                )
                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        color = palette.muted,
                        style = MeronaType.bodySmall,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
        }
        trailing?.invoke()
    }
}
