package io.github.bearyjd.metrologie.drivers.decoders

import io.github.bearyjd.metrologie.core.model.ClockStamp
import io.github.bearyjd.metrologie.core.model.Decimal
import io.github.bearyjd.metrologie.core.model.FrameKind
import io.github.bearyjd.metrologie.core.model.InstrumentId
import io.github.bearyjd.metrologie.core.model.Magnitude
import io.github.bearyjd.metrologie.core.model.RawFrame
import io.github.bearyjd.metrologie.drivers.api.DecodedEvent
import io.github.bearyjd.metrologie.drivers.api.Decoded
import io.github.bearyjd.metrologie.drivers.api.Hex
import io.github.bearyjd.metrologie.drivers.api.ProtocolDecoder
import kotlin.time.Instant

internal fun stampAt(ms: Long, boot: String = "b") = ClockStamp(boot, ms * 1_000_000, Instant.fromEpochMilliseconds(1_796_000_000_000 + ms))

internal fun frame(channel: String, hex: String, ms: Long = 0, seq: Long = 1, kind: FrameKind = FrameKind.NOTIFY, meta: Map<String, String> = emptyMap()) =
    RawFrame(InstrumentId("i"), "s", seq, channel, kind, Hex.decode(hex)!!.let { Hex.encode(it) }, stampAt(ms), meta)

/** Runs [frames] through [d] from its initial state; returns all events. */
internal fun <S> run(d: ProtocolDecoder<S>, frames: List<RawFrame>): List<DecodedEvent> {
    var s = d.initialState()
    val out = ArrayList<DecodedEvent>()
    for (f in frames) { val r: Decoded<S> = d.decode(s, f); s = r.state; out += r.events }
    return out
}

internal fun DecodedEvent.Reading.mmText(): String = (value!!.magnitude as Magnitude.Exact).d.toString()
internal fun DecodedEvent.Reading.exact(): Decimal = (value!!.magnitude as Magnitude.Exact).d
