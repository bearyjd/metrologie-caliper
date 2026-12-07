package io.github.bearyjd.metrologie.drivers.android

import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import io.github.bearyjd.metrologie.core.model.ClockStamp
import io.github.bearyjd.metrologie.drivers.api.StampClock

/** Runtime permission state for Bluetooth (the "Nearby devices" group on API 31+). */
sealed interface BlePermissionState {
    data object Granted : BlePermissionState

    /** Ask with the system dialog; [permissions] is the list to pass to the request contract. */
    data class NeedsRequest(val permissions: List<String>) : BlePermissionState

    /** The user denied and chose not to be asked again: send them to app settings. */
    data class PermanentlyDenied(val permissions: List<String>) : BlePermissionState
}

/**
 * `BLUETOOTH_SCAN` and `BLUETOOTH_CONNECT` (min SDK 31, so no legacy or location permissions; BLUETOOTH_PROTOCOLS
 * section 5.1). HID wedge needs neither once the keyboard is paired in system settings; GATT needs both.
 */
object BlePermissions {
    const val SCAN = "android.permission.BLUETOOTH_SCAN"
    const val CONNECT = "android.permission.BLUETOOTH_CONNECT"

    val REQUIRED: List<String> = listOf(SCAN, CONNECT)

    fun missing(granted: Set<String>): List<String> = REQUIRED.filterNot { it in granted }

    /**
     * Pure decision. [shouldShowRationale] is `Activity.shouldShowRequestPermissionRationale`; [askedBefore] is
     * whether the app has requested these permissions already (the framework cannot tell "never asked" from
     * "permanently denied" without it).
     */
    fun state(granted: Set<String>, askedBefore: Boolean, shouldShowRationale: (String) -> Boolean): BlePermissionState {
        val m = missing(granted)
        return when {
            m.isEmpty() -> BlePermissionState.Granted
            askedBefore && m.none(shouldShowRationale) -> BlePermissionState.PermanentlyDenied(m)
            else -> BlePermissionState.NeedsRequest(m)
        }
    }

    /** Result map of `ActivityResultContracts.RequestMultiplePermissions` to the granted set. */
    fun grantedFrom(results: Map<String, Boolean>): Set<String> = results.filterValues { it }.keys

    /** UNVERIFIED on device. */
    fun grantedNow(context: Context): Set<String> =
        REQUIRED.filter { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }.toSet()
}

/**
 * Production [StampClock]: `SystemClock.elapsedRealtimeNanos()` (CLOCK_BOOTTIME), the one clock everywhere
 * (ARCHITECTURE section 7.2). [bootId] must change on every reboot (e.g. `Settings.Global.BOOT_COUNT` as text,
 * supplied by the app) so stamps from different boots are never compared (invariant I-9).
 * UNVERIFIED on device; not unit tested (framework call).
 */
class ElapsedRealtimeClock(private val bootId: String) : StampClock {
    override fun now(): ClockStamp = ClockStamp(
        bootId, android.os.SystemClock.elapsedRealtimeNanos(), kotlin.time.Clock.System.now(),
    )
}
