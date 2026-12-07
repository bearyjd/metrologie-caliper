package io.github.bearyjd.metrologie.drivers.decoders

import io.github.bearyjd.metrologie.core.model.Decimal
import io.github.bearyjd.metrologie.core.model.Dimension
import io.github.bearyjd.metrologie.core.model.InstrumentCapability
import io.github.bearyjd.metrologie.core.model.InstrumentProfile
import io.github.bearyjd.metrologie.core.model.InstrumentType
import io.github.bearyjd.metrologie.core.model.Magnitude
import io.github.bearyjd.metrologie.core.model.Quantity
import io.github.bearyjd.metrologie.core.model.RawFrame
import io.github.bearyjd.metrologie.core.model.TransportKind
import io.github.bearyjd.metrologie.drivers.api.Advert
import io.github.bearyjd.metrologie.drivers.api.AdvertMatcher
import io.github.bearyjd.metrologie.drivers.api.ChannelRef
import io.github.bearyjd.metrologie.drivers.api.Decoded
import io.github.bearyjd.metrologie.drivers.api.DecodedEvent
import io.github.bearyjd.metrologie.drivers.api.DiagLevel
import io.github.bearyjd.metrologie.drivers.api.GattSnapshot
import io.github.bearyjd.metrologie.drivers.api.ProtocolDecoder
import io.github.bearyjd.metrologie.drivers.api.ReadingKind
import io.github.bearyjd.metrologie.drivers.api.SetupPlan
import io.github.bearyjd.metrologie.drivers.api.Uuids
import io.github.bearyjd.metrologie.drivers.api.bytes

/** ADR-0007 families. */
enum class DriverFamily { F1_HID_WEDGE, F2_VENDOR_GATT, F3_OPEN_PROFILE, PROFILE, MANUAL }

/**
 * One driver known to the registry. [matchers] are advert-level (name prefix, service UUID, service data); a
 * [fingerprint] over the connected GATT table guards against false positives (BLUETOOTH_PROTOCOLS section 7).
 */
class DriverEntry(
    val driverId: String,
    val family: DriverFamily,
    val protocolId: String,
    val transport: TransportKind,
    val make: String?,
    val type: InstrumentType,
    val capabilities: Set<InstrumentCapability>,
    val matchers: List<AdvertMatcher>,
    /** HID devices have no distinguishing advert; any advert of [transport] is a (weak) candidate. */
    val acceptAnyOfTransport: Boolean = false,
    val fingerprint: ((GattSnapshot) -> Boolean)? = null,
    val createDecoder: () -> ProtocolDecoder<*>,
)

data class Candidate(val entry: DriverEntry, val confidence: Int, val reason: String)

/** Maps advertisements and profiles to decoders. Pure; the Android layer asks it for scan filters and candidates. */
class DriverRegistry(val entries: List<DriverEntry>, val profiles: List<InstrumentProfile> = emptyList()) {

    /** Candidates for an advert, best first. Confidence: 3 service data/UUID, 2 name, 1 transport only. */
    fun candidates(advert: Advert): List<Candidate> = entries.mapNotNull { e ->
        if (e.transport != advert.transport) return@mapNotNull null
        val hit = e.matchers.firstOrNull { it.matches(advert) }
        when {
            hit is AdvertMatcher.ServiceUuid || hit is AdvertMatcher.ServiceData -> Candidate(e, 3, "advert has ${describe(hit)}")
            hit != null -> Candidate(e, 2, "advert ${describe(hit)}")
            e.acceptAnyOfTransport -> Candidate(e, 1, "any ${e.transport} device may be a keyboard-wedge instrument")
            else -> null
        }
    }.sortedByDescending { it.confidence }

    /** Scan filters for the platform scanner (union over BLE_GATT entries). */
    fun scanMatchers(): List<AdvertMatcher> = entries.filter { it.transport == TransportKind.BLE_GATT }.flatMap { it.matchers }.distinct() +
        profiles.flatMap { p -> listOfNotNull(p.match.namePrefix?.let { AdvertMatcher.NamePrefix(it) }) + p.match.serviceUuids.map { AdvertMatcher.ServiceUuid(it) } }

    /** True when the connected GATT table is consistent with the entry (entries without a fingerprint pass). */
    fun confirm(entry: DriverEntry, snapshot: GattSnapshot): Boolean = entry.fingerprint?.invoke(snapshot) ?: true

    fun entry(driverId: String): DriverEntry? = entries.firstOrNull { it.driverId == driverId }

    fun matchProfile(advert: Advert): InstrumentProfile? = profiles.firstOrNull { p ->
        (p.match.namePrefix?.let { AdvertMatcher.NamePrefix(it).matches(advert) } ?: false) ||
            p.match.serviceUuids.any { AdvertMatcher.ServiceUuid(it).matches(advert) }
    }

    fun decoderFor(profile: InstrumentProfile): ProtocolDecoder<*> = ProfileDecoder(profile)

    private fun describe(m: AdvertMatcher?) = when (m) {
        is AdvertMatcher.NamePrefix -> "name starts with '${m.prefix}'"
        is AdvertMatcher.NameContains -> "name contains '${m.text}'"
        is AdvertMatcher.ServiceUuid -> "service ${m.uuid}"
        is AdvertMatcher.ServiceData -> "service data ${m.uuid}"
        null -> "match"
    }

    companion object {
        /** Built-in drivers: Sylvac (F2), HID wedge (F1), Digimatic nibble frames (F3), manual entry. */
        fun default(profiles: List<InstrumentProfile> = emptyList()): DriverRegistry = DriverRegistry(
            listOf(
                DriverEntry(
                    "sylvac", DriverFamily.F2_VENDOR_GATT, "sylvac.sds-sms/1", TransportKind.BLE_GATT, "Sylvac", InstrumentType.CALIPER,
                    setOf(
                        InstrumentCapability.LENGTH_SOURCE, InstrumentCapability.LIVE_STREAM, InstrumentCapability.BUTTON_CAPTURE,
                        InstrumentCapability.BATTERY_REPORTING, InstrumentCapability.CALIBRATION_INFO,
                    ),
                    Sylvac.NAME_PREFIXES.map { AdvertMatcher.NamePrefix(it) } +
                        AdvertMatcher.ServiceUuid(Sylvac.SDS_SERVICE) + AdvertMatcher.ServiceData(Sylvac.SDS_SERVICE),
                    fingerprint = { it.hasCharacteristic(Sylvac.SDS_MEASUREMENT) },
                    createDecoder = { SylvacSdsDecoder() },
                ),
                DriverEntry(
                    "hid-wedge", DriverFamily.F1_HID_WEDGE, HidWedge.PROTOCOL_ID, TransportKind.BLE_HID_KEYS, null, InstrumentType.CALIPER,
                    setOf(InstrumentCapability.LENGTH_SOURCE, InstrumentCapability.BUTTON_CAPTURE),
                    listOf(AdvertMatcher.NameContains("caliper"), AdvertMatcher.NameContains("gauge")),
                    acceptAnyOfTransport = true,
                    createDecoder = { HidWedgeDecoder() },
                ),
                DriverEntry(
                    "digimatic", DriverFamily.F3_OPEN_PROFILE, "digimatic.spc/1", TransportKind.BLE_GATT, "Mitutoyo (via adapter)", InstrumentType.CALIPER,
                    setOf(InstrumentCapability.LENGTH_SOURCE, InstrumentCapability.REMOTE_TRIGGER), emptyList(),
                    createDecoder = { DigimaticDecoder() },
                ),
                DriverEntry(
                    "manual", DriverFamily.MANUAL, "manual.entry/1", TransportKind.SIMULATED, null, InstrumentType.OTHER,
                    setOf(InstrumentCapability.LENGTH_SOURCE), emptyList(),
                    createDecoder = { ManualEntryDecoder() },
                ),
            ),
            profiles,
        )
    }
}

/**
 * Generic decoder for a declarative [InstrumentProfile]: each channel is `decode` in {`int32le`, `int16le`,
 * `uint16le`} with `scale` like `1e-9 m`, `1e-2 mm` or `1 deg`. Intended for simple notify-only devices drafted from
 * the inspector. UNVERIFIED against any real device. Never throws.
 */
class ProfileDecoder(private val profile: InstrumentProfile) : ProtocolDecoder<Unit> {
    override val protocolId = "profile.${profile.id}/${profile.schemaVersion}"
    override val version = "0.1.0"
    override fun initialState() = Unit

    private val byChannel = profile.channels.associateBy { Uuids.normalize(it.char) }

    override fun setupPlan(gatt: GattSnapshot?) =
        SetupPlan(subscribe = profile.channels.map { ChannelRef(gatt?.serviceOf(it.char) ?: "", Uuids.normalize(it.char)) })

    override fun decode(state: Unit, frame: RawFrame): Decoded<Unit> {
        val ch = byChannel[Uuids.normalize(frame.channel)]
            ?: return Decoded(state, listOf(DecodedEvent.Diagnostic(DiagLevel.INFO, "channel ${frame.channel} not in profile ${profile.id}", frame.ref)))
        val b = frame.bytes
        val (raw, invalid) = when (ch.decode.lowercase()) {
            "int32le" -> if (b.size == 4) Sylvac.int32le(b, 0).let { it.toLong() to (it == Int.MAX_VALUE || it == Int.MIN_VALUE) } else null
            "int16le" -> if (b.size == 2) ((b[0].toInt() and 0xFF) or (b[1].toInt() shl 8)).toLong() to false else null
            "uint16le" -> if (b.size == 2) ((b[0].toInt() and 0xFF) or ((b[1].toInt() and 0xFF) shl 8)).toLong() to false else null
            else -> null
        } ?: return Decoded(state, listOf(DecodedEvent.Diagnostic(DiagLevel.WARN, "profile decode '${ch.decode}' does not fit ${b.size} bytes", frame.ref)))
        val kind = if (ch.capability == InstrumentCapability.BUTTON_CAPTURE) ReadingKind.BUTTON else ReadingKind.LIVE
        if (invalid) return Decoded(state, listOf(DecodedEvent.Reading(kind, null, false, null, null, null, null, frame.stamp, listOf(frame.ref))))
        val q = scale(raw, ch.scale) ?: return Decoded(state, listOf(DecodedEvent.Diagnostic(DiagLevel.WARN, "profile scale '${ch.scale}' unsupported or overflows", frame.ref)))
        return Decoded(state, listOf(DecodedEvent.Reading(kind, q, true, null, null, null, null, frame.stamp, listOf(frame.ref), listOf("declarative profile ${profile.id}"))))
    }

    private fun scale(count: Long, spec: String): Quantity? {
        val parts = spec.trim().split(' ').filter { it.isNotEmpty() }
        if (parts.size != 2) return null
        val num = parts[0].lowercase()
        val exp = when {
            num == "1" -> 0
            num.startsWith("1e") -> num.substring(2).toIntOrNull() ?: return null
            else -> return null
        }
        return try {
            when (parts[1]) {
                "m" -> Quantity(Magnitude.Exact(Decimal.millimetresFromMetreCount(count, exp)), Dimension.LENGTH)
                "mm" -> Quantity(Magnitude.Exact(shift(count, exp)), Dimension.LENGTH)
                "deg" -> Quantity(Magnitude.Exact(shift(count, exp)), Dimension.ANGLE)
                else -> null
            }
        } catch (e: IllegalArgumentException) { null }
    }

    private fun shift(count: Long, exp: Int): Decimal {
        if (exp <= 0) return Decimal(count, -exp)
        var u = count
        repeat(exp) { require(u in Long.MIN_VALUE / 10..Long.MAX_VALUE / 10); u *= 10 }
        return Decimal(u, 0)
    }
}
