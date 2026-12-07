package io.github.bearyjd.metrologie

import android.app.Application
import android.content.pm.ApplicationInfo
import android.os.Build
import android.provider.Settings
import androidx.lifecycle.AndroidViewModel
import io.github.bearyjd.metrologie.core.model.ToolInfo
import io.github.bearyjd.metrologie.drivers.android.ElapsedRealtimeClock
import io.github.bearyjd.metrologie.project.ZipArchiveCodec
import io.github.bearyjd.metrologie.session.CommandResult
import io.github.bearyjd.metrologie.session.InstrumentFactory
import io.github.bearyjd.metrologie.session.ProjectSession
import io.github.bearyjd.metrologie.session.SessionConfig
import io.github.bearyjd.metrologie.session.SessionViewState
import io.github.bearyjd.metrologie.session.SimulatedInstrumentFactory
import io.github.bearyjd.metrologie.session.UserEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import okio.FileSystem
import okio.Path.Companion.toOkioPath

/**
 * Owns the one [ProjectSession] for the process's UI lifetime (survives configuration changes). Android pieces are
 * wired here: Okio system file system rooted at `filesDir/projects`, the boot-time clock, the archive codec.
 *
 * Instrument factories: the simulator exists in debuggable builds only (the demo mode). Real BLE GATT and HID
 * factories are NOT wired yet: `:drivers:android` has transports (`BleGattTransport`, `HidKeyTransport`, `BleScanner`)
 * but no `InstrumentFactory`. TODO(integration): add a factory in `:app` that turns scanned adverts into
 * `InstrumentOffer`s and builds `DecodingInstrument`s. Until then the app works with typed readings and the demo.
 */
class SessionViewModel(app: Application) : AndroidViewModel(app) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val debuggable: Boolean = (app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0

    private val bootId = Settings.Global.getInt(app.contentResolver, Settings.Global.BOOT_COUNT, 0).toString()
    private val clock = ElapsedRealtimeClock(bootId)

    /** Present only in debuggable builds. */
    val demo: DemoRig? = if (debuggable) DemoRig(clock, scope) else null

    val session: ProjectSession = run {
        val root = app.filesDir.resolve("projects").also { it.mkdirs() }.toOkioPath()
        val factories = ArrayList<InstrumentFactory>()
        demo?.let { factories += it.factory }
        val version = runCatching { app.packageManager.getPackageInfo(app.packageName, 0).versionName }.getOrNull()
        ProjectSession.create(
            SessionConfig(
                fs = FileSystem.SYSTEM,
                projectsRoot = root,
                tool = ToolInfo("metrologie", version, "foss", Build.MODEL),
                clock = clock,
                scope = scope,
                instrumentFactories = factories,
                archiveCodec = ZipArchiveCodec,
            ),
        )
    }

    val state: StateFlow<SessionViewState> get() = session.state

    suspend fun send(event: UserEvent): CommandResult = session.send(event)

    override fun onCleared() {
        // Flush raw frames and close the project, then release the scope.
        scope.launch { session.shutdown() }.invokeOnCompletion { scope.cancel() }
    }
}
