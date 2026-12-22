package claimslint

/**
 * The string literals of a Kotlin or Java source, comments and code left out. Literals joined by `+` make one
 * [ClaimsLint.Chunk], so a sentence split over lines is read whole. `${...}` reads as `{}`; literals inside it are read too.
 */
internal class KotlinLiterals(private val src: String) {
    private var at = 0
    private var line = 1
    private val out = ArrayList<ClaimsLint.Chunk>()

    /** The literal still open to a `+` continuation. */
    private var pending: ClaimsLint.Text? = null
    private var plus = false

    fun read(): List<ClaimsLint.Chunk> {
        code(inTemplate = false)
        flush()
        return out
    }

    private fun flush() {
        pending?.let { out += it.chunk() }
        pending = null
        plus = false
    }

    private fun peek(s: String) = src.startsWith(s, at)

    private fun take(): Char {
        val c = src[at++]
        if (c == '\n') line++
        return c
    }

    private fun code(inTemplate: Boolean) {
        var depth = 0
        while (at < src.length) {
            when {
                peek("//") -> while (at < src.length && src[at] != '\n') at++
                peek("/*") -> blockComment()
                peek("\"") -> literal()
                peek("'") -> { flush(); charLiteral() }
                else -> {
                    val c = take()
                    if (c.isWhitespace()) continue
                    if (c == '+' && pending != null && !plus) { plus = true; continue }
                    flush()
                    if (c == '{') depth++
                    if (c == '}') {
                        if (inTemplate && depth == 0) return
                        depth--
                    }
                }
            }
        }
    }

    private fun blockComment() {
        var depth = 0
        while (at < src.length) {
            when {
                peek("/*") -> { depth++; at += 2 }
                peek("*/") -> { depth--; at += 2; if (depth == 0) return }
                else -> take()
            }
        }
    }

    private fun charLiteral() {
        take()
        while (at < src.length) {
            val c = take()
            if (c == '\\' && at < src.length) take() else if (c == '\'' || c == '\n') return
        }
    }

    private fun literal() {
        val raw = peek("\"\"\"")
        val quote = if (raw) "\"\"\"" else "\""
        val joined = pending?.takeIf { plus }
        if (joined == null) flush()
        val text = joined ?: ClaimsLint.Text()
        pending = null
        plus = false
        at += quote.length
        while (at < src.length && !peek(quote)) {
            when {
                !raw && peek("\\u") && at + 6 <= src.length -> {
                    text.add(src.substring(at + 2, at + 6).toIntOrNull(16)?.toChar() ?: ' ', line)
                    at += 6
                }
                !raw && peek("\\") && at + 1 < src.length -> {
                    at++
                    val c = take()
                    text.add(if (c == 'n' || c == 't' || c == 'r') ' ' else c, line)
                }
                peek("\${") -> {
                    text.add('{', line)
                    text.add('}', line)
                    at += 2
                    code(inTemplate = true)
                    flush()
                }
                else -> {
                    val on = line
                    text.add(take(), on)
                }
            }
        }
        at += quote.length
        // A raw string may end in quotes of its own ("""a "b"""").
        while (raw && peek("\"")) at++
        pending = text
    }
}
