package claimslint

/**
 * Matcher of the claims lint (BACKLOG E1-3, MVP AC-21): the prohibited claims of docs/MVP.md section 6.2, looked for in
 * Kotlin string literals, Android string resources and Markdown. Plain Kotlin with no Gradle types, so it is tested alone.
 *
 * It is a wording net, not a proof: a claim phrased some other way, or assembled at run time from separate pieces, passes.
 * A legitimate disclaimer is let through only by [Allowed] (one file, one exact sentence), never by a weaker pattern.
 */
object ClaimsLint {
    class Rule(val id: String, pattern: String) {
        val regex = Regex(pattern, RegexOption.IGNORE_CASE)
    }

    /** Text as a reader sees it, with the source line of every character. */
    class Chunk(val text: String, private val lines: IntArray) {
        fun lineAt(index: Int): Int = lines[index]
    }

    data class Finding(val path: String, val line: Int, val rule: String, val match: String, val context: String) {
        override fun toString() = "$path:$line: [$rule] \"$match\" in: $context"
    }

    /** One reviewed exception: [phrase] may appear in [path] although it holds a prohibited term. */
    data class Allowed(val path: String, val phrase: String, val reason: String)

    data class Result(val findings: List<Finding>, val unused: List<Allowed>)

    // Within one sentence; a full stop followed by a digit is a decimal point.
    private const val SPAN = """(?:[^.!?]|\.(?=\d)){0,60}?"""
    private const val SENSING = """(?:\bscan(?:s|ned|ning|ners?)?\b|\bdepths?\b|(?-i:\bAR\b)|\bARCore\b|\baugmented[- ]reality\b|\bLiDAR\b)"""
    private const val EXACTNESS = """(?:\baccura(?:te|tely|cy|cies)\b|\bprecis(?:e|ely|ion)\b|±|\+/-)"""

    val rules: List<Rule> = listOf(
        Rule("professional", """\bprofessional(?:ly)?\b"""),
        Rule("industrial", """\bindustrial(?:ly)?\b|\bindustry[- ]?grade\b"""),
        Rule("traceable", """\btraceab(?:le|ility)\b"""),
        Rule("calibrated", """\bcalibrated\b"""),
        Rule("certified", """\bcertif(?:y|ies|ied|icate|icates|ication)\b"""),
        Rule("metrology-grade", """\bmetrology[- ]?grade\b"""),
        Rule(
            "sub-0.01 mm",
            """\bsub[- ]?0?[.,]01(?!\d)|\bsub[- ]?(?:10|ten)[- ]?(?:µm|μm|um\b|microns?|micrometres?|micrometers?)""" +
                """|\b(?:accura(?:te|cy)|precise|precision) (?:to|of) (?:within )?(?:about )?(?:±|\+/-)? ?0?[.,]0\d* ?mm""",
        ),
        Rule("scan/depth/AR accuracy", "$SENSING$SPAN$EXACTNESS|$EXACTNESS$SPAN$SENSING"),
        Rule("press fit", """\bpress[- ]?fit(?:s|ted|ting)?\b"""),
        Rule("bearing seat", """\bbearing[- ]?seats?\b"""),
        Rule("tight sliding fit", """\btight[- ]sliding[- ]fits?\b"""),
        Rule("IT7-IT9", """(?-i:\bIT[- ]?0?[7-9]\b)"""),
        Rule("any caliper", """\b(?:any|every|all) (?:bluetooth|ble)[- ](?:digital )?calipers?\b|\bworks? with (?:any|all|every) (?:[\w-]+ ){0,3}?calipers?\b"""),
        Rule("reverse-engineer any object", """\breverse[- ]?engineer(?:s|ed|ing)? (?:any|every)(?:thing)?\b"""),
        Rule(
            "standard compliance",
            """\bcomplian(?:t|ce)\b|\bcompl(?:y|ies|ied|ying) with\b|\bconform(?:s|ed|ing|ance|ity)? (?:to|with)\b""" +
                """|\bmeets (?:the )?(?:ISO|DIN|ASME|ANSI)\b""",
        ),
        Rule(
            "model done/complete",
            """\b(?:model|part|design|case) (?:is )?(?:now )?(?:done|completed?)\b|\bstatus:? (?:is )?(?:done|completed?)\b""",
        ),
    )

    /** Lints one file. [path] picks the reader: `.kt`/`.java`, `.xml`, anything else is read as Markdown/plain text. */
    fun chunks(path: String, source: String): List<Chunk> = when {
        path.endsWith(".kt") || path.endsWith(".java") -> KotlinLiterals(source).read()
        path.endsWith(".xml") -> xmlStrings(source)
        else -> paragraphs(source)
    }

    fun lint(files: Map<String, String>, allowed: List<Allowed>): Result {
        val used = HashSet<Allowed>()
        val findings = ArrayList<Finding>()
        for ((path, source) in files.toSortedMap()) {
            for (chunk in chunks(path, source)) {
                // Where each exception of this file stands in this chunk.
                val spans = allowed.filter { it.path == path }.flatMap { a ->
                    val phrase = normalisePhrase(a.phrase)
                    generateSequence(chunk.text.indexOf(phrase).takeIf { it >= 0 }) { from ->
                        chunk.text.indexOf(phrase, from + 1).takeIf { it >= 0 }
                    }.map { a to (it until it + phrase.length) }.toList()
                }
                for (rule in rules) for (m in rule.regex.findAll(chunk.text)) {
                    val covering = spans.filter { (_, span) -> m.range.first in span && m.range.last in span }
                    if (covering.isNotEmpty()) {
                        covering.forEach { used += it.first }
                    } else {
                        val context = chunk.text.substring((m.range.first - 40).coerceAtLeast(0), (m.range.last + 41).coerceAtMost(chunk.text.length))
                        findings += Finding(path, chunk.lineAt(m.range.first), rule.id, m.value, context.trim())
                    }
                }
            }
        }
        return Result(findings.sortedWith(compareBy({ it.path }, { it.line })), allowed.filterNot { it in used })
    }

    /** Allow-list lines are `path | exact phrase | reason`; blank lines and `#` comments are skipped. */
    fun parseAllowList(text: String): List<Allowed> = text.lines().mapIndexedNotNull { index, raw ->
        val line = raw.trim()
        if (line.isEmpty() || line.startsWith("#")) return@mapIndexedNotNull null
        val parts = line.split(" | ").map { it.trim() }
        require(parts.size == 3 && parts.none { it.isEmpty() }) { "allow-list line ${index + 1}: expected 'path | exact phrase | reason'" }
        // A bare term would switch a rule off for a whole file.
        require(normalisePhrase(parts[1]).split(' ').size >= 5) { "allow-list line ${index + 1}: quote the sentence, at least five words" }
        Allowed(parts[0], parts[1], parts[2])
    }

    private fun normalisePhrase(phrase: String): String = Text().apply { phrase.forEach { add(it, 1) } }.chunk().text

    /** Builds a [Chunk]: one space for any run of white space, plain hyphens, no invisible characters. */
    internal class Text {
        private val text = StringBuilder()
        private val lines = ArrayList<Int>()
        val isEmpty get() = text.isEmpty()

        fun add(c: Char, line: Int) {
            val out = when {
                c == '\u00AD' || c in '\u200B'..'\u200D' || c == '\uFEFF' -> return
                c.isWhitespace() || c == '\u00A0' || c == '\u2007' || c == '\u202F' -> ' '
                c in '\u2010'..'\u2015' || c == '\u2212' -> '-'
                else -> c
            }
            if (out == ' ' && (text.isEmpty() || text.last() == ' ')) return
            text.append(out)
            lines += line
        }

        /** An underscore at the edge of a word is emphasis, and would hide the word from `\b`; one inside an identifier stays. */
        fun chunk(): Chunk {
            val kept = text.indices.filter { i ->
                text[i] != '_' || (text.getOrNull(i - 1)?.isLetterOrDigit() == true && text.getOrNull(i + 1)?.isLetterOrDigit() == true)
            }
            val out = buildString { kept.forEach { append(text[it]) } }
            return Chunk(out.trimEnd(), IntArray(kept.size) { lines[kept[it]] })
        }
    }

    /** Markdown: a paragraph is one chunk, so a claim broken over two lines is still seen. `*` and backticks are dropped here. */
    private fun paragraphs(source: String): List<Chunk> {
        val out = ArrayList<Chunk>()
        var current = Text()
        source.lines().forEachIndexed { i, line ->
            if (line.isBlank()) {
                if (!current.isEmpty) out += current.chunk()
                current = Text()
            } else {
                line.forEach { if (it != '*' && it != '`') current.add(it, i + 1) }
                current.add(' ', i + 1)
            }
        }
        if (!current.isEmpty) out += current.chunk()
        return out
    }

    private val xmlComment = Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL)
    private val xmlElement = Regex("""<(string|item)\b[^>]*?(?<!/)>(.*?)</\1>""", RegexOption.DOT_MATCHES_ALL)
    private val xmlToken = Regex("""<!\[CDATA\[|]]>|<[^>]*>|&#x([0-9a-fA-F]+);|&#(\d+);|&(amp|lt|gt|quot|apos);|\\u([0-9a-fA-F]{4})|\\[nt]|\\(.)""")

    /** Android resources: the text of each `<string>` and `<item>`, without comments or inline markup. */
    private fun xmlStrings(source: String): List<Chunk> {
        val clean = xmlComment.replace(source) { m -> m.value.filter { it == '\n' } }
        return xmlElement.findAll(clean).map { element ->
            val body = element.groups[2]!!
            var line = 1 + clean.substring(0, body.range.first).count { it == '\n' }
            val text = Text()
            var at = 0
            fun plain(until: Int) {
                while (at < until) {
                    val c = body.value[at++]
                    text.add(c, line)
                    if (c == '\n') line++
                }
            }
            for (t in xmlToken.findAll(body.value)) {
                plain(t.range.first)
                val (hex, dec, named, unicode, escaped) = t.destructured
                when {
                    hex.isNotEmpty() -> text.add(hex.toInt(16).toChar(), line)
                    dec.isNotEmpty() -> text.add(dec.toInt().toChar(), line)
                    named.isNotEmpty() -> text.add(mapOf("amp" to '&', "lt" to '<', "gt" to '>', "quot" to '"', "apos" to '\'').getValue(named), line)
                    unicode.isNotEmpty() -> text.add(unicode.toInt(16).toChar(), line)
                    escaped.isNotEmpty() -> text.add(escaped[0], line)
                    t.value == "\\n" || t.value == "\\t" -> text.add(' ', line)
                }
                line += t.value.count { it == '\n' }
                at = t.range.last + 1
            }
            plain(body.value.length)
            text.chunk()
        }.toList()
    }
}
