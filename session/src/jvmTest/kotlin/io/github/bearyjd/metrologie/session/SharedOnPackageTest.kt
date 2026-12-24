package io.github.bearyjd.metrologie.session

import io.github.bearyjd.metrologie.core.model.ExportProfile
import io.github.bearyjd.metrologie.core.model.ProjectManifest
import io.github.bearyjd.metrologie.core.model.Sha256
import io.github.bearyjd.metrologie.engine.constraints.Templates
import io.github.bearyjd.metrologie.project.ImportLimits
import io.github.bearyjd.metrologie.project.ProjectPaths
import io.github.bearyjd.metrologie.project.ZipArchiveCodec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okio.Path
import okio.Path.Companion.toPath

/** A project that came from a redacted package, was measured on, and is shared again with any profile. */
class SharedOnPackageTest {
    private val archive = History.archive

    private suspend fun Rig.share(profile: ExportProfile): ByteArray {
        ok(UserEvent.SharePackage(profile, archive))
        return fs.read(archive) { readByteArray() }
    }

    private suspend fun Rig.import(bytes: ByteArray): ImportSummary {
        fs.write(archive) { write(bytes) }
        send(UserEvent.ImportPackage(archive))
        return assertNotNull(state.export.lastImport)
    }

    /** The package [bytes] on a new device [n], open, with the caliper connected. */
    private suspend fun TestScope.received(n: Int, bytes: ByteArray, what: String): Pair<Rig, String> {
        val rig = History.device(this, n)
        val imp = rig.import(bytes)
        assertEquals("IMPORTED", imp.outcome, "$what: $imp")
        assertEquals(emptyList(), imp.warnings, what)
        rig.ok(UserEvent.OpenProject(imp.projectId!!))
        rig.connect()
        return rig to imp.projectId!!
    }

    private suspend fun Rig.measureOn() = History(this, Templates.block(), 5).measure()
    private fun Rig.manifest(id: String): ProjectManifest = reopen(id).manifestSnapshot
    private fun Rig.readings(id: String) = reopen(id).fold().state.measurements

    /** Rewrites the redaction record in the manifest, and its hash, as nothing in the app does. */
    private fun Rig.editRedaction(id: String, edit: (JsonObject) -> JsonObject) = editRedaction(root / id, edit)
    private fun Rig.editRedaction(dir: Path, edit: (JsonObject) -> JsonObject) {
        val o = Json.parseToJsonElement(fs.read(dir / ProjectPaths.MANIFEST) { readUtf8() }).jsonObject
        val bytes = JsonObject(o + ("redaction" to edit(o.getValue("redaction").jsonObject))).toString().encodeToByteArray()
        fs.write(dir / ProjectPaths.MANIFEST) { write(bytes) }
        fs.write(dir / ProjectPaths.MANIFEST_SHA256) { writeUtf8(Sha256.hex(bytes) + "\n") }
    }

    private fun JsonObject.asBefore() = JsonObject(this - "coversReadings" - "earlier")

    private suspend fun TestScope.redacted(profile: ExportProfile): ByteArray =
        History.record(this, Templates.block(), "retaken and left open").first.rig.share(profile)

    @Test fun everyProfileAfterEveryRedaction() = runTest {
        for (first in ExportProfile.entries - ExportProfile.FULL) {
            val bytes = redacted(first)
            for (second in ExportProfile.entries) {
                val what = "$first, then $second"
                val (b, id) = received(2, bytes, what)
                val came = b.readings(id).size
                assertEquals(came, b.manifest(id).redaction!!.coversReadings, what)
                b.measureOn()
                assertNoProblems(b.problems(id))
                assertTrue(b.readings(id).drop(came).any { it.instrument?.serial?.startsWith("instrument-") == false }, "$what: the new readings name no serial, so this shows nothing")
                val (c, _) = received(3, b.share(second), what)
                val r = c.manifest(id).redaction!!
                if (second == ExportProfile.FULL) {
                    assertEquals(first to came, r.profile to r.coversReadings, what)
                    assertEquals(b.readings(id), c.readings(id), what)
                } else {
                    assertEquals(second to c.readings(id).size, r.profile to r.coversReadings, what)
                    assertEquals(listOf(first to came), r.earlier.map { it.profile to it.coversReadings }, what)
                    assertTrue(c.readings(id).mapNotNull { it.instrument?.serial }.all { it.startsWith("instrument-") }, what)
                }
            }
        }
    }

    @Test fun fourDevicesInARow() = runTest {
        var bytes = redacted(ExportProfile.DATA_ONLY)
        for ((i, next) in listOf(ExportProfile.SHARE, ExportProfile.FULL, ExportProfile.DATA_ONLY, ExportProfile.FULL).withIndex()) {
            val (rig, id) = received(i + 2, bytes, "device ${i + 2}")
            rig.measureOn()
            assertNoProblems(rig.problems(id))
            bytes = rig.share(next)
        }
        val (last, id) = received(6, bytes, "last device")
        val r = last.manifest(id).redaction!!
        assertEquals(listOf(ExportProfile.DATA_ONLY, ExportProfile.SHARE, ExportProfile.DATA_ONLY), listOf(r.profile) + r.earlier.map { it.profile })
        assertTrue(r.earlier.all { it.earlier.isEmpty() })
    }

    /** Imported by a version that kept no boundary: it is found when the project is shared. */
    @Test fun aProjectImportedBeforeTheBoundaryWasRecordedCanBeSharedOn() = runTest {
        for (first in ExportProfile.entries - ExportProfile.FULL) for (second in ExportProfile.entries) for (measured in listOf(true, false)) {
            val what = "$first, then $second, measured on: $measured"
            val (b, id) = received(2, redacted(first), what)
            val came = b.readings(id).size
            if (measured) b.measureOn()
            b.ok(UserEvent.CloseProject)
            b.editRedaction(id) { it.asBefore() }
            assertNull(b.manifest(id).redaction!!.coversReadings)
            b.ok(UserEvent.OpenProject(id))
            val (c, _) = received(3, b.share(second), what)
            assertEquals(came, b.manifest(id).redaction!!.coversReadings, what)
            assertEquals(b.readings(id).size, c.readings(id).size, what)
        }
    }

    /** The record is still held to what it covers, and a frame that no redaction left out is still missed. */
    @Test fun aFalseRecordIsStillRefused() = runTest {
        val cases = listOf<Triple<ExportProfile, String, (JsonObject) -> JsonObject>>(
            Triple(ExportProfile.SHARE, "a serial is present") { it.asBefore() },
            Triple(ExportProfile.DATA_ONLY, "frames are present") { it.asBefore() },
            Triple(ExportProfile.DATA_ONLY, "not appended before decoding") { JsonObject(it + ("coversReadings" to Json.parseToJsonElement("0"))) },
        )
        for ((profile, reason, edit) in cases) {
            val (b, _) = received(2, redacted(profile), "$profile")
            b.measureOn()
            val bytes = b.share(ExportProfile.FULL)
            val c = History.device(this, 3)
            val dir = "/work".toPath()
            c.fs.write(archive) { write(bytes) }
            c.fs.createDirectories(dir)
            ZipArchiveCodec.extract(c.fs, archive, dir, ImportLimits())
            c.editRedaction(dir, edit)
            ZipArchiveCodec.write(c.fs, dir, c.fs.listRecursively(dir).filter { c.fs.metadata(it).isRegularFile }.map { it.relativeTo(dir).toString() }.toList(), archive)
            c.send(UserEvent.ImportPackage(archive))
            val imp = assertNotNull(c.state.export.lastImport)
            assertEquals("REJECTED", imp.outcome, "$profile, $reason: $imp")
            assertTrue(imp.warnings.any { reason in it }, "$profile, $reason: $imp")
        }
    }
}
