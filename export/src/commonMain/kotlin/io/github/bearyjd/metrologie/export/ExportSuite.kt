package io.github.bearyjd.metrologie.export

import io.github.bearyjd.metrologie.core.model.Measurement
import io.github.bearyjd.metrologie.core.model.RawFrame
import io.github.bearyjd.metrologie.core.model.Sha256
import io.github.bearyjd.metrologie.core.model.isSimulated
import io.github.bearyjd.metrologie.geometry.Mesh

/** What a file is (ADR-0005 item 3: the UI states the level of every output). */
public enum class ExportLevel { PARAMETRIC_SCRIPT, DIMENSIONED_SKETCH, MESH, DATA, PROVENANCE }

/** One produced file. [path] is relative to `exports/<exportId>/`. */
public class ExportFile(public val path: String, public val bytes: ByteArray, public val level: ExportLevel, public val mediaType: String) {
    public val sha256: String get() = Sha256.hex(bytes)
}

/** The set of files for one export plus its provenance header (`export.json`, already included in [files]). */
public class ExportBundle(public val exportId: String, public val files: List<ExportFile>) {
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

/** Pure single-call export: ModelIR-derived [ExportModel] in, bytes out. No I/O, no clock, no randomness. */
public object ExportSuite {
    private fun text(path: String, s: String, level: ExportLevel, media: String) = ExportFile(path, s.encodeToByteArray(), level, media)

    /**
     * Raise this whenever a writer changes its output. It is part of the export id, so a corrected writer produces a new
     * export folder; without it the session keeps the files already written under the old id.
     */
    private const val WRITER_REVISION: Int = 4

    /** A deterministic function of what is exported: `ex-` + 12 hex of SHA-256(model id, template, ledger heads, options, writer revision). */
    public fun exportId(model: ExportModel, options: ExportOptions = ExportOptions()): String =
        "ex-" + Sha256.hex(listOf(model.modelId, model.templateHash, model.ledgerHeads.entries.joinToString(",") { it.key + "=" + it.value }, options.toString(), WRITER_REVISION.toString()).joinToString("\u001f")).substring(0, 12)

    /** Every mesh that goes into a file passes here: one that is not a closed, oriented solid refuses the export. */
    internal fun validated(mesh: Mesh, what: String): Mesh {
        val report = mesh.validate()
        if (!report.valid) throw ExportRefused(listOf("the $what mesh failed validation: " + report.problems.joinToString("; ")))
        return mesh
    }

    private fun partMesh(model: ExportModel, chordTolMm: Double): Mesh = validated(PartGeometry.from(model).mesh(chordTolMm), "part")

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
        m.synthetic -> "SYNTHETIC Metrologie ${m.templateId} mm" + if (m.hasPlaceholder) " PLACEHOLDER UNVERIFIED" else " unverified"
        m.hasPlaceholder -> "Metrologie ${m.templateId} units mm PLACEHOLDER-UNCERTAINTY UNVERIFIED"
        else -> "Metrologie ${m.templateId} units mm determined unverified"
    }

    /** The phone case STL and 3MF, built on the device from the same sizes and [CaseDesign] constants as the scripts. */
    private fun caseMeshes(model: ExportModel, block: PartGeometry.Block, sketch: CaseSketch?): List<ExportFile> {
        val mesh = validated(CaseMesh.build(block.l, block.w, block.h, sketch), "phone case")
        val openings = CaseDesign.openings(sketch)
        // An STL header holds 80 bytes: without cut-outs the statement about openings takes the place of the longer wording.
        val header = when {
            sketch?.cutouts.isNullOrEmpty() -> (if (model.synthetic) "SYNTHETIC case" else "phone case") + " mm ASSUMED unverified; $openings"
            model.synthetic -> "SYNTHETIC phone case, mm, ASSUMED fit and wall, not verified on a print"
            else -> "phone case, units mm, ASSUMED fit and wall, not verified on a print"
        }
        val constants = CaseDesign.assumed(sketch).joinToString { "${it.name} = ${Fmt.num(it.value)} ${it.unit}" }
        val description = model.bannerLines() + "Phone case, ASSUMED design constants: $constants" + openings + "Fit is not verified on a print."
        val threeMf = ThreeMf.package3mf(
            mesh,
            listOf("Title" to "${model.modelId} phone case", "Description" to description.joinToString(" | "), "Application" to "Metrologie"),
        )
        return listOf(
            ExportFile("${model.stem}_phone_case.stl", Stl.binary(mesh, header), ExportLevel.MESH, "model/stl"),
            ExportFile("${model.stem}_phone_case.3mf", threeMf, ExportLevel.MESH, "model/3mf"),
        )
    }

    public fun generate(
        model: ExportModel,
        context: ExportContext,
        measurements: List<Measurement> = emptyList(),
        rawFrames: List<RawFrame> = emptyList(),
        options: ExportOptions = ExportOptions(),
    ): ExportBundle {
        if (options.policy == PlaceholderPolicy.REFUSE && model.hasPlaceholder)
            throw ExportRefused(listOf("parameters " + model.placeholderParams.joinToString(", ") { it.name } + " rest on PLACEHOLDER uncertainty (policy REFUSE)"))
        val files = ArrayList<ExportFile>()
        val stem = model.stem
        if (options.scripts) {
            files += text("$stem.scad", Scripts.openScad(model), ExportLevel.PARAMETRIC_SCRIPT, "text/plain")
            Scripts.phoneCaseOpenScad(model, options.caseSketch)?.let { files += text("${stem}_phone_case.scad", it, ExportLevel.PARAMETRIC_SCRIPT, "text/plain") }
            Scripts.phoneCaseBuild123d(model, options.caseSketch)?.let { files += text("${stem}_phone_case_build123d.py", it, ExportLevel.PARAMETRIC_SCRIPT, "text/x-python") }
            files += text("${stem}_cadquery.py", Scripts.cadQuery(model), ExportLevel.PARAMETRIC_SCRIPT, "text/x-python")
            files += text("${stem}_build123d.py", Scripts.build123d(model), ExportLevel.PARAMETRIC_SCRIPT, "text/x-python")
        }
        if (options.freeCadMacro) files += text("$stem.FCMacro", Scripts.freeCadMacro(model), ExportLevel.PARAMETRIC_SCRIPT, "text/x-python")
        if (options.drawings) {
            val d = Drawings.of(model)
            files += text("$stem.svg", Svg.write(d), ExportLevel.DIMENSIONED_SKETCH, "image/svg+xml")
            files += text("$stem.dxf", Dxf.write(d), ExportLevel.DIMENSIONED_SKETCH, "image/vnd.dxf")
        }
        if (options.meshes) {
            files += ExportFile("$stem.stl", stl(model, options.chordTolMm), ExportLevel.MESH, "model/stl")
            (PartGeometry.from(model) as? PartGeometry.Block)?.let { files += caseMeshes(model, it, options.caseSketch) }
            files += ExportFile("$stem.3mf", threeMf(model, options.chordTolMm), ExportLevel.MESH, "model/3mf")
        }
        if (options.readings && measurements.isNotEmpty()) {
            files += text("readings.json", MeasurementExport.json(measurements, rawFrames, options.policy), ExportLevel.DATA, "application/json")
            files += text("readings.csv", MeasurementExport.csv(measurements, rawFrames, options.policy), ExportLevel.DATA, "text/csv")
        }
        val id = exportId(model, options)
        val hasCase = (options.scripts || options.meshes) && PartGeometry.from(model) is PartGeometry.Block
        val header = ExportHeader.build(id, model, context, files, measurements, hasCase, options.caseSketch)
        files += ExportFile("export.json", header.encodeToByteArray(), ExportLevel.PROVENANCE, "application/json")
        return ExportBundle(id, files)
    }
}

/** Builder for `exports/<exportId>/export.json` (PROJECT_FORMAT section 11.2). */
public object ExportHeader {
    public const val FORMAT: String = "metrologie-export"
    public const val FORMAT_VERSION: Int = 1

    public fun build(
        exportId: String, model: ExportModel, context: ExportContext, files: List<ExportFile>, measurements: List<Measurement> = emptyList(),
        /** True when the bundle holds phone case files; their design constants are then listed under `assumed`. */
        phoneCase: Boolean = false,
        caseSketch: CaseSketch? = null,
    ): String {
        val readingsPlaceholder = measurements.any { it.uncertainty.isPlaceholder }
        val placeholder = model.hasPlaceholder || readingsPlaceholder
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
                "statement" to model.statusLine(), "assumptions" to model.assumptions, "discrete" to model.discrete,
                "parameters" to model.params.map { p ->
                    linkedMapOf<String, Any?>(
                        "name" to p.name, "valueMm" to JsonOut.Raw(Fmt.num(p.valueMm, 9)), "sigmaMm" to JsonOut.Raw(Fmt.num(p.sigmaMm, 9)),
                        "valueClass" to p.valueClass, "uncertaintyBasis" to p.uncertaintyBasis, "placeholder" to p.placeholder,
                        "instrument" to p.instrument, "evidence" to p.evidence,
                    )
                },
            ),
            "synthetic" to (model.synthetic || measurements.any { it.isSimulated }),
            "placeholderUncertainty" to placeholder,
            "placeholderParameters" to model.placeholderParams.map { it.name },
            "placeholderStatement" to if (placeholder) "This export contains values whose uncertainty is a PLACEHOLDER; they are unverified and make no accuracy claim." else null,
            "assumed" to (if (phoneCase) CaseDesign.assumed(caseSketch) else emptyList()).map {
                linkedMapOf<String, Any?>("name" to it.name, "value" to JsonOut.Raw(Fmt.num(it.value)), "unit" to it.unit, "meaning" to it.meaning)
            },
            "instruments" to instruments,
            "redactions" to context.redactions,
            "files" to files.filter { it.path != "export.json" }.map {
                linkedMapOf<String, Any?>("path" to it.path, "size" to it.bytes.size, "sha256" to it.sha256, "role" to "export", "level" to it.level, "mediaType" to it.mediaType)
            },
        )
        if (phoneCase) header["phoneCase"] = linkedMapOf<String, Any?>(
            "openings" to CaseDesign.openings(caseSketch),
            "openingCount" to (caseSketch?.cutouts?.size ?: 0),
            "cornerRadiusMm" to JsonOut.Raw(Fmt.num(caseSketch?.cornerRadiusMm ?: CaseDesign.DEFAULT_CORNER)),
            "cornerRadiusClass" to if (caseSketch == null) "ASSUMED" else "ESTIMATED",
        )
        return JsonOut.write(header)
    }
}
