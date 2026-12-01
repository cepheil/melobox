package app.melobox.storage

import org.junit.Assert.assertEquals
import org.junit.Test

class SafeNameTest {
    @Test
    fun reservedCharactersAreReplacedForFatCards() {
        assertEquals("AC_DC", MusicStorage.safeName("AC/DC"))
        assertEquals("What_ (Remix)", MusicStorage.safeName("What? (Remix)"))
        assertEquals("a_b_c_d_e_f", MusicStorage.safeName("a:b*c\"d<e|f"))
    }

    @Test
    fun trailingDotsAndBlankNamesAreFixed() {
        assertEquals("Vol. 2", MusicStorage.safeName("Vol. 2..."))
        assertEquals("_", MusicStorage.safeName("   "))
        assertEquals(100, MusicStorage.safeName("x".repeat(300)).length)
    }

    @Test
    fun cyrillicStaysAsIs() {
        assertEquals("Кино — Группа крови", MusicStorage.safeName("Кино — Группа крови"))
    }
}
