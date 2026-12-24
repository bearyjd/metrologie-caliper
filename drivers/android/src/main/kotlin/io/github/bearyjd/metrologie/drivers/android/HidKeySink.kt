package io.github.bearyjd.metrologie.drivers.android

import android.content.Context
import android.hardware.input.InputManager
import android.os.Handler
import android.os.Looper
import android.view.InputDevice
import android.view.KeyEvent
import io.github.bearyjd.metrologie.drivers.api.HidDeviceInfo
import io.github.bearyjd.metrologie.drivers.api.StampClock
import io.github.bearyjd.metrologie.drivers.decoders.KeyInput
import io.github.bearyjd.metrologie.drivers.decoders.KeyKind
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map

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
    /** `InputDevice.getDescriptor`. */
    val descriptor: String? = null,
)

/** [d] as plain data, or null when it is not a keyboard-type source. */
internal fun hidSourceOf(d: InputDevice): HidSourceInfo? =
    if ((d.sources and InputDevice.SOURCE_KEYBOARD) != InputDevice.SOURCE_KEYBOARD) null
    else HidSourceInfo(d.id, d.name, d.vendorId, d.productId, d.isVirtual, d.keyboardType == InputDevice.KEYBOARD_TYPE_ALPHABETIC, d.descriptor)

/** The keyboards Android lists now. */
interface HidKeyboards {
    fun present(): List<HidSourceInfo>

    /** [onRemoved] is called with the device id of every input device that goes away, until the returned function is called. */
    fun watch(onRemoved: (deviceId: Int) -> Unit): () -> Unit
}

/** [HidKeyboards] of the phone. UNVERIFIED on a device. */
class AndroidHidKeyboards(context: Context) : HidKeyboards {
    private val input = context.getSystemService(InputManager::class.java)

    override fun present(): List<HidSourceInfo> = input.inputDeviceIds.toList().mapNotNull { id -> input.getInputDevice(id)?.let(::hidSourceOf) }

    override fun watch(onRemoved: (deviceId: Int) -> Unit): () -> Unit {
        val listener = object : InputManager.InputDeviceListener {
            override fun onInputDeviceAdded(deviceId: Int) {}
            override fun onInputDeviceChanged(deviceId: Int) {}
            override fun onInputDeviceRemoved(deviceId: Int) = onRemoved(deviceId)
        }
        input.registerInputDeviceListener(listener, Handler(Looper.getMainLooper()))
        return { input.unregisterInputDeviceListener(listener) }
    }
}

/**
 * Which key sources can be the caliper at all. The on-screen keyboard (virtual, device id -1) and the phone's own key
 * sources (volume/power/"gpio-keys"-style devices) never are. The name and id heuristics for internal sources are a
 * HYPOTHESIS; seen on one Pixel 8 Pro (2026-12-23): "gpio_keys" with ids 1/1 and "goodix_fingerprint". Ignored events are logged with their reason (RawInputLog) so a wrong exclusion is visible on Thursday.
 */
object HidEligibility {
    private val internalNames = listOf("gpio-keys", "qpnp", "uinput", "virtual", "fingerprint", "pwrkey", "volume")

    /** Null when [s] may be the instrument, else the reason it is not. */
    fun ineligibleReason(s: HidSourceInfo): String? = when {
        s.virtual -> "virtual device (on-screen keyboard)"
        s.deviceId < 0 -> "no physical device"
        internalNames.any { s.name?.replace('_', '-')?.contains(it, ignoreCase = true) == true } -> "internal key source"
        s.vendorId == 0 && s.productId == 0 && !s.alphabetic -> "internal key source (no vendor/product id, not a keyboard type)"
        else -> null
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
 * [onKeyEvent] from `Activity.dispatchKeyEvent` (or Compose `onPreviewKeyEvent`). Only the keys of a keyboard the user connected
 * as the caliper ([select]) are converted to [KeyInput], published on [keysOf] and consumed (return true); everything else, including
 * any other external keyboard, is left alone (return false) and published nowhere.
 *
 * One exception: a keyboard that was the caliper earlier in this run of the app and is not now (it switched itself off and came back,
 * or was disconnected) has its keys dropped: consumed, published nowhere. Left alone they would reach the focused text field, and a
 * number and Enter in **Type a reading** become a typed reading. Here a name or a descriptor in common is enough: dropping the keys of
 * a look-alike loses a key press, letting them through can store a wrong reading.
 *
 * A keyboard is selected by its Android device id together with its descriptor. The id is what Android gives one device from the moment
 * it appears until it goes away; a keyboard that comes back has another one and has to be connected again. The descriptor alone would
 * survive that, but Android documents that indistinguishable keyboards may share one, so it is not taken as proof (docs/PRIVACY.md).
 *
 * The time of a key is `elapsedRealtimeNanos` at dispatch via [clock], not `KeyEvent.eventTime` (uptime based; mixing
 * clocks would break alignment, ARCHITECTURE section 7.2). This adds the dispatch latency, a few ms (UNVERIFIED).
 *
 * UNVERIFIED on hardware: the adapter [onKeyEvent] and everything about real keyboards (does F24 arrive with scan
 * code 194 or as KEYCODE_UNKNOWN? are unmapped keys delivered at all? any keyboard-layout prompt?). Settle with the
 * inspector's HID mode on the target phone. [handle] is the pure core and is unit tested.
 */
class HidKeySink(private val clock: StampClock, private val log: RawInputLog? = null) {
    companion object {
        const val DROPPED = "it was the caliper and is not connected in the app now; connect it again"
    }

    private val selected = java.util.concurrent.ConcurrentHashMap<Int, HidSourceInfo>()
    private val everSelected = java.util.concurrent.CopyOnWriteArraySet<HidSourceInfo>()
    private val bus = MutableSharedFlow<Pair<Int, KeyInput>>(extraBufferCapacity = 1024)

    /** From now on the keys of [keyboard], and of no other device, belong to an open keyboard instrument. */
    fun select(keyboard: HidSourceInfo) { everSelected += keyboard; selected[keyboard.deviceId] = keyboard }
    fun deselect(deviceId: Int) { selected.remove(deviceId) }

    /** The keys of the selected keyboard [deviceId]. */
    fun keysOf(deviceId: Int): Flow<KeyInput> = bus.filter { it.first == deviceId }.map { it.second }

    private fun wasCaliper(s: HidSourceInfo) = everSelected.any {
        it.deviceId == s.deviceId || (it.descriptor != null && it.descriptor == s.descriptor) ||
            (!it.name.isNullOrBlank() && it.name.equals(s.name, ignoreCase = true))
    }

    /** A key whose device Android no longer lists: dropped when that device was the caliper, for its last keys can arrive after it went away. */
    fun handleGone(deviceId: Int): Boolean = everSelected.any { it.deviceId == deviceId }

    /** Android adapter. Returns true when the event is consumed: it was the caliper's, or it is dropped. */
    fun onKeyEvent(event: KeyEvent): Boolean {
        val device = event.device ?: return handleGone(event.deviceId)
        val src = hidSourceOf(device) ?: return false
        return handle(src, event.action == KeyEvent.ACTION_DOWN, event.keyCode, event.scanCode, event.unicodeChar, event.repeatCount)
    }

    /** Pure core. Key repeats are dropped (a held key must not duplicate digits). */
    fun handle(source: HidSourceInfo, down: Boolean, keyCode: Int, scanCode: Int, unicodeChar: Int, repeatCount: Int = 0): Boolean {
        val (kind, ch) = KeyClassifier.classify(keyCode, scanCode, unicodeChar)
        val key = KeyInput(kind, ch, clock.now().bootNanos, keyCode, scanCode, source.name, down)
        val reason = HidEligibility.ineligibleReason(source)
        val matched = reason == null && selected[source.deviceId]?.let { it.descriptor == source.descriptor } == true
        val dropped = reason == null && !matched && wasCaliper(source)
        log?.hidKey(HidDeviceInfo(source.name, source.vendorId, source.productId, source.descriptor), key, matched, reason ?: if (dropped) DROPPED else null)
        if (!matched) return dropped
        if (!down || repeatCount == 0) bus.tryEmit(source.deviceId to key)
        return true
    }
}
