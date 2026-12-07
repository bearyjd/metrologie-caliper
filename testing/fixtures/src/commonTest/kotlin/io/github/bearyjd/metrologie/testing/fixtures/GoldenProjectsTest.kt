package io.github.bearyjd.metrologie.testing.fixtures

import io.github.bearyjd.metrologie.core.model.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GoldenProjectsTest {
    private val j = ModelJson.json

    @Test fun allGoldenProjectsPassEveryInvariant() {
        for (g in GoldenProjects.all()) assertEquals(emptyList(), ProjectValidator.validate(g.state), g.name)
    }

    @Test fun goldenProjectsAreSyntheticAndSaySo() {
        for (g in GoldenProjects.all()) {
            assertTrue(g.state.synthetic && g.manifest.synthetic, g.name)
            assertTrue(g.state.measurements.all { it.instrument?.transport == TransportKind.SIMULATED }, g.name)
        }
    }

    @Test fun ledgerChainsVerifyAndMatchManifestCheckpoints() {
        for (g in GoldenProjects.all()) {
            assertTrue(g.ledgers.isNotEmpty())
            for ((name, lines) in g.ledgers) {
                assertEquals(emptyList(), LedgerChain.verify(name, lines), "${g.name}/$name")
                val cp = g.manifest.ledgers.getValue(name)
                assertEquals(lines.size.toLong(), cp.entries)
                assertEquals(LedgerChain.head(lines), cp.headHash)
            }
        }
    }

    @Test fun manifestFileHashesAndSidecarMatch() {
        for (g in GoldenProjects.all()) {
            for (f in g.manifest.files) {
                val text = g.files.getValue(f.path)
                assertEquals(f.sha256, Sha256.hex(text), "${g.name}/${f.path}")
                assertEquals(f.size, text.encodeToByteArray().size.toLong())
                if (f.role == "template") assertEquals(f.path, "templates/${f.sha256}.json")
            }
            assertEquals(Sha256.hex(g.manifestJson), g.files.getValue("manifest.sha256"))
            assertEquals(g.manifest, j.decodeFromString(ProjectManifest.serializer(), g.manifestJson))
        }
    }

    @Test fun ledgersDecodeBackToTheModelObjects() {
        for (g in GoldenProjects.all()) {
            val ms = g.ledgers.getValue("measurements").map { j.decodeFromString(LedgerEntry.serializer(Measurement.serializer()), it).payload!! }
            assertEquals(g.state.measurements, ms, g.name)
            val assoc = g.ledgers.getValue("associations").map { j.decodeFromString(LedgerEntry.serializer(Association.serializer()), it).payload!! }
            assertEquals(g.state.associations, assoc, g.name)
            val feats = g.ledgers.getValue("features").map { j.decodeFromString(LedgerEntry.serializer(Feature.serializer()), it).payload!! }
            assertEquals(g.state.features, feats, g.name)
            val frames = g.files.entries.single { it.key.startsWith("raw/") }.value.trim().lines()
                .map { j.decodeFromString(RawFrame.serializer(), it) }
            assertEquals(g.state.rawFrames, frames, g.name)
            for (path in g.files.keys.filter { it.startsWith("snapshots/model/") }) {
                val ir = j.decodeFromString(ModelIR.serializer(), g.files.getValue(path))
                assertEquals(g.state.modelIRs.single(), ir)
            }
        }
    }

    @Test fun generationIsDeterministic() {
        assertEquals(GoldenProjects.fourHolePlate().files, GoldenProjects.fourHolePlate().files)
        assertEquals(GoldenProjects.cylinder().manifestJson, GoldenProjects.cylinder().manifestJson)
    }

    @Test fun plateExercisesRejectedReadingReassignmentAndPlaceholders() {
        val g = GoldenProjects.fourHolePlate().state
        assertTrue(g.measurements.any { it.confirmation == Confirmation.REJECTED })
        assertEquals(1, g.associations.count { it.supersedes != null })
        assertTrue(g.measurements.all { it.uncertainty.isPlaceholder })
        assertTrue(g.modelIRs.single().status != ModelStatus.VERIFIED)
        assertEquals(AccuracyClass.ROUGH, g.modelIRs.single().accuracyClass)
    }

    @Test fun blockHasGroupedRepeatsAndOneLowTrustHidReading() {
        val g = GoldenProjects.block().state
        assertEquals(3, g.readingGroups.first { it.id == "g-L" }.members.size)
        val hid = g.measurements.single { it.captureMethod == CaptureMethod.HID_WEDGE }
        assertEquals(Confirmation.PROPOSED, hid.confirmation)
        assertEquals(TimingQuality.COARSE, hid.timing.quality)
        assertTrue(!g.isEstimatorEvidence(hid))
    }

    @Test fun cylinderVerifiedOnlyBecauseACheckReplacesThePlaceholder() {
        val s = GoldenProjects.cylinder().state
        assertEquals(ModelStatus.VERIFIED, s.modelIRs.single().status)
        assertTrue(s.calibrations.single() is CalibrationRecord.InstrumentCheck)
        // Swap the budget back to PLACEHOLDER and I-6 must object.
        val regressed = s.copy(measurements = s.measurements.map { it.copy(uncertainty = Fx.placeholderUncertainty()) })
        assertTrue(ProjectValidator.validate(regressed).any { it.invariant == Invariant.I6_NO_SILENT_ACCURACY })
    }

    @Test fun builderHelpers() {
        assertEquals("c05b9503", Fx.sylvacBytesHex(Decimal.parse("60.12")))
        assertEquals("a0063a01", Fx.sylvacBytesHex(Decimal.parse("20.58")))
        assertTrue(Fx.stamp(10).nanosSince(Fx.stamp(0)) == 10_000_000L)
        assertTrue(Fx.placeholderUncertainty().isPlaceholder)
        assertTrue(!Fx.checkedUncertainty(CalibrationId("c")).isPlaceholder)
    }
}
