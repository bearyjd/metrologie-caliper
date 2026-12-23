package io.github.bearyjd.metrologie.session

import io.github.bearyjd.metrologie.core.model.ValueSource
import io.github.bearyjd.metrologie.core.model.AccuracyClass
import io.github.bearyjd.metrologie.core.model.ContactMode
import io.github.bearyjd.metrologie.core.model.ExportProfile
import io.github.bearyjd.metrologie.core.model.InstrumentId
import io.github.bearyjd.metrologie.core.model.PlanItemId
import io.github.bearyjd.metrologie.export.CaseSketch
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
 * (read from a photo) or USER_ASSUMPTION (a size the user entered or accepted, for example a looked-up published size, ADR-0014; not measured).
 */
public data class VisualPrior(val mm: Double, val sigmaMm: Double, val source: ValueSource = ValueSource.VISION)

/** One row of a gauge-block table: the block's marked length and the readings of it, all as typed, in mm. */
public data class GaugeBlockRow(val nominal: String, val readings: List<String>)

/**
 * A gauge-block check of the outside jaws, as typed. [resolution] is the display step; [blockTolerance] the blocks' stated plus-or-minus
 * limit (required: an unknown one is a missing budget term, not zero).
 */
public data class InstrumentCheckRequest(val blocks: List<GaugeBlockRow>, val resolution: String, val blockTolerance: String)

/** What an export contains. Everything is labelled when any uncertainty is a PLACEHOLDER. */
public data class ExportRequest(
    val scripts: Boolean = true,
    val drawings: Boolean = true,
    val meshes: Boolean = true,
    val readings: Boolean = true,
    /** `true` refuses an export that would contain PLACEHOLDER uncertainty instead of labelling it. */
    val refusePlaceholder: Boolean = false,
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

    /**
     * Records a gauge-block check of [id] into the open project (an `InstrumentCheck`, E2-7). Refused, with nothing written, when the table has too
     * few or inconsistent readings. Readings that arrive from this instrument afterwards, and that the check covers, carry its uncertainty and a
     * `CalibrationRef`; earlier readings and every raw or decoded value stay as they are. The instrument must have been connected in this project.
     */
    public data class RecordInstrumentCheck(val id: InstrumentId, val request: InstrumentCheckRequest) : UserEvent

    // ---- plan
    /** Makes [id] the item awaiting a reading (not persisted; the planner's order is unchanged). */
    public data class SelectItem(val id: PlanItemId) : UserEvent

    /** Persists a PIN_NEXT decision and selects the item. */
    public data class PinItem(val id: PlanItemId) : UserEvent
    public data class WaiveItem(val id: PlanItemId, val reason: String) : UserEvent
    public data class UnwaiveItem(val id: PlanItemId) : UserEvent

    // ---- captures
    /** Accepts a pending capture as it is. */
    public data class ConfirmCapture(val id: CaptureId) : UserEvent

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

    /**
     * [on] while the user holds a printed copy instead of the part ("Compare print to model", E5-9): no reading becomes a capture, whether a
     * connected caliper sends it by button, by key or by the stable-reading rule, or it is typed. The raw log still records what
     * arrives. Switching it off also needs the jaws to move before the stable-reading rule captures again. Nothing is written.
     */
    public data class SetPrintComparison(val on: Boolean) : UserEvent

    // ---- model
    public data class ToggleAssumption(val id: String, val on: Boolean) : UserEvent

    /** Steps back the last undoable action by writing new revisions (history is never edited). */
    public data object Undo : UserEvent

    // ---- settings
    public data class SetConfirmationPolicy(val policy: ConfirmationPolicy) : UserEvent

    // ---- photo sketch
    /**
     * Saves the photo sketch (corner radius and cut-outs, ADR-0015) into the open project as ESTIMATED features the
     * template does not own, decision PROPOSED, no uncertainty recorded. A second save replaces the first as new
     * revisions; nothing is deleted. Refused only when the sketch is unusable regardless of phone size (non-finite
     * numbers, too many or tiny cut-outs; `CaseSketch.problems` against a 1 m block). Whether it fits the measured
     * phone block is NOT checked here; the case export checks that and refuses.
     */
    public data class SaveSketch(val sketch: CaseSketch) : UserEvent

    /**
     * Changes the saved sketch of the open project from [base] (what the user was shown) to [sketch]. Only the records that change get a
     * new revision; nothing is changed in place and nothing is deleted, and [Undo] writes the old records back as new revisions. Refused
     * for the reasons of [SketchCheck.problems], when no sketch is saved, when the saved sketch is no longer [base], and for a project
     * with a tapped outline (its case is not made from the sketch).
     */
    public data class EditSketch(val base: CaseSketch, val sketch: CaseSketch) : UserEvent

    // ---- tapped outline
    /**
     * Saves the outline tapped on a photo (ADR-0018 step F4) into the open project as ESTIMATED features the template does not own,
     * decision PROPOSED: the taps and the picture's pixel size, never the photo. A second save replaces the first as new revisions;
     * nothing is deleted. Refused when the taps do not make an outline. The three sizes are not part of it: they are caliper
     * readings, captured like any other. The project then needs a reader of format 1.2.
     *
     * A side reading belongs to the outline edge it was taken on. A save that puts side A or side B on another edge
     * ([PhotoOutline.movedSides]) while that side has a reading is refused, unless [retakeMovedReadings] is true: then that reading
     * is rejected as a retake (kept in the ledger) in the same command, and the side is asked for again.
     */
    public data class SaveTappedOutline(val outline: TappedOutline, val retakeMovedReadings: Boolean = false) : UserEvent

    // ---- export and sharing
    public data class Export(val request: ExportRequest = ExportRequest()) : UserEvent

    /** Stops the export that is running (a no-op when none is); the [Export] call then returns `Rejected`. Nothing is stored for a cancelled export; once storing has begun Cancel is refused (`Rejected`) and the export completes. */
    public data object CancelExport : UserEvent

    /** Writes a `.metrologie` package of the open project with the given redaction profile to [destination]. */
    public data class SharePackage(val profile: ExportProfile, val destination: Path, val salt: String? = null) : UserEvent

    /**
     * Copies one stored export file ([ExportFileView.path] of export [exportId]) to [destination] for another app, with the serials and
     * Bluetooth addresses a SHARE package replaces replaced in the copy. The stored file is not changed. Refused, with no file
     * written, when that cannot be done; the stored file must then not be handed out in its place.
     */
    public data class ShareExportFile(val exportId: String, val path: String, val destination: Path) : UserEvent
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
