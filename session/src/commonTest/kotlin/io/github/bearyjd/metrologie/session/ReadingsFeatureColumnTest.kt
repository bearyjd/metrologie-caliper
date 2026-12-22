package io.github.bearyjd.metrologie.session

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import okio.Path.Companion.toPath

/** A5: the readings export names the dimension (not only the one block feature) and a retaken reading leaves no blank row. */
class ReadingsFeatureColumnTest {
    @Test fun blockReadingsNameLengthWidthAndHeightAndRejectedRowsKeepTheirs() = runTest {
        val rig = Rig(this)
        val pid = (rig.ok(UserEvent.CreateProject(NewProjectRequest("Block", "block", emptyMap()))) as CommandResult.Done).message!!
        rig.connect()
        // A reading that is taken and then retaken leaves a REJECTED revision.
        val item = assertNotNull(rig.guidance.active)
        rig.ok(UserEvent.DeclareJawMode(SIM, item.jaw))
        rig.press(rig.truthFor(item.techniqueId, "block"))
        rig.ok(UserEvent.RetakeCapture(rig.pending.single().id))
        var guard = 0
        while (rig.guidance.active != null && guard++ < 20) {
            val it = rig.guidance.active!!
            if (rig.state.instruments.first { i -> i.id == SIM }.declaredJaw != it.jaw) rig.ok(UserEvent.DeclareJawMode(SIM, it.jaw))
            rig.press(rig.truthFor(it.techniqueId, "block"))
            rig.ok(UserEvent.ConfirmCapture(rig.pending.single { p -> p.planItemId == it.id }.id))
        }
        rig.ok(UserEvent.Export())
        val ex = assertNotNull(rig.state.export.last)
        val path = "/projects".toPath() / pid / ex.directory.trimEnd('/') / "readings.csv"
        val csv = rig.fs.read(path) { readUtf8() }
        val data = csv.trimEnd().split("\n").filter { !it.startsWith("#") }
        val header = data[0].split(",")
        val features = data.drop(1).map { it.split(",")[header.indexOf("feature")] }
        assertTrue(features.none { it == "block" || it.isEmpty() }, "every row names a dimension: $features")
        assertEquals(setOf("length", "width", "height"), features.toSet())
        val current = data.drop(1).map { it.split(",")[header.indexOf("current")] }
        assertTrue(data.any { it.contains("REJECTED") }, "the retaken reading stays visible")
        assertEquals(6, current.count { it == "true" }, "and does not count as one of the six")
    }
}
