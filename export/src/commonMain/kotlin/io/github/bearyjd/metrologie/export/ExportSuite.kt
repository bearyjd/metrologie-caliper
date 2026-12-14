package io.github.bearyjd.metrologie.export

import io.github.bearyjd.metrologie.core.model.Measurement
import io.github.bearyjd.metrologie.core.model.RawFrame
import io.github.bearyjd.metrologie.core.model.Sha256
import io.github.bearyjd.metrologie.core.model.isSimulated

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
    private const val WRITER_REVISION: Int = 3

    /** A deterministic function of what is exported: `ex-` + 12 hex of SHA-256(model id, template, ledger heads, options, writer revision). */
    public fun exportId(model: ExportModel, options: ExportOptions = ExportOptions()): String =
        "ex-" + Sha256.hex(listOf(model.modelId, model.templateHash, model.ledgerHeads.entries.joinToString(",") { it.key + "=" + it.value }, options.toString(), WRITER_REVISION.toString()).joinToString("\u001f")).substring(0, 12)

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

    /** An STL header holds 80 bytes, so SYNTHETIC goes first and the wording after it is shorter. */
    private fun stlHeader(m: ExportModel): String = when {
        m.synthetic -> "SYNTHETIC Metrologie ${m.templateId} mm" + if (m.hasPlaceholder) " PLACEHOLDER UNVERIFIED" else " unverified"
        m.hasPlaceholder -> "Metrologie ${m.templateId} units mm PLACEHOLDER-UNCERTAINTY UNVERIFIED"
        else -> "Metrologie ${m.templateId} units mm determined unverified"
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
            (PartGeometry.from(model) as? PartGeometry.Block)?.let { b ->
                // The phone case, ready to slice: built on the device from the same sizes and constants as the OpenSCAD script (ASSUMED fit and wall).
                val header = if (model.synthetic) "SYNTHETIC phone case, mm, ASSUMED fit and wall, not verified on a print"
                else "phone case, units mm, ASSUMED fit and wall, not verified on a print"
                files += ExportFile("${stem}_phone_case.stl", Stl.binary(CaseMesh.build(b.l, b.w, b.h, options.caseSketch), header), ExportLevel.MESH, "model/stl")
            }
            files += ExportFile("$stem.3mf", threeMf(model, options.chordTolMm), ExportLevel.MESH, "model/3mf")
        }
        if (options.readings && measurements.isNotEmpty()) {
            files += text("readings.json", MeasurementExport.json(measurements, rawFrames, options.policy), ExportLevel.DATA, "application/json")
            files += text("readings.csv", MeasurementExport.csv(measurements, rawFrames, options.policy), ExportLevel.DATA, "text/csv")
        }
        val id = exportId(model, options)
        files += ExportFile("export.json", ExportHeader.build(id, model, context, files, measurements).encodeToByteArray(), ExportLevel.PROVENANCE, "application/json")
        return ExportBundle(id, files)
    }
}

/** Builder for `exports/<exportId>/export.json` (PROJECT_FORMAT section 11.2). */
public object ExportHeader {
    public const val FORMAT: String = "metrologie-export"
    public const val FORMAT_VERSION: Int = 1

    public fun build(
        exportId: String, model: ExportModel, context: ExportContext, files: List<ExportFile>, measurements: List<Measurement> = emptyList(),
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
            "instruments" to instruments,
            "redactions" to context.redactions,
            "files" to files.filter { it.path != "export.json" }.map {
                linkedMapOf<String, Any?>("path" to it.path, "size" to it.bytes.size, "sha256" to it.sha256, "role" to "export", "level" to it.level, "mediaType" to it.mediaType)
            },
        )
        return JsonOut.write(header)
    }
}
