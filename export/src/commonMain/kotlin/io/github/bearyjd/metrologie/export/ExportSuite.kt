package io.github.bearyjd.metrologie.export

import io.github.bearyjd.metrologie.core.model.Measurement
import io.github.bearyjd.metrologie.core.model.MeasurementId
import io.github.bearyjd.metrologie.core.model.RawFrame
import io.github.bearyjd.metrologie.core.model.Sha256
import io.github.bearyjd.metrologie.core.model.isSimulated
import io.github.bearyjd.metrologie.geometry.Mesh

/** What a file is (ADR-0005 item 3: the UI states the level of every output). */
public enum class ExportLevel { PARAMETRIC_SCRIPT, DIMENSIONED_SKETCH, MESH, DATA, PROVENANCE }

/** One produced file. [path] is relative to `exports/<exportId>/`. */
public class ExportFile(public val path: String, public val bytes: ByteArray, public val level: ExportLevel, public val mediaType: String) {
    /** Computed once (the case STL is tens of MB and the hash is asked for several times). */
    public val sha256: String by lazy { Sha256.hex(bytes) }
}

/** The set of files for one export plus its provenance header (`export.json`, already included in [files]). */
public class ExportBundle(
    public val exportId: String, public val files: List<ExportFile>, public val warnings: List<String> = emptyList(),
    private val header: ((String) -> ExportFile)? = null,
) {
    /** The same files under another id: only `export.json`, which names the id, is written anew. */
    public fun withId(id: String): ExportBundle {
        val h = checkNotNull(header) { "this bundle has no header to rewrite" }
        return ExportBundle(id, files.map { if (it.path == "export.json") h(id) else it }, warnings, h)
    }

    public fun file(path: String): ExportFile = files.first { it.path == path }
}

/** Which formats [ExportSuite.generate] writes. */
public data class ExportOptions(
    val scripts: Boolean = true,
    val drawings: Boolean = true,
    val meshes: Boolean = true,
    val freeCadMacro: Boolean = false,
    val readings: Boolean = true,
    val chordTolMm: Double = 0.005,
    val policy: PlaceholderPolicy = PlaceholderPolicy.LABEL,
    /** Photo-sketched corner radius and cut-outs for the phone case (ADR-0015); null exports the plain case. */
    val caseSketch: CaseSketch? = null,
)

/** Inputs recorded in the provenance header that the exporters cannot derive from the model. */
public data class ExportContext(
    val profile: String,
    val manifestSha256: String?,
    val appVersion: String,
    val plannerVersion: String? = null,
    val redactions: List<String> = emptyList(),
    val createdWall: String,
)

/**
 * Header text of the phone-case STL. [Stl.binary] keeps only 80 bytes ("bin " plus this text), so each text is at most 76 characters (tested) and
 * the partial-run note comes FIRST: appended at the end it was cut off. A run cut short by the time budget has the same shape but more
 * triangles, so its bytes differ from a full run. A photo sketch (every bump-out is part of one) is named with its PLACEHOLDER label, whatever
 * the readings carry.
 */
internal fun caseStlHeaderText(budgetHit: Boolean, bumpout: Boolean = false, outline: Boolean = false, sketched: Boolean = bumpout, synthetic: Boolean = false): String =
    if (synthetic) syntheticStlHeaderText(budgetHit, bumpout, outline, sketched)
    else if (outline) outlineStlHeaderText(budgetHit, bumpout)
    else if (bumpout && budgetHit) "PARTLY SIMPLIFIED; BUMP-OUT ESTIMATED (PLACEHOLDER); not print-verified"
    else if (bumpout) "BUMP-OUT ESTIMATED (PLACEHOLDER); phone case mm; not print-verified"
    else if (sketched && budgetHit) "PARTLY SIMPLIFIED; SKETCH ESTIMATED (PLACEHOLDER); not print-verified"
    else if (sketched) "SKETCHED SHAPE ESTIMATED (PLACEHOLDER); phone case mm; not print-verified"
    else if (budgetHit) "PARTLY SIMPLIFIED (time budget hit), ASSUMED fit, not print-verified"
    else "phone case, units mm, ASSUMED fit and wall, not verified on a print"

/** The same for a case around simulated sizes: that word comes before everything else, and the rest is shortened to fit. */
private fun syntheticStlHeaderText(budgetHit: Boolean, bumpout: Boolean, outline: Boolean, sketched: Boolean): String {
    val what = if (outline && bumpout) "OUTLINE+BUMP-OUT ESTIMATED" else if (outline) "OUTLINE ESTIMATED" else "phone case"
    if (sketched && !outline) return "SYNTHETIC; " + (if (budgetHit) "PARTLY SIMPLIFIED; " else "") + (if (bumpout) "BUMP-OUT" else "SKETCH") + " ESTIMATED (PLACEHOLDER)" + (if (budgetHit) "" else "; not print-verified")
    return "SYNTHETIC; " + (if (budgetHit) "PARTLY SIMPLIFIED; " else "") + what + "; fit ASSUMED" + (if (budgetHit) "" else "; mm; not print-verified")
}

/** The same for a case built from a tapped outline (ADR-0018 step F3): the outline is ESTIMATED and that note comes first, after a partial-run note. */
private fun outlineStlHeaderText(budgetHit: Boolean, bumpout: Boolean): String =
    if (bumpout && budgetHit) "PARTLY SIMPLIFIED; OUTLINE+BUMP-OUT ESTIMATED, fit ASSUMED; not printed"
    else if (bumpout) "OUTLINE+BUMP-OUT ESTIMATED from taps, fit ASSUMED; mm; not print-verified"
    else if (budgetHit) "PARTLY SIMPLIFIED; OUTLINE ESTIMATED from taps, fit ASSUMED; not printed"
    else "OUTLINE ESTIMATED from taps, fit ASSUMED; case mm; not print-verified"

/**
 * Metadata of the case 3MF (step G1). A 3MF has room for whole sentences, so it says what the 80-byte STL header says and more:
 * the header sentence itself ([caseStlHeaderText], so the two files cannot disagree), the banner of every other export
 * ([ExportModel.bannerLines]: units, status, the PLACEHOLDER warning), what is ESTIMATED and what is ASSUMED, and the [notes] of
 * the export (`caseNotes` plus the near-miss notices, the same list the case script and `export.json` get). Everything goes into
 * the three well-known names `Title`, `Description` and `Application`, as in the 3MF of the plain part; the core specification
 * as recalled wants other names to carry a namespace, and no slicer has been tried on either file (OQ-9).
 */
internal fun case3mfMetadata(model: ExportModel, budgetHit: Boolean, bumpout: Boolean, outline: Boolean, sketched: Boolean, notes: List<String>, cornerAssumed: Boolean = false): List<Pair<String, String>> {
    val lines = ArrayList<String>()
    lines += caseStlHeaderText(budgetHit, bumpout, outline, sketched || bumpout, model.synthetic)
    lines += model.bannerLines(photoShape = outline || sketched)
    if (outline) lines += "The outline and the features marked on it were tapped on a photo: ESTIMATED with PLACEHOLDER uncertainty, never measured. Only the caliper readings are measurements."
    else if (sketched && cornerAssumed) lines += "Cut-outs were sketched on a photo: ESTIMATED, not measured. The corner radius was not found on the photo: it is an ASSUMED default."
    else if (sketched) lines += "Corner radius and cut-outs were sketched on a photo: ESTIMATED, not measured."
    lines += "Fit constants (gap, wall, lip, cut-out margin) are ASSUMED, not measured."
    if (bumpout) lines += "BUMP-OUT ESTIMATED: its footprint was marked on a photo and its protrusion is a number the user typed; the room around the plug (margin) is ASSUMED."
    if (budgetHit) lines += "PARTLY SIMPLIFIED: the time budget was hit, so this mesh has the same shape as a full run but more triangles."
    notes.forEach { lines += "NOTE: " + Fmt.oneLine(it) }
    lines += "Not print-verified: nothing has been printed and the fit is untested. This 3MF has not been opened in a slicer (import UNVERIFIED)."
    lines += "Mesh built on the device by the Metrologie case generator (CaseMesh); a mesh approximates curves."
    return listOf(
        "Title" to model.modelId + if (outline) " case around a tapped outline" else " phone case",
        "Description" to lines.joinToString(" | "),
        "Application" to "Metrologie",
    )
}

/**
 * The two mesh files of a case, `<stem>_<name>.stl` and `<stem>_<name>.3mf`, both written from the one [mesh] (building it is the
 * slow step of an export and is done once by the caller). With [mustBeClosed] a mesh that is not one closed surface throws
 * [ExportRefused] before any byte is written, so neither file exists for it.
 */
internal fun caseMeshFiles(stem: String, name: String, mesh: Mesh, stlHeader: String, metadata: List<Pair<String, String>>, mustBeClosed: Boolean): List<ExportFile> {
    if (mustBeClosed) {
        // Surface nets can give a surface that is not a clean closed one where a part of the case is narrower than about a mesh step
        // (CaseMesh.buildOutline rounds the corners where this was seen). Such a file is not written. The cause is not known here, so none is named.
        val report = mesh.validate()
        val problems = report.problems.ifEmpty { if (CaseMesh.closedInStl(mesh)) emptyList() else listOf(NOT_CLOSED_IN_STL) }
        if (problems.isNotEmpty()) throw ExportRefused(listOf("the case for this outline did not come out as one closed surface (${problems.joinToString("; ")}), so no file was written. This is a limit of the app's mesh builder, not a fault in the readings; a very pointed corner or a very narrow part of the outline can cause it"))
    }
    return listOf(
        ExportFile("${stem}_$name.stl", Stl.binary(mesh, stlHeader), ExportLevel.MESH, "model/stl"),
        ExportFile("${stem}_$name.3mf", ThreeMf.package3mf(mesh, metadata), ExportLevel.MESH, "model/3mf"),
    )
}

private const val NOT_CLOSED_IN_STL = "two parts of the surface touch once the coordinates are rounded for the STL"

/** Says so when the case [mesh] is in more than one piece, or null. The files are still written: every piece is closed. */
internal fun casePiecesNote(mesh: Mesh): String? = CaseMesh.pieces(mesh).takeIf { it > 1 }?.let {
    "THE CASE IS IN $it SEPARATE PIECES: the cut-outs cut it apart, so it will not hold together as one part. Make a cut-out smaller or move it, then export again"
}

/**
 * Why the mesh of a phone case must not be written, or null when it is a closed manifold surface, also as the STL holds it, and, with a cut-out
 * [tapped] point by point (ADR-0019), in one piece. The two case mesh files are then left out with this warning (a triangle without area on a
 * straight edge leaves the surface closed and is no reason); the rest of the bundle, the case script included, is still written. A case of
 * dragged boxes that falls into pieces is written, with [casePiecesNote].
 */
internal fun caseMeshProblem(mesh: Mesh, tapped: Boolean): String? {
    val closed = CaseMesh.closedInStl(mesh)
    if (closed && !tapped) return null // the full report is only needed for the words
    val report = mesh.validate()
    val pieces = if (tapped) CaseMesh.pieces(mesh) else 1
    return if (!closed || !report.manifold || report.volume <= 0) "the phone case STL and 3MF were not written: the case did not come out as one closed surface (${report.problems.ifEmpty { listOf(NOT_CLOSED_IN_STL) }.joinToString("; ")}). " +
        "This is a limit of the app's mesh builder. The OpenSCAD script of the case is in the export"
    else if (pieces != 1) "the phone case STL and 3MF were not written: the cut-outs would cut the case into $pieces separate pieces. The OpenSCAD script of the case is in the export and has the same fault"
    else null
}

/** Pure single-call export: ModelIR-derived [ExportModel] in, bytes out. No I/O, no clock, no randomness. */
public object ExportSuite {
    private fun text(path: String, s: String, level: ExportLevel, media: String) = ExportFile(path, s.encodeToByteArray(), level, media)

    /**
     * The export id is a deterministic function of what is exported: `ex-` + 12 hex of SHA-256(model id, template hash, ledger heads,
     * options, and the marks below). The session stores a bundle in `exports/<id>/` and never rewrites a stored file, so two bundles
     * with different sets of files must not share an id.
     */
    public fun exportId(model: ExportModel, options: ExportOptions = ExportOptions(), caseOutline: CaseOutline? = null, outlineOnly: Boolean = false): String =
        // The outline is appended only when there is one, so every export without an outline keeps the id it had before outlines existed.
        // The same holds for "outline-only": it is appended only when set, so the ids of F3 exports do not change.
        // [CASE_3MF_MARK] is appended when the bundle holds a case 3MF (step G1). Such a bundle has one file more than the bundle the
        // same project gave before G1, so it gets a new id and with it a new folder: in the old folder the stored export.json would stay
        // (stored files are not rewritten) and would not list the 3MF written next to it. A bundle without a case mesh keeps its id.
        "ex-" + Sha256.hex((listOf(model.modelId, model.templateHash, model.ledgerHeads.entries.joinToString(",") { it.key + "=" + it.value }, options.toString()) + listOfNotNull(caseOutline?.toString(), if (outlineOnly && caseOutline != null) "outline-only" else null, if (hasCaseMesh(model, options, caseOutline)) CASE_3MF_MARK else null) + shapeMarks(model, options, caseOutline)).joinToString("\u001f")).substring(0, 12)

    internal const val CASE_3MF_MARK: String = "case-3mf"

    /**
     * Marks for exports whose SHAPE changed when the export check found a fault (E6-6). A stored bundle is never rewritten, so with the
     * old id a project exported before would keep handing out the old, wrong files. Exports that did not change get no mark.
     */
    internal fun shapeMarks(model: ExportModel, options: ExportOptions, caseOutline: CaseOutline?): List<String> {
        val part = try { PartGeometry.from(model) } catch (e: ExportRefused) { null }
        return listOfNotNull(
            if (part is PartGeometry.Plate && (part.eyMm != null || part.pyMm != null)) "plate-rows-from-readings" else null,
            if (part is PartGeometry.Cylinder && PartGeometry.stockChordTol(part.d / 2, options.chordTolMm) < options.chordTolMm) "cylinder-finer" else null,
            if (hasCaseMesh(model, options, caseOutline)) "case-edges-kept" else null,
            // Not the shape but the label of a sketched case: a stored bundle would keep the STL and 3MF whose header does not say PLACEHOLDER.
            if (options.caseSketch != null && caseOutline == null && hasCaseMesh(model, options, null)) "sketch-labelled" else null,
        )
    }

    /** Whether [generate] writes the two case mesh files for these inputs: meshes selected, and an outline or a block to build the case around. */
    internal fun hasCaseMesh(model: ExportModel, options: ExportOptions, caseOutline: CaseOutline?): Boolean =
        // A model that has no geometry is refused by generate before any id is used; here it only means "no case".
        options.meshes && (caseOutline != null || try { PartGeometry.from(model) is PartGeometry.Block } catch (e: ExportRefused) { false })

    public fun stl(model: ExportModel, chordTolMm: Double = 0.005): ByteArray =
        Stl.binary(PartGeometry.from(model).mesh(chordTolMm), stlHeader(model))

    public fun stlAscii(model: ExportModel, chordTolMm: Double = 0.005): String =
        Stl.ascii(PartGeometry.from(model).mesh(chordTolMm), stlHeader(model).replace(' ', '_'))

    public fun threeMf(model: ExportModel, chordTolMm: Double = 0.005): ByteArray =
        ThreeMf.package3mf(
            PartGeometry.from(model).mesh(chordTolMm),
            listOf(
                "Title" to model.modelId,
                "Description" to model.bannerLines().joinToString(" | "),
                "Application" to "Metrologie",
            ),
        )

    private fun stlHeader(m: ExportModel): String =
        // 80 bytes, "bin " included: the longest template id still leaves the uncertainty note whole (tested).
        (if (m.synthetic) "SYNTHETIC ${m.templateId} mm" else "Metrologie ${m.templateId} units mm") + if (m.hasPlaceholder) " PLACEHOLDER-UNCERTAINTY UNVERIFIED" else " determined unverified"

    public fun generate(
        model: ExportModel,
        context: ExportContext,
        measurements: List<Measurement> = emptyList(),
        rawFrames: List<RawFrame> = emptyList(),
        options: ExportOptions = ExportOptions(),
        /** Which feature each reading was taken for (from live associations); empty leaves the feature columns blank. */
        targets: Map<MeasurementId, ReadingTarget> = emptyMap(),
        /**
         * A tapped outline (ADR-0018 step F3). When given, the case files are built around this polygon (`<stem>_outline_case.scad`,
         * `.stl` and `.3mf`) instead of the rounded-rectangle phone case, with the cut-outs and bump-outs of [ExportOptions.caseSketch] (its corner
         * radius is not used: the outline has its own corners). Any problem with the outline, its readings or a feature refuses the
         * whole export; it never falls back to a plain shape (ADR-0018 decision 7). Null leaves every output as it was.
         */
        caseOutline: CaseOutline? = null,
        /**
         * With a [caseOutline]: leave out every file that describes the template part itself (`<stem>.scad`, the CadQuery and build123d
         * scripts, the drawings, `<stem>.stl`, `<stem>.3mf`). The session sets this for a tapped outline that is not a box (ADR-0018
         * step F4): such a project carries its three readings (two outline edges and the height) on the block template, and a block of
         * those three numbers is not the object, so no file of it is written. Ignored without an outline.
         */
        outlineOnly: Boolean = false,
        /**
         * Plain sentences about how the case's shape was made that the reader of the files must see, for example that a tapped
         * outline was adjusted to the caliper readings and by how much (ADR-0018, step F5). Each is written as a comment into the
         * case script and into `export.json` (`caseNotes`). The notice for a bump-out box that was a near miss
         * ([CaseSketch.notices]) is added to them here. Empty writes nothing, so every output stays byte for byte as it was.
         * Not part of the export id: a note only describes what the ledger heads already cover.
         */
        caseNotes: List<String> = emptyList(),
        /**
         * The rows of the readings files: every revision, the rejected and superseded ones too, so that a reading that was taken again
         * stays visible ([MeasurementExport] marks which rows are current). [measurements] stays the evidence behind the model and
         * is all that [ExportOptions.policy] judges. Null writes [measurements].
         */
        allReadings: List<Measurement>? = null,
        /** Fraction 0..1 of the slow part (the phone-case mesh); may throw `CancellationException` to abort. Not part of the export id. */
        onProgress: ((Float) -> Unit)? = null,
    ): ExportBundle {
        // A tapped outline is always PLACEHOLDER (ADR-0018), so policy REFUSE refuses it whatever the model's parameters are.
        if (options.policy == PlaceholderPolicy.REFUSE && (model.hasPlaceholder || caseOutline != null || options.caseSketch != null))
            throw ExportRefused(listOfNotNull(
                if (model.hasPlaceholder) "parameters " + model.placeholderParams.joinToString(", ") { it.name } + " rest on PLACEHOLDER uncertainty (policy REFUSE)" else null,
                if (caseOutline != null) "the outline was tapped on a photo and rests on PLACEHOLDER uncertainty, so no case is built from it (policy REFUSE)" else null,
                if (caseOutline == null && options.caseSketch != null) "the corner radius and cut-outs were sketched on a photo and have no measured uncertainty (policy REFUSE)" else null,
            ))
        val files = ArrayList<ExportFile>()
        val warnings = ArrayList<String>()
        val stem = model.stem
        // A sketch that does not fit the measured block is left out of the case files (with a warning); it must not block every other output.
        val block = PartGeometry.from(model) as? PartGeometry.Block
        var caseSketch = options.caseSketch
        val outlineCuts = caseSketch?.cutouts.orEmpty(); val outlineBumps = caseSketch?.bumpouts.orEmpty()
        if (caseOutline != null) caseOutline.problems(outlineCuts, outlineBumps).takeIf { it.isNotEmpty() }?.let { throw ExportRefused(it) }
        else if (caseSketch != null && block != null) {
            val problems = caseSketch.problems(block.l, block.w)
            // A case without its bump-out would not fit the plug, so it is never exported silently as a plain case.
            if (problems.isNotEmpty() && caseSketch.bumpouts.isNotEmpty()) throw ExportRefused(problems)
            if (problems.isNotEmpty()) {
                warnings += "photo sketch not applied to the phone case (plain case exported): " + problems.joinToString("; ")
                caseSketch = null
            }
        }
        // A bump-out box that missed the edge by a few millimetres is built at that edge, and the reader of the files is told so
        // (ADR-0017, note of 2026-12-19 on step F7): in the case script, in export.json and in the warnings. Computed here, from the
        // sketch that is built, so both entry points get it by one rule; nothing is stored and no format changes. Without a near
        // miss the list is the caller's, so every output stays byte for byte as it was.
        val placementNotes = when {
            caseOutline != null -> caseOutline.notices(outlineCuts, outlineBumps)
            caseSketch != null && block != null -> caseSketch.notices(block.l, block.w)
            else -> emptyList()
        }
        var allNotes = caseNotes + placementNotes
        warnings += placementNotes
        val partFiles = !(outlineOnly && caseOutline != null)
        if (!partFiles) warnings += "only the case around the tapped outline was written: the project's three readings are two outline edges and the height, so the template part (a block of those numbers) is not the object and no file of it is made"
        if (options.scripts) {
            if (partFiles) files += text("$stem.scad", Scripts.openScad(model), ExportLevel.PARAMETRIC_SCRIPT, "text/plain")
            if (caseOutline != null) files += text("${stem}_outline_case.scad", Scripts.outlineCaseOpenScad(model, caseOutline, outlineCuts, outlineBumps, allNotes), ExportLevel.PARAMETRIC_SCRIPT, "text/plain")
            else Scripts.phoneCaseOpenScad(model, caseSketch, allNotes)?.let { files += text("${stem}_phone_case.scad", it, ExportLevel.PARAMETRIC_SCRIPT, "text/plain") }
            if (partFiles) files += text("${stem}_cadquery.py", Scripts.cadQuery(model), ExportLevel.PARAMETRIC_SCRIPT, "text/x-python")
            if (partFiles) files += text("${stem}_build123d.py", Scripts.build123d(model), ExportLevel.PARAMETRIC_SCRIPT, "text/x-python")
        }
        if (options.freeCadMacro && partFiles) files += text("$stem.FCMacro", Scripts.freeCadMacro(model), ExportLevel.PARAMETRIC_SCRIPT, "text/x-python")
        if (options.drawings && partFiles) {
            val d = Drawings.of(model)
            files += text("$stem.svg", Svg.write(d), ExportLevel.DIMENSIONED_SKETCH, "image/svg+xml")
            files += text("$stem.dxf", Dxf.write(d), ExportLevel.DIMENSIONED_SKETCH, "image/vnd.dxf")
        }
        if (options.meshes) {
            if (partFiles) files += ExportFile("$stem.stl", stl(model, options.chordTolMm), ExportLevel.MESH, "model/stl")
            if (caseOutline != null) {
                val simplifyStats = FlatSimplify.Stats()
                val mesh = CaseMesh.buildOutline(caseOutline, outlineCuts, outlineBumps, onProgress = onProgress, stats = simplifyStats)
                casePiecesNote(mesh)?.let { warnings += it; allNotes = allNotes + it }
                // The STL and the 3MF come from this one mesh; one that is not a closed surface refuses the export and writes neither.
                files += caseMeshFiles(stem, "outline_case", mesh, caseStlHeaderText(simplifyStats.budgetHit, outlineBumps.isNotEmpty(), outline = true, synthetic = model.synthetic),
                    case3mfMetadata(model, simplifyStats.budgetHit, outlineBumps.isNotEmpty(), outline = true, sketched = false, notes = allNotes), mustBeClosed = true)
            } else (PartGeometry.from(model) as? PartGeometry.Block)?.let { b ->
                // The phone case, ready to slice: built on the device from the same sizes and constants as the OpenSCAD script (ASSUMED fit and wall).
                val simplifyStats = FlatSimplify.Stats()
                val caseMesh = CaseMesh.build(b.l, b.w, b.h, caseSketch, onProgress = onProgress, stats = simplifyStats)
                // The time budget can cut the simplification short: same shape, more triangles, bytes differ from a full run. Say so in the files themselves.
                val bump = caseSketch?.bumpouts?.isNotEmpty() == true
                val meshProblem = caseMeshProblem(caseMesh, tapped = caseSketch?.cutouts?.any { it.isPolygon } == true)
                if (meshProblem == null) casePiecesNote(caseMesh)?.let { warnings += it; allNotes = allNotes + it }
                if (meshProblem != null) warnings += meshProblem
                else files += caseMeshFiles(stem, "phone_case", caseMesh, caseStlHeaderText(simplifyStats.budgetHit, bump, sketched = caseSketch != null, synthetic = model.synthetic),
                    case3mfMetadata(model, simplifyStats.budgetHit, bump, outline = false, sketched = caseSketch != null, notes = allNotes, cornerAssumed = caseSketch?.cornerAssumed == true), mustBeClosed = false)
            }
            if (partFiles) files += ExportFile("$stem.3mf", threeMf(model, options.chordTolMm), ExportLevel.MESH, "model/3mf")
        }
        val rows = allReadings ?: measurements
        if (options.readings && rows.isNotEmpty()) {
            files += text("readings.json", MeasurementExport.json(rows, rawFrames, options.policy, targets), ExportLevel.DATA, "application/json")
            files += text("readings.csv", MeasurementExport.csv(rows, rawFrames, options.policy, targets), ExportLevel.DATA, "text/csv")
        }
        val id = exportId(model, options, caseOutline, outlineOnly)
        val contents = files.toList()
        val header = { i: String -> ExportFile("export.json", ExportHeader.build(i, model, context, contents, measurements, caseOutline, outlineOnly, allNotes, sketched = caseSketch != null, assumedCornerMm = caseSketch?.takeIf { caseOutline == null && block != null && it.cornerAssumed }?.cornerRadiusMm).encodeToByteArray(), ExportLevel.PROVENANCE, "application/json") }
        return ExportBundle(id, contents + header(id), warnings, header)
    }
}

/** Builder for `exports/<exportId>/export.json` (PROJECT_FORMAT section 11.2). */
public object ExportHeader {
    public const val FORMAT: String = "metrologie-export"
    public const val FORMAT_VERSION: Int = 1

    public fun build(
        exportId: String, model: ExportModel, context: ExportContext, files: List<ExportFile>, measurements: List<Measurement> = emptyList(),
        /**
         * A tapped outline the case files were built from; adds a `caseOutline` entry and makes the export a PLACEHOLDER one. The entry
         * holds the outline's points and the readings with their values as the generator got them, so the bundle says what the case was
         * built from even without the script and without a readings file. Null adds nothing.
         */
        caseOutline: CaseOutline? = null,
        /**
         * With a [caseOutline]: the bundle holds no file of the template part ([ExportSuite.generate]'s `outlineOnly`), because the
         * template is not the object and only carried the readings. The `model` entry then says so: `describesObject` false, a
         * statement in place of the status sentence, and for every parameter what its reading really is. Ignored without an outline.
         */
        outlineOnly: Boolean = false,
        /** Sentences about how the case's shape was made ([ExportSuite.generate]'s `caseNotes`); written as `caseNotes` when not empty. */
        caseNotes: List<String> = emptyList(),
        /** The case files use a photo sketch, which has no measured budget: the export is a PLACEHOLDER one whatever the readings carry. */
        sketched: Boolean = false,
        /** The case's corner radius when it is a default and not read from the photo ([CaseSketch.cornerAssumed]); null adds nothing. */
        assumedCornerMm: Double? = null,
    ): String {
        // The template only carried the readings: its parameters are not sizes of a part of that shape, and the header must not say they are.
        val carrier = outlineOnly && caseOutline != null
        fun meaning(p: ExportParam): String = when {
            caseOutline?.height?.id in p.evidence -> "the height of the object, read with the caliper"
            caseOutline?.scaleReadings.orEmpty().any { it.id in p.evidence } -> "the length of one edge of the tapped outline, read with the caliper; it sets or checks the outline's scale and is not a length or a width of the object"
            else -> "a value carried on the template; not a size of the object and not used for the case"
        }
        val readingsPlaceholder = measurements.any { it.uncertainty.isPlaceholder }
        val placeholder = model.hasPlaceholder || readingsPlaceholder || caseOutline != null || sketched
        val instruments = (model.params.mapNotNull { it.instrument }.flatMap { it.split("; ") }).distinct().sorted()
        val header = linkedMapOf<String, Any?>(
            "format" to FORMAT,
            "formatVersion" to FORMAT_VERSION,
            "exportId" to exportId,
            "profile" to context.profile,
            "createdWall" to context.createdWall,
            "source" to linkedMapOf<String, Any?>("manifestSha256" to context.manifestSha256, "ledgerHeads" to model.ledgerHeads),
            "app" to linkedMapOf<String, Any?>("version" to context.appVersion, "estimatorVersion" to model.estimatorVersion, "plannerVersion" to context.plannerVersion),
            "model" to linkedMapOf<String, Any?>(
                "id" to model.modelId, "templateId" to model.templateId, "templateHash" to model.templateHash,
                "geometryProgramHash" to model.geometryProgramHash, "status" to model.status, "accuracyClass" to model.accuracyClass,
                "statement" to if (carrier) CARRIER_STATEMENT else model.statusLine(photoShape = caseOutline != null || sketched), "assumptions" to model.assumptions, "discrete" to model.discrete,
                "parameters" to model.params.map { p ->
                    linkedMapOf<String, Any?>(
                        "name" to p.name, "valueMm" to JsonOut.Raw(Fmt.num(p.valueMm, 9)), "sigmaMm" to JsonOut.Raw(Fmt.num(p.sigmaMm, 9)),
                        "valueClass" to p.valueClass, "uncertaintyBasis" to p.uncertaintyBasis, "placeholder" to p.placeholder,
                        "instrument" to p.instrument, "evidence" to p.evidence,
                    ).also { if (p.synthetic) it["synthetic"] = true; if (carrier) it["meaning"] = meaning(p) }
                },
            ).also { if (carrier) it["describesObject"] = false; model.assumedShape?.let { s -> it["assumedShape"] = s } },
            "placeholderUncertainty" to placeholder,
            "placeholderParameters" to model.placeholderParams.map { it.name },
            "placeholderStatement" to if (placeholder) "This export contains values whose uncertainty is a PLACEHOLDER; they are unverified and make no accuracy claim." else null,
            "instruments" to instruments,
            "redactions" to context.redactions,
            "files" to files.filter { it.path != "export.json" }.map {
                linkedMapOf<String, Any?>("path" to it.path, "size" to it.bytes.size, "sha256" to it.sha256, "role" to "export", "level" to it.level, "mediaType" to it.mediaType)
            },
        )
        // Written only when true: a file without the key was made from no reading known to be simulated, or by a version before 2026-12-22.
        if (model.synthetic || measurements.any { it.isSimulated }) { header["synthetic"] = true; header["syntheticStatement"] = ExportModel.SYNTHETIC_STATEMENT }
        if (model.weakerCheck) { header["weakerCheck"] = true; header["weakerCheckStatement"] = ExportModel.WEAKER_CHECK_STATEMENT }
        if (assumedCornerMm != null) header["caseCornerRadius"] = linkedMapOf<String, Any?>(
            "valueMm" to JsonOut.Raw(mm(assumedCornerMm)), "valueClass" to "ASSUMED",
            "statement" to "No corner rounding was found on the photo, so the case uses a default radius. It is neither estimated nor measured.",
        )
        if (caseOutline != null) header["caseOutline"] = linkedMapOf<String, Any?>(
            "valueClass" to "ESTIMATED", "uncertainty" to "PLACEHOLDER", "source" to "taps on a photo",
            "statement" to "The outline was tapped on a photo. It is an unmeasured estimate; only the listed caliper readings are measurements. Fit and wall are ASSUMED. Nothing has been printed.",
            "vertexCount" to caseOutline.vertices.size, "scaleReadingIds" to caseOutline.scaleReadings.map { it.id }, "heightReadingId" to caseOutline.height?.id,
            "basis" to caseOutline.basis,
            // What the case was built from, as given to the generator (the digits are arithmetic, not accuracy).
            "heightReading" to caseOutline.height?.let { outlineReading(it) },
            "scaleReadings" to caseOutline.scaleReadings.map { outlineReading(it) },
            "verticesStatement" to "Outline points in millimetres, picture axes (x to the right, y down) about the object's centre, in the order given. ESTIMATED from taps with PLACEHOLDER uncertainty; not measurements.",
            "verticesMm" to caseOutline.vertices.map { JsonOut.Raw("[" + mm(it.x) + ", " + mm(it.y) + "]") },
        )
        if (caseNotes.isNotEmpty()) header["caseNotes"] = caseNotes.map { Fmt.oneLine(it) }
        return JsonOut.write(header)
    }

    /**
     * The `model.statement` of a bundle that holds only the case around a tapped outline. It stands in for the status sentence
     * ("determined, unverified"), which would say that a part of the template's shape was determined.
     */
    public const val CARRIER_STATEMENT: String =
        "The object is not a part of this template and no part of this template was determined. The template only carried the caliper readings " +
            "through the estimator: each parameter is one reading (see its meaning), and status says only that every reading has a value. " +
            "The object's shape is the tapped outline in caseOutline (ESTIMATED, PLACEHOLDER uncertainty). Unverified; not an accuracy claim."

    /** A reading the outline case used: its value and what made it usable (accepted, from the instrument or typed from it). No uncertainty is known here, so none is written. */
    private fun outlineReading(r: CaseReading): Map<String, Any?> =
        linkedMapOf("id" to r.id, "valueMm" to JsonOut.Raw(mm(r.valueMm)), "confirmation" to r.confirmation, "source" to r.source)

    /** A value that is not a number is written as null (this builder is public and may be handed an outline that [ExportSuite.generate] would refuse). */
    private fun mm(v: Double): String = if (v.isFinite() && kotlin.math.abs(v) < 1e12) Fmt.num(v, 9) else "null"
}
