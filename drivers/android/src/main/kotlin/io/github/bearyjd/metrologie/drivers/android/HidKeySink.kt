package io.github.bearyjd.metrologie.drivers.android

import android.view.InputDevice
import android.view.KeyEvent
import io.github.bearyjd.metrologie.core.model.InstrumentId
import io.github.bearyjd.metrologie.drivers.api.HidDeviceInfo
import io.github.bearyjd.metrologie.drivers.api.StampClock
import io.github.bearyjd.metrologie.drivers.api.TraceRecorder
import io.github.bearyjd.metrologie.drivers.decoders.KeyInput
import io.github.bearyjd.metrologie.drivers.decoders.KeyKind
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Which keyboards count as the instrument. A user's own keyboard must be ignored (BLUETOOTH_PROTOCOLS section 4).
 * Matching is by device name substring and/or vendor/product id; all given criteria must match. An empty filter
 * matches nothing: choosing the device is an explicit setup step (the inspector lists candidates).
 */
data class HidDeviceFilter(
    val nameContains: String? = null,
    val vendorId: Int? = null,
    val productId: Int? = null,
) {
    fun isEmpty() = nameContains == null && vendorId == null && productId == null

    fun matches(d: HidDeviceInfo?): Boolean {
        if (d == null || isEmpty()) return false
        if (nameContains != null && d.name?.contains(nameContains, ignoreCase = true) != true) return false
        if (vendorId != null && d.vendorId != vendorId) return false
        if (productId != null && d.productId != productId) return false
        return true
    }
}

/** What the Android adapter knows about a key's source device, as plain data (JVM-testable). */
data class HidSourceInfo(
    val deviceId: Int,
    val name: String?,
    val vendorId: Int,
    val productId: Int,
    /** `InputDevice.isVirtual`: the on-screen keyboard and other software sources. */
    val virtual: Boolean,
    /** `keyboardType == KEYBOARD_TYPE_ALPHABETIC`. */
    val alphabetic: Boolean,
)

/**
 * Which key sources can be the caliper at all. The on-screen keyboard (virtual, device id -1) and the phone's own key
 * sources (volume/power/"gpio-keys"-style devices) never are. The name and id heuristics for internal sources are a
 * HYPOTHESIS: ignored events are logged with their reason (RawInputLog) so a wrong exclusion is visible on Thursday.
 */
object HidEligibility {
    private val internalNames = listOf("gpio-keys", "qpnp", "uinput", "virtual", "fingerprint", "pwrkey", "volume")

    /** Null when [s] may be the instrument, else the reason it is not. */
    fun ineligibleReason(s: HidSourceInfo): String? = when {
        s.virtual -> "virtual device (on-screen keyboard)"
        s.deviceId < 0 -> "no physical device"
        internalNames.any { s.name?.contains(it, ignoreCase = true) == true } -> "internal key source"
        s.vendorId == 0 && s.productId == 0 && !s.alphabetic -> "internal key source (no vendor/product id, not a keyboard type)"
        else -> null
    }
}

/** A keyboard that can be chosen for a trace. */
data class KeyboardDevice(val source: InstrumentId, val name: String)

private const val KEYBOARD_SOURCE = "keyboard:"

/**
 * Trace source of one connected input device. Bound to the runtime device id, not the descriptor, which Android lets
 * two keyboards share. The id changes on reconnect, so the keyboard has to be chosen again.
 */
fun keyboardTraceSource(deviceId: Int): InstrumentId = InstrumentId(KEYBOARD_SOURCE + deviceId)

/**
 * The connected keyboards that pass [HidEligibility]. UNVERIFIED-ON-HARDWARE: which of the several input devices a
 * caliper registers (keyboard, consumer control, mouse) show up here.
 */
object HidKeyboards {
    fun connected(): List<KeyboardDevice> = InputDevice.getDeviceIds().toList()
        .mapNotNull { InputDevice.getDevice(it) }
        .filter { it.isKeyboard() && HidEligibility.ineligibleReason(it.sourceInfo()) == null }
        .map { KeyboardDevice(keyboardTraceSource(it.id), it.name) }
}

private fun InputDevice.isKeyboard(): Boolean = (sources and InputDevice.SOURCE_KEYBOARD) == InputDevice.SOURCE_KEYBOARD

private fun InputDevice.sourceInfo() =
    HidSourceInfo(id, name, vendorId, productId, isVirtual, keyboardType == InputDevice.KEYBOARD_TYPE_ALPHABETIC)

/** Pure mapping from Android key data to the platform-neutral [KeyInput]; no framework calls, JVM-testable. */
object KeyClassifier {
    /** Linux `KEY_F24` scan code. Android's `KeyEvent` has no F13-F24 constants, so the F24 prefix some iGaging units type is identified by scan code (HYPOTHESIS, BLUETOOTH_PROTOCOLS section 4). */
    const val SCAN_F24 = 194

    private val modifiers = setOf(
        KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_SHIFT_RIGHT, KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_CTRL_RIGHT,
        KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.KEYCODE_ALT_RIGHT, KeyEvent.KEYCODE_META_LEFT, KeyEvent.KEYCODE_META_RIGHT,
        KeyEvent.KEYCODE_CAPS_LOCK, KeyEvent.KEYCODE_NUM_LOCK, KeyEvent.KEYCODE_SCROLL_LOCK, KeyEvent.KEYCODE_FUNCTION,
        KeyEvent.KEYCODE_SYM,
    )

    /**
     * [unicodeChar] is `KeyEvent.getUnicodeChar()` (0 when the key has no character; bit 31 flags a combining accent,
     * which is ignored here). The layout is whatever Android applied to the keyboard: with a non-US layout digits
     * may arrive as symbols, which the decoder reports as a diagnostic instead of guessing.
     */
    fun classify(keyCode: Int, scanCode: Int, unicodeChar: Int): Pair<KeyKind, Char?> = when {
        scanCode == SCAN_F24 -> KeyKind.F24 to null
        keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER -> KeyKind.ENTER to null
        keyCode == KeyEvent.KEYCODE_TAB -> KeyKind.TAB to null
        keyCode in modifiers -> KeyKind.MODIFIER to null
        unicodeChar > 0 && unicodeChar and Int.MIN_VALUE == 0 && unicodeChar in 32..0xFFFF && unicodeChar != 127 -> KeyKind.CHAR to unicodeChar.toChar()
        else -> KeyKind.OTHER to null
    }
}

/**
 * Foreground-activity key sink (ADR-0007 F1, option 1: no text field, no soft keyboard, no IME). Call
 * [onKeyEvent] from `Activity.dispatchKeyEvent` (or Compose `onPreviewKeyEvent`); events from devices that match
 * [filter] are converted to [KeyInput], published on [keys] and consumed (return true); everything else, including
 * the user's own keyboard, is left alone (return false).
 *
 * The time of a key is `elapsedRealtimeNanos` at dispatch via [clock], not `KeyEvent.eventTime` (uptime based; mixing
 * clocks would break alignment, ARCHITECTURE section 7.2). This adds the dispatch latency, a few ms (UNVERIFIED).
 *
 * UNVERIFIED on hardware: the adapter [onKeyEvent] and everything about real keyboards (does F24 arrive with scan
 * code 194 or as KEYCODE_UNKNOWN? are unmapped keys delivered at all? any keyboard-layout prompt?). Settle with the
 * inspector's HID mode (log of [seen]) on the target phone. [handle] is the pure core and is unit tested.
 */
class HidKeySink(
    private val filter: HidDeviceFilter,
    private val clock: StampClock,
    private val log: RawInputLog? = null,
    private val trace: TraceRecorder? = null,
) {
    /**
     * While true, any eligible external keyboard ([HidEligibility]) counts as the instrument and its keys are consumed;
     * set by the HID instrument while it is open. While false nothing is consumed (the user's keyboard keeps working)
     * and events are only logged.
     */
    @Volatile var captureAnyEligible: Boolean = false

    /**
     * The source chosen for a trace, or null. While [trace] is recording a keyboard source, that device's keys are
     * recorded and consumed, and it alone feeds [keys], so the live decoder and the trace see one stream. While not
     * recording only its Enter is consumed, so that it cannot press the focused button.
     */
    @Volatile var traceSource: InstrumentId? = null

    /** Presses the trace consumed, so that their repeats and release go the same way. Main thread only. */
    private val held = HashSet<Pair<Int, Int>>()

    private val suppressed = MutableStateFlow(0)

    /**
     * Presses of a keyboard that counts as the instrument, kept from the live readings because another keyboard is being
     * recorded for a trace. Counted since [resetSuppressed]; the screen says so, so that readings are not lost silently.
     */
    val suppressedDuringTrace: StateFlow<Int> = suppressed.asStateFlow()

    fun resetSuppressed() { suppressed.value = 0 }

    private val bus = MutableSharedFlow<KeyInput>(extraBufferCapacity = 1024)
    val keys: SharedFlow<KeyInput> = bus.asSharedFlow()

    /** Every key event from any external keyboard, matching or not, for the inspector. */
    private val seenBus = MutableSharedFlow<Pair<HidDeviceInfo?, KeyInput>>(extraBufferCapacity = 1024)
    val seen: SharedFlow<Pair<HidDeviceInfo?, KeyInput>> = seenBus.asSharedFlow()

    /** Android adapter. Returns true when the event was ours and is consumed. */
    fun onKeyEvent(event: KeyEvent): Boolean {
        val dev = event.device
        val info = dev?.let { HidDeviceInfo(it.name, it.vendorId, it.productId, it.descriptor) }
        if (dev == null || !dev.isKeyboard()) return false
        return handle(info, event.action == KeyEvent.ACTION_DOWN, event.keyCode, event.scanCode, event.unicodeChar, event.repeatCount, dev.sourceInfo())
    }

    /** Pure core. Key repeats are dropped (a held key must not duplicate digits). */
    fun handle(
        info: HidDeviceInfo?, down: Boolean, keyCode: Int, scanCode: Int, unicodeChar: Int, repeatCount: Int = 0,
        source: HidSourceInfo? = null,
    ): Boolean {
        val (kind, ch) = KeyClassifier.classify(keyCode, scanCode, unicodeChar)
        val key = KeyInput(kind, ch, clock.now().bootNanos, keyCode, scanCode, info?.name, down)
        val reason = source?.let { HidEligibility.ineligibleReason(it) }
        val matched = reason == null && (filter.matches(info) || (captureAnyEligible && source != null))
        seenBus.tryEmit(info to key)
        log?.hidKey(info, key, matched, reason)
        val keyboardRecording = trace?.state?.value?.recording == true && traceSource?.v?.startsWith(KEYBOARD_SOURCE) == true
        val chosen = reason == null && source != null && keyboardTraceSource(source.deviceId) == traceSource
        val claimed = source != null && claim(source.deviceId to keyCode, down, repeatCount) {
            chosen && (keyboardRecording || kind == KeyKind.ENTER)
        }
        val first = !down || repeatCount == 0
        if (claimed && first) {
            val frame = key.toRawFrame("live", 0, keyboardTraceSource(source!!.deviceId), clock.now().copy(bootNanos = key.timeNanos))
            trace?.record(frame, listOfNotNull(info?.name, info?.descriptor))
        }
        if (!matched) return claimed
        if (first && (!keyboardRecording || chosen)) bus.tryEmit(key)
        else if (first && down) suppressed.update { it + 1 }
        return true
    }

    /** Decided at the first press of a key; repeats and the release follow that decision. */
    private fun claim(press: Pair<Int, Int>, down: Boolean, repeatCount: Int, decide: () -> Boolean): Boolean = when {
        !down -> held.remove(press)
        repeatCount > 0 -> press in held
        decide() -> { held.add(press); true }
        else -> { held.remove(press); false }
    }
}
