package io.github.bearyjd.metrologie.session

import io.github.bearyjd.metrologie.core.model.PlanStatus
import io.github.bearyjd.metrologie.engine.constraints.Templates
import io.github.bearyjd.metrologie.engine.planner.PlannerOptions
import io.github.bearyjd.metrologie.export.ExportModel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest

/** AC-09 as the user meets it (ADR-0022): extra checks are asked for, and without them the screen and the export carry a warning. Sizes are made up. */
class WeakerCheckTest {
    private val nx = 3
    private val ny = 2
    private val sizes = buildMap {
        put("L", 100.2); put("W", 40.1); put("T", 4.0); put("d", 5.0); put("ex", 10.1); put("ey", 9.9); put("sx", 40.0); put("sy", 20.1)
        for (j in 0 until ny) for (i in 0 until nx) { put("x_${i}_$j", 10.1 + i * 40.0); put("y_${i}_$j", 9.9 + j * 20.1); put("d_${i}_$j", 5.0) }
    }

    private suspend fun TestScope.plate(relax: Boolean, maxExtra: Int = PlannerOptions().maxExtraChecks): Rig {
        val rig = Rig(this, options = SessionOptions(planner = PlannerOptions(maxExtraChecks = maxExtra)))
        rig.createPlate(nx, ny)
        rig.connect()
        if (relax) rig.ok(UserEvent.ToggleAssumption("equal_diameter", false))
        return rig
    }

    private suspend fun Rig.measure() = ok(UserEvent.ConfirmCapture(pressActive()))

    /** Takes the reading asked for and leaves it unconfirmed. */
    private suspend fun Rig.pressActive(): CaptureId {
        val item = assertNotNull(guidance.active)
        if (state.instruments.first { it.id == SIM }.declaredJaw != item.jaw) ok(UserEvent.DeclareJawMode(SIM, item.jaw))
        press(Templates.plateWithHoles(nx, ny).technique(item.techniqueId)!!.expr.eval { sizes.getValue(it) })
        return pending.single { it.planItemId == item.id }.id
    }

    private suspend fun Rig.exported(name: String): String {
        ok(UserEvent.Export())
        val last = state.export.last!!
        return reopen(state.project!!.id).readBlob("${last.directory}/${last.files.first { it.path.endsWith(name) }.path}").decodeToString()
    }

    @Test fun theExtraChecksAreAskedForAndEndTheWarning() = runTest {
        val rig = plate(relax = true)
        assertNull(rig.guidance.weakerCheck, "nothing to warn about while sizes are still missing and the plan is good enough")
        var extra = 0
        while (rig.guidance.active != null) {
            if (rig.guidance.active!!.why.startsWith("Stage 6")) {
                extra++
                assertEquals(GuidanceMapper.WEAKER_CHECK_OPEN, rig.guidance.weakerCheck)
                assertTrue(rig.guidance.verifiedBlockers.any { it.startsWith("weaker check") })
                // Leaving the extra checks out is allowed, but the files say so.
                assertTrue(ExportModel.WEAKER_CHECK_STATEMENT in rig.exported(".svg"))
            }
            rig.measure()
        }
        assertEquals(1, extra)
        assertNull(rig.guidance.weakerCheck)
        assertFalse(rig.guidance.verifiedBlockers.any { it.startsWith("weaker check") })
        assertFalse("WEAKER CHECK" in rig.exported(".svg"))
        assertFalse("weakerCheck" in rig.exported("export.json"))
    }

    /** An export leaves an unconfirmed reading out, so that reading must not end the warning either. */
    @Test fun anExtraCheckThatIsNotConfirmedDoesNotEndTheWarning() = runTest {
        val rig = plate(relax = true)
        while (!assertNotNull(rig.guidance.active).why.startsWith("Stage 6")) rig.measure()
        val waiting = rig.pressActive()
        assertEquals(PlanStatus.CAPTURED, assertNotNull(rig.guidance.active).status, "the last extra check waits for an answer")
        assertEquals(GuidanceMapper.WEAKER_CHECK_OPEN, rig.guidance.weakerCheck)
        assertTrue(rig.guidance.verifiedBlockers.any { it.startsWith("weaker check") })
        assertTrue(ExportModel.WEAKER_CHECK_STATEMENT in rig.exported(".svg"))
        assertTrue("\"weakerCheck\": true" in rig.exported("export.json"))
        rig.ok(UserEvent.ConfirmCapture(waiting))
        assertNull(rig.guidance.weakerCheck)
        assertFalse("weakerCheck" in rig.exported("export.json"))
    }

    @Test fun aPartThatCannotBeCheckedWellEnoughCarriesTheWarningFromTheStartIntoTheReport() = runTest {
        val rig = plate(relax = true, maxExtra = 0)
        assertEquals(GuidanceMapper.WEAKER_CHECK, rig.guidance.weakerCheck)
        while (rig.guidance.active != null) rig.measure()
        assertEquals(GuidanceMapper.WEAKER_CHECK, rig.guidance.weakerCheck)
        assertTrue(ExportModel.WEAKER_CHECK_STATEMENT in rig.exported(".svg"))
        assertTrue("\"weakerCheck\": true" in rig.exported("export.json"))
        assertTrue(ExportModel.WEAKER_CHECK_STATEMENT in rig.state.export.last!!.statement, "the result on the screen says so too")
        for (text in listOf(GuidanceMapper.WEAKER_CHECK, GuidanceMapper.WEAKER_CHECK_OPEN, ExportModel.WEAKER_CHECK_STATEMENT)) assertFalse(Regex("\\d|%|percent").containsMatchIn(text), text)
    }

    @Test fun theDefaultPlateIsNeverWarnedAbout() = runTest {
        val rig = plate(relax = false)
        while (rig.guidance.active != null) {
            assertNull(rig.guidance.weakerCheck)
            assertFalse(rig.guidance.active!!.why.startsWith("Stage 6"))
            rig.measure()
        }
        assertNull(rig.guidance.weakerCheck)
        assertFalse("weakerCheck" in rig.exported("export.json"))
    }
}
