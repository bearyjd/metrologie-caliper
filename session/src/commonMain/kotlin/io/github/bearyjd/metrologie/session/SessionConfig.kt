package io.github.bearyjd.metrologie.session

import io.github.bearyjd.metrologie.core.model.InstrumentId
import io.github.bearyjd.metrologie.core.model.ToolInfo
import io.github.bearyjd.metrologie.core.model.TransportKind
import io.github.bearyjd.metrologie.drivers.api.FakeInstrument
import io.github.bearyjd.metrologie.drivers.api.Instrument
import io.github.bearyjd.metrologie.drivers.api.RawFrameRecorder
import io.github.bearyjd.metrologie.drivers.api.StampClock
import io.github.bearyjd.metrologie.drivers.decoders.StableParams
import io.github.bearyjd.metrologie.engine.constraints.TemplateDef
import io.github.bearyjd.metrologie.engine.constraints.Templates
import io.github.bearyjd.metrologie.engine.planner.PlannerOptions
import io.github.bearyjd.metrologie.project.ArchiveCodec
import kotlinx.coroutines.CoroutineScope
import okio.FileSystem
import okio.Path

/** How a plausible capture becomes a confirmed reading (GUIDED_METROLOGY 5.3). */
public enum class ConfirmationPolicy {
    /** Always an explicit tap or voice confirm. The MVP default. */
    STRICT,

    /**
     * A plausible instrument-button capture is auto-confirmed after [SessionOptions.timedConfirmMs] unless retaken
     * (negative confirmation). HID wedge, stable-auto and every suspicious capture still need an explicit confirm.
     */
    TIMED,
}

/**
 * An instrument the app can connect to (paired, discovered, simulated). [id] must stand for one physical device, because a gauge-block
 * check is applied by it; the exception is `BLE_HID_KEYS`, where all calipers share one id and no check is accepted.
 */
public data class InstrumentOffer(val id: InstrumentId, val label: String, val driverId: String, val transport: TransportKind)

/**
 * Supplies instruments to the session. Android supplies factories that wrap `DriverRegistry`, `BleGattTransport`
 * and `HidKeyTransport`; tests and the simulator use [SimulatedInstrumentFactory].
 */
public interface InstrumentFactory {
    /** Instruments that can be connected now. Called on [UserEvent.RefreshInstruments] and at session start. */
    public fun offers(): List<InstrumentOffer>

    /**
     * Builds the instrument for [id], or null if this factory does not know it. [recorder] persists raw frames to
     * the open project and must be passed to the driver (`DecodingInstrument(recorder = ...)`) so every frame is
     * appended before it is decoded. Instruments that publish `AcquisitionEvent.Frame` without a recorder are also
     * recorded by the session (frames are de-duplicated by `(session, seq)`).
     */
    public fun create(id: InstrumentId, recorder: RawFrameRecorder, scope: CoroutineScope): Instrument?
}

/** Built-in factory for simulated instruments (project becomes synthetic, I-14). */
public class SimulatedInstrumentFactory(fakes: List<FakeInstrument> = emptyList()) : InstrumentFactory {
    private val byId = LinkedHashMap<InstrumentId, FakeInstrument>().also { m -> fakes.forEach { m[it.id] = it } }

    public fun add(fake: FakeInstrument): FakeInstrument { byId[fake.id] = fake; return fake }

    /** The simulator behind [id], to script values from a test or a debug screen. */
    public fun fake(id: InstrumentId): FakeInstrument? = byId[id]

    override fun offers(): List<InstrumentOffer> =
        byId.values.map { InstrumentOffer(it.id, "Simulated caliper (${it.id.v})", it.driver.driverId, TransportKind.SIMULATED) }

    override fun create(id: InstrumentId, recorder: RawFrameRecorder, scope: CoroutineScope): Instrument? = byId[id]
}

/** Id source. The default derives ids from the injected clock, so a session is deterministic. */
public interface SessionIds {
    public fun projectId(): String
}

/** `p-<wall ms hex>-<n>`. */
public class ClockSessionIds(private val clock: StampClock) : SessionIds {
    private var n = 0
    override fun projectId(): String = "p-" + clock.now().wall.toEpochMilliseconds().toString(16) + "-" + (++n)
}

/**
 * All timing windows and policies in one place. Every default is a HYPOTHESIS from GUIDED_METROLOGY (sections 5-7)
 * and is tuned in Experiment 15; none is a measured value.
 */
public data class SessionOptions(
    val planner: PlannerOptions = PlannerOptions(),
    val confirmation: ConfirmationPolicy = ConfirmationPolicy.STRICT,
    /** TIMED policy: auto-confirm delay. */
    val timedConfirmMs: Long = 1_500,
    /** Rule 3: delay after a confirmation before the next item becomes ACTIVE. */
    val settleMs: Long = 800,
    /** Rule 2: a reading this soon after the active item changed is contested. */
    val contestedMs: Long = 500,
    /** Rule 4: same value, same method within this window is a duplicate and is ignored. */
    val duplicateMs: Long = 1_000,
    /** Raw frames are flushed to disk at most this often, and always before a measurement is written. */
    val rawFlushMs: Long = 250,
    /** Streaming drivers: capture a stable value automatically (as a pending capture, never auto-confirmed). */
    val autoStableCapture: Boolean = true,
    val stable: StableParams = StableParams(),
    /** `|z| < plausibleZ` is plausible, up to [suspiciousZ] suspicious, beyond implausible (GUIDED 7.2). */
    val plausibleZ: Double = 3.0,
    val suspiciousZ: Double = 6.0,
    /** Notices kept in the view state. */
    val maxNotices: Int = 20,
)

/** Templates the UI can offer and how discrete choices select a concrete template. */
public class TemplateCatalogue(private val options: List<TemplateOption>) {
    public val templates: List<TemplateOption> get() = options

    /** The concrete template for [id] and [discrete] choices, or null if unknown or out of range. */
    public fun resolve(id: String, discrete: Map<String, Int>): TemplateDef? = when (id) {
        "plate_rect_holes" -> {
            val nx = discrete["nx"] ?: 2
            val ny = discrete["ny"] ?: 2
            Templates.byId("plate_rect_holes_${nx}x$ny")
        }
        "stepped_shaft" -> Templates.byId("stepped_shaft_${discrete["steps"] ?: 3}")
        else -> Templates.byId(id)
    }

    public companion object {
        /** All built-in templates. `exportable` mirrors what `:export` can build today (not the L-bracket and the slot plate, and only the 2x2 plate). */
        public fun default(): TemplateCatalogue = TemplateCatalogue(
            listOf(
                TemplateOption(
                    "plate_rect_holes", "Rectangular plate with holes",
                    listOf(DiscreteOption("nx", "Holes along x", 1, 6, 2), DiscreteOption("ny", "Holes along y", 1, 6, 2)), exportable = true,
                ),
                TemplateOption("block", "Rectangular block", exportable = true),
                TemplateOption("cylinder", "Cylinder", exportable = true),
                TemplateOption("cylinder_hollow", "Hollow cylinder", exportable = true),
                TemplateOption("cylinder_hollow_blind", "Cylinder with blind bore", exportable = true),
                TemplateOption("stepped_shaft", "Stepped shaft", listOf(DiscreteOption("steps", "Number of steps", 2, 8, 3)), exportable = true),
                TemplateOption("l_bracket", "L-bracket", exportable = false),
                TemplateOption("slot_plate", "Plate with a through slot", exportable = false),
            ),
        )
    }
}

/**
 * Construction parameters of a session. One [clock] feeds every stamp: ledger entries, raw-frame provenance, timing
 * windows and snapshots (ARCHITECTURE 7.2). [scope] owns the instrument collectors and the timed-confirm jobs; give
 * it a single-threaded or test dispatcher for deterministic behaviour.
 */
public class SessionConfig(
    public val fs: FileSystem,
    public val projectsRoot: Path,
    public val tool: ToolInfo,
    public val clock: StampClock,
    public val scope: CoroutineScope,
    public val instrumentFactories: List<InstrumentFactory> = emptyList(),
    /** Needed for [UserEvent.SharePackage] and [UserEvent.ImportPackage]; on the JVM use `ZipArchiveCodec`. */
    public val archiveCodec: ArchiveCodec? = null,
    public val ids: SessionIds = ClockSessionIds(clock),
    public val options: SessionOptions = SessionOptions(),
    public val templates: TemplateCatalogue = TemplateCatalogue.default(),
    /** Where the slow export (the phone-case mesh) runs, never the caller's thread (on Android the caller is the main thread). */
    public val workDispatcher: kotlinx.coroutines.CoroutineDispatcher = kotlinx.coroutines.Dispatchers.Default,
    /** Test seam: called (on the work thread, may block) with each export progress value before the cancel check. Leave null in the app. */
    public val onExportProgress: ((Float) -> Unit)? = null,
)
