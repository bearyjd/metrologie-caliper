package io.github.bearyjd.metrologie.session

import io.github.bearyjd.metrologie.core.model.ClockStamp
import io.github.bearyjd.metrologie.core.model.Confirmation
import io.github.bearyjd.metrologie.core.model.EvidenceKind
import io.github.bearyjd.metrologie.core.model.ExportProfile
import io.github.bearyjd.metrologie.core.model.Measurement
import io.github.bearyjd.metrologie.core.model.MeasurementId
import io.github.bearyjd.metrologie.core.model.ModelIR
import io.github.bearyjd.metrologie.core.model.PlanItemId
import io.github.bearyjd.metrologie.core.model.PlanStatus
import io.github.bearyjd.metrologie.core.model.ValueClass
import io.github.bearyjd.metrologie.core.model.isAccepted
import io.github.bearyjd.metrologie.engine.constraints.TemplateDef
import io.github.bearyjd.metrologie.engine.constraints.Templates
import io.github.bearyjd.metrologie.project.ImportLimits
import io.github.bearyjd.metrologie.project.Ledgers
import io.github.bearyjd.metrologie.project.ProjectPaths
import io.github.bearyjd.metrologie.project.ProjectStore
import io.github.bearyjd.metrologie.project.StoreConfig
import io.github.bearyjd.metrologie.project.ZipArchiveCodec
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import okio.Path
import okio.Path.Companion.toPath

/** What was done to the readings of a project, by name. Each ends with a stored model snapshot that rests on a reading since replaced, or a plan snapshot from before a decision. */
internal val histories: Map<String, suspend History.() -> Unit> = linkedMapOf(
    "retaken and measured again" to { measure(); retake(); measure() },
    "retaken and left open" to { measure(); retake() },
    "confirmation undone" to { measure(); undo() },
    "confirmation undone, then confirmed" to { measure(); undo(); confirmLast() },
    "retake undone" to { measure(); retake(); undo() },
    "corrected by typing" to { measure(); correct() },
    "correction undone" to { measure(); correct(); undo() },
    "corrected twice, then retaken" to { measure(); correct(); correct(); retake(); measure() },
    "older reading retaken" to { measure(); measure(); retake(first()); measure() },
    "waived" to { measure(); waive() },
    "waiver undone" to { measure(); waive(); undo(); measure() },
    "everything" to { measure(); measure(); correct(first()); undo(); undo(); undo(); measure(); retake(); undo(); correct(); waive(); measure(); undo(); undo(); measure() },
)

/** One project on one device, driven with made-up readings at the template's own guesses. [gapMs] passes before every command. */
internal class History(val rig: Rig, val template: TemplateDef, private val gapMs: Long) {
    private suspend fun send(e: UserEvent) { rig.tick(gapMs); rig.ok(e) }
    private val prior = template.params.associate { it.name to it.prior }
    private fun value(techniqueId: String) = template.technique(techniqueId)!!.expr.eval { prior.getValue(it) }
    private var typed = 0

    suspend fun measure() {
        val item = checkNotNull(rig.guidance.active) { "nothing left to measure" }
        rig.ok(UserEvent.DeclareJawMode(SIM, item.jaw))
        rig.press(value(item.techniqueId))
        rig.pending.filter { it.planItemId == item.id }.forEach { send(UserEvent.ConfirmCapture(it.id)) }
    }
    fun first(): CaptureId = rig.state.captures.filter { it.status == CaptureStatus.CONFIRMED }.minBy { it.id.v }.id
    private fun last(): CaptureId = rig.state.captures.maxBy { it.id.v }.id
    suspend fun confirmLast() = send(UserEvent.ConfirmCapture(last()))
    suspend fun retake(id: CaptureId = last()) = send(UserEvent.RetakeCapture(id))
    suspend fun correct(id: CaptureId = last()) {
        val item: PlanItemId = rig.capture(id).planItemId!!
        val technique = (listOfNotNull(rig.guidance.active) + rig.guidance.queue + rig.guidance.completed).first { it.id == item }.techniqueId
        send(UserEvent.CorrectCapture(id, String.format(Locale.ROOT, "%.2f", value(technique) + 0.01 * ++typed)))
    }
    suspend fun undo() = send(UserEvent.Undo)
    suspend fun waive() = send(UserEvent.WaiveItem(rig.guidance.active!!.id, "cannot be reached"))

    companion object {
        val archive: Path = "/x/package.metrologie".toPath()

        /** Device [n]: its own files, clock and caliper; the clocks have one boot id, as two phones started equally often have. */
        fun device(test: TestScope, n: Int = 1) = Rig(test, codec = ZipArchiveCodec, link = "sim-$n").also { it.fs.createDirectories(archive.parent!!) }

        /** A new project of [template] with history [name]. Returns its id too. */
        suspend fun record(test: TestScope, template: TemplateDef, name: String, gapMs: Long = 5): Pair<History, String> {
            val rig = device(test)
            val (id, discrete) = when {
                template.id.startsWith("plate_rect_holes") -> "plate_rect_holes" to mapOf("nx" to 2, "ny" to 2)
                template.id.startsWith("stepped_shaft") -> "stepped_shaft" to mapOf("steps" to 3)
                else -> template.id to emptyMap()
            }
            val pid = (rig.ok(UserEvent.CreateProject(NewProjectRequest("Part", id, discrete))) as CommandResult.Done).message!!
            rig.connect()
            return History(rig, template, gapMs).also { histories.getValue(name)(it) } to pid
        }
    }
}

/**
 * A project whose confirmed readings were retaken, undone or corrected keeps the model and plan snapshots from before the change.
 * They are judged by what was recorded when they were made, so the package is imported; a model that rests on a replaced reading
 * now is refused.
 *
 * The files in `resources/from8486e59` were written by the app's own session and packager as of commit 8486e59, the last one before
 * this rule: [histories] of invented parts, measured with the simulated caliper. That version refused all of them.
 */
class RetakenPackageTest {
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

    /** Every file of the project except the manifest and the event log, which a share and an import add to. */
    private fun Rig.files(id: String): Map<String, String> = fs.listRecursively(root / id).filter { fs.metadata(it).isRegularFile }
        .associate { it.relativeTo(root / id).toString() to fs.read(it) { readByteString() }.sha256().hex() }
        .filterKeys { it !in setOf(ProjectPaths.MANIFEST, ProjectPaths.MANIFEST_SHA256, Ledgers.PROJECT_EVENTS.path) }

    /** Readings with all their revisions, without what the profiles remove (serial, device model). */
    private fun Rig.readings(id: String): List<Any?> = reopen(id).fold().state.let { s ->
        s.measurements.map { m -> m.copy(instrument = m.instrument?.copy(serial = null), confirmedBy = m.confirmedBy?.copy(deviceModel = null)) } +
            s.associations.map { it.copy(decidedBy = it.decidedBy.copy(deviceModel = null)) } +
            s.planDecisions.map { it.copy(decidedBy = it.decidedBy.copy(deviceModel = null)) }
    }

    private fun Rig.view(): List<Any?> = listOf(
        state.captures.map { listOf(it.id, it.valueText, it.status, it.planItemId, it.method) }, guidance.status, guidance.completeness,
        guidance.queue.map { it.id }.toSet(), guidance.completed.map { it.id }.toSet(),
    )

    @Test fun replacedReadingsAreImportedWithEveryProfile() = runTest(timeout = 5.minutes) {
        val templates = Templates.all()
        // Every history on two templates, and the two that hold the most on all of them: all 96 pairs take over a minute.
        for (t in templates) for (name in histories.keys) {
            if (t.id != "block" && t.id != templates.first().id && name != "everything" && name != "older reading retaken") continue
            val (h, id) = History.record(this, t, name)
            val a = h.rig
            val replaced = a.reopen(id).fold().state.let { s -> s.measurements.any { old -> old.confirmation.isAccepted && s.measurements.any { it.supersedes == old.id } } || s.planDecisions.isNotEmpty() }
            assertTrue(replaced, "$name does not replace a confirmed reading or decide anything")
            a.ok(UserEvent.CloseProject)
            assertNoProblems(a.problems(id))
            val files = a.files(id)
            a.ok(UserEvent.OpenProject(id))
            val view = a.view()
            for (profile in ExportProfile.entries) {
                val what = "${t.id}, $name, $profile"
                val bytes = a.share(profile)
                assertEquals(files, a.files(id), "$what: sharing changed a stored file")
                val b = History.device(this, 2)
                val imp = b.import(bytes)
                assertEquals("IMPORTED", imp.outcome, "$what: $imp")
                assertEquals(emptyList(), imp.warnings, what)
                assertEquals(a.readings(id), b.readings(id), what)
                if (name != "everything") continue
                val imported = b.files(id)
                b.ok(UserEvent.OpenProject(id))
                assertEquals(view, b.view(), what)

                // The copy is shared on by the other device, once more redacted.
                val again = b.share(profile)
                val now = b.files(id)
                assertEquals(imported, now.filterKeys { it in imported }, "$what: opening or sharing changed a stored file")
                val c = History.device(this, 3)
                assertEquals("IMPORTED", c.import(again).outcome, "$what, shared on")
                assertEquals(a.readings(id), c.readings(id), what)
            }
        }
    }

    @Test fun packagesSharedByTheVersionBeforeAreImported() = runTest {
        val names = listOf("block-everything-full", "block-everything-share", "block-everything-data_only", "block-everything-companion_job",
            "plate-retaken-share", "l-bracket-corrected-data_only", "shaft-waiver-undone-share")
        for (name in names) {
            val b = History.device(this, 2)
            val imp = b.import(fixture(name))
            assertEquals("IMPORTED", imp.outcome, "$name: $imp")
            assertEquals(emptyList(), imp.warnings, name)
            val id = imp.projectId!!
            val readings = b.readings(id)
            b.ok(UserEvent.OpenProject(id))
            assertTrue(b.state.captures.isNotEmpty(), name)
            // measured on after the import, then shared on: old and new snapshots are in one package
            b.connect()
            val h = History(b, Templates.byId(b.state.project!!.templateId!!)!!, 5)
            h.measure(); h.retake(); h.measure()
            assertEquals(readings.filterIsInstance<Measurement>(), b.readings(id).filterIsInstance<Measurement>().take(readings.count { it is Measurement }), name)
            // Sharing a redacted project on with more in it than it came with is a known defect of its own (I-2, I-21; docs/STATUS.md).
            val profiles = when {
                name.endsWith("full") -> ExportProfile.entries
                name.endsWith("data_only") -> listOf(ExportProfile.DATA_ONLY)
                else -> ExportProfile.entries - ExportProfile.FULL
            }
            for (profile in profiles) {
                val c = History.device(this, 3)
                val onward = c.import(b.share(profile))
                assertEquals("IMPORTED", onward.outcome, "$name, $profile: $onward")
            }
        }
    }

    /**
     * Also written by 8486e59, on two phones with boot id 7. The first, 100 s after its start, measured once; the second, 1 s after its
     * start, imported that, switched an assumption or waived an item, and shared. No ledger of readings or decisions has lines of both.
     */
    @Test fun packagesOfTwoPhonesWithOneBootIdAreImported() = runTest {
        for (what in listOf("assumption", "waiver")) for (profile in ExportProfile.entries - ExportProfile.FULL) {
            val name = "two-phones-$what-${profile.name.lowercase()}"
            val b = History.device(this, 2)
            val imp = b.import(fixture(name))
            assertEquals("IMPORTED", imp.outcome, "$name: $imp")
            assertEquals(emptyList(), imp.warnings, name)
            b.ok(UserEvent.OpenProject(imp.projectId!!))
            val c = History.device(this, 3)
            assertEquals("IMPORTED", c.import(b.share(profile)).outcome, "$name, shared on")
            assertEquals(b.readings(imp.projectId), c.readings(imp.projectId), name)
        }
    }

    /** The first decision of an older package is made after the import, on a phone whose clock is behind; the stored plans keep heads that name no line. */
    @Test fun anOlderPackageWorkedOnByAPhoneWithAnEarlierClockIsImported() = runTest {
        for (profile in ExportProfile.entries - ExportProfile.FULL) {
            val b = History.device(this, 2)
            val id = b.import(fixture("plate-retaken-share")).projectId!!
            assertTrue(b.reopen(id).fold().state.planDecisions.isEmpty())
            b.ok(UserEvent.OpenProject(id))
            History(b, Templates.byId(b.state.project!!.templateId!!)!!, 5).waive()
            val imp = History.device(this, 3).import(b.share(profile))
            assertEquals("IMPORTED", imp.outcome, "$profile: $imp")
        }
    }

    @Test fun aWrongModelOrPlanOfTwoPhonesIsStillRefused() = runTest {
        val b = History.device(this, 2)
        val id = b.import(fixture("two-phones-waiver-share")).projectId!!
        b.ok(UserEvent.OpenProject(id))
        History(b, Templates.block(), 5).retake()
        val bytes = b.share(ExportProfile.SHARE)
        assertRefused("replaced reading", bytes, "is superseded") { s ->
            val m = s.modelOn { it.confirmation.isAccepted }
            s.putModelIr(m.copy(id = "ir-9000", ledgerHeads = s.heads()))
        }
        assertRefused("unconfirmed reading, old heads", bytes, "is PROPOSED, not confirmed") { s ->
            val m = s.modelOn { it.confirmation.isAccepted }
            val open = s.fold().state.measurements.first { it.confirmation == Confirmation.PROPOSED }.id
            s.putModelIr(m.on(m.parameters.flatMap { it.evidence }.map { it.id }.toSet(), open).copy(id = "ir-9000"))
        }
        assertRefused("all waived, old heads", bytes, "plan status WAIVED is not derivable") { s ->
            val p = s.fold().state.planSnapshots.minBy { it.id }
            s.putPlanSnapshot(p.copy(id = "ps-9000", items = p.items.map { it.copy(status = PlanStatus.WAIVED) }))
        }
    }

    private fun fixture(name: String): ByteArray = assertNotNull(javaClass.getResourceAsStream("/from8486e59/$name.metrologie"), name).use { it.readBytes() }

    /** [bytes] changed through the store, so that every hash and checkpoint is right and only the invariants can object. */
    private suspend fun Rig.tampered(bytes: ByteArray, change: suspend (ProjectStore) -> Unit): ByteArray {
        fs.write(archive) { write(bytes) }
        val dir = "/work".toPath()
        fs.createDirectories(dir)
        ZipArchiveCodec.extract(fs, archive, dir, ImportLimits())
        val store = ProjectStore.open(fs, dir, StoreConfig(testTool, { clock.now() }))
        change(store)
        store.close()
        ZipArchiveCodec.write(fs, dir, fs.listRecursively(dir).filter { fs.metadata(it).isRegularFile }.map { it.relativeTo(dir).toString() }.toList(), archive)
        fs.deleteRecursively(dir)
        return fs.read(archive) { readByteArray() }
    }

    private fun ProjectStore.heads() = Ledgers.all.mapNotNull { l -> entries(l).lastOrNull()?.let { l.name to it.hash } }.toMap()

    /** The first stored model that rests on a reading for which [which] holds. */
    private fun ProjectStore.modelOn(which: (Measurement) -> Boolean): ModelIR {
        val ids = fold().state.measurements.filter(which).map { it.id.v }.toSet()
        return fold().state.modelIRs.sortedBy { it.id }.first { ir -> ir.parameters.any { p -> p.valueClass == ValueClass.MEASURED && p.evidence.any { it.id in ids } } }
    }

    private fun ModelIR.on(old: Set<String>, new: MeasurementId) = copy(parameters = parameters.map { p ->
        p.copy(evidence = p.evidence.map { if (it.kind == EvidenceKind.MEASUREMENT && it.id in old) it.copy(id = new.v) else it })
    })

    private suspend fun TestScope.packages(): Map<String, ByteArray> {
        val rig = History.record(this, Templates.block(), "retaken and measured again").first.rig
        return ExportProfile.entries.associate { "new $it" to rig.share(it) } + ("old SHARE" to fixture("block-everything-share")) + ("old FULL" to fixture("block-everything-full"))
    }

    private suspend fun TestScope.assertRefused(what: String, bytes: ByteArray, reason: String, change: suspend (ProjectStore) -> Unit) {
        val b = History.device(this, 2)
        b.tick(10_000_000)   // later than anything in the package
        val imp = b.import(b.tampered(bytes, change))
        assertEquals("REJECTED", imp.outcome, "$what: $imp")
        assertTrue(imp.warnings.any { reason in it }, "$what: $imp")
        assertTrue(b.state.projects.isEmpty(), what)
    }

    @Test fun aCurrentModelOnAReplacedReadingIsRefused() = runTest {
        for ((what, bytes) in packages()) {
            assertRefused(what, bytes, "is superseded") { s ->
                val replaced = s.fold().state.measurements.mapNotNull { it.supersedes }.toSet()
                val m = s.modelOn { it.id in replaced && it.confirmation.isAccepted }
                s.putModelIr(m.copy(id = "ir-9000", ledgerHeads = s.heads(), generatedAt = later(m)))
            }
            // heads that name nothing do not help it
            assertRefused("$what, unknown heads", bytes, "is superseded") { s ->
                val replaced = s.fold().state.measurements.mapNotNull { it.supersedes }.toSet()
                val m = s.modelOn { it.id in replaced && it.confirmation.isAccepted }
                s.putModelIr(m.copy(id = "ir-9000", ledgerHeads = m.ledgerHeads.mapValues { "0".repeat(64) }, generatedAt = later(m)))
            }
        }
    }

    private fun later(m: ModelIR): ClockStamp = m.generatedAt.copy(bootNanos = m.generatedAt.bootNanos + 1_000_000_000_000_000)

    @Test fun aModelOnAnUnconfirmedRejectedMissingOrLaterReadingIsRefused() = runTest {
        for ((what, bytes) in packages()) for ((state, reason) in listOf(Confirmation.PROPOSED to "is PROPOSED, not confirmed", Confirmation.REJECTED to "is REJECTED, not confirmed", null to "does not exist")) {
            assertRefused("$what, $state", bytes, reason) { s ->
                val other = if (state == null) MeasurementId("m-9999") else s.fold().state.measurements.first { it.confirmation == state }.id
                val m = s.modelOn { it.confirmation.isAccepted }
                val used = m.parameters.flatMap { it.evidence }.map { it.id }.toSet()
                s.putModelIr(m.on(used, other).copy(id = "ir-9000", ledgerHeads = s.heads()))
            }
        }
        for ((what, bytes) in packages()) assertRefused("$what, later", bytes, "was recorded after the model") { s ->
            val m = s.modelOn { it.confirmation.isAccepted }
            val last = s.fold().state.measurements.last { it.confirmation.isAccepted }
            s.putModelIr(m.on(m.parameters.flatMap { it.evidence }.map { it.id }.toSet(), last.id).copy(id = "ir-9000"))
        }
    }

    @Test fun aPlanThatDoesNotFollowFromItsDecisionsIsRefused() = runTest {
        for ((what, bytes) in packages()) assertRefused(what, bytes, "plan status WAIVED is not derivable") { s ->
            val p = s.fold().state.planSnapshots.minBy { it.id }
            s.putPlanSnapshot(p.copy(id = "ps-9000", items = p.items.map { it.copy(status = PlanStatus.WAIVED) }))
        }
    }

    @Test fun aChangedLedgerLineIsStillRefused() = runTest {
        for ((what, bytes) in packages()) {
            val b = History.device(this, 2)
            val bad = b.tampered(bytes) { s ->
                s.close()
                val f = s.root / Ledgers.MEASUREMENTS.path
                val text = b.fs.read(f) { readUtf8() }
                val changed = text.replaceFirst("\"revision\":1", "\"revision\":7")
                assertTrue(changed != text)
                b.fs.write(f) { writeUtf8(changed) }
            }
            assertEquals("REJECTED", b.import(bad).outcome, what)
        }
    }

    /** The app stopped after it wrote the retake and before it stored the new model: valid, and said. */
    @Test fun aCrashBetweenARetakeAndItsModelIsImportedWithAWarning() = runTest {
        val a = History.device(this)
        val id = (a.ok(UserEvent.CreateProject(NewProjectRequest("Part", "block"))) as CommandResult.Done).message!!
        a.connect()
        History(a, Templates.block(), 5).measure()
        a.ok(UserEvent.CloseProject)
        val store = ProjectStore.open(a.fs, a.root / id, StoreConfig(testTool, { a.clock.now() }))
        val m = store.fold().state.measurements.last()
        val r = m.copy(id = MeasurementId("m-0009"), revision = m.revision + 1, supersedes = m.id, confirmation = Confirmation.REJECTED, confirmedAt = null, confirmedBy = null)
        store.put(Ledgers.MEASUREMENTS, Measurement.serializer(), r.id.v, r, revision = r.revision)
        store.close()
        a.ok(UserEvent.OpenProject(id))
        for (profile in ExportProfile.entries) {
            val b = History.device(this, 2)
            val imp = b.import(a.share(profile))
            assertEquals("IMPORTED", imp.outcome, "$profile: $imp")
            assertTrue(imp.warnings.single().startsWith("the newest stored model ir-"), "$profile: $imp")
            b.ok(UserEvent.OpenProject(id))
            assertTrue(b.state.captures.isEmpty())
        }
    }
}
