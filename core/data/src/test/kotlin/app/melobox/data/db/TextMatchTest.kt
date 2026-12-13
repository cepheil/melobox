package app.melobox.data.db

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TextMatchTest {

    @Test
    fun everyWordIsAPrefixOfSomeWordInAnyField() {
        val m = TextMatch.of("кин груп")
        assertTrue(m.matches("Группа крови", "Кино"))
        assertFalse(m.matches("Группа крови", "Аквариум"))
    }

    @Test
    fun caseAndYoAndPunctuationDoNotMatter() {
        assertTrue(TextMatch.of("ЁЛКИ").matches("Елки во дворе"))
        assertTrue(TextMatch.of("ac/dc").matches("AC/DC — Back in Black"))
        assertFalse(TextMatch.of("ино").matches("Кино"))
    }

    @Test
    fun blankQueryMatchesEverything() {
        val m = TextMatch.of("  – ")
        assertTrue(m.isEmpty)
        assertTrue(m.matches(null))
    }
}
