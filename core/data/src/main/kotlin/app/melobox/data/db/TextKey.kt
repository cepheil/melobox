package app.melobox.data.db

import java.util.Locale

/**
 * Normalized form of names for grouping, sorting and search. SQLite's NOCASE folds ASCII only,
 * so "Кино" and "КИНО" would be different artists without this.
 */
object TextKey {

    private val whitespace = Regex("\\s+")

    /** Lowercase, ё→е, trimmed, inner whitespace collapsed; null for null or blank input. */
    fun of(text: String?): String? {
        if (text.isNullOrBlank()) return null
        return text.trim()
            .replace(whitespace, " ")
            .lowercase(Locale.ROOT)
            .replace('ё', 'е')
    }
}
