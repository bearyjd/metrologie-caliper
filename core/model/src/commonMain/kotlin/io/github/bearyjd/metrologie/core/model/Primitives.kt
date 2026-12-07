package io.github.bearyjd.metrologie.core.model

import kotlin.jvm.JvmInline
import kotlin.math.pow
import kotlin.time.Instant
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.descriptors.element
import kotlinx.serialization.encoding.CompositeDecoder
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.encoding.decodeStructure
import kotlinx.serialization.encoding.encodeStructure

// ---- ids: opaque strings, never reused; serialised as plain JSON strings (I-13)

/** Id of a [Measurement]. */
@Serializable @JvmInline public value class MeasurementId(public val v: String)

/** Id of a plan item; stable across replans, see [PlanItemId.stable]. */
@Serializable @JvmInline public value class PlanItemId(public val v: String) {
    public companion object {
        /** `pi-` + 8 hex chars of SHA-256(templateHash, featureId, techniqueId, targets). Deterministic (I-19). */
        public fun stable(templateHash: String, featureId: FeatureId, techniqueId: String, targets: List<ParamRef>): PlanItemId {
            val text = listOf(templateHash, featureId.v, techniqueId, targets.joinToString(",") { it.templateInstance + "/" + it.name })
                .joinToString("\u001f")
            return PlanItemId("pi-" + Sha256.hex(text.encodeToByteArray()).substring(0, 8))
        }
    }
}

/** Id of a [Feature]. */
@Serializable @JvmInline public value class FeatureId(public val v: String)

/** Id of an [Assumption]. */
@Serializable @JvmInline public value class AssumptionId(public val v: String)

/** Id of an instrument; serial preferred over label over address fingerprint. */
@Serializable @JvmInline public value class InstrumentId(public val v: String)

/** Id of a [CalibrationRecord]. */
@Serializable @JvmInline public value class CalibrationId(public val v: String)

/** Reference to an immutable blob stored in the project. [path] must satisfy [isSafeProjectPath]. */
@Serializable
public data class BlobRef(val sha256: String, val path: String, val sizeBytes: Long)

/** Project-relative path rule (PROJECT_FORMAT section 3): no `..`, no leading `/`, no backslash, no empty segment. */
public fun isSafeProjectPath(path: String): Boolean =
    path.isNotEmpty() && !path.startsWith("/") && !path.contains('\\') && !path.contains('\u0000') &&
        path.split('/').none { it == ".." || it.isEmpty() }

// ---- exact decimals

/**
 * Exact decimal: value = [unscaled] x 10^-[scale], [scale] in 0..18. Replaces `BigDecimal` (X-3).
 * Serialised as a plain string such as `"20.580"`; trailing zeros are preserved as written.
 */
@Serializable(with = DecimalSerializer::class)
public data class Decimal(val unscaled: Long, val scale: Int) {
    init { require(scale in 0..18) { "scale out of range: $scale" } }

    /** Lossy conversion for display and estimation only. */
    public val asDouble: Double get() = unscaled.toDouble() / 10.0.pow(scale)

    /** Numeric (not representational) equality: `20.58` equals `20.580`. */
    public fun valueEquals(other: Decimal): Boolean = canonical() == other.canonical()

    /** Same value with trailing zeros removed (scale never below 0). */
    public fun canonical(): Decimal {
        var u = unscaled
        var s = scale
        while (s > 0 && u % 10 == 0L) { u /= 10; s-- }
        return Decimal(u, s)
    }

    override fun toString(): String {
        val raw = unscaled.toString()
        val neg = raw.startsWith("-")
        val digits = raw.removePrefix("-").padStart(scale + 1, '0')
        val int = digits.substring(0, digits.length - scale)
        val frac = digits.substring(digits.length - scale)
        return (if (neg) "-" else "") + int + (if (scale > 0) ".$frac" else "")
    }

    public companion object {
        private val pattern = Regex("^(-?)(\\d+)(?:\\.(\\d+))?$")

        /** Parses `-?digits(.digits)?`. */
        public fun parse(text: String): Decimal {
            val m = pattern.matchEntire(text) ?: throw IllegalArgumentException("not a decimal: '$text'")
            val frac = m.groupValues[3]
            val u = (m.groupValues[2] + frac).toLongOrNull() ?: throw IllegalArgumentException("decimal too large: '$text'")
            return Decimal(if (m.groupValues[1] == "-") -u else u, frac.length)
        }

        /**
         * Exact millimetre value of an instrument integer [count] x 10^[exponent] metres (a pure decimal
         * shift, no rounding). Sylvac 0x013A06A0 with exponent -9 gives 20.580000 mm.
         */
        public fun millimetresFromMetreCount(count: Long, exponent: Int): Decimal {
            val shifted = exponent + 3
            if (shifted <= 0) return Decimal(count, -shifted)
            var u = count
            repeat(shifted) {
                require(u in Long.MIN_VALUE / 10..Long.MAX_VALUE / 10) { "decimal overflow" }
                u *= 10
            }
            return Decimal(u, 0)
        }
    }
}

internal object DecimalSerializer : KSerializer<Decimal> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("Decimal", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: Decimal) = encoder.encodeString(value.toString())
    override fun deserialize(decoder: Decoder): Decimal = Decimal.parse(decoder.decodeString())
}

/** Canonical units: millimetres, degrees, unitless. */
@Serializable
public enum class Dimension { LENGTH, ANGLE, RATIO }

/** Exact (instrument or typed) or approximate (estimated) magnitude in canonical units. */
public sealed interface Magnitude {
    public val asDouble: Double
    public data class Exact(val d: Decimal) : Magnitude { override val asDouble: Double get() = d.asDouble }
    public data class Approx(val v: Double) : Magnitude { override val asDouble: Double get() = v }
}

/**
 * A magnitude with a dimension, in canonical units (mm, deg). JSON: `{"dimension":"LENGTH","exact":"60.120"}`
 * or `{"dimension":"LENGTH","approx":60.1}`.
 */
@Serializable(with = QuantitySerializer::class)
public data class Quantity(val magnitude: Magnitude, val dimension: Dimension) {
    public companion object {
        public fun mm(text: String): Quantity = Quantity(Magnitude.Exact(Decimal.parse(text)), Dimension.LENGTH)
        public fun mmApprox(v: Double): Quantity = Quantity(Magnitude.Approx(v), Dimension.LENGTH)
        public fun deg(text: String): Quantity = Quantity(Magnitude.Exact(Decimal.parse(text)), Dimension.ANGLE)
    }
}

internal object QuantitySerializer : KSerializer<Quantity> {
    override val descriptor: SerialDescriptor = buildClassSerialDescriptor("Quantity") {
        element("dimension", Dimension.serializer().descriptor)
        element("exact", Decimal.serializer().descriptor, isOptional = true)
        element("approx", PrimitiveSerialDescriptor("approx", PrimitiveKind.DOUBLE), isOptional = true)
    }

    override fun serialize(encoder: Encoder, value: Quantity) = encoder.encodeStructure(descriptor) {
        encodeSerializableElement(descriptor, 0, Dimension.serializer(), value.dimension)
        when (val m = value.magnitude) {
            is Magnitude.Exact -> encodeSerializableElement(descriptor, 1, Decimal.serializer(), m.d)
            is Magnitude.Approx -> encodeDoubleElement(descriptor, 2, m.v)
        }
    }

    override fun deserialize(decoder: Decoder): Quantity = decoder.decodeStructure(descriptor) {
        var dim: Dimension? = null
        var exact: Decimal? = null
        var approx: Double? = null
        while (true) {
            when (val i = decodeElementIndex(descriptor)) {
                0 -> dim = decodeSerializableElement(descriptor, 0, Dimension.serializer())
                1 -> exact = decodeSerializableElement(descriptor, 1, Decimal.serializer())
                2 -> approx = decodeDoubleElement(descriptor, 2)
                CompositeDecoder.DECODE_DONE -> break
                else -> error("unexpected index $i")
            }
        }
        val d = dim ?: throw IllegalArgumentException("Quantity.dimension missing")
        val mag = when {
            exact != null && approx == null -> Magnitude.Exact(exact)
            approx != null && exact == null -> Magnitude.Approx(approx)
            else -> throw IllegalArgumentException("Quantity needs exactly one of exact/approx")
        }
        Quantity(mag, d)
    }
}

/** What the instrument showed, for fidelity only. Never used for computation. */
@Serializable
public data class DisplayFormat(val unit: String, val decimals: Int)

/** Serialises [Instant] as an ISO-8601 string. */
internal object InstantSerializer : KSerializer<Instant> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("Instant", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: Instant) = encoder.encodeString(value.toString())
    override fun deserialize(decoder: Decoder): Instant = Instant.parse(decoder.decodeString())
}

/**
 * Monotonic stamp tied to a boot, plus wall time for audit. Alignment uses [bootNanos] only and only between
 * stamps with equal [bootId] (I-9).
 */
@Serializable
public data class ClockStamp(
    val bootId: String,
    val bootNanos: Long,
    @Serializable(with = InstantSerializer::class) val wall: Instant,
) {
    /** `this - other` in nanoseconds, or null if the stamps come from different boots (never comparable). */
    public fun nanosSince(other: ClockStamp): Long? = if (bootId == other.bootId) bootNanos - other.bootNanos else null
}

/** Who performed an action. */
@Serializable
public enum class Actor { USER, APP, COMPANION, IMPORT, SIMULATOR }

/** Actor kind plus app/device context. */
@Serializable
public data class ActorInfo(
    val kind: Actor,
    val appVersion: String? = null,
    val flavour: String? = null,
    val deviceModel: String? = null,
    val jobId: String? = null,
)

/** Identifies a template parameter, e.g. `ParamRef("ti-0001", "L")`. */
@Serializable
public data class ParamRef(val templateInstance: String, val name: String)
