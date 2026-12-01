package app.melobox.player

import org.junit.Assert.assertEquals
import org.junit.Test

class QueueCodecTest {

    @Test
    fun roundTripKeepsAllFieldsIncludingNulls() {
        val items = listOf(
            PlayItem(1, "content://media/external_primary/audio/media/1", "Группа крови", "Кино", "Группа крови"),
            PlayItem(2, "content://media/6ef7-b802/audio/media/2", "Untitled", null, null),
        )
        assertEquals(items, QueueCodec.decode(QueueCodec.encode(items)))
    }

    @Test
    fun separatorsInsideTagsCannotBreakTheQueue() {
        val items = listOf(PlayItem(3, "content://x/3", "Bad\u001Ftitle\u001E", "A", "B"))
        val back = QueueCodec.decode(QueueCodec.encode(items))
        assertEquals(1, back.size)
        assertEquals("Bad title ", back.single().title)
    }

    @Test
    fun emptyAndBrokenInputGiveEmptyOrSkippedItems() {
        assertEquals(emptyList<PlayItem>(), QueueCodec.decode(""))
        assertEquals(emptyList<PlayItem>(), QueueCodec.decode("garbage"))
    }
}
