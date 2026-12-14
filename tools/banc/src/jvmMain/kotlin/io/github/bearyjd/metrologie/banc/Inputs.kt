package io.github.bearyjd.metrologie.banc

import io.github.bearyjd.metrologie.core.model.ContactMode
import io.github.bearyjd.metrologie.core.model.RawFrame
import io.github.bearyjd.metrologie.drivers.api.RawFrameJsonl
import io.github.bearyjd.metrologie.drivers.decoders.KeyInput
import io.github.bearyjd.metrologie.drivers.decoders.KeyKind
import java.io.File
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** A run that was refused or did something unexpected; the message is for the person at the terminal. */
class ReplayFailure(message: String) : RuntimeException(message)

internal fun fail(message: String): Nothing = throw ReplayFailure(message)

/** Where a trace came from. SYNTHETIC data is invented and yields SIMULATED readings only. */
@Serializable
internal enum class TraceOrigin {
    @SerialName("synthetic") SYNTHETIC,
    @SerialName("captured") CAPTURED,
}

/** One reading of the trace: the technique it answers (for example `len_L`) and the jaws it was taken with. */
@Serializable
internal data class Step(val item: String, val jawMode: ContactMode)

/** What the trace cannot say: the part's template and which item each burst of keys measures, in trace order. */
@Serializable
internal data class Job(
    val name: String,
    val template: String,
    val discrete: Map<String, Int> = emptyMap(),
    /** The unit mode of the caliper. HID has no in-band unit, so only `mm` is accepted. */
    val units: String,
    val traceOrigin: TraceOrigin,
    val steps: List<Step>,
)

/** A trace cut after each Enter or Tab: one chunk per reading, plus the key releases and noise after the last one. */
internal class Trace(val bursts: List<List<RawFrame>>, val rest: List<RawFrame>) {
    val first: RawFrame get() = bursts.first().first()
}

internal fun readJob(file: File): Job {
    val job = try {
        Json.decodeFromString(Job.serializer(), read(file))
    } catch (e: IllegalArgumentException) {
        fail("job ${file.path}: ${e.message}")
    }
    if (job.units != "mm") fail("job ${file.path}: units must be mm, not '${job.units}'")
    if (job.steps.isEmpty()) fail("job ${file.path}: no steps")
    return job
}

internal fun readTrace(file: File, origin: TraceOrigin): Trace {
    val parsed = RawFrameJsonl.decodeAll(read(file))
    if (parsed.errors.isNotEmpty()) fail("trace ${file.path}: ${parsed.errors.joinToString("; ")}")
    val frames = parsed.frames
    if (origin == TraceOrigin.CAPTURED && frames.any { it.meta["synthetic"] == "true" })
        fail("trace ${file.path} is marked synthetic, but the job says it was captured")
    if (frames.map { it.stamp.bootId }.distinct().size > 1) fail("trace ${file.path} spans several boots; its timing cannot be replayed")
    if (frames.zipWithNext().any { (a, b) -> b.stamp.bootNanos < a.stamp.bootNanos }) fail("trace ${file.path}: frames are not in time order")
    if (frames.distinctBy { it.ref }.size != frames.size) fail("trace ${file.path}: a (session, seq) pair appears twice")

    val bursts = ArrayList<List<RawFrame>>()
    var open = ArrayList<RawFrame>()
    for (frame in frames) {
        open += frame
        if (frame.isDown(KeyKind.ENTER, KeyKind.TAB)) {
            bursts += open
            open = ArrayList()
        }
    }
    if (open.any { it.isDown(KeyKind.CHAR, KeyKind.F24) }) fail("trace ${file.path} ends with an unterminated reading")
    if (bursts.isEmpty()) fail("trace ${file.path} holds no reading")
    return Trace(bursts, open)
}

private fun RawFrame.isDown(vararg kinds: KeyKind): Boolean = KeyInput.fromFrame(this).let { it != null && it.down && it.kind in kinds }

private fun read(file: File): String = if (file.isFile) file.readText() else fail("no such file: ${file.path}")
