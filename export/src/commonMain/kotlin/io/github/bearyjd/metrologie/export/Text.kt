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

    /** Replace characters that break a one-line comment or a DXF field: every control character and the Unicode line separators. */
    fun oneLine(s: String): String = s.map { if (it.isISOControl() || it == '\u2028' || it == '\u2029') ' ' else it }.joinToString("")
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

    /** The decimal digits of a non-negative [v], as ASCII. */
    fun digits(v: Long) {
        require(v >= 0) { "digits of a negative number" }
        if (v < 10) { u8('0'.code + v.toInt()); return }
        var n = 0; var x = v
        while (x != 0L) { n++; x /= 10 }
        ensure(n)
        x = v
        for (i in size + n - 1 downTo size) { buf[i] = ('0'.code + (x % 10).toInt()).toByte(); x /= 10 }
        size += n
    }

    /**
     * The text of `Fmt.num(v, 6)` as ASCII, written without making a String (tested to be the same text). The model part of a
     * case 3MF holds about a million of these numbers.
     */
    fun num6(v: Double) {
        require(v.isFinite() && abs(v) < 1e12) { "cannot format $v" }
        val scaled = round(abs(v) * 1_000_000L).toLong()
        if (v < 0 && scaled != 0L) u8('-'.code)
        digits(scaled / 1_000_000L)
        var frac = (scaled % 1_000_000L).toInt()
        if (frac == 0) return
        u8('.'.code)
        var div = 100_000
        while (frac != 0) { u8('0'.code + frac / div); frac %= div; div /= 10 }
    }

    /** CRC-32 of the bytes written from [from] on, read in place (no copy of them is made). */
    fun crc32From(from: Int): Long {
        require(from in 0..size) { "crc32From($from) of $size bytes" }
        return Crc32.of(buf, from, size)
    }

    /** Overwrites the four bytes at [at] (already written) with [v], little-endian: for a field whose value is only known later. */
    fun patchU32(at: Int, v: Long) {
        require(at >= 0 && at + 4 <= size) { "patchU32($at) of $size bytes" }
        for (k in 0 until 4) buf[at + k] = (v ushr (8 * k)).toByte()
    }

    /** The bytes written so far may fill the sink exactly: true when [toByteArray] would hand out the sink's own array without a copy. */
    val exactlyFull: Boolean get() = size == buf.size

    /** The bytes written. A sink that is exactly full hands out its own array (no copy); any later write moves the sink to a new one. */
    fun toByteArray(): ByteArray = if (size == buf.size) buf else buf.copyOf(size)
}

/** Lengths of what [ByteSink.digits] and [ByteSink.num6] write, so a writer can allocate the exact size first (tested against both). */
internal object TextLength {
    /** The number of bytes `ByteSink.digits(v)` writes. */
    fun digits(v: Long): Int {
        require(v >= 0) { "digits of a negative number" }
        var n = 1; var x = v / 10
        while (x != 0L) { n++; x /= 10 }
        return n
    }

    /** The number of bytes `ByteSink.num6(v)` writes. */
    fun num6(v: Double): Int {
        require(v.isFinite() && abs(v) < 1e12) { "cannot format $v" }
        val scaled = round(abs(v) * 1_000_000L).toLong()
        var n = digits(scaled / 1_000_000L)
        if (v < 0 && scaled != 0L) n++
        var frac = (scaled % 1_000_000L).toInt()
        if (frac == 0) return n
        var places = 6
        while (frac % 10 == 0) { places--; frac /= 10 }
        return n + 1 + places
    }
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
