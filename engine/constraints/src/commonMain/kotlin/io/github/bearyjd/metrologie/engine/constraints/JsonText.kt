package io.github.bearyjd.metrologie.engine.constraints

/** A JSON value that knows where it starts (1-based line and column). kotlinx.serialization drops the position once a value is decoded. */
internal sealed class JsonNode {
    abstract val line: Int
    abstract val column: Int

    class Obj(override val line: Int, override val column: Int, val members: Map<String, Member>) : JsonNode()
    class Arr(override val line: Int, override val column: Int, val items: List<JsonNode>) : JsonNode()
    class Str(override val line: Int, override val column: Int, val value: String) : JsonNode()
    /** The number as written, so that an integer field can refuse `1.0`. */
    class Num(override val line: Int, override val column: Int, val text: String) : JsonNode()
    class Bool(override val line: Int, override val column: Int, val value: Boolean) : JsonNode()
    class Null(override val line: Int, override val column: Int) : JsonNode()

    /** A member's value with the position of its key. */
    class Member(val line: Int, val column: Int, val value: JsonNode)

    val typeName: String
        get() = when (this) {
            is Obj -> "an object"
            is Arr -> "a list"
            is Str -> "a text"
            is Num -> "a number"
            is Bool -> "true/false"
            is Null -> "null"
        }
}

internal class JsonSyntaxException(val line: Int, val column: Int, message: String) : Exception(message)

/** Strict JSON (RFC 8259) reader that keeps positions. Refuses repeated keys, comments and nesting deeper than [MAX_DEPTH]. */
internal class JsonReader(private val s: String) {
    private var i = 0
    private var line = 1
    private var lineStart = 0

    fun read(): JsonNode {
        space()
        val v = value(0)
        space()
        if (i < s.length) fail("unexpected ${shown()} after the end of the document")
        return v
    }

    private fun fail(message: String, line: Int = this.line, column: Int = i - lineStart + 1): Nothing =
        throw JsonSyntaxException(line, column, message)

    private fun shown(): String = if (i >= s.length) "end of file" else "'${s[i]}'"

    private fun space() {
        while (i < s.length) {
            when (s[i]) {
                ' ', '\t' -> i++
                '\n' -> newline()
                '\r' -> if (i + 1 < s.length && s[i + 1] == '\n') i++ else newline()
                else -> return
            }
        }
    }

    private fun newline() { i++; line++; lineStart = i }

    private fun value(depth: Int): JsonNode {
        if (depth > MAX_DEPTH) fail("nested too deeply")
        val l = line
        val c = i - lineStart + 1
        return when {
            i >= s.length -> fail("unexpected end of file, a value was expected")
            s[i] == '{' -> obj(l, c, depth)
            s[i] == '[' -> arr(l, c, depth)
            s[i] == '"' -> JsonNode.Str(l, c, string())
            s[i] == '-' || s[i] in '0'..'9' -> JsonNode.Num(l, c, number())
            word("true") -> JsonNode.Bool(l, c, true)
            word("false") -> JsonNode.Bool(l, c, false)
            word("null") -> JsonNode.Null(l, c)
            else -> fail("unexpected ${shown()}, a value was expected")
        }
    }

    private fun word(w: String): Boolean = s.startsWith(w, i).also { if (it) i += w.length }

    private fun obj(l: Int, c: Int, depth: Int): JsonNode {
        i++
        val members = LinkedHashMap<String, JsonNode.Member>()
        space()
        if (i < s.length && s[i] == '}') { i++; return JsonNode.Obj(l, c, members) }
        while (true) {
            space()
            if (i >= s.length || s[i] != '"') fail("unexpected ${shown()}, a field name in quotes was expected")
            val kl = line
            val kc = i - lineStart + 1
            val key = string()
            space()
            if (i >= s.length || s[i] != ':') fail("unexpected ${shown()}, ':' was expected after \"$key\"")
            i++
            space()
            val v = value(depth + 1)
            members[key]?.let { fail("field \"$key\" is repeated (first on line ${it.line})", kl, kc) }
            members[key] = JsonNode.Member(kl, kc, v)
            space()
            if (i < s.length && s[i] == ',') { i++; continue }
            if (i < s.length && s[i] == '}') { i++; return JsonNode.Obj(l, c, members) }
            fail("unexpected ${shown()}, ',' or '}' was expected (object opened on line $l)")
        }
    }

    private fun arr(l: Int, c: Int, depth: Int): JsonNode {
        i++
        val items = ArrayList<JsonNode>()
        space()
        if (i < s.length && s[i] == ']') { i++; return JsonNode.Arr(l, c, items) }
        while (true) {
            space()
            items += value(depth + 1)
            space()
            if (i < s.length && s[i] == ',') { i++; continue }
            if (i < s.length && s[i] == ']') { i++; return JsonNode.Arr(l, c, items) }
            fail("unexpected ${shown()}, ',' or ']' was expected (list opened on line $l)")
        }
    }

    private fun string(): String {
        val open = i - lineStart + 1
        i++
        val out = StringBuilder()
        while (true) {
            if (i >= s.length) fail("text is not closed", column = open)
            val ch = s[i]
            when {
                ch == '"' -> { i++; return out.toString() }
                ch == '\n' || ch == '\r' -> fail("text is not closed on its line", column = open)
                ch < ' ' -> fail("control character in a text")
                ch != '\\' -> { out.append(ch); i++ }
                else -> {
                    i++
                    when (if (i < s.length) s[i] else ' ') {
                        '"' -> out.append('"')
                        '\\' -> out.append('\\')
                        '/' -> out.append('/')
                        'b' -> out.append('\b')
                        'f' -> out.append('\u000C')
                        'n' -> out.append('\n')
                        'r' -> out.append('\r')
                        't' -> out.append('\t')
                        'u' -> {
                            val hex = if (i + 5 <= s.length) s.substring(i + 1, i + 5) else ""
                            if (hex.length != 4 || !hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) fail("\\u needs four hexadecimal digits")
                            out.append(hex.toInt(16).toChar())
                            i += 4
                        }
                        else -> fail("unknown escape in a text")
                    }
                    i++
                }
            }
        }
    }

    private fun number(): String {
        val start = i
        if (s[i] == '-') i++
        val lead = i
        digits()
        if (i - lead > 1 && s[lead] == '0') fail("a number must not start with 0")
        if (i < s.length && s[i] == '.') { i++; digits() }
        if (i < s.length && (s[i] == 'e' || s[i] == 'E')) {
            i++
            if (i < s.length && (s[i] == '+' || s[i] == '-')) i++
            digits()
        }
        return s.substring(start, i)
    }

    private fun digits() {
        val from = i
        while (i < s.length && s[i] in '0'..'9') i++
        if (i == from) fail("unexpected ${shown()} in a number, a digit was expected")
    }

    private companion object { const val MAX_DEPTH = 16 }
}

/** Writes maps, lists, texts, numbers and booleans as JSON: 2-space indent, one field per line, `\n` line ends, keys in the given order. */
internal fun writeJson(value: Any, out: StringBuilder = StringBuilder(), indent: String = ""): StringBuilder {
    val inner = "$indent  "
    fun <T> block(open: Char, close: Char, items: Collection<T>, item: (T) -> Unit) {
        out.append(open)
        items.forEachIndexed { k, it -> out.append(if (k == 0) "\n" else ",\n").append(inner); item(it) }
        if (items.isNotEmpty()) out.append('\n').append(indent)
        out.append(close)
    }
    when (value) {
        is Map<*, *> -> block('{', '}', value.entries) { (k, v) -> writeText(k as String, out); out.append(": "); writeJson(v!!, out, inner) }
        is List<*> -> block('[', ']', value) { writeJson(it!!, out, inner) }
        is String -> writeText(value, out)
        is Double -> { require(value.isFinite()) { "a template cannot hold the number $value" }; out.append(value) }
        is Int, is Boolean -> out.append(value)
        else -> throw IllegalArgumentException("not a JSON value: $value")
    }
    return out
}

private fun writeText(s: String, out: StringBuilder) {
    out.append('"')
    for (ch in s) when {
        ch == '"' || ch == '\\' -> out.append('\\').append(ch)
        ch < ' ' -> out.append("\\u").append(ch.code.toString(16).padStart(4, '0'))
        else -> out.append(ch)
    }
    out.append('"')
}
