package io.github.bearyjd.metrologie.export

import kotlin.math.abs
import kotlin.math.round

/** Deterministic number and text helpers (no locale, no scientific notation). */
internal object Fmt {
    /** Fixed-point with at most [decimals] places, trailing zeros trimmed: 60.12, 10.985, 0, -3.5. */
    fun num(v: Double, decimals: Int = 6): String {
        require(v.isFinite() && abs(v) < 1e12) { "cannot format $v" }
        var scale = 1L
        repeat(decimals) { scale *= 10 }
        val scaled = round(abs(v) * scale).toLong()
        val int = scaled / scale
        val frac = (scaled % scale).toString().padStart(decimals, '0').trimEnd('0')
        val body = if (frac.isEmpty()) "$int" else "$int.$frac"
        return if (v < 0 && scaled != 0L) "-$body" else body
    }

    fun hex(bytes: ByteArray): String = bytes.joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }

    fun xmlEscape(s: String): String = buildString {
        for (c in s) when (c) {
            '&' -> append("&amp;"); '<' -> append("&lt;"); '>' -> append("&gt;"); '"' -> append("&quot;"); '\'' -> append("&apos;")
            else -> append(c)
        }
    }

    /** Replace characters that break a one-line comment or a DXF/CSV field. */
    fun oneLine(s: String): String = buildString { for (c in s) append(if (c.isISOControl() || c == '\u2028' || c == '\u2029') ' ' else c) }
}

/** Growable little-endian byte buffer. */
internal class ByteSink(initial: Int = 1024) {
    private var buf = ByteArray(initial)
    var size = 0
        private set

    private fun ensure(extra: Int) {
        if (size + extra > buf.size) buf = buf.copyOf(maxOf(buf.size * 2, size + extra))
    }

    fun u8(v: Int) { ensure(1); buf[size++] = v.toByte() }
    fun u16(v: Int) { u8(v); u8(v ushr 8) }
    fun u32(v: Long) { u16((v and 0xffff).toInt()); u16(((v ushr 16) and 0xffff).toInt()) }
    fun f32(v: Float) { u32(v.toRawBits().toLong() and 0xffffffffL) }
    fun bytes(b: ByteArray) { ensure(b.size); b.copyInto(buf, size); size += b.size }
    fun ascii(s: String) = bytes(s.encodeToByteArray())
    /** The bytes written; the buffer itself when it is exactly full, so do not write after this. */
    fun toByteArray(): ByteArray = if (size == buf.size) buf else buf.copyOf(size)
}

/** Minimal deterministic pretty JSON writer: keys in insertion order, 2-space indent, LF, trailing newline. */
internal object JsonOut {
    /** A pre-formatted JSON number (used for exact decimals). */
    class Raw(val text: String)

    fun write(value: Any?): String = StringBuilder().also { emit(it, value, 0) }.append('\n').toString()

    fun str(s: String): String = buildString {
        append('"')
        for (c in s) when {
            c == '"' -> append("\\\""); c == '\\' -> append("\\\\"); c == '\n' -> append("\\n"); c == '\r' -> append("\\r"); c == '\t' -> append("\\t")
            c.code < 0x20 -> append("\\u").append(c.code.toString(16).padStart(4, '0'))
            else -> append(c)
        }
        append('"')
    }

    private fun emit(sb: StringBuilder, v: Any?, depth: Int) {
        val pad = "  ".repeat(depth + 1)
        val end = "  ".repeat(depth)
        when (v) {
            null -> sb.append("null")
            is Boolean -> sb.append(v)
            is Int, is Long -> sb.append(v.toString())
            is Double -> sb.append(Fmt.num(v, 9))
            is Raw -> sb.append(v.text)
            is String -> sb.append(str(v))
            is Enum<*> -> sb.append(str(v.name))
            is Map<*, *> -> if (v.isEmpty()) sb.append("{}") else {
                sb.append("{\n")
                v.entries.forEachIndexed { i, (k, x) ->
                    sb.append(pad).append(str(k.toString())).append(": "); emit(sb, x, depth + 1)
                    sb.append(if (i < v.size - 1) ",\n" else "\n")
                }
                sb.append(end).append('}')
            }
            is List<*> -> if (v.isEmpty()) sb.append("[]") else {
                sb.append("[\n")
                v.forEachIndexed { i, x -> sb.append(pad); emit(sb, x, depth + 1); sb.append(if (i < v.size - 1) ",\n" else "\n") }
                sb.append(end).append(']')
            }
            else -> throw IllegalArgumentException("unsupported JSON value ${v::class}")
        }
    }
}
