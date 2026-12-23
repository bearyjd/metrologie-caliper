package io.github.bearyjd.metrologie.session

import io.github.bearyjd.metrologie.core.model.Association
import io.github.bearyjd.metrologie.core.model.ExportProfile
import io.github.bearyjd.metrologie.core.model.FeatureId
import io.github.bearyjd.metrologie.core.model.MeasurementId
import io.github.bearyjd.metrologie.project.ImportLimits
import io.github.bearyjd.metrologie.project.Ledgers
import io.github.bearyjd.metrologie.project.ProjectStore
import io.github.bearyjd.metrologie.project.StoreConfig
import io.github.bearyjd.metrologie.project.ZipArchiveCodec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import okio.Path
import okio.Path.Companion.toPath

/**
 * The two files in `resources/pre159` were written by the app's own session and packager as of commit 476a9f8~1, the last one
 * before #159: an invented L-bracket, measured with the simulated caliper, shared with the SHARE and the FULL profile.
 */
class OldBracketPackageTest {
    private val archive = "/in/package.metrologie".toPath()

    private fun fixture(name: String): ByteArray = assertNotNull(javaClass.getResourceAsStream("/pre159/$name")).use { it.readBytes() }

    private fun TestScope.rig() = Rig(this, codec = ZipArchiveCodec).also { it.fs.createDirectories(archive.parent!!) }

    private suspend fun Rig.import(bytes: ByteArray): ImportSummary {
        fs.write(archive) { write(bytes) }
        send(UserEvent.ImportPackage(archive))
        return assertNotNull(state.export.lastImport)
    }

    /** The files of [bytes], changed by [change], packed again. */
    private fun Rig.repack(bytes: ByteArray, change: suspend (Path) -> Unit = {}): suspend () -> ByteArray = {
        fs.write(archive) { write(bytes) }
        val dir = "/work".toPath()
        fs.createDirectories(dir)
        val names = ZipArchiveCodec.extract(fs, archive, dir, ImportLimits())
        change(dir)
        ZipArchiveCodec.write(fs, dir, names, archive)
        fs.read(archive) { readByteArray() }.also { fs.deleteRecursively(dir) }
    }

    /** A new revision of the width's association, written through the store so that every hash and checkpoint is right and only the invariants can object. */
    private fun Rig.withAssociation(bytes: ByteArray, change: (Association) -> Association) = repack(bytes) { dir ->
        val store = ProjectStore.open(fs, dir, StoreConfig(testTool, { clock.now() }))
        val width = store.fold().state.associations.first { it.featureId == FeatureId("stock") }
        val added = change(width.copy(id = "a-9000", supersedes = width.id, revision = 1))
        store.put(Ledgers.ASSOCIATIONS, Association.serializer(), added.id, added, added.decidedBy, added.revision)
        store.close()
    }

    @Test fun aBracketPackageSharedBeforeTheWidthRecordExistedIsImported() = runTest {
        for (name in listOf("l-bracket-share.metrologie", "l-bracket-full.metrologie")) {
            val rig = rig()
            val imp = rig.import(fixture(name))
            assertEquals("IMPORTED", imp.outcome, "$name: $imp")
            assertTrue(imp.warnings.isNotEmpty() && imp.warnings.all { "feature stock" in it }, "$name: $imp")
            val pid = imp.projectId!!
            assertEquals(listOf("leg[1]", "leg[2]"), rig.entries(pid, Ledgers.FEATURES).map { it.entityId }, "import writes no record")

            rig.ok(UserEvent.OpenProject(pid))
            assertEquals("l_bracket", rig.state.project?.templateId)
            rig.ok(UserEvent.CloseProject)
            assertEquals(listOf("leg[1]", "leg[2]", "stock"), rig.entries(pid, Ledgers.FEATURES).map { it.entityId })
            val left = rig.reopen(pid).verify()
            assertTrue(left.none { "feature stock" in it.message }, "$name: $left")
            assertNoProblemsExceptHistoricSnapshots(rig.problems(pid))
        }
    }

    @Test fun aDamagedOldPackageIsStillRejected() = runTest {
        val old = fixture("l-bracket-share.metrologie")
        for (ledger in listOf(Ledgers.MEASUREMENTS, Ledgers.ASSOCIATIONS, Ledgers.FEATURES)) {
            val rig = rig()
            val damaged = rig.repack(old) { dir ->
                val f = dir / ledger.path
                val text = rig.fs.read(f) { readUtf8() }
                val changed = text.replaceFirst("\"revision\":1", "\"revision\":2")
                assertTrue(changed != text)
                rig.fs.write(f) { writeUtf8(changed) }
            }()
            val imp = rig.import(damaged)
            assertEquals("REJECTED", imp.outcome, "$ledger: $imp")
        }
    }

    @Test fun onlyTheWidthsOwnReferenceIsExcused() = runTest {
        val old = fixture("l-bracket-share.metrologie")
        val changes: List<Triple<String, (Association) -> Association, String>> = listOf(
            Triple("another feature", { a: Association -> a.copy(featureId = FeatureId("leg[9]")) }, "feature leg[9] not found"),
            Triple("another technique", { a: Association -> a.copy(techniqueId = "leg1") }, "feature stock not found"),
            Triple("a missing measurement", { a: Association -> a.copy(measurementId = MeasurementId("m-9999")) }, "measurement m-9999 not found"),
        )
        for ((what, change, expected) in changes) {
            val rig = rig()
            val imp = rig.import(rig.withAssociation(old, change)())
            assertEquals("REJECTED", imp.outcome, "$what: $imp")
            assertTrue(imp.warnings.any { "I13_STRING_REFERENCES: $expected" in it }, "$what: $imp")
        }
    }

    /** A package of today's app has the record. Taking it out leaves the features ledger short of its checkpoint. */
    @Test fun aPackageThatLostTheRecordIsStillRejected() = runTest {
        val a = rig()
        a.ok(UserEvent.CreateProject(NewProjectRequest("Shelf angle", "l_bracket")))
        a.connect()
        repeat(20) {
            val item = a.guidance.active ?: return@repeat
            a.ok(UserEvent.DeclareJawMode(SIM, item.jaw))
            a.press(if (item.techniqueId == "width") 24.6 else 20.0)
            a.ok(UserEvent.ConfirmCapture(a.pending.single { it.planItemId == item.id }.id))
        }
        a.ok(UserEvent.SharePackage(ExportProfile.FULL, archive))
        val bytes = a.fs.read(archive) { readByteArray() }
        val b = rig()
        val cut = b.repack(bytes) { dir ->
            val f = dir / Ledgers.FEATURES.path
            val lines = b.fs.read(f) { readUtf8() }.trimEnd('\n').split('\n')
            assertTrue("\"stock\"" in lines.last())
            b.fs.write(f) { writeUtf8(lines.dropLast(1).joinToString("") { "$it\n" }) }
        }()
        assertEquals("REJECTED", b.import(cut).outcome)
    }
}
