package app.merona.photo.ui

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Build
import android.provider.MediaStore
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.merona.photo.ai.AiEdits
import app.merona.photo.ai.AiEffects
import app.merona.photo.ai.EditRegion
import app.merona.photo.ai.RegionEffects
import app.merona.photo.ai.RegionStore
import app.merona.photo.ai.AiStore
import app.merona.photo.ai.RemovalOp
import app.merona.photo.ai.RemovalStore
import uniffi.merona_core.EditParams
import uniffi.merona_core.imageCrop
import uniffi.merona_core.imageFlip
import uniffi.merona_core.imageOpen
import uniffi.merona_core.imageRender
import uniffi.merona_core.imageRotate90
import java.nio.ByteBuffer
import kotlin.math.roundToInt

enum class ExportImageFormat(val label: String, val ext: String, val mime: String) {
    JPEG("JPEG", "jpg", "image/jpeg"),
    PNG("PNG", "png", "image/png"),
    WEBP("WebP", "webp", "image/webp"),
}

enum class ExportResolution(val label: String, val maxEdge: Int) {
    Original("Original", 4096),
    Large("2048 px", 2048),
    Social("1080 px", 1080),
}

enum class FilmBorder(val label: String) {
    None("None"),
    White("White"),
    Black("Black"),
    White4x5("4:5 White"),
    Black4x5("4:5 Black"),
}

data class ExportConfig(
    val format: ExportImageFormat = ExportImageFormat.JPEG,
    val quality: Int = 96,
    val resolution: ExportResolution = ExportResolution.Original,
    val border: FilmBorder = FilmBorder.None,
)

/** Shared Liquid Glass Export Options modal used by Editor and Home Batch Export. */
@Composable
fun ExportOptionsDialog(
    title: String = "Export options",
    initial: ExportConfig = ExportConfig(),
    confirmLabel: String = "Export",
    onDismiss: () -> Unit,
    onExport: (ExportConfig) -> Unit,
) {
    val palette = MeronaColors
    var format by remember(initial) { mutableStateOf(initial.format) }
    var quality by remember(initial) { mutableIntStateOf(initial.quality) }
    var resolution by remember(initial) { mutableStateOf(initial.resolution) }
    var border by remember(initial) { mutableStateOf(initial.border) }

    LiquidGlassDialog(
        title = title,
        onDismiss = onDismiss,
        actions = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = palette.muted, style = MeronaType.label)
            }
            TextButton(onClick = { onExport(ExportConfig(format, quality, resolution, border)) }) {
                Text(confirmLabel, color = palette.accent, style = MeronaType.label)
            }
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OptionChipSection("Format", ExportImageFormat.entries, format, { it.label }) { format = it }

            if (format != ExportImageFormat.PNG) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Quality", color = palette.muted, style = MeronaType.labelSmall)
                        Text("$quality%", color = palette.text, style = MeronaType.numericSmall)
                    }
                    Slider(
                        value = quality.toFloat(),
                        onValueChange = { quality = it.roundToInt().coerceIn(60, 100) },
                        valueRange = 60f..100f,
                        colors = SliderDefaults.colors(
                            thumbColor = palette.accent,
                            activeTrackColor = palette.accent,
                            inactiveTrackColor = palette.hairline,
                        ),
                    )
                }
            }

            OptionChipSection("Resolution", ExportResolution.entries, resolution, { it.label }) { resolution = it }
            OptionChipSection("Film border", FilmBorder.entries, border, { it.label }) { border = it }
        }
    }
}

@Composable
private fun <T> OptionChipSection(
    label: String,
    items: List<T>,
    selected: T,
    textOf: (T) -> String,
    onSelect: (T) -> Unit,
) {
    val palette = MeronaColors
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, color = palette.muted, style = MeronaType.labelSmall)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(items) { item ->
                val active = item == selected
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (active) palette.accent.copy(alpha = 0.22f) else palette.surfaceRaised)
                        .border(1.dp, if (active) palette.accent else palette.hairline, CircleShape)
                        .clickable { onSelect(item) }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = textOf(item),
                        color = if (active) palette.accent else palette.text,
                        style = MeronaType.labelSmall,
                    )
                }
            }
        }
    }
}

/** Applies an optional VSCO-style film border or 4:5 Instagram mat around [bitmap]. */
fun applyFilmBorder(bitmap: Bitmap, border: FilmBorder): Bitmap {
    if (border == FilmBorder.None) return bitmap
    val bgColor = when (border) {
        FilmBorder.White, FilmBorder.White4x5 -> android.graphics.Color.WHITE
        FilmBorder.Black, FilmBorder.Black4x5 -> android.graphics.Color.rgb(14, 14, 16)
        FilmBorder.None -> return bitmap
    }
    val w = bitmap.width
    val h = bitmap.height
    val pad = (minOf(w, h) * 0.055f).roundToInt().coerceAtLeast(16)

    val outW: Int
    val outH: Int
    if (border == FilmBorder.White4x5 || border == FilmBorder.Black4x5) {
        val innerW = w + pad * 2
        val innerH = h + pad * 2
        val targetAspect = 4f / 5f
        if (innerW.toFloat() / innerH.toFloat() > targetAspect) {
            outW = innerW
            outH = (innerW / targetAspect).roundToInt()
        } else {
            outH = innerH
            outW = (innerH * targetAspect).roundToInt()
        }
    } else {
        outW = w + pad * 2
        outH = h + pad * 2
    }

    val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    canvas.drawColor(bgColor)
    val left = (outW - w) / 2f
    val top = (outH - h) / 2f
    canvas.drawBitmap(bitmap, left, top, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
    return out
}

/** Renders and saves a photo to Pictures/Merona using [config]. */
fun exportPhotoWithConfig(
    context: Context,
    photo: GalleryPhoto?,
    params: EditParams,
    cropX: Float,
    cropY: Float,
    cropW: Float,
    cropH: Float,
    angle: Float,
    quarterTurns: Int = 0,
    flipH: Boolean = false,
    flipV: Boolean = false,
    removals: List<RemovalOp> = emptyList(),
    aiEdits: AiEdits? = null,
    regions: List<EditRegion>? = null,
    config: ExportConfig = ExportConfig(),
): Pair<String, String> {
    var img = BitmapLoader.openWorkingImage(
        context = context,
        uri = photo?.uri,
        decodeMaxEdge = config.resolution.maxEdge,
        workingMaxDim = config.resolution.maxEdge.toUInt(),
    ).image
    img = RemovalStore.applyTo(img, removals)
    if (quarterTurns % 4 != 0) img = imageRotate90(img, (quarterTurns % 4).toUInt())
    if (flipH || flipV) img = imageFlip(img, flipH, flipV)
    val cropped = imageCrop(img, cropX, cropY, cropW, cropH, angle)
    val bytes = imageRender(cropped, params)
    val rendered = Bitmap.createBitmap(
        cropped.width().toInt(),
        cropped.height().toInt(),
        Bitmap.Config.ARGB_8888,
    )
    rendered.copyPixelsFromBuffer(ByteBuffer.wrap(bytes))
    val edits = aiEdits ?: photo?.name?.let { AiStore.loadEdits(context, it) } ?: AiEdits()
    val withAi = if (edits.isActive) {
        AiEffects.apply(context, photo?.name ?: "sample-photo.jpg", rendered, edits, forExport = true)
    } else {
        rendered
    }
    val local = regions ?: photo?.name?.let { RegionStore.load(context, it) } ?: emptyList()
    val withRegions = if (local.any { it.visible && it.edit.isActive && it.opacity > 0.001f }) {
        RegionEffects.apply(context, photo?.name ?: "sample-photo.jpg", withAi, local)
    } else {
        withAi
    }
    val finalBmp = applyFilmBorder(withRegions, config.border)

    val name = "merona-${System.currentTimeMillis()}.${config.format.ext}"
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, name)
        put(MediaStore.Images.Media.MIME_TYPE, config.format.mime)
        put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Merona")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) put(MediaStore.Images.Media.IS_PENDING, 1)
    }
    val resolver = context.contentResolver
    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        ?: error("MediaStore refused insert")
    resolver.openOutputStream(uri)?.use { out ->
        when (config.format) {
            ExportImageFormat.JPEG -> finalBmp.compress(Bitmap.CompressFormat.JPEG, config.quality, out)
            ExportImageFormat.PNG -> finalBmp.compress(Bitmap.CompressFormat.PNG, 100, out)
            ExportImageFormat.WEBP -> {
                val fmt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    Bitmap.CompressFormat.WEBP_LOSSY
                } else {
                    @Suppress("DEPRECATION")
                    Bitmap.CompressFormat.WEBP
                }
                finalBmp.compress(fmt, config.quality, out)
            }
        }
    } ?: error("Could not open output stream")
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        values.clear()
        values.put(MediaStore.Images.Media.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
    }
    return name to "${finalBmp.width}×${finalBmp.height}"
}
