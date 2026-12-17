package io.github.bearyjd.metrologie

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import io.github.bearyjd.metrologie.drivers.android.BlePermissionState
import io.github.bearyjd.metrologie.drivers.android.BlePermissions

private const val PREFS = "ble_permission"
private const val ASKED = "asked"

private fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is android.content.ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * Non-blocking Bluetooth permission prompt (BLUETOOTH_SCAN, BLUETOOTH_CONNECT; no location). Hidden once granted.
 * It never blocks the app: typed readings, the HID-wedge caliper and the demo need no Bluetooth permission.
 * The decision logic is `BlePermissions.state` (unit tested in `:drivers:android`); the dialogs are UNVERIFIED on
 * device.
 */
@Composable
fun BluetoothPermissionBanner(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }
    var granted by remember { mutableStateOf(BlePermissions.grantedNow(context)) }
    var asked by remember { mutableStateOf(prefs.getBoolean(ASKED, false)) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
        granted = granted + BlePermissions.grantedFrom(results)
        asked = true
        prefs.edit().putBoolean(ASKED, true).apply()
    }
    // Returning from the system settings page changes the grant without a result callback.
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) granted = BlePermissions.grantedNow(context) }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    val activity = context.findActivity()
    val state = BlePermissions.state(granted, asked) { p -> activity?.shouldShowRequestPermissionRationale(p) ?: false }
    if (state is BlePermissionState.Granted) return
    Surface(modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.secondaryContainer) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.bt_permission_title), style = MaterialTheme.typography.labelLarge)
            when (state) {
                is BlePermissionState.PermanentlyDenied -> {
                    Text(stringResource(R.string.bt_permission_settings_body), style = MaterialTheme.typography.bodySmall)
                    Button({
                        context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
                    }, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.bt_permission_settings)) }
                }
                is BlePermissionState.NeedsRequest -> {
                    Text(stringResource(R.string.bt_permission_body), style = MaterialTheme.typography.bodySmall)
                    Button({ launcher.launch(state.permissions.toTypedArray()) }, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.bt_permission_grant)) }
                }
                BlePermissionState.Granted -> Unit
            }
        }
    }
}

/** LF-3: the top-level banner is for the caliper screen only (Instruments, opened from the Settings caliper row). */
internal fun showsBluetoothBanner(dest: Dest): Boolean = dest == Dest.INSTRUMENTS
