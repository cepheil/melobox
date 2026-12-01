package app.melobox.data.mediastore

import android.content.ContentUris
import android.content.Context
import android.database.Cursor
import android.os.Build
import android.provider.MediaStore

/** Reads all music rows from MediaStore. A seam so sync logic can be tested without a device. */
fun interface MediaStoreSource {
    fun scan(): List<MediaStoreRow>
}

class AndroidMediaStoreSource(private val context: Context) : MediaStoreSource {

    override fun scan(): List<MediaStoreRow> {
        // Each volume is queried separately so the row URI carries its volume (needed for SD cards).
        val volumes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.getExternalVolumeNames(context)
        } else {
            setOf(VOLUME_EXTERNAL_LEGACY)
        }
        return volumes.flatMap { scanVolume(it) }
    }

    private fun scanVolume(volume: String): List<MediaStoreRow> {
        val base = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Audio.Media.getContentUri(volume)
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }
        val projection = buildList {
            addAll(BASE_COLUMNS)
            // Documented from API 30; earlier devices may not have them.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) addAll(API30_COLUMNS)
            add(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) COL_RELATIVE_PATH else COL_DATA)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(COL_IS_RECORDING)
        }.toTypedArray()

        val rows = ArrayList<MediaStoreRow>()
        context.contentResolver.query(base, projection, "${MediaStore.Audio.Media.IS_MUSIC} != 0", null, null)?.use { c ->
            val id = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            while (c.moveToNext()) {
                val rowId = c.getLong(id)
                rows += MediaStoreRow(
                    id = rowId,
                    uri = ContentUris.withAppendedId(base, rowId).toString(),
                    title = c.string(MediaStore.Audio.Media.TITLE),
                    displayName = c.string(MediaStore.Audio.Media.DISPLAY_NAME),
                    artist = c.string(MediaStore.Audio.Media.ARTIST),
                    albumArtist = c.string(COL_ALBUM_ARTIST),
                    album = c.string(MediaStore.Audio.Media.ALBUM),
                    track = c.int(MediaStore.Audio.Media.TRACK),
                    discNumber = c.int(COL_DISC_NUMBER),
                    year = c.int(MediaStore.Audio.Media.YEAR),
                    genre = c.string(COL_GENRE),
                    durationMs = c.long(MediaStore.Audio.Media.DURATION),
                    mimeType = c.string(MediaStore.Audio.Media.MIME_TYPE),
                    sizeBytes = c.long(MediaStore.Audio.Media.SIZE),
                    dateAddedSec = c.long(MediaStore.Audio.Media.DATE_ADDED),
                    dateModifiedSec = c.long(MediaStore.Audio.Media.DATE_MODIFIED),
                    folder = c.string(COL_RELATIVE_PATH) ?: MediaStoreMapper.folderFromDataPath(c.string(COL_DATA)),
                    isRecording = c.int(COL_IS_RECORDING) == 1,
                )
            }
        }
        return rows
    }

    private companion object {
        const val VOLUME_EXTERNAL_LEGACY = "external"

        // Literal names: the MediaStore constants are API 30+ and would trip InlinedApi lint.
        const val COL_ALBUM_ARTIST = "album_artist"
        const val COL_DISC_NUMBER = "disc_number"
        const val COL_GENRE = "genre"
        val API30_COLUMNS = listOf(COL_ALBUM_ARTIST, COL_DISC_NUMBER, COL_GENRE)
        const val COL_RELATIVE_PATH = "relative_path" // API 29+
        const val COL_DATA = "_data" // absolute path; the only folder source before API 29
        const val COL_IS_RECORDING = "is_recording" // API 31+

        val BASE_COLUMNS = listOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.TRACK,
            MediaStore.Audio.Media.YEAR,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.MIME_TYPE,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.DATE_ADDED,
            MediaStore.Audio.Media.DATE_MODIFIED,
        )
    }
}

// Absent columns (older API levels) and SQL NULLs both read as null.
private fun Cursor.index(column: String): Int = getColumnIndex(column)
private fun Cursor.string(column: String): String? = index(column).let { if (it < 0 || isNull(it)) null else getString(it) }
private fun Cursor.int(column: String): Int? = index(column).let { if (it < 0 || isNull(it)) null else getInt(it) }
private fun Cursor.long(column: String): Long? = index(column).let { if (it < 0 || isNull(it)) null else getLong(it) }
