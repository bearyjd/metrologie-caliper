package io.github.bearyjd.metrologie.session.exportcheck

import io.github.bearyjd.metrologie.core.model.Confirmation
import io.github.bearyjd.metrologie.core.model.ModelStatus
import io.github.bearyjd.metrologie.core.model.ValueSource
import io.github.bearyjd.metrologie.engine.constraints.Templates
import io.github.bearyjd.metrologie.export.BumpoutKind
import io.github.bearyjd.metrologie.export.CaseBumpout
import io.github.bearyjd.metrologie.export.CaseCutout
import io.github.bearyjd.metrologie.export.CaseOutline
import io.github.bearyjd.metrologie.export.CaseReading
import io.github.bearyjd.metrologie.export.CaseSketch
import io.github.bearyjd.metrologie.export.CutoutRole
import io.github.bearyjd.metrologie.export.ExportContext
import io.github.bearyjd.metrologie.export.ExportModel
import io.github.bearyjd.metrologie.export.ExportOptions
import io.github.bearyjd.metrologie.export.ExportSuite
import io.github.bearyjd.metrologie.export.OutlinePointMm
import io.github.bearyjd.metrologie.session.CommandResult
import io.github.bearyjd.metrologie.session.NewProjectRequest
import io.github.bearyjd.metrologie.session.Rig
import io.github.bearyjd.metrologie.session.SIM
import io.github.bearyjd.metrologie.session.UserEvent
import io.github.bearyjd.metrologie.testing.fixtures.GoldenProjects
import java.io.File
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Writes every export of every template for the export check (BACKLOG E6-6, Experiment 12): `./gradlew :session:exportCheckFiles`.
 * One folder per case plus `cases.json`, which holds the INPUT sizes only. The expected volumes and boxes are worked out from those
 * by `scripts/export-check/check.py` with its own formulas, so nothing that is checked is also the source of the expected value.
 *
 * The template cases go the way of the app: a session with a simulated caliper reads the given sizes, the estimator solves the
 * template and the session exports. All sizes are made up. None is a measurement and nothing here is an accuracy claim.
 */
internal object ExportCheckFiles {
    /** A template measured through the session. [sizes] are the true sizes by engine parameter name; [sketch] is saved before exporting; [relax] are assumptions turned off before measuring. */
    class TemplateCase(val name: String, val kind: String, val templateId: String, val sizes: Map<String, Double>, val change: Pair<String, Double>, val sketch: CaseSketch? = null, val relax: List<String> = emptyList())

    /** A case around an outline, made by the exporter directly (the taps and the photo are not part of this check). */
    class OutlineCase(val name: String, val outline: CaseOutline, val features: CaseSketch?, val change: Pair<String, Double>)

    // The hole pattern is off centre on purpose, in x and in y, so a layout that is assumed instead of read shows.
    private val plate = mapOf("L" to 60.12, "W" to 40.05, "T" to 4.02, "d" to 5.03, "ex" to 10.1, "ey" to 8.4, "sx" to 38.02, "sy" to 19.3)
    private val phone = mapOf("L" to 150.3, "W" to 72.1, "T" to 8.2)

    val templateCases: List<TemplateCase> = listOf(
        TemplateCase("plate", "plate", "plate_rect_holes_2x2", plate, "W" to 45.0),
        TemplateCase("plate_3x2", "grid", "plate_rect_holes_3x2", mapOf("L" to 84.61, "W" to 46.22, "T" to 3.41, "d" to 4.72, "ex" to 8.31, "ey" to 7.12, "sx" to 31.53, "sy" to 26.04), "sx" to 30.0),
        TemplateCase("plate_1x4", "grid", "plate_rect_holes_1x4", mapOf("L" to 24.02, "W" to 90.03, "T" to 5.01, "d" to 6.52, "ex" to 9.14, "ey" to 8.23, "sy" to 21.12), "ey" to 10.0),
        TemplateCase("plate_one_hole", "grid", "plate_rect_holes_1x1", mapOf("L" to 50.02, "W" to 30.03, "T" to 6.01, "ex" to 19.14, "ey" to 12.23, "d_0_0" to 9.03), "d_0_0" to 11.0),
        // Little material is left around the hole, so the polygon in its place must be finer than the usual 0.005 mm.
        TemplateCase("plate_ring", "grid", "plate_rect_holes_1x1", mapOf("L" to 12.04, "W" to 12.02, "T" to 3.01, "ex" to 6.02, "ey" to 6.01, "d_0_0" to 11.01), "L" to 13.0),
        // Four holes that share neither a diameter nor a grid.
        TemplateCase("plate_free", "grid", "plate_rect_holes_2x2", mapOf("L" to 70.04, "W" to 50.02, "T" to 4.03,
            "x_0_0" to 11.02, "y_0_0" to 10.11, "d_0_0" to 4.02, "x_1_0" to 55.23, "y_1_0" to 12.34, "d_1_0" to 6.05,
            "x_0_1" to 13.41, "y_0_1" to 35.52, "d_0_1" to 8.01, "x_1_1" to 52.62, "y_1_1" to 33.03, "d_1_1" to 10.03), "x_1_1" to 50.0, relax = listOf("regular_grid", "equal_diameter")),
        // The template assumes the slot in the middle of the width; the second case does not.
        TemplateCase("slot", "slot", "slot_plate", mapOf("L" to 72.42, "W" to 38.62, "T" to 4.21, "sw" to 6.82, "sl" to 31.43, "ex" to 14.64, "ey" to 15.9), "sl" to 40.0),
        TemplateCase("slot_off_centre", "slot", "slot_plate", mapOf("L" to 64.02, "W" to 23.04, "T" to 5.03, "sw" to 14.02, "sl" to 56.01, "ex" to 3.02, "ey" to 3.03), "sw" to 12.0, relax = listOf("centred_slot")),
        TemplateCase("bracket", "bracket", "l_bracket", mapOf("A" to 52.43, "B" to 37.92, "Wd" to 24.61, "t1" to 3.22, "t2" to 4.14), "t1" to 5.0),
        TemplateCase("block", "block", "block", phone, "L" to 140.0),
        TemplateCase("cylinder", "cylinder", "cylinder", mapOf("D" to 30.01, "H" to 40.03), "D" to 34.0),
        TemplateCase("cylinder_small", "cylinder", "cylinder", mapOf("D" to 6.02, "H" to 20.05), "D" to 7.0),
        TemplateCase("hollow", "hollow", "cylinder_hollow", mapOf("D" to 30.02, "H" to 40.03, "Di" to 18.04), "Di" to 20.0),
        TemplateCase("hollow_thin", "hollow", "cylinder_hollow", mapOf("D" to 12.04, "H" to 15.05, "Di" to 10.02), "D" to 13.0),
        TemplateCase("hollow_blind", "blind", "cylinder_hollow_blind", mapOf("D" to 30.02, "H" to 40.03, "Di" to 18.04, "Hb" to 25.51), "Hb" to 30.0),
        // The widest step is in the middle and no two sizes are alike, so steps in the wrong order show.
        TemplateCase("shaft", "stepped", "stepped_shaft_3", mapOf("D_1" to 18.62, "l_1" to 14.31, "D_2" to 27.41, "l_2" to 9.72, "D_3" to 12.23, "l_3" to 21.64), "l_2" to 12.0),
        // Two grooves, short steps, and two steps of one diameter that are not neighbours.
        TemplateCase("shaft_grooves", "stepped", "stepped_shaft_5", mapOf("D_1" to 16.0, "l_1" to 12.05, "D_2" to 13.02, "l_2" to 2.51, "D_3" to 16.0, "l_3" to 8.03, "D_4" to 10.04, "l_4" to 3.02, "D_5" to 14.01, "l_5" to 18.04), "D_4" to 12.0),
        // Every kind of cut-out and every side wall, without a bump-out.
        TemplateCase("block_cutouts", "block", "block", phone, "T" to 10.0, CaseSketch(9.5, listOf(
            CaseCutout(CutoutRole.CAMERA, -70.0, -30.0, -45.0, -8.0), CaseCutout(CutoutRole.BUTTON, -10.0, -36.0, 8.0, -33.0),
            CaseCutout(CutoutRole.PORT, 72.0, -6.0, 75.0, 6.0), CaseCutout(CutoutRole.SPEAKER, 20.0, 33.0, 34.0, 36.0), CaseCutout(CutoutRole.BUTTON, -75.0, 5.0, -73.0, 15.0),
        ))),
        // Cut-outs tapped point by point (ADR-0019): an L whose opening ends at the edge of the phone, and a triangle.
        TemplateCase("block_tapped", "block", "block", phone, "T" to 10.0, CaseSketch(9.5, listOf(
            CaseCutout.polygon(CutoutRole.CAMERA, listOf(-72.0 to -30.0, -40.0 to -31.0, -39.0 to -18.0, -58.0 to -17.0, -57.0 to -4.0, -72.5 to -5.0).map { OutlinePointMm(it.first, it.second) }),
            CaseCutout.polygon(CutoutRole.CAMERA, listOf(-20.0 to -10.0, 4.0 to -4.0, -12.0 to 12.0).map { OutlinePointMm(it.first, it.second) }),
        ))),
        // Boxes that end near the side and flush with the corner of the phone: the thin strips they leave gave a mesh that was not closed.
        TemplateCase("block_edge_cutouts", "block", "block", phone, "T" to 10.0, CaseSketch(14.0, listOf(
            CaseCutout(CutoutRole.CAMERA, -73.25, -30.0, -45.0, -8.0), CaseCutout(CutoutRole.CAMERA, 45.0, 8.0, 75.15, 36.05),
        ))),
        TemplateCase("block_bumpout", "block", "block", phone, "T" to 10.0,
            CaseSketch(9.5, listOf(CaseCutout(CutoutRole.CAMERA, -70.0, -30.0, -45.0, -8.0)), listOf(CaseBumpout(BumpoutKind.EDGE, -7.0, 30.0, 6.0, 36.0, 6.5)))),
    )

    private fun reading(id: String, mm: Double) = CaseReading(id, mm, Confirmation.CONFIRMED_BY_USER, ValueSource.INSTRUMENT)
    private fun outline(h: Double, vararg xy: Double) =
        CaseOutline((0 until xy.size / 2).map { OutlinePointMm(xy[2 * it], xy[2 * it + 1]) }, reading("m-h", h), listOf(reading("m-len", 60.0)), "made-up outline of the export check")

    private val ell = outline(8.0, -30.0, -20.0, 30.0, -20.0, 30.0, 0.0, 0.0, 0.0, 0.0, 20.0, -30.0, 20.0)
    val outlineCases: List<OutlineCase> = listOf(
        OutlineCase("outline_convex", outline(9.0, -40.0, -18.0, 35.0, -22.0, 44.0, 10.0, 5.0, 27.0, -36.0, 19.0), null, "H" to 12.0),
        OutlineCase("outline_reflex", ell, null, "H" to 11.0),
        OutlineCase("outline_features", ell, CaseSketch(0.0, listOf(CaseCutout(CutoutRole.CAMERA, -24.0, -14.0, -12.0, -6.0), CaseCutout(CutoutRole.PORT, 28.0, -14.0, 31.0, -6.0)),
            listOf(CaseBumpout(BumpoutKind.EDGE, -20.0, 17.0, -10.0, 22.0, 5.0))), "H" to 11.0),
    )

    /** Engine templates the exporter refuses: no file exists to check. Listed in `cases.json`; `ExportCheckCoverageTest` keeps the list true. */
    val notExported: List<String> get() = Templates.all().map { it.id } - templateCases.map { it.templateId }.toSet()

    private fun json(m: Map<String, Any?>): JsonObject = JsonObject(m.mapValues { (_, v) -> element(v) })
    private fun element(v: Any?): JsonElement = when (v) {
        null -> kotlinx.serialization.json.JsonNull
        is Number -> JsonPrimitive(v); is String -> JsonPrimitive(v)
        is Pair<*, *> -> JsonArray(listOf(element(v.first), element(v.second)))
        is List<*> -> JsonArray(v.map(::element))
        is Map<*, *> -> JsonObject(v.entries.associate { it.key.toString() to element(it.value) })
        else -> error("no JSON for $v")
    }

    private fun write(dir: File, files: List<Pair<String, ByteArray>>) {
        check(dir.mkdirs()) { "cannot make $dir" }
        for ((path, bytes) in files) File(dir, path).writeBytes(bytes)
    }

    /** Holes along x and y of a plate. */
    private fun grid(c: TemplateCase): Pair<Int, Int> = c.templateId.substringAfterLast('_').split('x').let { (nx, ny) -> nx.toInt() to ny.toInt() }

    /** Measures [c] with the simulated caliper until the template is determined, exports, and returns the stored files. */
    fun measureAndExport(c: TemplateCase): List<Pair<String, ByteArray>> {
        val out = ArrayList<Pair<String, ByteArray>>()
        runTest(timeout = 20.minutes) {
            val rig = Rig(this)
            val request = when (c.kind) {
                "plate", "grid" -> grid(c).let { (nx, ny) -> NewProjectRequest(c.name, "plate_rect_holes", mapOf("nx" to nx, "ny" to ny)) }
                "stepped" -> NewProjectRequest(c.name, "stepped_shaft", mapOf("steps" to c.sizes.size / 2))
                else -> NewProjectRequest(c.name, c.templateId)
            }
            val id = (rig.ok(UserEvent.CreateProject(request)) as CommandResult.Done).message!!
            rig.connect()
            for (a in c.relax) rig.ok(UserEvent.ToggleAssumption(a, false))
            val template = Templates.byId(c.templateId)!!
            // techniques are written against one centre and diameter per hole
            val truth = if (c.kind !in listOf("plate", "grid")) c.sizes else buildMap {
                val s = c.sizes; val (nx, ny) = grid(c)
                for (i in 0 until nx) for (j in 0 until ny) {
                    if ("ex" in s) { put("x_${i}_$j", s.getValue("ex") + i * (s["sx"] ?: 0.0)); put("y_${i}_$j", s.getValue("ey") + j * (s["sy"] ?: 0.0)) }
                    s["d"]?.let { put("d_${i}_$j", it) }
                }
                putAll(s)
            }
            var guard = 0
            while (rig.guidance.status == ModelStatus.UNDER_CONSTRAINED) {
                check(guard++ < 40) { "${c.name}: still not determined after 40 readings" }
                val item = checkNotNull(rig.guidance.active) { "${c.name}: nothing left to measure" }
                if (rig.state.instruments.first { it.id == SIM }.declaredJaw != item.jaw) rig.ok(UserEvent.DeclareJawMode(SIM, item.jaw))
                rig.press(template.technique(item.techniqueId)!!.expr.eval { truth.getValue(it) })
                rig.ok(UserEvent.ConfirmCapture(rig.pending.single { it.planItemId == item.id }.id))
            }
            c.sketch?.let { rig.ok(UserEvent.SaveSketch(it)) }
            rig.ok(UserEvent.Export())
            val last = checkNotNull(rig.state.export.last)
            val store = rig.reopen(id)
            for (f in last.files) out += f.path to store.readBlob("${last.directory}/${f.path}")
        }
        return out
    }

    private fun featuresJson(s: CaseSketch?): Map<String, Any?>? = s?.let {
        mapOf("cornerRadius" to it.cornerRadiusMm, "cutouts" to it.cutouts.size, "bumpouts" to it.bumpouts.size)
    }

    @JvmStatic
    fun main(args: Array<String>) {
        val root = File(args.single())
        root.deleteRecursively()
        val ctx = ExportContext("FULL", null, "export-check", createdWall = "2026-01-01T00:00:00Z")
        val cases = ArrayList<Map<String, Any?>>()
        // A sketched case has no analytic value, so its script with one changed parameter needs the app's own mesh of the changed part.
        fun writeChanged(name: String, files: List<Pair<String, ByteArray>>) = write(File(root, "$name/changed"), files.filter { it.first.endsWith("_case.stl") })
        for (c in templateCases) {
            write(File(root, c.name), measureAndExport(c))
            if (c.sketch != null) writeChanged(c.name, measureAndExport(TemplateCase(c.name, c.kind, c.templateId, c.sizes + c.change, c.change, c.sketch)))
            cases += mapOf("name" to c.name, "kind" to c.kind, "template" to c.templateId, "sizes" to c.sizes, "change" to c.change, "features" to featuresJson(c.sketch))
        }
        for (c in outlineCases) {
            val p = GoldenProjects.block().state
            val model = ExportModel.from(p.modelIRs.single(), p.templateInstances.firstOrNull(), p.measurements)
            fun export(o: CaseOutline) = ExportSuite.generate(model, ctx, p.measurements, p.rawFrames, ExportOptions(caseSketch = c.features), caseOutline = o, outlineOnly = true).files.map { it.path to it.bytes }
            write(File(root, c.name), export(c.outline))
            if (c.features != null) writeChanged(c.name, export(c.outline.copy(height = reading("m-h", c.change.second))))
            cases += mapOf("name" to c.name, "kind" to "outline", "sizes" to mapOf("H" to c.outline.height!!.valueMm), "outline" to c.outline.vertices.map { listOf(it.x, it.y) }, "change" to c.change, "features" to featuresJson(c.features))
        }
        File(root, "cases.json").writeText(Json { prettyPrint = true }.encodeToString(JsonObject.serializer(), json(mapOf("cases" to cases, "notExported" to notExported))))
        println("export check files: ${cases.size} cases in $root; refused by the exporter: $notExported")
    }
}
