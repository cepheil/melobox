package app.melobox.data.db

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FtsQueryTest {

    @Test
    fun wordsBecomeNormalizedPrefixTerms() {
        assertEquals("ежик* в* тумане*", FtsQuery.build("  Ёжик В тумане "))
    }

    @Test
    fun syntaxCharactersAndOperatorsAreNeutralized() {
        // Lowercasing turns OR/NOT/NEAR into plain words: FTS operators are uppercase only.
        assertEquals("a* or* b* not* c*", FtsQuery.build("\"a\" OR b* -NOT :c"))
    }

    @Test
    fun nothingSearchableGivesNull() {
        assertNull(FtsQuery.build(""))
        assertNull(FtsQuery.build(" *-\"() "))
    }

    @Test
    fun textKeyNormalizes() {
        assertEquals("елка новогодняя", TextKey.of("  ЁЛКА\t Новогодняя "))
        assertNull(TextKey.of("   "))
        assertNull(TextKey.of(null))
    }
}
