package io.github.bearyjd.metrologie.session

import io.github.bearyjd.metrologie.core.model.ValueSource
import io.github.bearyjd.metrologie.core.model.AccuracyClass
import io.github.bearyjd.metrologie.core.model.ContactMode
import io.github.bearyjd.metrologie.core.model.ExportProfile
import io.github.bearyjd.metrologie.core.model.FitProfile
import io.github.bearyjd.metrologie.export.CaseSketch
import io.github.bearyjd.metrologie.core.model.InstrumentId
import io.github.bearyjd.metrologie.core.model.PlanItemId
import okio.Path

/** What `CreateProject` needs. [discrete] holds template parameters such as `nx`, `ny` (plate) or `steps` (shaft). */
public data class NewProjectRequest(
    val partName: String,
    val templateId: String,
    val discrete: Map<String, Int> = emptyMap(),
    /** Recorded for the planner's accuracy-class gap; no numeric target is claimed (VALIDATION owns the numbers). */
    val accuracyClass: AccuracyClass? = null,
    /** Rough sizes by template parameter name, for example read from a photo. Recorded as ESTIMATED (source VISION); see [VisualPrior]. */
    val priors: Map<String, VisualPrior> = emptyMap(),
)

/**
 * A rough size in mm with its standard deviation. Never a measurement; the user's readings replace it. [source] is VISION
 * (read from a photo) or USER_ASSUMPTION (a published size the user confirmed, ADR-0014).
 */
public data class VisualPrior(val mm: Double, val sigmaMm: Double, val source: ValueSource = ValueSource.VISION)

/** What an export contains. Everything is labelled when any uncertainty is a PLACEHOLDER. */
public data class ExportRequest(
    val scripts: Boolean = true,
    val drawings: Boolean = true,
    val meshes: Boolean = true,
    val readings: Boolean = true,
    /** `true` refuses an export that would contain PLACEHOLDER uncertainty instead of labelling it. */
    val refusePlaceholder: Boolean = false,
    /** Also write the phone case as 3MF. Off unless a caller asks: it is large and untried on a device; the app does not ask. */
    val caseThreeMf: Boolean = false,
    /** Clearance, wall and lip for the phone case, chosen by a person; readings are not touched. */
    val fitProfile: FitProfile? = null,
    /** Also write a fit coupon with these clearances (mm per side). */
    val fitCouponMm: List<Double>? = null,
    /**
     * Corner radius and cut-outs sketched on a photo of the phone: ESTIMATED, never measured. Used only when
     * [caseSketchConfirmed] is true, which the caller sets only after the person saw every cut-out with its values and confirmed.
     * Otherwise the case is exported without cut-outs and the export says so.
     */
    val caseSketch: CaseSketch? = null,
    val caseSketchConfirmed: Boolean = false,
)

/**
 * Every command the UI can send (GUIDED_METROLOGY 2.3). Commands are idempotent where they can be and are validated
 * against the *current* state, not the state the user saw: a stale target is re-resolved or rejected with a reason,
 * never silently dropped.
 */
public sealed interface UserEvent {
    // ---- projects
    public data class CreateProject(val request: NewProjectRequest) : UserEvent
    public data class OpenProject(val projectId: String) : UserEvent
    public data object CloseProject : UserEvent
    /** Changes the part title only. Readings and the project's history are untouched. */
    public data class RenameProject(val projectId: String, val title: String) : UserEvent
    /** Removes the project folder from this device. Not undoable; share an archive first to keep a copy. */
    public data class DeleteProject(val projectId: String) : UserEvent
    public data object RefreshProjects : UserEvent

    // ---- instruments
    public data object RefreshInstruments : UserEvent
    public data class ConnectInstrument(val id: InstrumentId) : UserEvent
    public data class DisconnectInstrument(val id: InstrumentId) : UserEvent

    /** The user's declaration of the jaw mode in use; the instrument cannot report it (rule 8). */
    public data class DeclareJawMode(val id: InstrumentId, val mode: ContactMode) : UserEvent

    // ---- plan
    /** Makes [id] the item awaiting a reading (not persisted; the planner's order is unchanged). */
    public data class SelectItem(val id: PlanItemId) : UserEvent

    /** Persists a PIN_NEXT decision and selects the item. */
    public data class PinItem(val id: PlanItemId) : UserEvent
    public data class WaiveItem(val id: PlanItemId, val reason: String) : UserEvent
    public data class UnwaiveItem(val id: PlanItemId) : UserEvent

    // ---- captures
    /**
     * Accepts a pending capture as it is. [automated] is for headless replays with no one to tap: the reading is recorded
     * as AUTO_ACCEPTED by the app. It is refused unless the reading came over the REPLAY transport, and for a capture that
     * needs attention.
     */
    public data class ConfirmCapture(val id: CaptureId, val automated: Boolean = false) : UserEvent

    /** Replaces the value with typed text (a MANUAL_ENTRY revision; the instrument reading stays in the ledger). */
    public data class CorrectCapture(val id: CaptureId, val text: String) : UserEvent

    /** Rejects the capture (kept in the ledger) and makes its item active again. */
    public data class RetakeCapture(val id: CaptureId) : UserEvent

    /** Binds a tray / contested / mismatched capture, or moves a bound capture, to [item] (reassign). */
    public data class AssignCapture(val id: CaptureId, val item: PlanItemId) : UserEvent

    /** Typed reading for [item] or, if null, for the active item. Confirmed on entry unless implausible. */
    public data class EnterManualReading(val text: String, val item: PlanItemId? = null) : UserEvent

    /** Takes the newest live value of [instrument] now (STREAM_USER_TAP). */
    public data class CaptureLive(val instrument: InstrumentId) : UserEvent

    // ---- model
    public data class ToggleAssumption(val id: String, val on: Boolean) : UserEvent

    /**
     * Accepts the standard size [sizeId] (a [io.github.bearyjd.metrologie.core.model.StandardHardware] id, one that
     * `propose` offers for this reading) for the diameter that the confirmed capture [id] reads. The diameter is then
     * ASSUMED at the table value in the model and its exports; the reading is not changed. [automated] is for headless
     * replays, as for [ConfirmCapture]. The app does not send this yet.
     */
    public data class AcceptStandardSize(val id: CaptureId, val sizeId: String, val automated: Boolean = false) : UserEvent

    /** Takes the accepted standard size off [parameter], which goes back to what its readings give. */
    public data class RemoveStandardSize(val parameter: String) : UserEvent

    /** Steps back the last undoable action by writing new revisions (history is never edited). */
    public data object Undo : UserEvent

    // ---- settings
    public data class SetConfirmationPolicy(val policy: ConfirmationPolicy) : UserEvent

    // ---- export and sharing
    public data class Export(val request: ExportRequest = ExportRequest()) : UserEvent

    // ---- the printed object

    /**
     * Stores a reading of an object printed from [exportId], apart from the part's readings: the estimator never sees it.
     * [item] is a technique id of the template, or a case dimension of an export that holds a phone case. [synthetic] marks
     * a replayed or invented value; otherwise it is typed. [jawMode] must be the one the item is measured with. The app
     * does not send this yet.
     */
    public data class RecordPrintReading(
        val exportId: String,
        val item: String,
        val text: String,
        val jawMode: ContactMode,
        val synthetic: Boolean = false,
        val rawBytesHex: List<String> = emptyList(),
    ) : UserEvent

    /** Withdraws the print reading [id] from reports, for a [reason]. The ledger keeps it. The app does not send this yet. */
    public data class RetractPrintReading(val id: String, val reason: String) : UserEvent

    /** Puts the deviation report of [exportId] into the export view. Nothing is written. The app does not ask for it yet. */
    public data class Report(val exportId: String) : UserEvent

    /** Writes a `.metrologie` package of the open project with the given redaction profile to [destination]. */
    public data class SharePackage(val profile: ExportProfile, val destination: Path, val salt: String? = null) : UserEvent
    public data class ImportPackage(val archive: Path) : UserEvent
}

/** Result of a command; the new state arrives on the state flow. */
public sealed interface CommandResult {
    public val ok: Boolean

    public data class Done(val message: String? = null) : CommandResult { override val ok: Boolean get() = true }

    /** The command was understood and refused; [reasons] is shown to the user. Nothing was written. */
    public data class Rejected(val reasons: List<String>) : CommandResult {
        override val ok: Boolean get() = false
        public constructor(reason: String) : this(listOf(reason))
    }
}
