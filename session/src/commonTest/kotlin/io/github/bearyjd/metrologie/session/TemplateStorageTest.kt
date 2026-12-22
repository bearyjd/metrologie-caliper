package io.github.bearyjd.metrologie.session

import io.github.bearyjd.metrologie.core.model.ModelJson
import io.github.bearyjd.metrologie.core.model.ProjectManifest
import io.github.bearyjd.metrologie.core.model.Sha256
import io.github.bearyjd.metrologie.engine.constraints.TemplateJson
import io.github.bearyjd.metrologie.engine.constraints.TemplateRead
import io.github.bearyjd.metrologie.engine.constraints.Templates
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

/** What a project keeps of its template (I-20, ADR-0021). */
class TemplateStorageTest {
    @Test fun aNewProjectHoldsTheHashedTextAndTheWholeTemplateAsJson() = runTest {
        val rig = Rig(this)
        val pid = rig.createPlate()
        val store = rig.reopen(pid)
        val hash = store.fold().state.templateInstances.single().templateHash
        val texts = store.blobs("template").associate { f -> f.sha256 to rig.fs.read(rig.root / pid / f.path) { readUtf8() } }
        assertEquals(2, texts.size)
        for ((h, text) in texts) assertEquals(h, Sha256.hex(text))
        assertEquals(Templates.byId("plate_rect_holes_2x2")!!.canonicalText(), texts.getValue(hash), "the instance's hash resolves as before")
        val json = assertIs<TemplateRead.Ok>(TemplateJson.read((texts - hash).values.single())).template
        assertEquals(hash, json.hash)
        assertNoProblems(rig.problems(pid))
    }

    /** A project saved before ADR-0021 has the hashed text only. */
    @Test fun aProjectWithoutTheJsonStillOpensAndIsNotChanged() = runTest {
        val rig = Rig(this)
        val pid = rig.createPlate()
        rig.ok(UserEvent.CloseProject)
        val dir = rig.root / pid
        val hash = rig.reopen(pid).fold().state.templateInstances.single().templateHash
        val manifest = ModelJson.json.decodeFromString(ProjectManifest.serializer(), rig.fs.read(dir / "manifest.json") { readUtf8() })
        val json = manifest.files.single { it.role == "template" && it.sha256 != hash }
        val old = ModelJson.json.encodeToString(ProjectManifest.serializer(), manifest.copy(files = manifest.files - json))
        rig.fs.delete(dir / json.path)
        rig.fs.write(dir / "manifest.json") { writeUtf8(old) }
        rig.fs.write(dir / "manifest.sha256") { writeUtf8(Sha256.hex(old)) }
        assertNoProblems(rig.problems(pid))

        rig.ok(UserEvent.OpenProject(pid))
        rig.connect()
        rig.measureAndConfirm()
        rig.ok(UserEvent.CloseProject)
        assertEquals(listOf(hash), rig.reopen(pid).blobs("template").map { it.sha256 })
        assertTrue(rig.reopen(pid).fold().state.measurements.isNotEmpty())
        assertNoProblems(rig.problems(pid))
    }
}
