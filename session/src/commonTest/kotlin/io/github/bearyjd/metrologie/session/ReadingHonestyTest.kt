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
