package io.github.bearyjd.metrologie.drivers.decoders

import io.github.bearyjd.metrologie.core.model.FrameKind
import io.github.bearyjd.metrologie.core.model.RawFrame
import io.github.bearyjd.metrologie.drivers.api.TracePolicy
import io.github.bearyjd.metrologie.drivers.api.TraceRole
import io.github.bearyjd.metrologie.drivers.api.Uuids
import io.github.bearyjd.metrologie.drivers.api.bytes
import io.github.bearyjd.metrologie.drivers.api.descriptorChannel

/**
 * The frames a shareable trace may hold: keyboard keys, and the Sylvac channels the decoder needs for readings, each
 * checked against its payload format. Everything else (device information, names, command responses, any channel of
 * an unrecognised device) is excluded; it stays visible in the raw input log for private diagnosis.
 */
object PublicTracePolicy : TracePolicy {
    private val notifications = setOf(FrameKind.NOTIFY, FrameKind.INDICATE)

    /** The characters of a DataSend value line with an optional unit (mm, in, deg, degree sign in UTF-8). */
    private val readingText = "0123456789+-., \r\nmindeg".map { it.code.toByte() }.toSet() + "°".encodeToByteArray().toSet()

    override fun role(frame: RawFrame): TraceRole {
        if (frame.channel == HidWedge.CHANNEL) {
            return if (frame.kind == FrameKind.KEY_DOWN || frame.kind == FrameKind.KEY_UP) TraceRole.READING else TraceRole.EXCLUDED
        }
        val channel = Uuids.normalize(frame.channel)
        val bytes = frame.bytes
        val notified = frame.kind in notifications
        return when {
            channel == Sylvac.SDS_MEASUREMENT && notified && bytes.size == 4 -> TraceRole.READING
            channel == Sylvac.SMS_DATA && notified && bytes.all { it in readingText } -> TraceRole.READING
            channel == Sylvac.SDS_PARAMETERS && (notified || frame.kind == FrameKind.READ_RESPONSE) && bytes.size == 2 -> TraceRole.STATE
            channel == descriptorChannel(Sylvac.SDS_MEASUREMENT) && frame.kind == FrameKind.DESCRIPTOR_READ && bytes.size == 7 -> TraceRole.STATE
            else -> TraceRole.EXCLUDED
        }
    }
}
