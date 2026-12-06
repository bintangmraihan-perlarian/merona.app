package app.merona.photo.ui

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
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
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.merona_core.EditSnapshot
import uniffi.merona_core.PresetSummary
import uniffi.merona_core.editLoadJson
import uniffi.merona_core.editSaveJson
import uniffi.merona_core.imageOpen
import uniffi.merona_core.imageRender
import uniffi.merona_core.presetExportSnapshotXmp
import uniffi.merona_core.presetImport
import java.io.File
import java.nio.ByteBuffer

private enum class FilterTab(val label: String) { All("All"), Presets("Presets"), Imported("Imported") }
private val QUICK_TAGS = listOf("FILM", "B&W", "PORTRAIT", "CINEMA", "VINTAGE", "CUSTOM")

/** Custom user metadata (display name & tag) for imported presets. */
data class PresetMeta(val displayName: String, val tag: String)

object PresetStore {
    private fun dir(context: Context): File =
        File(context.filesDir, "presets").apply { mkdirs() }

    private fun metaPrefs(context: Context) =
        context.getSharedPreferences("merona_preset_meta", Context.MODE_PRIVATE)

    fun save(context: Context, fileName: String, bytes: ByteArray, meta: PresetMeta? = null): File {
        val safe = fileName.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val file = File(dir(context), safe)
        file.writeBytes(bytes)
        if (meta != null) setMeta(context, safe, meta)
        return file
    }

    fun setMeta(context: Context, fileName: String, meta: PresetMeta) {
        metaPrefs(context).edit()
            .putString("name:$fileName", meta.displayName.trim())
            .putString("tag:$fileName", meta.tag.trim().uppercase())
            .apply()
    }

    fun getMeta(context: Context, fileName: String): PresetMeta? {
        val p = metaPrefs(context)
        val n = p.getString("name:$fileName", null)
        val t = p.getString("tag:$fileName", null)
        return if (n != null || t != null) PresetMeta(n ?: "", t ?: "") else null
    }

    fun all(context: Context): List<Pair<String, ByteArray>> =
        dir(context).listFiles()?.sortedBy { it.name }?.map { it.name to it.readBytes() } ?: emptyList()

    fun delete(context: Context, name: String) {
        File(dir(context), name).delete()
        metaPrefs(context).edit()
            .remove("name:$name")
            .remove("tag:$name")
            .apply()
    }
}

/** Shared Liquid Glass dialog to edit an imported preset's display name and tag/badge. */
@Composable
fun PresetMetadataDialog(
    title: String,
    initialName: String,
    initialTag: String,
    confirmLabel: String,
    detail: String? = null,
    onDismiss: () -> Unit,
    onConfirm: (name: String, tag: String) -> Unit,
) {
    val palette = MeronaColors
    var name by remember(initialName) { mutableStateOf(initialName) }
    var tag by remember(initialTag) { mutableStateOf(initialTag) }
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = palette.text,
        unfocusedTextColor = palette.text,
        cursorColor = palette.accent,
        focusedBorderColor = palette.accent,
        unfocusedBorderColor = palette.hairline,
        focusedLabelColor = palette.accent,
        unfocusedLabelColor = palette.muted,
        focusedContainerColor = Color.Transparent,
        unfocusedContainerColor = Color.Transparent,
    )

    LiquidGlassDialog(
        title = title,
        onDismiss = onDismiss,
        actions = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = palette.muted, style = MeronaType.label)
            }
            TextButton(onClick = {
                onConfirm(name.trim().ifEmpty { initialName }, tag.trim().ifEmpty { "CUSTOM" })
            }) {
                Text(confirmLabel, color = palette.accent, style = MeronaType.label)
            }
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (!detail.isNullOrBlank()) {
                Text(
                    text = detail,
                    color = palette.muted,
                    style = MeronaType.numericSmall,
                )
            }
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Preset name") },
                singleLine = true,
                colors = fieldColors,
                textStyle = MeronaType.body.copy(color = palette.text),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = tag,
                onValueChange = { tag = it.uppercase().take(12) },
                label = { Text("Tag / badge") },
                singleLine = true,
                colors = fieldColors,
                textStyle = MeronaType.body.copy(color = palette.text),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(QUICK_TAGS) { q ->
                    val active = tag.equals(q, ignoreCase = true)
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (active) palette.accent.copy(alpha = 0.22f) else palette.surfaceRaised)
                            .clickable { tag = q }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    ) {
                        Text(q, color = if (active) palette.accent else palette.muted, style = MeronaType.numericSmall)
                    }
                }
            }
        }
    }
}

/** Filters: All / Presets / Imported tabs + long-press organize/copy/paste/edit/export-XMP/delete. */
@Composable
fun FiltersScreen(
    presets: List<Preset>,
    onImport: (Uri) -> Unit,
    onDeleteMany: (List<Preset>) -> Unit,
    onPresetsChanged: () -> Unit = {},
    onSelectionChange: (Int) -> Unit = {},
) {
    val palette = MeronaColors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var activeTab by remember { mutableStateOf(FilterTab.All) }
    var rendered by remember { mutableStateOf<List<ImageBitmap>>(emptyList()) }
    var fallback by remember { mutableStateOf<ImageBitmap?>(null) }
    var renderError by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var editingPreset by remember { mutableStateOf<Preset?>(null) }
    var toast by remember { mutableStateOf("") }
    val gridState = rememberLazyGridState()

    BackHandler(enabled = selected.isNotEmpty()) {
        selected = emptySet()
    }

    LaunchedEffect(selected.size) { onSelectionChange(selected.size) }
    LaunchedEffect(toast) {
        if (toast.isNotEmpty()) {
            delay(2500)
            toast = ""
        }
    }

    LaunchedEffect(presets) {
        if (presets.isEmpty()) return@LaunchedEffect
        rendered = withContext(Dispatchers.Default) {
            runCatching {
                val source = BitmapLoader.decodeAsset(context, "look.jpg")
                fallback = source.asImageBitmap()
                val buffer = ByteBuffer.allocate(source.byteCount)
                source.copyPixelsToBuffer(buffer)
                val small = imageOpen(
                    buffer.array(), source.width.toUInt(), source.height.toUInt(), 360u,
                )
                presets.map { preset ->
                    val bytes = imageRender(small, preset.toParams())
                    val bmp = Bitmap.createBitmap(
                        small.width().toInt(), small.height().toInt(), Bitmap.Config.ARGB_8888,
                    )
                    bmp.copyPixelsFromBuffer(ByteBuffer.wrap(bytes))
                    bmp.asImageBitmap()
                }
            }.onFailure { renderError = it.message ?: it.toString() }
                .getOrDefault(emptyList())
        }
    }

    val visibleItems: List<Pair<Int, Preset>> = presets.mapIndexedNotNull { idx, p ->
        val keep = when (activeTab) {
            FilterTab.All -> true
            FilterTab.Presets -> p.storedFileName == null
            FilterTab.Imported -> p.storedFileName != null
        }
        if (keep) idx to p else null
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            if (selected.isNotEmpty()) {
                ScreenHeader(
                    title = "${selected.size} Selected",
                    subtitle = "Tap or long-press & drag to select",
                    leading = {
                        GlassIconButton(Icons.Rounded.Close, "Clear selection") {
                            selected = emptySet()
                        }
                    },
                )
            } else {
                ScreenHeader(
                    title = "Filters",
                    subtitle = if (renderError.isEmpty()) {
                        "${presets.size} presets · XMP, DNG, LRT"
                    } else {
                        "Preview unavailable"
                    },
                    trailing = {
                        GlassIconButton(Icons.Rounded.Add, "Import preset") {
                            onImport(Uri.EMPTY)
                        }
                    },
                )
            }

            // All / Presets / Imported filter tabs.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterTab.entries.forEach { tab ->
                    val active = tab == activeTab
                    val count = when (tab) {
                        FilterTab.All -> presets.size
                        FilterTab.Presets -> presets.count { it.storedFileName == null }
                        FilterTab.Imported -> presets.count { it.storedFileName != null }
                    }
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (active) palette.accent.copy(alpha = if (palette.isDark) 0.22f else 0.15f) else palette.surface)
                            .border(1.dp, if (active) palette.accent else palette.hairline, CircleShape)
                            .clickable { activeTab = tab }
                            .padding(horizontal = 14.dp, vertical = 7.dp),
                    ) {
                        Text(
                            text = "${tab.label} ($count)",
                            color = if (active) palette.accent else palette.muted,
                            style = MeronaType.labelSmall,
                        )
                    }
                }
            }

            if (visibleItems.isEmpty()) {
                Box(
                    modifier = Modifier.weight(1f).fillMaxWidth().padding(bottom = 96.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("No imported presets yet", color = palette.text, style = MeronaType.sectionTitle)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Tap + to import .xmp, .dng, or .lrtemplate files.",
                            color = palette.muted,
                            style = MeronaType.bodySmall,
                        )
                    }
                }
            } else {
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Fixed(2),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .gridDragSelect(
                            gridState = gridState,
                            keys = visibleItems.map { it.first },
                            selected = selected,
                            onSelectedChange = { selected = it },
                        ),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 112.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(
                        visibleItems,
                        key = { (idx, p) -> "$idx-${p.name}-${p.storedFileName ?: "built"}" },
                    ) { (index, preset) ->
                        val isSelected = index in selected
                        PresetCard(
                            preset = preset,
                            art = rendered.getOrNull(index) ?: fallback,
                            selected = isSelected,
                            selecting = selected.isNotEmpty(),
                            onClick = {
                                if (selected.isNotEmpty()) {
                                    selected = if (isSelected) selected - index else selected + index
                                } else if (preset.storedFileName != null) {
                                    editingPreset = preset
                                }
                            },
                        )
                    }
                }
            }
        }

        if (selected.isNotEmpty()) {
            val chosen = selected.sorted().mapNotNull { presets.getOrNull(it) }
            val canEdit = chosen.size == 1 && chosen.first().storedFileName != null
            FilterSelectionBar(
                canEdit = canEdit,
                onEdit = {
                    editingPreset = chosen.firstOrNull { it.storedFileName != null }
                    selected = emptySet()
                },
                onOrganize = { toast = "Preset folders coming soon" },
                onCopy = {
                    val first = chosen.firstOrNull()
                    if (first != null) {
                        val snap = EditSnapshot(
                            presetName = first.name,
                            params = first.toParams(),
                            cropX = 0f, cropY = 0f, cropWidth = 1f, cropHeight = 1f, cropAngle = 0f,
                            cropFlipH = false, cropFlipV = false,
                        )
                        runCatching {
                            copiedEdits = editSaveJson(snap)
                            copiedMask = CopyMask(cropAndRotate = false)
                        }.onSuccess { toast = "Copied \"${first.name}\" · paste on Home" }
                            .onFailure { toast = "Could not copy preset" }
                    }
                    selected = emptySet()
                },
                onPaste = {
                    val json = copiedEdits
                    if (json == null) {
                        toast = "Copy a preset or edit first"
                        selected = emptySet()
                    } else {
                        selected = emptySet()
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) {
                                runCatching {
                                    val snap = editLoadJson(json)
                                    val xmp = presetExportSnapshotXmp(snap)
                                    val fileName = "${snap.presetName.ifBlank { "Custom" }}-${System.currentTimeMillis() % 10000}.xmp"
                                    PresetStore.save(
                                        context,
                                        fileName,
                                        xmp.toByteArray(Charsets.UTF_8),
                                        PresetMeta(snap.presetName.ifBlank { "Custom" }, "CUSTOM"),
                                    )
                                }
                            }
                            ok.onSuccess {
                                onPresetsChanged()
                                toast = "Pasted as new preset"
                            }.onFailure {
                                toast = "Paste failed: ${it.message}"
                            }
                        }
                    }
                },
                onExport = {
                    selected = emptySet()
                    scope.launch {
                        val count = withContext(Dispatchers.IO) {
                            var exported = 0
                            chosen.forEach { preset ->
                                runCatching {
                                    val snap = EditSnapshot(
                                        presetName = preset.name,
                                        params = preset.toParams(),
                                        cropX = 0f, cropY = 0f, cropWidth = 1f, cropHeight = 1f, cropAngle = 0f,
                                        cropFlipH = false, cropFlipV = false,
                                    )
                                    val xmp = presetExportSnapshotXmp(snap)
                                    exportXmpToDownloads(context, preset.name, xmp)
                                    exported++
                                }
                            }
                            exported
                        }
                        toast = if (count > 0) "Exported $count XMP to Downloads/Merona" else "Export failed"
                    }
                },
                onDelete = {
                    val deletable = chosen.filter { it.storedFileName != null }
                    if (deletable.isEmpty()) {
                        toast = "Built-in templates cannot be deleted"
                    } else {
                        onDeleteMany(deletable)
                        toast = "Deleted ${deletable.size} ${if (deletable.size == 1) "preset" else "presets"}"
                    }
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

    editingPreset?.let { target ->
        val storedFile = target.storedFileName ?: return@let
        PresetMetadataDialog(
            title = "Edit preset",
            initialName = target.name,
            initialTag = target.badge ?: "CUSTOM",
            confirmLabel = "Save",
            onDismiss = { editingPreset = null },
            onConfirm = { newName, newTag ->
                PresetStore.setMeta(context, storedFile, PresetMeta(newName, newTag))
                editingPreset = null
                onPresetsChanged()
                toast = "Updated \"$newName\""
            },
        )
    }
}

private fun exportXmpToDownloads(context: Context, presetName: String, xmp: String) {
    val safeName = presetName.replace(Regex("[^A-Za-z0-9._ -]"), "_").trim().ifEmpty { "merona-preset" }
    val fileName = "$safeName.xmp"
    val values = ContentValues().apply {
        put(MediaStore.Downloads.DISPLAY_NAME, fileName)
        put(MediaStore.Downloads.MIME_TYPE, "application/rdf+xml")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            put(MediaStore.Downloads.RELATIVE_PATH, "Download/Merona")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
    }
    val resolver = context.contentResolver
    val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
        ?: error("MediaStore refused XMP insert")
    resolver.openOutputStream(uri)?.use { it.write(xmp.toByteArray(Charsets.UTF_8)) }
        ?: error("Could not write XMP")
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        values.clear()
        values.put(MediaStore.Downloads.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
    }
}

@Composable
private fun FilterSelectionBar(
    canEdit: Boolean,
    onEdit: () -> Unit,
    onOrganize: () -> Unit,
    onCopy: () -> Unit,
    onPaste: () -> Unit,
    onExport: () -> Unit,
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
                if (canEdit) {
                    FilterSelAction("Edit", Icons.Rounded.Edit, onClick = onEdit)
                } else {
                    FilterSelAction("Organize", Icons.Rounded.FolderOpen, soon = true, onClick = onOrganize)
                }
                FilterSelAction("Copy", Icons.Rounded.ContentCopy, onClick = onCopy)
                FilterSelAction("Paste", Icons.Rounded.ContentPaste, onClick = onPaste)
                FilterSelAction("Export", Icons.Rounded.Download, onClick = onExport)
                FilterSelAction("Delete", Icons.Rounded.DeleteOutline, tint = palette.danger, onClick = onDelete)
            }
        }
    }
}

@Composable
private fun FilterSelAction(
    label: String,
    icon: ImageVector,
    tint: Color? = null,
    soon: Boolean = false,
    onClick: () -> Unit,
) {
    val palette = MeronaColors
    val color = tint ?: if (soon) palette.subtle else palette.text
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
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
private fun PresetCard(
    preset: Preset,
    art: ImageBitmap?,
    selected: Boolean,
    selecting: Boolean,
    onClick: () -> Unit,
) {
    val palette = MeronaColors
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(palette.surface)
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) palette.accent else palette.hairline,
                shape = RoundedCornerShape(16.dp),
            )
            .clickable(onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(4f / 3f)
                .background(palette.surfaceRaised),
        ) {
            if (art != null) {
                Image(
                    bitmap = art,
                    contentDescription = preset.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color(0x55000000)),
                            ),
                        ),
                )
            }
            val tag = preset.badge?.uppercase() ?: if (preset.summary == null) "BASE" else "XMP"
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(8.dp)
                    .clip(CircleShape)
                    .background(Color(0x99000000))
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            ) {
                Text(
                    text = tag,
                    color = Color.White,
                    style = MeronaType.numericSmall,
                )
            }
            if (selecting) {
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
                        Icon(Icons.Rounded.Check, contentDescription = "Selected", tint = palette.onAccent, modifier = Modifier.size(14.dp))
                    }
                }
            }
        }
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(
                text = preset.name,
                color = palette.text,
                style = MeronaType.label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = preset.summary?.let { "${it.settings.size} params" } ?: "Neutral",
                color = palette.muted,
                style = MeronaType.numericSmall,
                modifier = Modifier.padding(top = 3.dp),
            )
        }
    }
}

/** Loads curated presets plus everything imported from disk (applying custom name & tag metadata). */
fun loadAllPresets(context: Context): List<Preset> {
    val bundled = bundledPresets(context)
    val stored = PresetStore.all(context).mapNotNull { (name, bytes) ->
        runCatching {
            val summary: PresetSummary = presetImport(name, bytes)
            val meta = PresetStore.getMeta(context, name)
            val displayName = meta?.displayName?.takeIf { it.isNotBlank() } ?: summary.name
            val badge = meta?.tag?.takeIf { it.isNotBlank() }
                ?: name.substringAfterLast('.', "preset").uppercase()
            Preset(
                name = displayName,
                summary = summary,
                badge = badge,
                storedFileName = name,
            )
        }.getOrNull()
    }
    return bundled + stored
}
