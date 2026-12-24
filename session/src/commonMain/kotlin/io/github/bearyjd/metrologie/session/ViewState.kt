package io.github.bearyjd.metrologie.session

import io.github.bearyjd.metrologie.core.model.CaptureMethod
import io.github.bearyjd.metrologie.core.model.ContactMode
import io.github.bearyjd.metrologie.core.model.InstrumentCapability
import io.github.bearyjd.metrologie.core.model.InstrumentId
import io.github.bearyjd.metrologie.core.model.MeasurementId
import io.github.bearyjd.metrologie.core.model.ModelStatus
import io.github.bearyjd.metrologie.core.model.PlanItemId
import io.github.bearyjd.metrologie.core.model.PlanRole
import io.github.bearyjd.metrologie.core.model.PlanStatus
import io.github.bearyjd.metrologie.core.model.TransportKind
import io.github.bearyjd.metrologie.core.model.ValueSource
import io.github.bearyjd.metrologie.core.model.UncertaintyBasis
import io.github.bearyjd.metrologie.core.model.ValueClass
import io.github.bearyjd.metrologie.core.model.AssumptionTestStatus
import io.github.bearyjd.metrologie.core.model.Confirmation
import io.github.bearyjd.metrologie.core.model.TimingQuality
import kotlin.jvm.JvmInline

/**
 * Stable id of one capture across its revisions: the id of its first [MeasurementId]. Every confirm, correction,
 * retake or reassignment writes a new measurement revision (new id, `supersedes`), but the capture id never changes.
 */
@JvmInline
public value class CaptureId(public val v: String)

/**
 * Everything a UI needs, as one immutable value. [revision] is monotonic (the UI drops anything older). The UI never
 * computes DOF, rank, status or ranking: those come from [guidance] (GUIDED_METROLOGY 2.5).
 */
public data class SessionViewState(
    val revision: Long,
    /** Projects under the projects root, newest first. */
    val projects: List<ProjectListItem>,
    /** The open project, or null. */
    val project: ProjectListItem?,
    val instruments: List<InstrumentView>,
    /** Null while no project is open. */
    val guidance: GuidanceState?,
    /** Pending (unconfirmed, tray) and confirmed captures of the open project, oldest first. */
    val captures: List<CaptureView>,
    val export: ExportView,
    /** Label of what [UserEvent.Undo] would undo, or null. */
    val undo: String?,
    val settings: SettingsView,
    /** Templates that [UserEvent.CreateProject] accepts. */
    val templates: List<TemplateOption>,
    /** Recent transient messages (dropped readings, recovery notes, diagnostics), newest last. */
    val notices: List<Notice>,
    /** The saved photo sketch of the open project (ESTIMATED, ADR-0015), or null. */
    val sketch: io.github.bearyjd.metrologie.export.CaseSketch? = null,
    /** The outline tapped on a photo (ADR-0018), with its needs-a-reading list, or null when the open project has none. ESTIMATED; never a measurement. */
    val outline: OutlineView? = null,
    /** The phone's length and width as far as they are known, for drawing and checking [sketch]; null when there is no sketch or neither size is known. */
    val sketchSize: SketchSize? = null,
    /** True while no reading is captured because a print is being compared ([UserEvent.SetPrintComparison]). */
    val comparingPrint: Boolean = false,
    /** The last reading that arrived with no project open and was therefore not stored; cleared when a project is opened or created. */
    public val unusedReading: Notice? = null,
) {
    public companion object {
        public val EMPTY: SessionViewState = SessionViewState(
            0, emptyList(), null, emptyList(), null, emptyList(), ExportView(), null, SettingsView(), emptyList(), emptyList(),
        )
    }
}

public data class SettingsView(val confirmation: ConfirmationPolicy = ConfirmationPolicy.STRICT)

public data class Notice(val level: NoticeLevel, val text: String, val atNanos: Long)

public enum class NoticeLevel { INFO, WARN, ERROR }

public data class ProjectListItem(
    val id: String,
    val title: String,
    /** Template id of the project, or null when unknown (imported, unreadable). */
    val templateId: String?,
    val createdWall: String,
    val synthetic: Boolean,
    /** Null for projects that are not open. */
    val status: ModelStatus? = null,
)

// ---------------------------------------------------------------- instruments

public enum class LinkView { IDLE, CONNECTING, BONDING, SETTING_UP, READY, RECONNECTING, LOST, CLOSED }

/** The newest value an instrument streamed or sent. A live value is not a capture. [text] is canonical (mm, deg), so [unit] is that unit and not the one on the instrument's display. */
public data class LiveReading(val text: String, val unit: String, val atNanos: Long, val kind: String)

public data class InstrumentView(
    val id: InstrumentId,
    val label: String,
    val driverId: String,
    val transport: TransportKind,
    val connected: Boolean,
    val link: LinkView,
    /** Human text for [link], e.g. `Lost: simulated disconnect`. */
    val linkText: String,
    val battery: Int?,
    val capabilities: Set<InstrumentCapability>,
    val live: LiveReading?,
    /** The jaw mode the user last declared for this instrument; the instrument cannot report it. */
    val declaredJaw: ContactMode?,
    /** True for simulated instruments (their readings label the project synthetic). */
    val simulated: Boolean,
    /** The newest gauge-block check of this instrument in the open project, or null: its uncertainties are then placeholders. */
    val check: InstrumentCheckView? = null,
    /** Whether [UserEvent.RecordInstrumentCheck] can name it: it has been connected in the open project. */
    val canRecordCheck: Boolean = false,
)

/** A recorded gauge-block check, outside jaws. [expandedMm] is U (k = 2) of a reading used uncorrected, [minMm] to [maxMm], for the conditions of the check only. */
public data class InstrumentCheckView(
    val id: String,
    val recordedWall: String,
    val blocks: Int,
    val readings: Int,
    val minMm: Double,
    val maxMm: Double,
    val zeroOffsetMm: Double,
    val scaleErrorPpm: Double,
    val repeatabilityMm: Double,
    val expandedMm: Double,
)

/** The check behind a capture's uncertainty. [errorMm] is what the check found at this length (reading minus true); it is NOT applied to the value. */
public data class CaptureCheckView(val id: String, val errorMm: Double)

// ---------------------------------------------------------------- guidance

/** What the viewfinder, list, schematic and audio all render (GUIDED_METROLOGY 2.2). Derived from `PlanResult`. */
public data class GuidanceState(
    val revision: Long,
    val status: ModelStatus,
    /** Plain statement of [status]; "determined" is never "verified". */
    val statusText: String,
    val completeness: CompletenessView,
    /** The item awaiting a reading, or null. At most one. */
    val active: GuidanceItem?,
    /** True while [active] is in its post-confirmation settle delay: readings are not bound yet (rule 3). */
    val settling: Boolean,
    /** Open items in planner order, without [active]. */
    val queue: List<GuidanceItem>,
    /** Captured, confirmed, conflicting and waived items. */
    val completed: List<GuidanceItem>,
    /** E.g. `Outside x3 > Inside x1`, as consecutive runs of jaw mode over the queue (with [active] first). */
    val modeStrip: List<ModeGroupView>,
    val conflicts: List<ConflictView>,
    val assumptions: List<AssumptionView>,
    val parameters: List<ParameterView>,
    val outputs: List<OutputView>,
    /** Non-null whenever any uncertainty in play is a PLACEHOLDER (ADR-0001): no accuracy claim is possible. */
    val banner: String?,
    /** Why the model cannot be VERIFIED yet, in words. */
    val verifiedBlockers: List<String>,
    /** Non-null when the user must be told that a wrong reading is more likely to go unnoticed on this part (AC-09, ADR-0022). */
    val weakerCheck: String? = null,
)

public data class ModeGroupView(val jaw: ContactMode, val count: Int)

/** Two counts, never one percent (GUIDED_METROLOGY 9.3). */
public data class CompletenessView(
    /** `determined n/m · verified k/m` */
    val summary: String,
    val parameters: Int,
    val determinedParameters: Int,
    val dof: Int,
    val redundancy: Int,
    val checksPlanned: Int,
    val checksCaptured: Int,
    val checksPassed: Int,
    val openConflicts: Int,
    val unconfirmed: Int,
    val waived: Int,
    val activeAssumptions: Int,
    val assumptionsPassed: Int,
    val assumptionsFailed: Int,
    /** The planner's plain-English lines, e.g. `determined 8/8 (DOF 0)`. */
    val lines: List<String>,
)

public data class DependencyView(val id: PlanItemId, val hard: Boolean)

public data class GuidanceItem(
    val id: PlanItemId,
    val role: PlanRole,
    val status: PlanStatus,
    val label: String,
    val featureId: String,
    val techniqueId: String,
    val jaw: ContactMode,
    /** Full instruction text (jaw mode, action, cue, caution). */
    val instruction: String,
    val voice: String?,
    /** Contact surface labels (A, B). */
    val contacts: List<String>,
    /** Why this item, with numbers (the planner's `explain`). */
    val why: String,
    /** What the fit expects the reading to be; a UI policy decides whether to show it (anchoring, GUIDED 7.3). */
    val expectedMm: Double?,
    val predictedSigmaMm: Double?,
    val detectionLimitMm: Double?,
    val dependsOn: List<DependencyView>,
    val alternatives: List<String>,
    val measurementIds: List<MeasurementId>,
    /** For captured items: the newest reading and what the estimator thinks of it. */
    val value: ItemValueView?,
    /** True when this item is the planner's pick but the user pinned or selected something else (or vice versa). */
    val pinned: Boolean,
)

public data class ItemValueView(
    val valueMm: Double,
    val predictedMm: Double,
    val residualMm: Double,
    val sigmaMm: Double,
    val standardisedResidual: Double?,
    val redundancyNumber: Double,
    val critical: Boolean,
    val flagged: Boolean,
    val placeholder: Boolean,
    /** The reading this value came from; null when it is not known. */
    val measurementId: MeasurementId? = null,
)

public enum class ConflictKindView { SUSPECT_READING, ASSUMPTION_MISFIT }

public data class ConflictView(
    val kind: ConflictKindView,
    val readingIds: List<MeasurementId>,
    /** Captures to which [readingIds] belong, for `Retake`. */
    val captureIds: List<CaptureId>,
    val assumptionId: String?,
    /** A not-yet-taken plan item that would disambiguate, or null. */
    val proposedItemId: PlanItemId?,
    val message: String,
)

public data class AssumptionView(
    val id: String,
    val label: String,
    val active: Boolean,
    val decision: Confirmation,
    val testStatus: AssumptionTestStatus,
    val testItems: List<PlanItemId>,
    val relaxHint: String,
    /** For a failed assumption: whether relaxing it makes the readings consistent (relax instead of retake). */
    val relaxingResolvesConflict: Boolean?,
)

public data class ParameterView(
    val name: String,
    val label: String,
    val valueMm: Double,
    val sigmaMm: Double,
    val valueClass: ValueClass,
    val determined: Boolean,
)

public data class OutputView(
    val name: String,
    val label: String,
    val valueMm: Double,
    val sigmaMm: Double,
    val valueClass: ValueClass,
    val determined: Boolean,
    val key: Boolean,
    val basis: UncertaintyBasis,
    val placeholder: Boolean,
)

// ---------------------------------------------------------------- captures

public enum class CaptureStatus {
    /** Bound to an item and waiting for [UserEvent.ConfirmCapture] (or a timed auto-confirmation). */
    AWAITING_CONFIRMATION,

    /** Not bound: the user must choose an item ([UserEvent.AssignCapture]) or retake. */
    NEEDS_ASSIGNMENT,
    CONFIRMED,
}

/** Why a capture needs attention, per the association and plausibility rules. */
public enum class Attention {
    NONE,

    /** The active item changed less than 500 ms before the reading (rule 2): choose between the two. */
    CONTESTED,

    /** No active item, or the item is still settling (rule 6): choose an item. */
    UNASSIGNED,

    /** The declared jaw mode differs from the item's (rule 8): bind anyway or choose another. */
    MODE_MISMATCH,

    /** Another unconfirmed capture belongs to another item (rule 5). */
    OTHER_CAPTURE_PENDING,

    /** The reading does not come from the instrument class the item needs (rule 7). */
    INSTRUMENT_MISMATCH,
    SUSPICIOUS,
    IMPLAUSIBLE,

    /** The instrument is in MIN/MAX/DELTA/HOLD mode: confirming declares the mode (I-17). */
    INSTRUMENT_MODE,
}

public enum class VerdictView { PLAUSIBLE, SUSPICIOUS, IMPLAUSIBLE, UNKNOWN }

public data class ItemChoice(val id: PlanItemId, val label: String, val zScore: Double?)

public data class CaptureView(
    val id: CaptureId,
    /** The live revision. */
    val measurementId: MeasurementId,
    val revision: Int,
    val status: CaptureStatus,
    val attention: Attention,
    val verdict: VerdictView,
    /** Value as captured, exact decimal text in mm (never rounded). */
    val valueText: String,
    val valueMm: Double,
    val method: CaptureMethod,
    val instrumentId: InstrumentId?,
    val planItemId: PlanItemId?,
    val itemLabel: String?,
    /** Ranked candidates for [UserEvent.AssignCapture], best first (lowest |z|). */
    val choices: List<ItemChoice>,
    /** Shown only for SUSPICIOUS / IMPLAUSIBLE verdicts (anchoring policy), else null. */
    val expectedMm: Double?,
    val confirmation: Confirmation,
    val timing: TimingQuality,
    val placeholderUncertainty: Boolean,
    val sigmaMm: Double,
    /** Milliseconds until a TIMED policy confirms it, or null. */
    val autoConfirmInMs: Long?,
    val note: String?,
    val atNanos: Long,
    /** Where the reading came from; SIMULATED for every simulated reading, also where the ledger says INSTRUMENT. */
    val source: ValueSource,
    /** Non-null when the uncertainty comes from a gauge-block check. */
    val check: CaptureCheckView? = null,
    /** What [sigmaMm] rests on: the weakest part of its budget. */
    val basis: UncertaintyBasis = UncertaintyBasis.PLACEHOLDER,
    /** What was taken for granted to read the value, in the decoder's words, e.g. `unit assumed mm (not stated)`. */
    val assumptions: List<String> = emptyList(),
)

// ---------------------------------------------------------------- export

public data class ExportReadiness(
    val canExport: Boolean,
    /** Why an export would be refused right now (status, undetermined parameters, unsupported template). */
    val blockers: List<String>,
    /** True when an export would carry the PLACEHOLDER label. */
    val labelledPlaceholder: Boolean,
    val statement: String,
)

public data class ExportFileView(val path: String, val level: String, val sizeBytes: Int, val sha256: String)

public data class ExportSummary(
    val exportId: String,
    /** Project-relative directory `exports/<exportId>/`. */
    val directory: String,
    val files: List<ExportFileView>,
    val placeholderLabelled: Boolean,
    val statement: String,
)

public data class ShareSummary(val profile: String, val archive: String, val redactions: List<String>)

public data class ImportSummary(val outcome: String, val projectId: String?, val warnings: List<String>, val reason: String?)

public data class ExportView(
    val readiness: ExportReadiness = ExportReadiness(false, listOf("no project open"), false, ""),
    val last: ExportSummary? = null,
    /** Reasons of the most recent refused export (cleared by the next successful one). */
    val refusal: List<String> = emptyList(),
    val lastShare: ShareSummary? = null,
    val lastImport: ImportSummary? = null,
    /** An export (the case mesh is the slow part) is running off the main thread. */
    val running: Boolean = false,
    /** 0..1 while [running]; the share of the case mesh done, not a time estimate. */
    val progress: Float = 0f,
    /** What [running] is doing now; [progress] is only meaningful for MAKING and SIMPLIFYING. */
    val stage: ExportStage = ExportStage.MAKING,
)

/** Stages of a running export, in order: sampling the case shape, removing redundant flat-face triangles, then writing the files. */
public enum class ExportStage { MAKING, SIMPLIFYING, SAVING }

// ---------------------------------------------------------------- templates

public data class DiscreteOption(val key: String, val label: String, val min: Int, val max: Int, val default: Int)

public data class TemplateOption(
    val id: String,
    val label: String,
    val discrete: List<DiscreteOption> = emptyList(),
    /** Whether `:export` can currently build geometry for this template (the guided flow works for all of them). */
    val exportable: Boolean,
)
