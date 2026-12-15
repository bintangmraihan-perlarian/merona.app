package app.merona.photo

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.content.ContextCompat
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.merona.photo.camera.CameraScreen
import app.merona.photo.ui.CanvasColor
import app.merona.photo.ui.MeronaColors
import app.merona.photo.ui.MeronaTheme
import app.merona.photo.ui.MeronaType
import app.merona.photo.ui.EditorScreen
import app.merona.photo.ui.FiltersScreen
import app.merona.photo.ui.GalleryPhoto
import app.merona.photo.ui.GlassToast
import app.merona.photo.ai.AiStore
import app.merona.photo.ai.AiPackRepository
import app.merona.photo.ai.RemovalStore
import app.merona.photo.ui.HomeScreen
import app.merona.photo.ui.LiquidGlass
import app.merona.photo.ui.ModelSettingsScreen
import app.merona.photo.ui.Preset
import app.merona.photo.ui.PresetStore
import app.merona.photo.ui.SettingsScreen
import app.merona.photo.ui.ThemeMode
import app.merona.photo.ui.loadAllPresets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private sealed interface Destination {
    data object Home : Destination
    data object Filters : Destination
    data object Camera : Destination
    data object Settings : Destination
    data object Models : Destination
    data class Editor(val photo: GalleryPhoto?, val uri: Uri?) : Destination
}

private data class Tab(val label: String, val icon: ImageVector, val destination: Destination)

private val tabs = listOf(
    Tab("Home", Icons.Rounded.Home, Destination.Home),
    Tab("Filters", Icons.Rounded.AutoAwesome, Destination.Filters),
    Tab("Camera", Icons.Rounded.PhotoCamera, Destination.Camera),
    Tab("Settings", Icons.Rounded.Settings, Destination.Settings),
)

private data class PendingPresetImport(
    val fileName: String,
    val bytes: ByteArray,
    val suggestedName: String,
    val detail: String,
)

@Composable
fun MeronaApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var destination by remember { mutableStateOf<Destination>(Destination.Home) }
    val prefs = remember { context.getSharedPreferences("merona", Context.MODE_PRIVATE) }
    var themeMode by remember { mutableStateOf(ThemeMode.from(prefs.getString("theme", null))) }
    var edited by remember { mutableStateOf<List<GalleryPhoto>>(emptyList()) }
    var editedLoaded by remember { mutableStateOf(false) }
    var presets by remember { mutableStateOf<List<Preset>>(emptyList()) }
    var status by remember { mutableStateOf("") }
    var statusIsError by remember { mutableStateOf(false) }
    var selecting by remember { mutableIntStateOf(0) }
    var filterSelecting by remember { mutableIntStateOf(0) }
    var thumbVersion by remember { mutableIntStateOf(0) }
    var pendingImport by remember { mutableStateOf<PendingPresetImport?>(null) }

    LaunchedEffect(Unit) {
        AiPackRepository.init(context)
        presets = withContext(Dispatchers.IO) { loadAllPresets(context) }
        edited = withContext(Dispatchers.IO) { readEdited(context) }
        editedLoaded = true
    }

    LaunchedEffect(edited, editedLoaded) {
        if (editedLoaded) {
            withContext(Dispatchers.IO) { writeEdited(context, edited) }
        }
    }

    LaunchedEffect(status) {
        if (status.isNotEmpty()) {
            delay(2800)
            status = ""
            statusIsError = false
        }
    }

    val importer = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val name = displayName(context, uri)
                    val bytes = readPresetBytes(context, uri)
                        ?: error("Could not read $name")
                    val parsed = uniffi.merona_core.presetImport(name, bytes)
                    // Normalize to compact XMP (~5 KB) so importing an 8-50 MB reference-editor DNG
                    // doesn't bloat storage or slow down future preset loads.
                    val storedBytes = runCatching {
                        uniffi.merona_core.presetImportToXmp(name, bytes).toByteArray(Charsets.UTF_8)
                    }.getOrDefault(bytes)
                    val storedName = if (name.endsWith(".dng", ignoreCase = true)) {
                        name.substringBeforeLast('.') + ".xmp"
                    } else {
                        name
                    }
                    val headerHex = bytes.take(6).joinToString(" ") { "%02X".format(it) }
                    val detail = if (parsed.settings.size > 2) {
                        "Detected ${parsed.settings.size} params · ${parsed.curve.size} curve pts"
                    } else {
                        "Only ${parsed.settings.size} param(s) · ${bytes.size / 1024} KB · hdr [$headerHex]"
                    }
                    PendingPresetImport(
                        fileName = storedName,
                        bytes = storedBytes,
                        suggestedName = parsed.name.ifBlank { name.substringBeforeLast('.') },
                        detail = detail,
                    )
                }
            }
            result.onSuccess { pending ->
                pendingImport = pending
            }.onFailure {
                statusIsError = true
                status = "Import failed: ${it.message}"
            }
        }
    }

    val mediaLocationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        importer.launch(arrayOf("*/*"))
    }

    fun launchPresetImporter() {
        val needed = buildList {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_MEDIA_LOCATION)
                != PackageManager.PERMISSION_GRANTED
            ) {
                add(Manifest.permission.ACCESS_MEDIA_LOCATION)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_IMAGES)
                    != PackageManager.PERMISSION_GRANTED
                ) {
                    add(Manifest.permission.READ_MEDIA_IMAGES)
                }
            } else if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED
            ) {
                add(Manifest.permission.READ_EXTERNAL_STORAGE)
            }
        }
        if (needed.isNotEmpty()) {
            mediaLocationLauncher.launch(needed.toTypedArray())
        } else {
            importer.launch(arrayOf("*/*"))
        }
    }

    MeronaTheme(themeMode) {
        BackHandler(enabled = destination != Destination.Home) {
            destination = if (destination == Destination.Models) {
                Destination.Settings
            } else {
                Destination.Home
            }
        }

        app.merona.photo.ui.GlassBackdropHost(
            modifier = Modifier.fillMaxSize().background(CanvasColor),
            background = {
                when (val d = destination) {
                    Destination.Home -> HomeScreen(
                        edited = edited,
                        thumbVersion = thumbVersion,
                        onDelete = { gone ->
                            val names = gone.map { it.name }.toSet()
                            val photosDir = File(context.filesDir, "photos").absolutePath + File.separator
                            edited = edited.filterNot { it.name in names }
                            scope.launch {
                                withContext(Dispatchers.IO) {
                                    writeEdited(context, edited)
                                    gone.forEach { item ->
                                        val path = item.uri.path
                                        if (item.uri.scheme == "file" && path != null && path.startsWith(photosDir)) {
                                            runCatching { File(path).delete() }
                                        }
                                    }
                                    names.forEach { n ->
                                        File(File(context.filesDir, "edits"), "$n.json").delete()
                                        File(File(context.filesDir, "thumbs"), "$n.jpg").delete()
                                        RemovalStore.deletePhoto(context, n)
                                        AiStore.deletePhoto(context, n)
                                    }
                                }
                            }
                            statusIsError = false
                            status = if (gone.size == 1) "Removed 1 item" else "Removed ${gone.size} items"
                        },
                        onSelectionChange = { selecting = it },
                        onThumbnailsChanged = { thumbVersion++ },
                        onOpen = { photo -> destination = Destination.Editor(photo, photo.uri) },
                        onPicked = { uris ->
                            if (uris.isEmpty()) return@HomeScreen
                            scope.launch {
                                if (uris.size > 1) {
                                    statusIsError = false
                                    status = "Importing ${uris.size} photos…"
                                }
                                val imported = withContext(Dispatchers.IO) {
                                    val baseTs = System.currentTimeMillis()
                                    uris.mapIndexedNotNull { idx, uri ->
                                        importPicked(context, uri, baseTs, idx)
                                    }
                                }
                                if (imported.isEmpty()) {
                                    statusIsError = true
                                    status = if (uris.size == 1) "Could not import photo" else "Could not import photos"
                                } else {
                                    edited = imported + edited
                                    if (imported.size == 1) {
                                        destination = Destination.Editor(imported.first(), imported.first().uri)
                                    } else {
                                        statusIsError = false
                                        status = "Imported ${imported.size} photos"
                                    }
                                }
                            }
                        },
                    )

                    Destination.Filters -> FiltersScreen(
                        presets = presets,
                        onImport = { launchPresetImporter() },
                        onSelectionChange = { filterSelecting = it },
                        onPresetsChanged = {
                            scope.launch {
                                presets = withContext(Dispatchers.IO) { loadAllPresets(context) }
                            }
                        },
                        onDeleteMany = { gone ->
                            scope.launch {
                                withContext(Dispatchers.IO) {
                                    gone.forEach { p -> p.storedFileName?.let { PresetStore.delete(context, it) } }
                                }
                                presets = withContext(Dispatchers.IO) { loadAllPresets(context) }
                            }
                        },
                    )

                    Destination.Camera -> CameraScreen(
                        presets = presets,
                        onBack = { destination = Destination.Home },
                        onCaptured = { captured ->
                            if (edited.none { it.uri == captured.uri }) {
                                edited = listOf(captured) + edited
                                thumbVersion++
                            }
                        },
                    )

                    Destination.Settings -> SettingsScreen(
                        themeMode = themeMode,
                        onTheme = { mode ->
                            themeMode = mode
                            prefs.edit().putString("theme", mode.name).apply()
                        },
                        onManageModels = { destination = Destination.Models },
                    )

                    Destination.Models -> ModelSettingsScreen(
                        onBack = { destination = Destination.Settings },
                    )

                    is Destination.Editor -> {
                        val swipeLibrary = remember(edited) {
                            edited.filterNot { it.name.endsWith(".mp4", ignoreCase = true) }
                        }
                        key(d.photo?.uri ?: d.uri) {
                            EditorScreen(
                                photo = d.photo,
                                presets = presets,
                                library = swipeLibrary,
                                onSwitchPhoto = { next ->
                                    destination = Destination.Editor(next, next.uri)
                                },
                                onBack = { destination = Destination.Home },
                                onEdited = { photo ->
                                    if (photo != null && edited.none { it.uri == photo.uri }) {
                                        edited = listOf(photo) + edited
                                    }
                                },
                                onThumbnailUpdated = { thumbVersion++ },
                                onPresetsChanged = {
                                    scope.launch {
                                        presets = withContext(Dispatchers.IO) { loadAllPresets(context) }
                                    }
                                },
                                onOpenModelSettings = { destination = Destination.Models },
                            )
                        }
                    }
                }
            },
            overlay = {
                val showBar = (destination is Destination.Home && selecting == 0) ||
                    (destination is Destination.Filters && filterSelecting == 0) ||
                    destination is Destination.Settings

                if (showBar) {
                    FloatingBar(
                        selected = destination,
                        onSelect = { destination = it },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(bottom = 16.dp),
                    )
                }

                AnimatedVisibility(
                    visible = status.isNotEmpty(),
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = if (showBar) 96.dp else 24.dp),
                ) {
                    GlassToast(text = status, isError = statusIsError)
                }
            },
        )

        pendingImport?.let { pending ->
            val defaultTag = pending.fileName.substringAfterLast('.', "CUSTOM").uppercase().take(10)
            app.merona.photo.ui.PresetMetadataDialog(
                title = "Import preset",
                initialName = pending.suggestedName,
                initialTag = defaultTag,
                confirmLabel = "Import",
                detail = pending.detail,
                onDismiss = { pendingImport = null },
                onConfirm = { customName, customTag ->
                    pendingImport = null
                    scope.launch {
                        val updated = withContext(Dispatchers.IO) {
                            PresetStore.save(
                                context,
                                pending.fileName,
                                pending.bytes,
                                app.merona.photo.ui.PresetMeta(customName, customTag),
                            )
                            loadAllPresets(context)
                        }
                        presets = updated
                        statusIsError = false
                        status = "Imported \"$customName\""
                    }
                },
            )
        }
    }
}

@Composable
private fun FloatingBar(
    selected: Destination,
    onSelect: (Destination) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = MeronaColors
    val target = tabs.indexOfFirst { it.destination == selected }.toFloat().coerceAtLeast(0f)
    val position by animateFloatAsState(
        targetValue = target,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 400f),
        label = "barPosition",
    )

    BoxWithConstraints(
        modifier = modifier
            .padding(horizontal = 20.dp)
            .fillMaxWidth()
            .height(66.dp),
    ) {
        val slot = maxWidth / tabs.size
        LiquidGlass(
            modifier = Modifier.fillMaxSize(),
            corner = 33.dp,
            shape = CircleShape,
        ) {
            // Sliding glass selection capsule.
            Box(
                modifier = Modifier
                    .offset(x = slot * position)
                    .width(slot)
                    .fillMaxHeight()
                    .padding(6.dp)
                    .clip(CircleShape)
                    .background(palette.glassActivePill),
            )
            Row(
                modifier = Modifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                tabs.forEach { tab ->
                    val active = tab.destination == selected
                    val color = if (active) palette.text else palette.muted
                    Column(
                        modifier = Modifier
                            .width(slot)
                            .fillMaxHeight()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                role = Role.Tab,
                                onClick = { onSelect(tab.destination) },
                            ),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            imageVector = tab.icon,
                            contentDescription = tab.label,
                            tint = color,
                            modifier = Modifier.size(22.dp),
                        )
                        Text(
                            text = tab.label,
                            color = color,
                            style = MeronaType.labelSmall,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }
            }
        }
    }
}

private fun importPicked(
    context: Context,
    uri: Uri,
    baseTs: Long = System.currentTimeMillis(),
    index: Int = 0,
): GalleryPhoto? = runCatching {
    val dir = File(context.filesDir, "photos").apply { mkdirs() }
    val suffix = if (index == 0) "" else "-$index"
    val file = File(dir, "edit-$baseTs$suffix.jpg")
    context.contentResolver.openInputStream(uri)?.use { input ->
        file.outputStream().use { input.copyTo(it) }
    } ?: error("no stream")
    GalleryPhoto(
        uri = Uri.fromFile(file),
        name = file.name,
        dateAdded = baseTs / 1000,
        width = 0,
        height = 0,
    )
}.getOrNull()

private fun editedFile(context: Context) = File(context.filesDir, "edited.txt")

private fun readEdited(context: Context): List<GalleryPhoto> {
    val f = editedFile(context)
    if (!f.exists()) return emptyList()
    return f.readLines().mapNotNull { line ->
        val parts = line.split('|')
        if (parts.size < 2) return@mapNotNull null
        runCatching {
            val uri = Uri.parse(parts[0])
            if (uri.scheme == "file" && uri.path?.let { !File(it).exists() } == true) {
                return@mapNotNull null
            }
            GalleryPhoto(
                uri = uri,
                name = parts[1],
                dateAdded = parts.getOrNull(2)?.toLongOrNull() ?: 0L,
                width = 0,
                height = 0,
            )
        }.getOrNull()
    }
}

private fun writeEdited(context: Context, photos: List<GalleryPhoto>) {
    runCatching {
        editedFile(context).writeText(
            photos.joinToString("\n") { "${it.uri}|${it.name}|${it.dateAdded}" },
        )
    }
}

/**
 * Opens an unredacted InputStream for [uri]. On Android 10+, MediaStore redacts GPS-bearing
 * EXIF/XMP blocks (zero-filling TIFF Tag 700 in reference-editor DNGs) unless the app holds
 * ACCESS_MEDIA_LOCATION and requests the original URI via MediaStore.setRequireOriginal().
 */
private fun openUnredactedPresetStream(context: Context, uri: Uri): java.io.InputStream? {
    val resolver = context.contentResolver
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val originalUri = runCatching {
            val mediaUri = MediaStore.getMediaUri(context, uri)
            if (mediaUri != null) MediaStore.setRequireOriginal(mediaUri) else null
        }.getOrNull()
        if (originalUri != null) {
            runCatching { resolver.openInputStream(originalUri) }.getOrNull()?.let { return it }
        }
        if (uri.authority == MediaStore.AUTHORITY) {
            runCatching { resolver.openInputStream(MediaStore.setRequireOriginal(uri)) }
                .getOrNull()?.let { return it }
        }
    }
    return resolver.openInputStream(uri)
}

/**
 * Reads a preset file from [uri]. For large DNG files (> 512 KB), tries the first 512 KB
 * header slice first (reference-editor DNGs store Tag 700 XMP near offset ~700), avoiding loading
 * a 10-50 MB RAW photo into RAM; falls back to full read if Tag 700 sits later in the file.
 */
private fun readPresetBytes(context: Context, uri: Uri): ByteArray? {
    val head = openUnredactedPresetStream(context, uri)?.use { input ->
        val buf = ByteArray(512 * 1024)
        var total = 0
        while (total < buf.size) {
            val n = input.read(buf, total, buf.size - total)
            if (n <= 0) break
            total += n
        }
        val slice = if (total == buf.size) buf else buf.copyOf(total)
        // If EOF was reached within 512 KB, we already have the complete file.
        val more = if (total == buf.size) input.read() != -1 else false
        slice to more
    } ?: return null

    val (slice, hasMore) = head
    if (!hasMore) return slice

    // Large file: if it's a TIFF/DNG and the header already parses cleanly, skip reading the rest.
    val looksTiff = slice.size >= 4 && (
        (slice[0] == 'I'.code.toByte() && slice[1] == 'I'.code.toByte() && slice[2] == '*'.code.toByte()) ||
            (slice[0] == 'M'.code.toByte() && slice[1] == 'M'.code.toByte() && slice[3] == '*'.code.toByte())
        )
    if (looksTiff) {
        val headParsed = runCatching { uniffi.merona_core.presetImport("head.dng", slice) }.getOrNull()
        if (headParsed != null && headParsed.settings.size > 2) {
            return slice
        }
    }

    return openUnredactedPresetStream(context, uri)?.use { it.readBytes() }
}

fun displayName(context: Context, uri: Uri): String {
    runCatching {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (index >= 0 && cursor.moveToFirst()) {
                return cursor.getString(index) ?: "photo"
            }
        }
    }
    return uri.lastPathSegment?.substringAfterLast('/') ?: "photo"
}
