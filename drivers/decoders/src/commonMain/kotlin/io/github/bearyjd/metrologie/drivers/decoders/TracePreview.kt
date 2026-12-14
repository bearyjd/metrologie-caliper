package io.github.bearyjd.metrologie.drivers.decoders

import io.github.bearyjd.metrologie.core.model.RawFrame
import io.github.bearyjd.metrologie.drivers.api.Inspector
import io.github.bearyjd.metrologie.drivers.api.bytes

/**
 * The content of a trace as text a person can check before sharing it. This is not decoding: every typed character is
 * shown, including what the decoder would refuse. Key presses form one line per Enter/Tab; each notification is one line.
 */
object TracePreview {
    fun lines(frames: List<RawFrame>): List<String> {
        val lines = ArrayList<String>()
        val typed = StringBuilder()
        var since = 0L
        fun line(nanos: Long, text: String) { lines += "+${nanos / 1_000_000} ms  $text" }
        fun flush() {
            if (typed.isNotEmpty()) line(since, typed.toString())
            typed.clear()
        }
        for (f in frames) {
            val key = KeyInput.fromFrame(f)
            if (key == null) {
                flush()
                val b = f.bytes
                line(f.stamp.bootNanos, "${f.channel.take(8)}  ${f.bytesHex}  ${Inspector.ascii(b)}")
                continue
            }
            if (!key.down) continue
            val shown = when (key.kind) {
                KeyKind.CHAR -> key.char.toString()
                KeyKind.ENTER -> " [Enter]"
                KeyKind.TAB -> " [Tab]"
                KeyKind.F24 -> "[F24]"
                KeyKind.MODIFIER, KeyKind.OTHER -> continue
            }
            if (typed.isEmpty()) since = f.stamp.bootNanos
            typed.append(shown)
            if (key.kind == KeyKind.ENTER || key.kind == KeyKind.TAB) flush()
        }
        flush()
        return lines
    }
}
