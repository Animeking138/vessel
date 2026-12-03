package dev.vessel.player.data

import android.content.ContentResolver
import android.content.ContentUris
import android.net.Uri
import android.os.Build
import android.provider.MediaStore

data class MediaItem(
    val id: Long,
    val uri: Uri,
    val title: String,
    val durationMs: Long,
    val isVideo: Boolean,
)

class LibraryRepo(private val resolver: ContentResolver) {

    fun videos(): List<MediaItem> = query(
        MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
        MediaStore.Video.Media.DISPLAY_NAME,
        MediaStore.Video.Media.DURATION,
        true,
    )

    fun audio(): List<MediaItem> = query(
        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
        MediaStore.Audio.Media.DISPLAY_NAME,
        MediaStore.Audio.Media.DURATION,
        false,
    )

    private fun query(
        collection: Uri,
        nameColumn: String,
        durationColumn: String,
        isVideo: Boolean,
    ): List<MediaItem> {
        val projection = arrayOf(MediaStore.MediaColumns._ID, nameColumn, durationColumn)
        val sort = "${MediaStore.MediaColumns.DATE_ADDED} DESC"
        val selection = if (Build.VERSION.SDK_INT >= 30) {
            "${MediaStore.MediaColumns.IS_PENDING}=0 AND ${MediaStore.MediaColumns.IS_TRASHED}=0"
        } else {
            null
        }
        return resolver.query(collection, projection, selection, null, sort)?.use { c ->
            val idCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
            val nameCol = c.getColumnIndexOrThrow(nameColumn)
            val durCol = c.getColumnIndexOrThrow(durationColumn)
            val out = ArrayList<MediaItem>(c.count)
            while (c.moveToNext() && out.size < 500) {
                val id = c.getLong(idCol)
                out += MediaItem(
                    id = id,
                    uri = ContentUris.withAppendedId(collection, id),
                    title = c.getString(nameCol) ?: "Untitled",
                    durationMs = c.getLong(durCol),
                    isVideo = isVideo,
                )
            }
            out
        } ?: emptyList()
    }
}
