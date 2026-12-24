package io.github.bearyjd.metrologie.drivers.android

import io.github.bearyjd.metrologie.core.model.InstrumentId
import io.github.bearyjd.metrologie.core.model.Magnitude
import io.github.bearyjd.metrologie.core.model.RawFrame
import io.github.bearyjd.metrologie.drivers.api.AcquisitionEvent
import io.github.bearyjd.metrologie.drivers.api.DecodedEvent
import io.github.bearyjd.metrologie.drivers.api.InMemoryRawFrameRecorder
import io.github.bearyjd.metrologie.drivers.api.Instrument
import io.github.bearyjd.metrologie.drivers.api.LinkState
import io.github.bearyjd.metrologie.drivers.api.ManualStampClock
import io.github.bearyjd.metrologie.drivers.api.TransportException
import io.github.bearyjd.metrologie.drivers.api.bytes
import io.github.bearyjd.metrologie.drivers.decoders.DriverRegistry
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Test

/** Whose keys are recorded while a keyboard-type caliper is connected. The keyboards are made up; no Android device list was read. */
@OptIn(ExperimentalCoroutinesApi::class)
class KeyboardCaliperTest {
    private val caliper = HidSourceInfo(7, "GR-CP", 0, 0, virtual = false, alphabetic = true, descriptor = "c")
    private val mine = HidSourceInfo(9, "Logitech K380", 0x46d, 0xb342, virtual = false, alphabetic = true, descriptor = "k")

    private class Keyboards(vararg k: HidSourceInfo) : HidKeyboards {
        val list = k.toMutableList()
        private var removed: (Int) -> Unit = {}
        override fun present() = list.toList()
        override fun watch(onRemoved: (deviceId: Int) -> Unit): () -> Unit { removed = onRemoved; return { removed = {} } }
        fun remove(id: Int) { list.removeAll { it.deviceId == id }; removed(id) }
    }

    private inner class Phone(test: TestScope, vararg k: HidSourceInfo) {
        val clock = ManualStampClock()
        val log = RawInputLog(clock)
        val sink = HidKeySink(clock, log)
        val keyboards = Keyboards(*k)
        val factory = HidWedgeInstrumentFactory(sink, keyboards, DriverRegistry.default(), clock, log)
        val scope = CoroutineScope(UnconfinedTestDispatcher(test.testScheduler))
        val recorder = InMemoryRawFrameRecorder()
        val readings = ArrayList<String>()
        val frames: List<RawFrame> get() = recorder.frames
        val typed get() = frames.filter { it.kind.name == "KEY_DOWN" }.joinToString("") { it.bytes.decodeToString() }

        /** A refused start leaves its timer running, as the session closes the instrument then. */
        suspend fun refused(i: Instrument): String? = assertFailsWith<TransportException> { i.start() }.message.also { i.close() }

        fun make(k: HidSourceInfo): Instrument {
            val id = HidWedgeInstrumentFactory.idFor(k)
            val i = assertNotNull(factory.create(id, recorder, scope))
            scope.launch { i.events.collect { e -> ((e as? AcquisitionEvent.Decoded)?.event as? DecodedEvent.Reading)?.let { readings += (it.value!!.magnitude as Magnitude.Exact).d.toString() } } }
            return i
        }

        fun press(k: HidSourceInfo, c: Char): Boolean {
            clock.advanceMs(20)
            val code = if (c == '\n') 66 else 7
            val ch = if (c == '\n') 0 else c.code
            return sink.handle(k, true, code, 28, ch).also { sink.handle(k, false, code, 28, ch) }
        }
    }

    /** The timer of an instrument left open, also by a failed assertion, would keep virtual time running for ever. */
    private fun phoneTest(body: suspend (phone: (Array<out HidSourceInfo>) -> Phone) -> Unit) = runTest {
        val phones = ArrayList<Phone>()
        try { body { k -> Phone(this, *k).also { phones += it } } } finally { phones.forEach { it.scope.cancel() } }
    }

    @Test fun onlyTheKeysOfTheConnectedKeyboardAreRecordedAndItsReadingsArriveComplete() = phoneTest { phone ->
        val p = phone(arrayOf(mine, caliper))
        assertEquals(listOf("Keyboard-type caliper: Logitech K380", "Keyboard-type caliper: GR-CP"), p.factory.offers().map { it.label })
        p.sink.allowTyping(mine)
        val i = p.make(caliper)
        i.start()
        // A password typed on another keyboard while the caliper sends -14.54 and 25.00.
        val secret = "hunter2 and more".iterator()
        for (c in "-14.54\n25.00\n") {
            assertTrue(p.press(caliper, c))
            if (secret.hasNext()) assertFalse(p.press(mine, secret.next()), "left to the rest of the app")
        }
        i.close()
        assertEquals("-14.5425.00", p.typed)
        assertEquals(2 * "-14.54\n25.00\n".length, p.frames.size, "each key down and up")
        assertEquals(listOf("-14.54", "25.00"), p.readings)
        assertTrue(p.frames.none { "K380" in it.toString() })
        assertTrue(p.press(caliper, '1'), "once disconnected its keys are dropped, not typed into a field")
        assertEquals("-14.5425.00", p.typed)
    }

    @Test fun aKeyboardThatAppearsLaterIsNotRecorded() = phoneTest { phone ->
        val p = phone(arrayOf(caliper))
        val i = p.make(caliper); i.start()
        p.keyboards.list += mine
        assertFalse(p.press(mine, 'x'))
        // Not even one that Android gives the same name, ids and descriptor; its keys are dropped.
        val twin = caliper.copy(deviceId = 12)
        p.keyboards.list += twin
        assertTrue(p.press(twin, 'x'))
        assertTrue(p.press(caliper, '1'))
        assertEquals("1", p.typed)
        i.close()
    }

    @Test fun aKeyboardThatWentAwayHasToBeConnectedAgain() = phoneTest { phone ->
        val p = phone(arrayOf(caliper))
        val first = p.make(caliper); first.start()
        p.press(caliper, '1')
        p.keyboards.remove(caliper.deviceId)
        assertIs<LinkState.Lost>(first.status.value.link)
        val back = caliper.copy(deviceId = 13)
        p.keyboards.list += back
        assertTrue(p.press(back, '2'), "dropped: not typed into a field")
        assertEquals("1", p.typed)
        val second = p.make(back); second.start()
        first.close()   // closing the lost one does not end the new one
        assertTrue(p.press(back, '3'))
        assertEquals("13", p.typed)
        second.close()
    }

    /** A press between the loss and the next Connect must not reach the text field that has the focus, and is not recorded either. */
    @Test fun theKeysOfACaliperThatIsNotConnectedAgainAreDropped() = phoneTest { phone ->
        val p = phone(arrayOf(mine, caliper))
        assertFalse(p.sink.handleGone(caliper.deviceId))
        p.sink.allowTyping(mine)
        val i = p.make(caliper); i.start()
        p.keyboards.remove(caliper.deviceId)
        assertTrue(p.sink.handleGone(caliper.deviceId), "a key that arrives after its keyboard went away")
        assertFalse(p.sink.handleGone(mine.deviceId))
        val same = listOf(caliper.copy(deviceId = 13), caliper.copy(deviceId = 14, name = "gr-cp", descriptor = "new"), caliper.copy(deviceId = 15, name = null))
        fun check() {
            for (k in same) for (c in "25.00\n") assertTrue(p.press(k, c), "$k")
            for (c in "ab\n") assertFalse(p.press(mine, c), "another keyboard still types")
            assertFalse(p.press(HidSourceInfo(-1, "GR-CP", 0, 0, virtual = true, alphabetic = true), '1'), "the on-screen keyboard still types")
            assertFalse(p.press(HidSourceInfo(16, null, 0, 0, virtual = false, alphabetic = true), 'x'), "no name and no descriptor in common")
        }
        check()
        i.close()
        check()
        assertTrue(p.frames.isEmpty() && p.readings.isEmpty())
        val log = p.log.render().joinToString("\n")
        assertTrue(HidKeySink.DROPPED in log)
        assertFalse("char=" in log, "which key it was is not logged")
    }

    @Test fun whatCannotBeToldApartIsNotConnected() = phoneTest { phone ->
        for (twin in listOf(caliper.copy(deviceId = 8, descriptor = "other"), caliper.copy(deviceId = 8, name = "Other"))) {
            val p = phone(arrayOf(caliper, twin))
            assertEquals(HidWedgeInstrumentFactory.ALIKE, p.refused(p.make(caliper)))
            assertTrue(p.press(caliper, '1') && p.press(twin, '1'), "not recorded, and not typed either")
            assertTrue(p.frames.isEmpty())
            p.keyboards.remove(8)
            p.make(caliper).start()
            assertTrue(p.press(caliper, '1'))
        }
        // The media keys of the caliper itself, listed as a device of their own, are no second keyboard.
        val p = phone(arrayOf(caliper.copy(vendorId = 1), caliper.copy(deviceId = 8, vendorId = 1, alphabetic = false)))
        p.make(caliper).start()
        assertTrue(p.press(caliper.copy(vendorId = 1), '1'))
    }

    @Test fun withoutAKeyboardConnectingIsRefusedWithAReason() = phoneTest { phone ->
        val p = phone(arrayOf(HidSourceInfo(-1, "Virtual", 0, 0, virtual = true, alphabetic = true)))
        assertEquals(listOf(HidWedgeInstrumentFactory.ID), p.factory.offers().map { it.id })
        val none = assertNotNull(p.factory.create(HidWedgeInstrumentFactory.ID, p.recorder, p.scope))
        assertEquals(HidWedgeInstrumentFactory.NONE_PRESENT, p.refused(none))
        assertEquals(HidWedgeInstrumentFactory.GONE, p.refused(p.make(caliper)))
        assertNull(p.factory.create(InstrumentId("ble-7"), p.recorder, p.scope))
        assertNull(p.factory.create(InstrumentId("hid-keyboard-x"), p.recorder, p.scope))
    }

    /** Before this, a caliper that was never connected typed its number into **Type a reading** and its Enter stored it. */
    @Test fun anUnknownKeyboardTypesNoNumbersUntilTheUserSaysWhatItIs() = phoneTest { phone ->
        val p = phone(arrayOf(mine, caliper))
        assertNull(p.sink.unknown.value)
        for (c in "-25.00\n") assertTrue(p.press(caliper, c), "'$c'")
        assertEquals(caliper, p.sink.unknown.value)
        assertTrue(p.sink.handleGone(caliper.deviceId), "its last keys, when it switched off meanwhile")
        // The question is answered on the keyboard too: letters, space and the navigation keys work.
        for (c in "ab ") assertFalse(p.press(caliper, c), "'$c'")
        assertTrue(p.press(mine, '1'))
        assertEquals(caliper, p.sink.unknown.value, "one question at a time")
        p.sink.dismissUnknown()
        assertTrue(p.press(mine, '1'), "no answer, still dropped")
        assertEquals(mine, p.sink.unknown.value)
        p.sink.allowTyping(mine)
        assertNull(p.sink.unknown.value)
        for (c in "25.00\n") assertFalse(p.press(mine, c), "'$c'")
        assertFalse(p.press(mine.copy(deviceId = 20), '1'), "allowed also after it went away and came back")
        assertTrue(p.press(caliper, '1'))
        // Connecting answers it as well, and takes back an answer given before.
        p.sink.allowTyping(caliper)
        val i = p.make(caliper); i.start()
        assertNull(p.sink.unknown.value)
        for (c in "25.00\n") assertTrue(p.press(caliper, c))
        assertEquals(listOf("25.00"), p.readings)
        i.close()
        assertTrue(p.press(caliper, '1'))
        assertTrue("char='1'" !in p.log.render().filter { "K380" in it }.joinToString())
    }

    @Test fun theSpaceAfterThePrefixIsDroppedAndNothingBuiltInIsAskedAbout() = phoneTest { phone ->
        val p = phone(arrayOf(caliper))
        assertTrue(p.sink.handle(caliper, true, 0, KeyClassifier.SCAN_F24, 0) && p.sink.handle(caliper, false, 0, KeyClassifier.SCAN_F24, 0))
        assertTrue(p.press(caliper, ' '), "down and up")
        assertFalse(p.press(caliper, ' '))
        p.sink.dismissUnknown()
        assertFalse(p.press(caliper.copy(deviceId = 30, external = false), '1'))
        assertFalse(p.press(HidSourceInfo(-1, "Virtual", 0, 0, virtual = true, alphabetic = true), '1'))
        assertFalse(p.press(HidSourceInfo(2, "gpio_keys", 1, 1, virtual = false, alphabetic = false), '\n'))
        assertNull(p.sink.unknown.value)
    }

    @Test fun aKeyboardConnectedByMistakeCanBeLetGo() = phoneTest { phone ->
        val p = phone(arrayOf(mine))
        val i = p.make(mine); i.start(); i.close()
        assertTrue(p.press(mine, 'x'))
        assertNull(p.sink.unknown.value, "a letter asks nothing")
        assertTrue(p.press(mine, '1'))
        assertEquals(mine, p.sink.unknown.value)
        p.sink.allowTyping(mine)
        for (c in "x1\n") assertFalse(p.press(mine, c), "'$c'")
        assertNull(p.sink.unknown.value)
    }

    /** Shift and 1, with Shift let go first: the key goes down as '!' and up as '1'. */
    @Test fun aKeyGoesUpTheWayItWentDown() = phoneTest { phone ->
        val p = phone(arrayOf(mine))
        assertFalse(p.sink.handle(mine, true, 8, 2, '!'.code)); assertFalse(p.sink.handle(mine, false, 8, 2, '1'.code))
        assertNull(p.sink.unknown.value)
        assertTrue(p.sink.handle(mine, true, 8, 2, '1'.code)); assertTrue(p.sink.handle(mine, false, 8, 2, '!'.code))
    }

    @Test fun allowingALookAlikeKeepsTheConnectedCalipersLastKeysOut() = phoneTest { phone ->
        val p = phone(arrayOf(caliper))
        p.make(caliper).start()
        val twin = caliper.copy(deviceId = 12, descriptor = "other")
        p.keyboards.list += twin
        assertTrue(p.press(twin, '1'))
        p.sink.allowTyping(twin)
        for (c in "a1\n") assertFalse(p.press(twin, c), "the answer holds while the caliper is connected")
        assertNull(p.sink.unknown.value)
        assertTrue(p.press(caliper, '1')); assertEquals("1", p.typed)
        p.keyboards.remove(caliper.deviceId)
        assertTrue(p.sink.handleGone(caliper.deviceId))
    }

    @Test fun aHeldKeyRepeatsTheWayItWentDown() = phoneTest { phone ->
        val p = phone(arrayOf(caliper))
        p.sink.handle(caliper, true, 0, KeyClassifier.SCAN_F24, 0); p.sink.handle(caliper, false, 0, KeyClassifier.SCAN_F24, 0)
        for (n in 0..2) assertTrue(p.sink.handle(caliper, true, 62, 57, ' '.code, repeatCount = n), "$n")
        assertTrue(p.sink.handle(caliper, false, 62, 57, ' '.code))
        for (n in 0..2) assertFalse(p.sink.handle(caliper, true, 62, 57, ' '.code, repeatCount = n), "$n")
        assertTrue(p.sink.handle(caliper, true, 66, 28, 10, repeatCount = 3), "already held when the app came to the front")
    }
}
