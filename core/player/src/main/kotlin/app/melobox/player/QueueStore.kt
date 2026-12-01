package app.melobox.player

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first

/** The queue as it was when playback last stopped; restored paused on the next launch. */
data class SavedQueue(
    val items: List<PlayItem>,
    val albumInOrder: Boolean,
    val index: Int,
    val positionMs: Long,
    val shuffle: Boolean,
    val repeat: RepeatMode,
)

private val Context.queueDataStore: DataStore<Preferences> by preferencesDataStore(name = "playback_state")

class QueueStore(private val store: DataStore<Preferences>) {

    constructor(context: Context) : this(context.applicationContext.queueDataStore)

    /** Writes the whole queue; call when the queue itself changes. */
    suspend fun saveQueue(items: List<PlayItem>, albumInOrder: Boolean) {
        store.edit {
            it[ITEMS] = QueueCodec.encode(items)
            it[ALBUM_IN_ORDER] = albumInOrder
        }
    }

    /** Cheap: only where in the queue we are. Called often. */
    suspend fun savePosition(index: Int, positionMs: Long, shuffle: Boolean, repeat: RepeatMode) {
        store.edit {
            it[INDEX] = index
            it[POSITION] = positionMs
            it[SHUFFLE] = shuffle
            it[REPEAT] = repeat.name
        }
    }

    suspend fun load(): SavedQueue? {
        val p = store.data.first()
        val items = p[ITEMS]?.let(QueueCodec::decode).orEmpty()
        if (items.isEmpty()) return null
        return SavedQueue(
            items = items,
            albumInOrder = p[ALBUM_IN_ORDER] ?: false,
            index = (p[INDEX] ?: 0).coerceIn(0, items.lastIndex),
            positionMs = (p[POSITION] ?: 0).coerceAtLeast(0),
            shuffle = p[SHUFFLE] ?: false,
            repeat = p[REPEAT]?.let { runCatching { RepeatMode.valueOf(it) }.getOrNull() } ?: RepeatMode.OFF,
        )
    }

    private companion object {
        val ITEMS = stringPreferencesKey("queue_items")
        val ALBUM_IN_ORDER = booleanPreferencesKey("queue_album_in_order")
        val INDEX = intPreferencesKey("queue_index")
        val POSITION = longPreferencesKey("queue_position_ms")
        val SHUFFLE = booleanPreferencesKey("queue_shuffle")
        val REPEAT = stringPreferencesKey("queue_repeat")
    }
}

/** Plain-text queue encoding; separators are ASCII control characters that never occur in tags. */
object QueueCodec {
    private const val FIELD = '\u001F'
    private const val ITEM = '\u001E'

    fun encode(items: List<PlayItem>): String = items.joinToString(ITEM.toString()) { i ->
        listOf(i.id.toString(), i.uri, i.title, i.artist.orEmpty(), i.album.orEmpty(), i.artUri.orEmpty()).joinToString(FIELD.toString()) { it.replace(FIELD, ' ').replace(ITEM, ' ') }
    }

    fun decode(s: String): List<PlayItem> = if (s.isEmpty()) emptyList() else s.split(ITEM).mapNotNull { line ->
        val f = line.split(FIELD)
        // 5 fields: queues saved before cloud tracks had a cover field.
        if (f.size != 5 && f.size != 6) return@mapNotNull null
        val id = f[0].toLongOrNull() ?: return@mapNotNull null
        PlayItem(id, f[1], f[2], f[3].ifEmpty { null }, f[4].ifEmpty { null }, f.getOrNull(5)?.ifEmpty { null })
    }
}
