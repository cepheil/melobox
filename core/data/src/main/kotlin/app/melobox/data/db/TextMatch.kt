package app.melobox.data.db

/**
 * In-memory search with the same rules as [FtsQuery]: every query word must start some word of
 * the fields, normalized like [TextKey] (case, ё, whitespace). For filtering lists already on
 * screen (library tabs, the queue) without a database round trip.
 */
class TextMatch private constructor(private val terms: List<String>) {

    /** True when nothing searchable was typed: everything matches. */
    val isEmpty: Boolean get() = terms.isEmpty()

    fun matches(vararg fields: String?): Boolean {
        if (terms.isEmpty()) return true
        val words = fields.flatMap { f -> TextKey.of(f).orEmpty().split(SEPARATORS).filter { it.isNotEmpty() } }
        return terms.all { t -> words.any { it.startsWith(t) } }
    }

    companion object {
        private val SEPARATORS = Regex("[^\\p{L}\\p{N}]+")

        fun of(query: String): TextMatch =
            TextMatch(TextKey.of(query).orEmpty().split(SEPARATORS).filter { it.isNotEmpty() })
    }
}
