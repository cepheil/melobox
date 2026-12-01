package app.melobox.data.db

/** Builds FTS4 MATCH expressions from free user input. */
object FtsQuery {

    private val separators = Regex("[^\\p{L}\\p{N}]+")

    /**
     * Every word becomes a prefix term ("кин" finds "Кино"), all words must match.
     * Input is normalized like the indexed keys ([TextKey]), and FTS syntax characters
     * (quotes, `*`, `-`, `:`) are stripped, so input can't break the query.
     * Returns null when nothing searchable is left.
     */
    fun build(input: String): String? {
        val terms = TextKey.of(input).orEmpty().split(separators).filter { it.isNotEmpty() }
        if (terms.isEmpty()) return null
        return terms.joinToString(" ") { "$it*" }
    }
}
