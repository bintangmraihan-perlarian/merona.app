package app.merona.photo.ui

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import android.util.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One photo in the device gallery. */
data class GalleryPhoto(
    val uri: Uri,
    val name: String,
    val dateAdded: Long,
    val width: Int,
    val height: Int,
)

/**
 * Reads the device gallery through MediaStore.
 *
 * Nothing is copied into app storage: the editor works from the content URI, so
 * a photo the user later deletes does not leave a stale duplicate behind.
 */
object GalleryRepository {

    fun query(context: Context, limit: Int = 200): List<GalleryPhoto> {
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.DATE_ADDED,
            MediaStore.Images.Media.WIDTH,
            MediaStore.Images.Media.HEIGHT,
        )
        val sort = "${MediaStore.Images.Media.DATE_ADDED} DESC"
        val out = mutableListOf<GalleryPhoto>()
        runCatching {
            context.contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                null,
                null,
                sort,
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED)
                val wCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.WIDTH)
                val hCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.HEIGHT)
                while (cursor.moveToNext() && out.size < limit) {
                    val id = cursor.getLong(idCol)
                    out += GalleryPhoto(
                        uri = ContentUris.withAppendedId(
                            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                            id,
                        ),
                        name = cursor.getString(nameCol) ?: "photo",
                        dateAdded = cursor.getLong(dateCol),
                        width = cursor.getInt(wCol),
                        height = cursor.getInt(hCol),
                    )
                }
            }
        }
        return out
    }

    suspend fun thumbnail(context: Context, photo: GalleryPhoto, edge: Int = 360): ImageBitmap? =
        withContext(Dispatchers.IO) {
            runCatching {
                val editedThumb = java.io.File(java.io.File(context.filesDir, "thumbs"), "${photo.name}.jpg")
                if (editedThumb.exists()) {
                    return@runCatching BitmapLoader.decodeFile(editedThumb, maxEdge = edge).asImageBitmap()
                }
                if (photo.name.endsWith(".mp4", ignoreCase = true)) {
                    val retriever = android.media.MediaMetadataRetriever()
                    try {
                        retriever.setDataSource(context, photo.uri)
                        val frame = retriever.getFrameAtTime(0)
                        if (frame != null) return@runCatching frame.asImageBitmap()
                    } finally {
                        runCatching { retriever.release() }
                    }
                }
                BitmapLoader.decodeUri(context, photo.uri, maxEdge = edge).asImageBitmap()
            }.getOrNull()
        }
}
