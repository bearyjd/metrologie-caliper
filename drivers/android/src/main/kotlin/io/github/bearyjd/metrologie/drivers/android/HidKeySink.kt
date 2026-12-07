package io.github.bearyjd.metrologie.drivers.android

import android.view.InputDevice
import android.view.KeyEvent
import io.github.bearyjd.metrologie.drivers.api.HidDeviceInfo
import io.github.bearyjd.metrologie.drivers.api.StampClock
import io.github.bearyjd.metrologie.drivers.decoders.KeyInput
import io.github.bearyjd.metrologie.drivers.decoders.KeyKind
import kotlinx.coroutines.flow.MutableSharedFlow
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
class HidKeySink(private val filter: HidDeviceFilter, private val clock: StampClock) {
    private val bus = MutableSharedFlow<KeyInput>(extraBufferCapacity = 1024)
    val keys: SharedFlow<KeyInput> = bus.asSharedFlow()

    /** Every key event from any external keyboard, matching or not, for the inspector. */
    private val seenBus = MutableSharedFlow<Pair<HidDeviceInfo?, KeyInput>>(extraBufferCapacity = 1024)
    val seen: SharedFlow<Pair<HidDeviceInfo?, KeyInput>> = seenBus.asSharedFlow()

    /** Android adapter. Returns true when the event was ours and is consumed. */
    fun onKeyEvent(event: KeyEvent): Boolean {
        val dev = event.device
        val info = dev?.let { HidDeviceInfo(it.name, it.vendorId, it.productId, it.descriptor) }
        val isKeyboard = dev != null && (dev.sources and InputDevice.SOURCE_KEYBOARD) == InputDevice.SOURCE_KEYBOARD
        if (!isKeyboard) return false
        return handle(info, event.action == KeyEvent.ACTION_DOWN, event.keyCode, event.scanCode, event.unicodeChar, event.repeatCount)
    }

    /** Pure core. Key repeats are dropped (a held key must not duplicate digits). */
    fun handle(info: HidDeviceInfo?, down: Boolean, keyCode: Int, scanCode: Int, unicodeChar: Int, repeatCount: Int = 0): Boolean {
        val (kind, ch) = KeyClassifier.classify(keyCode, scanCode, unicodeChar)
        val key = KeyInput(kind, ch, clock.now().bootNanos, keyCode, scanCode, info?.name, down)
        seenBus.tryEmit(info to key)
        if (!filter.matches(info)) return false
        if (down && repeatCount == 0) bus.tryEmit(key)
        else if (!down) bus.tryEmit(key)
        return true
    }
}
