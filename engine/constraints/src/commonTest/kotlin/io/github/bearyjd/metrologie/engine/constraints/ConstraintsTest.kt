package io.github.bearyjd.metrologie.engine.constraints

import io.github.bearyjd.metrologie.core.model.AssumptionTestStatus
import io.github.bearyjd.metrologie.core.model.Confirmation
import io.github.bearyjd.metrologie.core.model.ContactMode
import io.github.bearyjd.metrologie.core.model.MeasurementId
import io.github.bearyjd.metrologie.core.model.ModelStatus
import io.github.bearyjd.metrologie.core.model.TermType
import io.github.bearyjd.metrologie.core.model.Distribution
import io.github.bearyjd.metrologie.core.model.Uncertainty
import io.github.bearyjd.metrologie.core.model.UncertaintyBasis
import io.github.bearyjd.metrologie.core.model.UncertaintyTerm
import io.github.bearyjd.metrologie.core.model.ValueClass
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** Ground truth for the 2x2 plate (full parameters). */
internal fun plateTruth(nx: Int = 2, ny: Int = 2): Map<String, Double> {
    val t = mutableMapOf("L" to 61.0, "W" to 41.0, "T" to 4.2)
    for (j in 0 until ny) for (i in 0 until nx) {
        t["x_${i}_$j"] = 10.4 + 40.3 * i
        t["y_${i}_$j"] = 10.7 + 20.1 * j
        t["d_${i}_$j"] = 5.2
    }
    return t
}

internal fun ConstraintModel.read(
    tid: String, truth: Map<String, Double>, profile: SigmaProfile = SigmaProfile(), bias: Double = 0.0, id: String = "m-$tid",
    unc: Uncertainty? = null, confirmation: Confirmation = Confirmation.CONFIRMED_BY_USER,
): Reading {
    val t = template.technique(tid)!!
    return Reading(MeasurementId(id), tid, t.expr.eval { truth.getValue(it) } + bias, unc ?: profile.uncertaintyFor(t), confirmation)
}

/** Non-placeholder uncertainty with the same sigma (e.g. a datasheet-based figure), for VERIFIED tests. */
internal fun datasheet(sigma: Double) = Uncertainty(
    sigma, null, listOf(UncertaintyTerm("datasheet MPE", TermType.TYPE_B, Distribution.RECTANGULAR, sigma, sigma, "datasheet")),
    UncertaintyBasis.DATASHEET_MPE, "budget-0",
)

class ConstraintsTest {
    private val plate = ConstraintModel.of(Templates.plateWithHoles(2, 2))
    private val truth = plateTruth()
    private val eight = listOf("len_L", "len_W", "len_T", "dia_0_0", "pitch_lig_x_0_0", "pitch_lig_y_0_0", "edge_near_x_0", "edge_near_y_0")

    @Test fun expressionJacobianMatchesFiniteDifferences() {
        val e = sqrt(p("a") * p("a") + p("b") * p("b")) / (p("a") - 0.25 * p("b"))
        val x = mapOf("a" to 3.0, "b" to 4.0)
        val dual = e.dual({ nm -> Dual(x.getValue(nm), DoubleArray(2).also { it[if (nm == "a") 0 else 1] = 1.0 }) }, 2)
        for ((k, nm) in listOf("a", "b").withIndex()) {
            val h = 1e-6
            val up = e.eval { if (it == nm) x.getValue(it) + h else x.getValue(it) }
            val dn = e.eval { if (it == nm) x.getValue(it) - h else x.getValue(it) }
            assertEquals((up - dn) / (2 * h), dual.d[k], 1e-6)
        }
    }

    @Test fun allTemplatesBuildHashAndLinearise() {
        for (t in Templates.all()) {
            assertEquals(t.hash, Templates.byId(t.id)!!.hash, t.id)
            val m = ConstraintModel.of(t)
            val th = m.priorMeans()
            for (tech in t.techniques) {
                val lin = m.linearise(tech.id, th)
                assertTrue(lin.value.isFinite() && lin.gradient.all { it.isFinite() }, "${t.id}/${tech.id}")
                assertTrue(lin.gradient.any { it != 0.0 }, "${t.id}/${tech.id} has an empty Jacobian row")
            }
        }
        assertNotEquals(Templates.plateWithHoles(2, 2).hash, Templates.plateWithHoles(2, 3).hash)
    }

    @Test fun plateHasEightParametersWithDefaultAssumptions() {
        assertEquals(listOf("L", "W", "T", "d", "ex", "ey", "sx", "sy").toSet(), plate.parameters.map { it.name }.toSet())
        assertEquals(8, plate.n)
        // No assumptions: 3 + 3 per hole = 15 (MEASUREMENT_PLANNER 3.2).
        val relaxed = plate.withAssumption("equal_diameter", false).withAssumption("regular_grid", false)
        assertEquals(15, relaxed.n)
    }

    @Test fun priorsNeverCountTowardRankOrDetermined() {
        val a = plate.analyse(emptyList())
        assertEquals(ModelStatus.UNDER_CONSTRAINED, a.status)
        assertEquals(8, a.dof)
        assertTrue(a.parameters.filter { it.name in plate.parameters.map { p -> p.name } }.all { it.valueClass == ValueClass.ESTIMATED && !it.isDetermined() })
        // A very confident visual prior still does not make anything determined.
        val confident = plate.withPriors(mapOf("L" to io.github.bearyjd.metrologie.core.model.Estimate(61.0, 0.001, io.github.bearyjd.metrologie.core.model.ValueSource.VISION, "test")))
        assertFalse(confident.analyse(emptyList()).isDetermined("L"))
    }

    @Test fun dofFallsByOnePerIndependentReadingAndEightAreNeeded() {
        val readings = mutableListOf<Reading>()
        val expectedDof = listOf(7, 6, 5, 4, 3, 2, 1, 0)
        for ((k, tid) in eight.withIndex()) {
            readings += plate.read(tid, truth)
            val a = plate.analyse(readings)
            assertEquals(expectedDof[k], a.dof, "after $tid")
            assertEquals(k + 1, a.rank)
        }
        val a = plate.analyse(readings)
        assertEquals(ModelStatus.DETERMINED_UNVERIFIED, a.status)
        assertEquals(0, a.redundancy)
        assertTrue(a.parameters.all { it.isDetermined() || it.valueClass == ValueClass.ASSUMED })
        assertEquals(ValueClass.MEASURED, a.parameters.first { it.name == "L" }.valueClass)
        assertEquals(ValueClass.INFERRED, a.parameters.first { it.name == "sx" }.valueClass)
        // Estimates recover the truth to numerical precision (prior does not pull determined directions).
        assertEquals(40.3, a.valueOf("sx")!!, 1e-9)
        assertEquals(10.4, a.valueOf("ex")!!, 1e-9)
        assertEquals(5.2, a.valueOf("d")!!, 1e-9)
        // The unread holes' diameters are ASSUMED, not measured.
        assertEquals(ValueClass.ASSUMED, a.parameters.first { it.name == "d_1_1" }.valueClass)
        assertEquals(ValueClass.ASSUMED, a.output("hole_dia_1_1")!!.valueClass)
        assertEquals(ValueClass.MEASURED, a.output("hole_dia_0_0")!!.valueClass)
        assertEquals(ValueClass.INFERRED, a.output("pitch_x")!!.valueClass)
    }

    @Test fun readingOrderChangesWhichParametersAreDeterminedNotTheRank() {
        // Edge ligament before d leaves ex undetermined until d is known.
        val a1 = plate.analyse(listOf(plate.read("edge_near_x_0", truth)))
        assertFalse(a1.isDetermined("ex"))
        val a2 = plate.analyse(listOf(plate.read("edge_near_x_0", truth), plate.read("dia_0_0", truth)))
        assertTrue(a2.isDetermined("ex"))
        assertTrue(a2.isDetermined("d"))
    }

    @Test fun whatReadingsShareDoesNotAverageDown() {
        val one = plate.read("len_L", truth, unc = datasheet(0.05))
        fun sigma(readings: List<Reading>, name: String = "L") = plate.analyse(readings).let { a ->
            assertEquals(a.output(name)!!.uncertainty.standard, a.parameters.first { it.name == name }.posterior.sigma, 1e-12); a.output(name)!!.uncertainty.standard
        }
        fun repeats(n: Int, shared: Double) = List(n) { one.copy(id = MeasurementId("r$it"), sharedMm = shared) }
        assertEquals(0.05 / 2, sigma(repeats(4, 0.0)), 1e-7)
        for (n in listOf(1, 2, 9)) assertEquals(0.05, sigma(repeats(n, 0.05)), 1e-7, "all shared, $n readings")
        assertEquals(0.05, sigma(repeats(1, 0.04)), 1e-7, "one reading keeps its whole budget")
        assertEquals(0.04 + 0.01 / 2, sigma(repeats(4, 0.04)), 1e-7)
        // In a quantity made of two readings the shared errors add with their worst signs.
        val lig = listOf("dia_0_0", "pitch_lig_x_0_0").map { plate.read(it, truth, unc = datasheet(0.05)).copy(sharedMm = 0.05) }
        assertEquals(0.10, plate.analyse(lig).output("pitch_x")!!.uncertainty.standard, 1e-7)
        assertFailsWith<IllegalArgumentException> { one.copy(sharedMm = -0.01) }
    }

    @Test fun extraSpanHalvesPitchSigma() {
        val base = listOf("dia_0_0", "pitch_lig_x_0_0").map { plate.read(it, truth) }
        val a = plate.analyse(base)
        assertEquals(0.064, a.output("pitch_x")!!.uncertainty.standard, 5e-4)
        assertEquals(0.050, a.parameters.first { it.name == "d" }.posterior.sigma, 5e-4)
        val b = plate.analyse(base + plate.read("pitch_span_x_0_0", truth))
        assertEquals(0.032, b.output("pitch_x")!!.uncertainty.standard, 5e-4)
        assertEquals(0.027, b.parameters.first { it.name == "d" }.posterior.sigma, 5e-4)
        assertEquals(1, b.redundancy)
        // The propagated uncertainty keeps its placeholder basis.
        assertTrue(b.output("pitch_x")!!.uncertainty.isPlaceholder)
    }

    @Test fun oppositeEdgeCheckHasAboutHalfMillimetreDetectionLimit() {
        val readings = eight.map { plate.read(it, truth) }
        val limit = 0.412 // 3.29 * sqrt(0.0141 + 0.0016): MEASUREMENT_PLANNER section 9, placeholder sigmas
        fun z(bias: Double): Double {
            val a = plate.analyse(readings + plate.read("edge_far_x_0", truth, bias = bias, id = "check"))
            return abs(a.readings.first { it.id.v == "check" }.standardisedResidual!!)
        }
        assertEquals(3.29, z(limit), 0.02)
        assertTrue(z(0.35) < 3.29)
        assertTrue(z(0.5) > 3.29)
    }

    @Test fun injectedHalfMillimetreOutlierIsFlaggedAndSuspectRanked() {
        val readings = eight.map { plate.read(it, truth) } + plate.read("len_L_2", truth, bias = 0.5, id = "outlier")
        val a = plate.analyse(readings)
        assertEquals(ModelStatus.INCONSISTENT, a.status)
        assertFalse(a.consistent)
        val top = a.suspects.first()
        // len_L and len_L_2 disagree: both are suspects with equal |z|; the outlier is among them.
        assertTrue(a.suspects.any { it.id.v == "outlier" })
        assertTrue(abs(top.standardisedResidual) > 3.29)
        assertTrue(a.chiSquare!!.pValue!! < 0.01)
        assertTrue(top.chiSquareWithout < 1e-9)
        // Without the outlier, consistent.
        assertEquals(ModelStatus.DETERMINED_UNVERIFIED, plate.analyse(readings.dropLast(1)).status)
    }

    @Test fun manySmallDisagreementsAreInconsistentAndNameASuspect() {
        // Five pairs of readings, each off by z = 2.5 (0.106 mm at 0.03 mm sigma): no reading fails on its own, together they do.
        val shaft = ConstraintModel.of(Templates.steppedShaft(5))
        val tr = (1..5).flatMap { listOf("D_$it" to 20.0, "l_$it" to 20.0) }.toMap()
        val rs = (1..5).flatMap { listOf(shaft.read("dia_$it", tr), shaft.read("dia_$it", tr, bias = 0.106 + 0.001 * it, id = "again$it")) }
        assertTrue(shaft.analyse(rs.take(2)).consistent)
        val a = shaft.analyse(rs)
        assertEquals(ModelStatus.INCONSISTENT, a.status)
        assertEquals(setOf("m-dia_5", "again5"), a.suspects.map { it.id.v }.toSet())
    }

    @Test fun oneBadPairAmongManyGoodOnesIsFlaggedThoughTheChiSquareTestPasses() {
        val shaft = ConstraintModel.of(Templates.steppedShaft(8))
        val tr = (1..8).flatMap { listOf("D_$it" to 20.0, "l_$it" to 20.0) }.toMap()
        // Pair 3 is off by z = 4.2; the seven perfect pairs dilute it in the chi-square (17.6 on 8 degrees of freedom).
        val a = shaft.analyse((1..8).flatMap { listOf(shaft.read("dia_$it", tr), shaft.read("dia_$it", tr, bias = if (it == 3) 0.178 else 0.0, id = "again$it")) })
        assertTrue(a.chiSquare!!.pValue!! > a.options.falseAlarmRate)
        assertEquals(ModelStatus.INCONSISTENT, a.status)
        assertEquals(setOf("m-dia_3", "again3"), a.suspects.map { it.id.v }.toSet())
    }

    @Test fun failedAssumptionTestSuggestsRelaxingNotRetaking() {
        // Row 1 of the grid is offset by 0.6 mm: regular_grid is wrong, the readings are fine.
        val skewed = truth.toMutableMap().also { it["x_0_1"] = it.getValue("x_0_1") + 0.6; it["x_1_1"] = it.getValue("x_1_1") + 0.6 }
        val readings = eight.map { plate.read(it, truth) } + plate.read("edge_near_x_1", skewed, id = "row2")
        val a = plate.analyse(readings)
        assertEquals(ModelStatus.INCONSISTENT, a.status)
        val grid = a.assumptions.first { it.id == "regular_grid" }
        assertEquals(AssumptionTestStatus.FAILED, grid.status)
        assertEquals(true, grid.relaxingResolvesConflict)
        // Relaxed model is consistent and then needs a reading for the row-2 position.
        val relaxed = plate.withAssumption("regular_grid", false).analyse(readings)
        assertTrue(relaxed.consistent)
    }

    @Test fun determinedIsNotVerifiedAndPlaceholderBlocksVerified() {
        val all = plate.template.techniques.map { it.id }
        val withPlaceholder = plate.analyse(all.map { plate.read(it, truth) })
        assertEquals(0, withPlaceholder.dof)
        assertTrue(withPlaceholder.redundancy > 10)
        assertEquals(ModelStatus.DETERMINED_UNVERIFIED, withPlaceholder.status)
        assertTrue(withPlaceholder.verifiedBlockers.any { it.contains("placeholder") })
        assertTrue(withPlaceholder.assumptions.filter { it.active }.all { it.status == AssumptionTestStatus.PASSED })

        val real = plate.analyse(all.map { plate.read(it, truth, unc = datasheet(0.04)) })
        assertEquals(ModelStatus.VERIFIED, real.status, real.verifiedBlockers.toString())
        assertTrue(real.verifiedBlockers.isEmpty())

        // Redundancy alone is not enough: the same readings with an unmet accuracy target stay unverified.
        val tight = plate.analyse(all.map { plate.read(it, truth, unc = datasheet(0.04)) }, EstimatorOptions(outputTargetsMm = mapOf("pitch_x" to 0.001)))
        assertEquals(ModelStatus.DETERMINED_UNVERIFIED, tight.status)
        // Exactly-enough readings are never verified, whatever their uncertainty basis.
        val exact = plate.analyse(eight.map { plate.read(it, truth, unc = datasheet(0.04)) })
        assertEquals(ModelStatus.DETERMINED_UNVERIFIED, exact.status)
    }

    @Test fun unconfirmedAndExcludedReadingsDoNotCount() {
        val r = eight.map { plate.read(it, truth) }
        val pending = r.mapIndexed { i, x -> if (i == 3) x.copy(confirmation = Confirmation.PROPOSED) else x }
        val a = plate.analyse(pending)
        assertEquals(1, a.dof) // one reading pending: DOF 1
        assertEquals(1, a.ignored.size)
        val b = plate.analyse(r, EstimatorOptions(excluded = setOf(r[0].id)))
        assertEquals(1, b.dof)
    }

    @Test fun cylinderAndBlock() {
        val cyl = ConstraintModel.of(Templates.cylinder())
        val tr = mapOf("D" to 31.7, "H" to 44.1)
        val a = cyl.analyse(listOf(cyl.read("dia_a", tr), cyl.read("len_H", tr)))
        assertEquals(0, a.dof)
        assertEquals(ModelStatus.DETERMINED_UNVERIFIED, a.status)
        assertEquals(31.7, a.valueOf("D")!!, 1e-9)
        val ok = cyl.analyse(listOf(cyl.read("dia_a", tr), cyl.read("len_H", tr), cyl.read("dia_b", tr), cyl.read("dia_c", tr)))
        assertEquals(2, ok.redundancy)
        // Taper: the far end is 0.4 mm smaller than the first readings: inconsistent, form error is not averaged away.
        val taper = cyl.analyse(listOf(cyl.read("dia_a", tr), cyl.read("len_H", tr), cyl.read("dia_c", tr, bias = -0.4)))
        assertEquals(ModelStatus.INCONSISTENT, taper.status)
        val block = ConstraintModel.of(Templates.block())
        val tb = mapOf("L" to 60.0, "W" to 40.0, "T" to 20.0)
        assertEquals(0, block.analyse(listOf("len_L", "len_W", "len_T").map { block.read(it, tb) }).dof)
        assertEquals(3, block.n)
        val hollow = ConstraintModel.of(Templates.cylinder(hollow = true))
        assertEquals(3, hollow.n)
        val th = mapOf("D" to 30.0, "Di" to 20.0, "H" to 40.0)
        val h = hollow.analyse(listOf("dia_a", "dia_i_a", "len_H", "wall").map { hollow.read(it, th) })
        assertEquals(0, h.dof)
        assertEquals(1, h.redundancy)
    }

    @Test fun nonlinearTemplateFromTheDslFits() {
        val t = template("rect_diag", 1, "Rectangle with a diagonal") {
            param("L", 50.0, 5.0, "stock"); param("W", 30.0, 5.0, "stock")
            technique(TechniqueDef("L", "length", TechniqueKind.OVERALL, ContactMode.OUTSIDE, "stock", p("L"), "a", "b", "close"))
            technique(TechniqueDef("diag", "diagonal", TechniqueKind.OVERALL, ContactMode.OUTSIDE, "stock", sqrt(p("L") * p("L") + p("W") * p("W")), "a", "b", "close"))
            output("area", "area", p("L") * p("W"))
        }
        val m = ConstraintModel.of(t)
        val tr = mapOf("L" to 48.0, "W" to 36.0)
        val a = m.analyse(listOf(m.read("L", tr), m.read("diag", tr)))
        assertEquals(0, a.dof)
        assertEquals(36.0, a.valueOf("W")!!, 1e-6)
        assertEquals(48.0 * 36.0, a.output("area")!!.valueMm, 1e-4)
        assertFalse(a.nonGeneric)
    }

    @Test fun productModelKeepsRankAtZeroOffset() {
        // |x| style rank loss: the model y = L * W with W prior-mean 0 has zero Jacobian at the estimate but not elsewhere.
        val t = template("prod", 1, "Product") {
            param("L", 10.0, 1.0, "g"); param("W", 0.0, 1.0, "g")
            technique(TechniqueDef("area", "area", TechniqueKind.OVERALL, ContactMode.OUTSIDE, "s", p("L") * p("W"), "a", "b", "close"))
        }
        val m = ConstraintModel.of(t)
        // Reading 0 is satisfied at the starting point and the Jacobian row there is (W, L) = (0, 10): rank 1; elsewhere also 1.
        val a = m.analyse(listOf(Reading(MeasurementId("r"), "area", 0.0, Uncertainty.placeholder(0.1, "x"))))
        assertEquals(1, a.rank)
    }

    @Test fun modelIrIsBuilt() {
        val a = plate.analyse(eight.map { plate.read(it, truth) })
        val ir = a.toModelIR("ir-1", emptyMap(), io.github.bearyjd.metrologie.core.model.ClockStamp("b", 1, kotlin.time.Instant.parse("2026-12-07T10:00:00Z")))
        assertEquals(ModelStatus.DETERMINED_UNVERIFIED, ir.status)
        assertEquals(0, ir.redundancy.dof)
        assertEquals(plate.template.hash, ir.templateHash)
    }
}
