package io.github.bearyjd.metrologie.session

import io.github.bearyjd.metrologie.core.model.Confirmation
import io.github.bearyjd.metrologie.core.model.Measurement
import io.github.bearyjd.metrologie.core.model.ModelJson
import io.github.bearyjd.metrologie.drivers.api.FakeConfig
import io.github.bearyjd.metrologie.drivers.api.FakeInstrument
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject

/** What a reading says about itself reaches the screen and the bundle without being rounded off or hidden (DATA_MODEL I-2). */
class ReadingHonestyTest {
    private fun bundleText(rig: Rig, pid: String, name: String): String {
        val path = rig.fs.listRecursively(rig.root / pid / "exports").toList().single { it.name == name }
        return rig.fs.read(path) { readByteArray() }.decodeToString()
    }

    @Test fun theLiveNumberIsLabelledWithTheUnitItIsIn() = runTest {
        val clock = io.github.bearyjd.metrologie.drivers.api.ManualStampClock()
        val fake = FakeInstrument(SIM, clock = clock, config = FakeConfig(session = "in-1", displayUnit = "in"))
        val rig = Rig(this, fake = fake, clock = clock)
        rig.sim.add(fake)
        rig.createPlate()
        rig.connect()
        fake.setTrueValueMm(101.6)
        fake.sample()
        rig.run()
        val live = rig.state.instruments.single { it.id == SIM }.live!!
        assertEquals("101.60", live.text)
        assertEquals("mm", live.unit)
    }

    @Test fun anAngleLiveValueIsNotLabelledMillimetres() = runTest {
        val clock = io.github.bearyjd.metrologie.drivers.api.ManualStampClock()
        val id = io.github.bearyjd.metrologie.core.model.InstrumentId("angle-1")
        val fake = FakeInstrument(id, clock = clock, config = FakeConfig(session = "ang-1"))
        val rig = Rig(this, extraFactories = listOf(AngleFactory(fake)), clock = clock)
        rig.createPlate()
        rig.ok(UserEvent.ConnectInstrument(id))
        fake.setTrueValueMm(90.0)
        fake.sample()
        rig.run()
        assertEquals("deg", rig.state.instruments.single { it.id == id }.live!!.unit)
    }

    private suspend fun storedAfterShutdown(rig: Rig, pid: String) = run { rig.session.shutdown(); rig.reopen(pid).fold().state.measurements }

    @Test fun aTapOnALiveValueKeepsTheDecoderAssumptions() = runTest {
        val rig = Rig(this)
        val pid = rig.createPlate()
        rig.connect()
        rig.ok(UserEvent.DeclareJawMode(SIM, rig.guidance.active!!.jaw))
        rig.caliper.setTrueValueMm(rig.truthFor(rig.guidance.active!!.techniqueId))
        rig.caliper.sample()
        rig.run()
        rig.ok(UserEvent.CaptureLive(SIM))
        rig.ok(UserEvent.ConfirmCapture(rig.pending.single().id))
        val m = storedAfterShutdown(rig, pid).single { it.confirmation == Confirmation.CONFIRMED_BY_USER }
        assertEquals(listOf("simulated", "user tap on a live value"), m.assumptions)
    }

    @Test fun aTypedCorrectionReplacesTheAssumptionsOfTheReadingItReplaces() = runTest {
        val rig = Rig(this)
        val pid = rig.createPlate()
        rig.connect()
        val item = rig.guidance.active!!
        rig.ok(UserEvent.DeclareJawMode(SIM, item.jaw))
        rig.press(rig.truthFor(item.techniqueId))
        rig.ok(UserEvent.CorrectCapture(rig.pending.single().id, rig.truthFor(item.techniqueId).toString()))
        val typed = storedAfterShutdown(rig, pid).filter { it.captureMethod == io.github.bearyjd.metrologie.core.model.CaptureMethod.MANUAL_ENTRY }.maxBy { it.revision }
        assertTrue("simulated" !in typed.assumptions, "the typed value is not simulated: ${typed.assumptions}")
        assertTrue(typed.assumptions.any { it.startsWith("unit assumed") }, "the assumed unit of unitless typing is kept: ${typed.assumptions}")
        assertTrue("corrected by typing" in typed.assumptions)
    }

    @Test fun aTypedReadingKeepsTheAssumedUnit() = runTest {
        val rig = Rig(this)
        val pid = rig.createPlate()
        rig.connect()
        rig.ok(UserEvent.EnterManualReading(rig.truthFor(rig.guidance.active!!.techniqueId).toString()))
        val typed = storedAfterShutdown(rig, pid).single { it.captureMethod == io.github.bearyjd.metrologie.core.model.CaptureMethod.MANUAL_ENTRY }
        assertTrue(typed.assumptions.any { it.startsWith("unit assumed") }, "${typed.assumptions}")
    }

    @Test fun decoderAssumptionsAreStoredAndExported() = runTest {
        val rig = Rig(this)
        val pid = rig.createPlate()
        rig.connect()
        while (rig.guidance.active != null) rig.measureAndConfirm()
        rig.ok(UserEvent.Export())
        rig.session.shutdown()
        val stored = rig.reopen(pid).fold().state.measurements
        assertTrue(stored.isNotEmpty() && stored.all { it.assumptions == listOf("simulated") })
        assertTrue(Regex("\"assumptions\":\\s*\\[\\s*\"simulated\"\\s*\\]").containsMatchIn(bundleText(rig, pid, "readings.json")))
        val csv = bundleText(rig, pid, "readings.csv").lines().filterNot { it.startsWith("#") }
        assertTrue("assumptions" in csv.first().split(","))
        assertTrue(csv.drop(1).filter { it.isNotBlank() }.all { it.contains("simulated") })
    }

    @Test fun aProjectWrittenBeforeAssumptionsWereKeptStillLoads() {
        val withDefault = Measurement.serializer().descriptor.let { d -> (0 until d.elementsCount).first { d.getElementName(it) == "assumptions" }.let { d.isElementOptional(it) } }
        assertTrue(withDefault, "assumptions must be optional so older ledgers decode")
    }

    @Test fun theBundleHoldsEveryReadingIncludingTheRetakenOne() = runTest {
        val rig = Rig(this)
        val pid = rig.createPlate()
        rig.connect()
        val item = rig.guidance.active!!
        rig.ok(UserEvent.DeclareJawMode(SIM, item.jaw))
        rig.press(rig.truthFor(item.techniqueId) + 0.6)
        val bad = rig.pending.single()
        rig.ok(UserEvent.ConfirmCapture(bad.id))
        rig.ok(UserEvent.RetakeCapture(bad.id))
        while (rig.guidance.active != null) rig.measureAndConfirm()
        rig.ok(UserEvent.Export())
        rig.session.shutdown()

        val all = rig.reopen(pid).fold().state.measurements
        assertTrue(all.any { it.confirmation == Confirmation.REJECTED })
        val csv = bundleText(rig, pid, "readings.csv").lines().filterNot { it.startsWith("#") || it.isBlank() }.drop(1)
        assertEquals(all.size, csv.size)
        assertTrue(csv.any { ",REJECTED," in it })
        val json = ModelJson.json.parseToJsonElement(bundleText(rig, pid, "readings.json")) as JsonObject
        assertEquals(all.size.toString(), ((json["export"] as JsonObject)["count"]).toString())
    }
}
