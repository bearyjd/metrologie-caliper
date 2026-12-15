package io.github.bearyjd.metrologie.export

import io.github.bearyjd.metrologie.core.model.FitProfile
import io.github.bearyjd.metrologie.core.model.Measurement
import io.github.bearyjd.metrologie.core.model.RawFrame
import io.github.bearyjd.metrologie.core.model.Sha256
import io.github.bearyjd.metrologie.core.model.ValueClass
import io.github.bearyjd.metrologie.core.model.isSimulated
import io.github.bearyjd.metrologie.geometry.GeometryException
import io.github.bearyjd.metrologie.geometry.Mesh

/** What a file is (ADR-0005 item 3: the UI states the level of every output). */
public enum class ExportLevel { PARAMETRIC_SCRIPT, DIMENSIONED_SKETCH, MESH, DATA, PROVENANCE }

/** One produced file. [path] is relative to `exports/<exportId>/`. */
public class ExportFile(public val path: String, public val bytes: ByteArray, public val level: ExportLevel, public val mediaType: String) {
    public val sha256: String by lazy(LazyThreadSafetyMode.NONE) { Sha256.hex(bytes) }
}

/** The set of files for one export plus its provenance header (`export.json`, already included in [files]). */
public class ExportBundle(
    public val exportId: String,
    public val files: List<ExportFile>,
    /** What was asked for and is not in [files], one sentence each with the reason. */
    public val omissions: List<String> = emptyList(),
    /** What the fit coupon that was asked for became; null when none was asked for. */
    public val coupon: CouponRecord? = null,
) {
    public fun file(path: String): ExportFile = files.first { it.path == path }
}

/** Which formats [ExportSuite.generate] writes. */
public data class ExportOptions(
    val scripts: Boolean = true,
    val drawings: Boolean = true,
    val meshes: Boolean = true,
    /**
     * Also write the phone case mesh as 3MF (needs [meshes]). Off by default: for a phone-sized case it is tens of megabytes
     * held in memory, and that has not been tried on a device.
     */
    val caseThreeMf: Boolean = false,
    val freeCadMacro: Boolean = false,
    val readings: Boolean = true,
    val chordTolMm: Double = 0.005,
    val policy: PlaceholderPolicy = PlaceholderPolicy.LABEL,
    /** Photo-sketched corner radius and cut-outs for the phone case (ADR-0015); null exports the plain case. */
    val caseSketch: CaseSketch? = null,
    /** Clearance, wall and lip chosen for one printer and material; changes design constants of the case and coupon only. */
    val fitProfile: FitProfile? = null,
    /** Also write a fit coupon (script and STL, as [scripts] and [meshes] say) with one piece per clearance; null writes none. */
    val fitCouponMm: List<Double>? = null,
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

/** Pure single-call export: ModelIR-derived [ExportModel] in, bytes out. No I/O, no clock, no randomness. */
public object ExportSuite {
    private fun text(path: String, s: String, level: ExportLevel, media: String) = ExportFile(path, s.encodeToByteArray(), level, media)

    /**
     * Raise this whenever a writer changes its output. It is part of the export id, so a corrected writer produces a new
     * export folder; without it the session keeps the files already written under the old id.
     */
    private const val WRITER_REVISION: Int = 9

    /** A deterministic function of what is exported: `ex-` + 12 hex of SHA-256(model id, template, ledger heads, options, writer revision). */
    public fun exportId(model: ExportModel, options: ExportOptions = ExportOptions()): String {
        // The profile's texts are free text: toString alone lets one run into the other, so their lengths are hashed too.
        val textLengths = options.fitProfile?.let { "${it.printer.length},${it.material.length}" }.orEmpty()
        val parts = listOf(
            model.modelId, model.templateHash, model.ledgerHeads.entries.joinToString(",") { it.key + "=" + it.value },
            options.toString() + textLengths, WRITER_REVISION.toString(),
        )
        return "ex-" + Sha256.hex(parts.joinToString("\u001f")).substring(0, 12)
    }

    /** Every mesh that goes into a file passes here: one that is not a closed, oriented solid refuses the export. */
    internal fun validated(mesh: Mesh, what: String): Mesh {
        val report = mesh.validate()
        if (!report.valid) throw ExportRefused(listOf("the $what mesh failed validation: " + report.problems.joinToString("; ")))
        return mesh
    }

    private fun partMesh(model: ExportModel, chordTolMm: Double): Mesh {
        val part = PartGeometry.from(model)
        val mesh = try { part.mesh(chordTolMm) } catch (e: GeometryException) {
            throw ExportRefused(listOf("the part mesh could not be built: " + e.message))
        }
        return validated(mesh, "part")
    }

    public fun stl(model: ExportModel, chordTolMm: Double = 0.005): ByteArray =
        Stl.binary(partMesh(model, chordTolMm), stlHeader(model))

    public fun stlAscii(model: ExportModel, chordTolMm: Double = 0.005): String =
        Stl.ascii(partMesh(model, chordTolMm), stlHeader(model).replace(' ', '_'))

    public fun threeMf(model: ExportModel, chordTolMm: Double = 0.005): ByteArray =
        ThreeMf.package3mf(
            partMesh(model, chordTolMm),
            listOf(
                "Title" to model.modelId,
                "Description" to model.bannerLines().joinToString(" | "),
                "Application" to "Metrologie",
            ),
        )

    /** An STL header holds 80 bytes, so SYNTHETIC goes first and the wording after it is shorter. */
    private fun stlHeader(m: ExportModel): String = when {
        m.geometryAssumption != null -> (if (m.synthetic) "SYNTHETIC " else "") + m.templateId +
            (if (m.hasPlaceholder) " mm PLACEHOLDER UNVERIFIED" else " units mm determined unverified") +
            when (m.templateId) {
                PartGeometry.SLOT_PLATE -> " ends ASSUMED"
                in PartGeometry.steppedShaftTemplates -> " coaxial ASSUMED"
                PartGeometry.L_BRACKET -> " square ASSUMED"
                else -> " bore ASSUMED"
            }
        m.synthetic -> "SYNTHETIC Metrologie ${m.templateId} mm" + if (m.hasPlaceholder) " PLACEHOLDER UNVERIFIED" else " unverified"
        m.hasPlaceholder -> "Metrologie ${m.templateId} units mm PLACEHOLDER-UNCERTAINTY UNVERIFIED"
        else -> "Metrologie ${m.templateId} units mm determined unverified"
    }

    /** The case mesh files, or why there are none. */
    private class CaseMeshes(val files: List<ExportFile>, val omitted: String?)

    /**
     * The phone case STL (and 3MF when asked for), built on the device from the same sizes and [CaseDesign] constants as the
     * scripts. A case mesh that fails validation is left out; it does not take the part export with it.
     */
    private fun caseMeshes(
        model: ExportModel, block: PartGeometry.Block, sketch: CaseSketch?, withThreeMf: Boolean, profile: FitProfile?,
    ): CaseMeshes {
        val mesh = try { CaseMesh.build(block.l, block.w, block.h, sketch, profile = profile) } catch (e: MeshTooLarge) {
            return CaseMeshes(emptyList(), e.reason("phone case"))
        }
        val report = mesh.validate()
        if (!report.valid) {
            return CaseMeshes(emptyList(), "the phone case mesh failed validation and was left out: " + report.problems.joinToString("; "))
        }
        meshBudgetProblem(mesh, "phone case")?.let { return CaseMeshes(emptyList(), it) }
        val files = mutableListOf(ExportFile("${model.stem}_phone_case.stl", Stl.binary(mesh, caseStlHeader(model, sketch)), ExportLevel.MESH, "model/stl"))
        if (withThreeMf) {
            val constants = CaseDesign.assumed(sketch, profile).joinToString { "${it.name} = ${Fmt.num(it.value)} ${it.unit}" }
            val description = model.bannerLines() + "Phone case, ASSUMED design constants: $constants" + CaseDesign.openings(sketch) +
                "Fit is not verified on a print."
            val threeMf = ThreeMf.package3mf(
                mesh,
                listOf("Title" to "${model.modelId} phone case", "Description" to description.joinToString(" | "), "Application" to "Metrologie"),
            )
            files += ExportFile("${model.stem}_phone_case.3mf", threeMf, ExportLevel.MESH, "model/3mf")
        }
        return CaseMeshes(files, null)
    }

    /**
     * An STL header holds 80 bytes, so SYNTHETIC and PLACEHOLDER go first and the wording after them is shorter. Without
     * cut-outs the statement about openings takes the place of the longer wording.
     */
    private fun caseStlHeader(m: ExportModel, sketch: CaseSketch?): String {
        val labels = (if (m.synthetic) "SYNTHETIC " else "") + (if (m.hasPlaceholder) "PLACEHOLDER " else "")
        val openings = CaseDesign.openings(sketch)
        return when {
            !sketch?.cutouts.isNullOrEmpty() && m.hasPlaceholder -> "${labels}case mm ASSUMED fit and wall, not verified on a print"
            !sketch?.cutouts.isNullOrEmpty() ->
                if (m.synthetic) "SYNTHETIC phone case, mm, ASSUMED fit and wall, not verified on a print"
                else "phone case, units mm, ASSUMED fit and wall, not verified on a print"
            m.hasPlaceholder -> "${labels}case mm ASSUMED; $openings"
            else -> (if (m.synthetic) "SYNTHETIC case" else "phone case") + " mm ASSUMED unverified; $openings"
        }
    }

    /** The most triangles of an STL that tools/atelier reads. */
    internal const val MAX_MESH_TRIANGLES: Int = 2_000_000

    /** Why a case or coupon mesh is too large to be checked, and so is left out; null when it is not. */
    internal fun meshBudgetProblem(mesh: Mesh, what: String, maxTriangles: Int = MAX_MESH_TRIANGLES): String? =
        "the $what mesh has ${mesh.triangleCount} triangles, more than the $maxTriangles that the computer check reads, and was left out"
            .takeIf { mesh.triangleCount > maxTriangles }

    /** The coupon files and what export.json says about them. */
    private class Coupon(val files: List<ExportFile>, val record: CouponRecord)

    private fun coupon(
        model: ExportModel, block: PartGeometry.Block?, noCase: String?, options: ExportOptions, clearances: List<Double>,
    ): Coupon {
        fun none(reason: String) = Coupon(emptyList(), CouponRecord(clearances, omitted = reason))
        if (block == null || noCase != null) return none("no fit coupon: this export has no phone case")
        val corner = options.caseSketch?.cornerRadiusMm ?: CaseDesign.DEFAULT_CORNER
        val sizes = CaseDesign.sizes(options.fitProfile)
        FitCoupon.unbuildable(block.l, block.w, block.h, sizes, corner, clearances)?.let { return none(it) }
        val files = ArrayList<ExportFile>()
        var meshOmitted: String? = null
        var printFile: String? = null
        if (options.scripts) Scripts.fitCouponBuild123d(model, clearances, options.caseSketch, options.fitProfile)?.let {
            files += text("${model.stem}_fit_coupon_build123d.py", it, ExportLevel.PARAMETRIC_SCRIPT, "text/x-python")
        }
        val mesh = if (!options.meshes) null else try { FitCoupon.mesh(block.w, block.h, clearances, corner, options.fitProfile) } catch (e: MeshTooLarge) {
            meshOmitted = e.reason("fit coupon")
            null
        }
        if (mesh != null) {
            val report = mesh.validate()
            val header = (if (model.synthetic) "SYNTHETIC " else "") + (if (model.hasPlaceholder) "PLACEHOLDER " else "") +
                "fit coupon mm ASSUMED, not verified on a print"
            meshOmitted = if (!report.valid) "the fit coupon mesh failed validation and was left out: " + report.problems.joinToString("; ")
            else meshBudgetProblem(mesh, "fit coupon")
            if (meshOmitted == null) {
                val stl = ExportFile("${model.stem}_fit_coupon.stl", Stl.binary(mesh, header), ExportLevel.MESH, "model/stl")
                files += stl
                printFile = stl.path
            }
        }
        return Coupon(files, CouponRecord(clearances, meshOmitted = meshOmitted, printFile = printFile))
    }

    public fun generate(
        model: ExportModel,
        context: ExportContext,
        measurements: List<Measurement> = emptyList(),
        rawFrames: List<RawFrame> = emptyList(),
        options: ExportOptions = ExportOptions(),
        /**
         * Every reading the project holds, rejected, superseded and retaken ones included. They are listed in readings.json
         * and readings.csv for the record and never reach the model: [measurements] stays the evidence. Empty means
         * the files list [measurements] only.
         */
        history: List<Measurement> = emptyList(),
    ): ExportBundle {
        val listed = history.ifEmpty { measurements }
        if (options.policy == PlaceholderPolicy.REFUSE && model.hasPlaceholder)
            throw ExportRefused(listOf("parameters " + model.placeholderParams.joinToString(", ") { it.name } + " rest on PLACEHOLDER uncertainty (policy REFUSE)"))
        // Refused before anything is built, whether or not the model has a phone case to apply them to.
        val sizes = CaseDesign.sizes(options.fitProfile)
        options.fitCouponMm?.let { FitCoupon.requireUsable(it) }
        val files = ArrayList<ExportFile>()
        val stem = model.stem
        // Geometry is built only for outputs that need it: a model it refuses can still export its readings.
        val block = if (options.scripts || options.meshes) PartGeometry.from(model) as? PartGeometry.Block else null
        // Some parts have a build123d script and meshes only; what else was asked for is named as left out.
        val scriptOnly = model.templateId in PartGeometry.build123dOnly
        val shape = when (model.templateId) {
            PartGeometry.PLATE_GRID -> "plate layout"
            PartGeometry.SLOT_PLATE -> "slotted plate"
            in PartGeometry.steppedShaftTemplates -> "stepped shaft"
            PartGeometry.L_BRACKET -> "L-bracket"
            else -> "bored cylinder"
        }
        val leftOut = if (!scriptOnly) emptyList() else listOfNotNull(
            "there is no OpenSCAD or CadQuery script for this $shape, only a build123d script".takeIf { options.scripts },
            "there is no FreeCAD macro for this $shape".takeIf { options.freeCadMacro },
            "there is no drawing for this $shape".takeIf { options.drawings },
        )
        val wantsCase = block != null
        val noCase = if (wantsCase) CaseDesign.unbuildable(block!!.l, block.w, block.h, sizes) else null
        var caseMeshes: CaseMeshes? = null
        if (options.scripts) {
            if (!scriptOnly) files += text("$stem.scad", Scripts.openScad(model), ExportLevel.PARAMETRIC_SCRIPT, "text/plain")
            Scripts.phoneCaseOpenScad(model, options.caseSketch, options.fitProfile)?.let { files += text("${stem}_phone_case.scad", it, ExportLevel.PARAMETRIC_SCRIPT, "text/plain") }
            Scripts.phoneCaseBuild123d(model, options.caseSketch, options.fitProfile)?.let { files += text("${stem}_phone_case_build123d.py", it, ExportLevel.PARAMETRIC_SCRIPT, "text/x-python") }
            if (!scriptOnly) files += text("${stem}_cadquery.py", Scripts.cadQuery(model), ExportLevel.PARAMETRIC_SCRIPT, "text/x-python")
            files += text("${stem}_build123d.py", Scripts.build123d(model), ExportLevel.PARAMETRIC_SCRIPT, "text/x-python")
        }
        if (options.freeCadMacro && !scriptOnly) files += text("$stem.FCMacro", Scripts.freeCadMacro(model), ExportLevel.PARAMETRIC_SCRIPT, "text/x-python")
        if (options.drawings && !scriptOnly) {
            val d = Drawings.of(model)
            files += text("$stem.svg", Svg.write(d), ExportLevel.DIMENSIONED_SKETCH, "image/svg+xml")
            files += text("$stem.dxf", Dxf.write(d), ExportLevel.DIMENSIONED_SKETCH, "image/vnd.dxf")
        }
        if (options.meshes) {
            files += ExportFile("$stem.stl", stl(model, options.chordTolMm), ExportLevel.MESH, "model/stl")
            if (block != null && noCase == null) {
                caseMeshes = caseMeshes(model, block, options.caseSketch, options.caseThreeMf, options.fitProfile).also { files += it.files }
            }
            files += ExportFile("$stem.3mf", threeMf(model, options.chordTolMm), ExportLevel.MESH, "model/3mf")
        }
        val coupon = options.fitCouponMm?.let { coupon(model, block, noCase, options, it) }
        coupon?.let { files += it.files }
        if (options.readings && listed.isNotEmpty()) {
            // REFUSE judges the evidence. Rejected and superseded rows are history: they stay labelled placeholder=true and never block.
            MeasurementExport.requireNoPlaceholder(measurements, options.policy)
            files += text("readings.json", MeasurementExport.json(listed, rawFrames, PlaceholderPolicy.LABEL, model.synthetic), ExportLevel.DATA, "application/json")
            files += text("readings.csv", MeasurementExport.csv(listed, rawFrames, PlaceholderPolicy.LABEL, model.synthetic), ExportLevel.DATA, "text/csv")
        }
        val id = exportId(model, options)
        val meshOmitted = caseMeshes?.omitted
        val hasCase = wantsCase && noCase == null && (options.scripts || meshOmitted == null)
        // The coupon takes wall and lip from the profile even when the bundle holds no case file.
        val applied = options.fitProfile.takeIf { hasCase || !coupon?.files.isNullOrEmpty() }
        val header = ExportHeader.build(
            id, model, context, files, listed, hasCase, options.caseSketch, noCase, meshOmitted, applied, coupon?.record,
        )
        files += ExportFile("export.json", header.encodeToByteArray(), ExportLevel.PROVENANCE, "application/json")
        val unapplied = "the fit profile was not applied: this export has no phone case".takeIf { options.fitProfile != null && applied == null }
        // Named by the record: a bare meshOmitted here would be the case's, the local above.
        val noCoupon = coupon?.record?.let { it.omitted ?: it.meshOmitted }
        return ExportBundle(id, files, listOfNotNull(noCase, meshOmitted, unapplied, noCoupon) + leftOut, coupon?.record)
    }
}

/**
 * What export.json records about a requested fit coupon: its pieces and the file to print, or why it or its mesh is missing.
 * [printFile] is the coupon STL, null when the bundle holds none.
 */
public data class CouponRecord(
    val clearancesMm: List<Double>, val omitted: String? = null, val meshOmitted: String? = null, val printFile: String? = null,
)

/** Builder for `exports/<exportId>/export.json` (PROJECT_FORMAT section 11.2). */
public object ExportHeader {
    public const val FORMAT: String = "metrologie-export"
    public const val FORMAT_VERSION: Int = 1

    public fun build(
        exportId: String, model: ExportModel, context: ExportContext, files: List<ExportFile>, measurements: List<Measurement> = emptyList(),
        /** True when the bundle holds phone case files; their design constants are then listed under `assumed`. */
        phoneCase: Boolean = false,
        caseSketch: CaseSketch? = null,
        /** Why the bundle holds no phone case at all, or no case mesh. */
        caseOmitted: String? = null,
        caseMeshOmitted: String? = null,
        /** The profile that was applied to a case or coupon file; null when none was. */
        fitProfile: FitProfile? = null,
        coupon: CouponRecord? = null,
    ): String {
        val readingsPlaceholder = measurements.any { it.uncertainty.isPlaceholder }
        val placeholder = model.hasPlaceholder || readingsPlaceholder
        val instruments = (model.params.mapNotNull { it.instrument }.flatMap { it.split("; ") }).distinct().sorted()
        val geometryAssumptions = model.geometryAssumption?.let { mapOf("geometryAssumptions" to listOf(it)) }.orEmpty()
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
                "statement" to model.statusLine(), "assumptions" to model.assumptions, "discrete" to model.discrete,
                "parameters" to model.params.map { p ->
                    linkedMapOf<String, Any?>(
                        "name" to p.name, "valueMm" to JsonOut.Raw(Fmt.num(p.valueMm, 9)), "sigmaMm" to JsonOut.Raw(Fmt.num(p.sigmaMm, 9)),
                        "valueClass" to p.valueClass, "uncertaintyBasis" to p.uncertaintyBasis, "placeholder" to p.placeholder,
                        "instrument" to p.instrument, "evidence" to p.evidence,
                    )
                },
            ) + geometryAssumptions + standardSizes(model),
            "synthetic" to (model.synthetic || measurements.any { it.isSimulated }),
            "placeholderUncertainty" to placeholder,
            "placeholderParameters" to model.placeholderParams.map { it.name },
            "placeholderStatement" to if (placeholder) "This export contains values whose uncertainty is a PLACEHOLDER; they are unverified and make no accuracy claim." else null,
            "assumed" to (if (phoneCase) CaseDesign.assumed(caseSketch, fitProfile) else emptyList()).map {
                linkedMapOf<String, Any?>("name" to it.name, "value" to JsonOut.Raw(Fmt.num(it.value)), "unit" to it.unit, "meaning" to it.meaning)
            },
            "instruments" to instruments,
            "redactions" to context.redactions,
            "files" to files.filter { it.path != "export.json" }.map {
                linkedMapOf<String, Any?>("path" to it.path, "size" to it.bytes.size, "sha256" to it.sha256, "role" to "export", "level" to it.level, "mediaType" to it.mediaType)
            },
        )
        val case = linkedMapOf<String, Any?>()
        if (phoneCase) {
            case["openings"] = CaseDesign.openings(caseSketch)
            case["openingCount"] = caseSketch?.openingCount ?: 0
            case["cornerRadiusMm"] = JsonOut.Raw(Fmt.num(caseSketch?.cornerRadiusMm ?: CaseDesign.DEFAULT_CORNER))
            case["cornerRadiusClass"] = if (caseSketch == null || !caseSketch.cornerRadiusFitted) "ASSUMED" else "ESTIMATED"
            if (caseSketch != null && caseSketch.cutouts.isNotEmpty()) case["cutouts"] = caseSketch.cutouts.map { c ->
                linkedMapOf<String, Any?>(
                    "role" to c.role.name, "x0Mm" to JsonOut.Raw(Fmt.num(c.x0)), "y0Mm" to JsonOut.Raw(Fmt.num(c.y0)),
                    "x1Mm" to JsonOut.Raw(Fmt.num(c.x1)), "y1Mm" to JsonOut.Raw(Fmt.num(c.y1)),
                    "valueClass" to ValueClass.ESTIMATED, "confirmedByUser" to true,
                    "basis" to "sketched on a photo, scaled by the measured length and width; not measured",
                )
            }
        }
        caseOmitted?.let { case["omitted"] = it }
        caseMeshOmitted?.let { case["meshOmitted"] = it }
        if (case.isNotEmpty()) header["phoneCase"] = case
        fitProfile?.let { header["fitProfile"] = profileRecord(it) }
        coupon?.let { header["fitCoupon"] = couponRecord(it) }
        return JsonOut.write(header)
    }

    /** Present only when a standard size was accepted: the ones the model holds, and why any other is not used. */
    private fun standardSizes(model: ExportModel): Map<String, Any?> {
        val dropped = if (model.sizesNotApplied.isEmpty()) emptyMap() else mapOf("sizesNotApplied" to model.sizesNotApplied)
        if (model.standardSizes.isEmpty()) return dropped
        return dropped + mapOf("standardSizes" to model.standardSizes.map { s ->
            linkedMapOf<String, Any?>(
                "parameters" to s.parameters, "valueClass" to ValueClass.ASSUMED, "sizeId" to s.size.id, "label" to s.size.label,
                "nominalMm" to JsonOut.Raw(Fmt.num(s.size.nominalMm, 9)), "readingId" to s.readingId,
                "readingMm" to JsonOut.Raw(Fmt.num(s.readingMm, 9)), "differenceMm" to JsonOut.Raw(Fmt.num(s.differenceMm, 9)),
                "acceptedBy" to s.acceptedBy,
                "source" to linkedMapOf<String, Any?>(
                    "repository" to s.size.source.repository, "commit" to s.size.source.commit, "file" to s.size.source.file,
                    "licence" to s.size.source.licence,
                ),
                "statement" to s.statement(),
            )
        })
    }

    private fun profileRecord(profile: FitProfile): Map<String, Any?> {
        val sizes = CaseDesign.sizes(profile)
        return linkedMapOf(
            "printer" to profile.printer,
            "material" to profile.material,
            "fitMm" to JsonOut.Raw(Fmt.num(sizes.fit)),
            "wallMm" to JsonOut.Raw(Fmt.num(sizes.wall)),
            "lipMm" to JsonOut.Raw(Fmt.num(sizes.lip)),
            "statement" to "Design constants chosen for this printer and material, not a measurement and not verified on a print. " +
                "Clearance is per side; positive = more clearance.",
        )
    }

    private fun couponRecord(coupon: CouponRecord): Map<String, Any?> {
        if (coupon.omitted != null) return mapOf("omitted" to coupon.omitted)
        val record = linkedMapOf<String, Any?>(
            "straightMm" to JsonOut.Raw(Fmt.num(FitCoupon.STRAIGHT)),
            "gapMm" to JsonOut.Raw(Fmt.num(FitCoupon.GAP)),
            "holeDiameterMm" to JsonOut.Raw(Fmt.num(FitCoupon.HOLE_DIAMETER)),
            "pieces" to coupon.clearancesMm.mapIndexed { i, fit -> linkedMapOf<String, Any?>("holes" to i + 1, "fitMm" to JsonOut.Raw(Fmt.num(fit))) },
            "statement" to "The clearances are choices, not recommendations. A piece tries the width of one end of the phone, " +
                "not the length. No coupon has been printed.",
        )
        coupon.printFile?.let { record["printFile"] = it }
        coupon.meshOmitted?.let { record["meshOmitted"] = it }
        return record
    }
}
