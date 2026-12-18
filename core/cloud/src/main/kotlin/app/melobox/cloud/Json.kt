package app.melobox.cloud

/**
 * Just enough JSON for the drives' API answers, without a library: objects become [Map],
 * arrays [List], numbers [Double] or [Long], plus String, Boolean and null.
 */
internal object Json {
    fun parse(text: String): Any? = Parser(text).run { val v = value(); skip(); require(i == s.length) { "trailing data" }; v }

    @Suppress("UNCHECKED_CAST")
    fun obj(text: String): Map<String, Any?> = parse(text) as? Map<String, Any?> ?: error("not a JSON object")

    private class Parser(val s: String) {
        var i = 0

        fun skip() { while (i < s.length && s[i].isWhitespace()) i++ }

        fun value(): Any? {
            skip()
            require(i < s.length) { "unexpected end" }
            return when (val c = s[i]) {
                '{' -> obj()
                '[' -> arr()
                '"' -> str()
                't' -> word("true", true)
                'f' -> word("false", false)
                'n' -> word("null", null)
                else -> if (c == '-' || c.isDigit()) num() else error("unexpected '$c' at $i")
            }
        }

        fun word(w: String, v: Any?): Any? {
            require(s.startsWith(w, i)) { "bad literal at $i" }
            i += w.length
            return v
        }

        fun obj(): Map<String, Any?> {
            val m = LinkedHashMap<String, Any?>()
            i++
            skip()
            if (s[i] == '}') { i++; return m }
            while (true) {
                skip()
                val k = str()
                skip()
                require(s[i] == ':') { "':' expected at $i" }
                i++
                m[k] = value()
                skip()
                when (s[i++]) {
                    ',' -> continue
                    '}' -> return m
                    else -> error("',' or '}' expected at ${i - 1}")
                }
            }
        }

        fun arr(): List<Any?> {
            val l = ArrayList<Any?>()
            i++
            skip()
            if (s[i] == ']') { i++; return l }
            while (true) {
                l += value()
                skip()
                when (s[i++]) {
                    ',' -> continue
                    ']' -> return l
                    else -> error("',' or ']' expected at ${i - 1}")
                }
            }
        }

        fun str(): String {
            require(s[i] == '"') { "string expected at $i" }
            i++
            val b = StringBuilder()
            while (true) {
                val c = s[i++]
                when (c) {
                    '"' -> return b.toString()
                    '\\' -> when (val e = s[i++]) {
                        'n' -> b.append('\n'); 't' -> b.append('\t'); 'r' -> b.append('\r')
                        'b' -> b.append('\b'); 'f' -> b.append('\u000c')
                        'u' -> { b.append(s.substring(i, i + 4).toInt(16).toChar()); i += 4 }
                        else -> b.append(e)
                    }
                    else -> b.append(c)
                }
            }
        }

        fun num(): Any {
            val start = i
            while (i < s.length && (s[i].isDigit() || s[i] in "+-.eE")) i++
            val t = s.substring(start, i)
            return t.toLongOrNull() ?: t.toDouble()
        }
    }
}

@Suppress("UNCHECKED_CAST")
internal fun Map<String, Any?>.obj(k: String): Map<String, Any?>? = this[k] as? Map<String, Any?>

@Suppress("UNCHECKED_CAST")
internal fun Map<String, Any?>.list(k: String): List<Map<String, Any?>> = (this[k] as? List<Any?>).orEmpty().filterIsInstance<Map<String, Any?>>()

internal fun Map<String, Any?>.str(k: String): String? = this[k] as? String

internal fun Map<String, Any?>.long(k: String): Long? = when (val v = this[k]) {
    is Long -> v
    is Double -> v.toLong()
    is String -> v.toLongOrNull()
    else -> null
}
