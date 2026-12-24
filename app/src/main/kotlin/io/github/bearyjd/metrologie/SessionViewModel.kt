package io.github.bearyjd.metrologie

import android.app.Application
import android.content.pm.ApplicationInfo
import android.os.Build
import android.provider.Settings
import androidx.lifecycle.AndroidViewModel
import io.github.bearyjd.metrologie.core.model.ToolInfo
import io.github.bearyjd.metrologie.drivers.android.AndroidHidKeyboards
import io.github.bearyjd.metrologie.drivers.android.BleInstrumentFactory
import io.github.bearyjd.metrologie.drivers.android.BlePermissions
import io.github.bearyjd.metrologie.drivers.android.BleScanner
import io.github.bearyjd.metrologie.drivers.android.ElapsedRealtimeClock
import io.github.bearyjd.metrologie.drivers.android.HidKeySink
import io.github.bearyjd.metrologie.drivers.android.HidWedgeInstrumentFactory
import io.github.bearyjd.metrologie.drivers.android.RawInputLog
import io.github.bearyjd.metrologie.drivers.decoders.DriverRegistry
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
 * Instrument factories: the real BLE GATT and HID-wedge factories (from `:drivers:android`) are present in every
 * build; the simulator exists in debuggable builds only (the demo mode). All of the real path is UNVERIFIED on
 * hardware. Bluetooth scanning runs only while the app is visible ([setForeground]) and the Nearby devices
 * permission is held; the HID sink gets its key events from `MainActivity.dispatchKeyEvent` ([onKeyEvent]).
 */
class SessionViewModel(app: Application) : AndroidViewModel(app) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val debuggable: Boolean = (app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0

    private val bootId = Settings.Global.getInt(app.contentResolver, Settings.Global.BOOT_COUNT, 0).toString()
    private val clock = ElapsedRealtimeClock(bootId)

    /** Present only in debuggable builds. */
    val demo: DemoRig? = if (debuggable) DemoRig(clock, scope) else null

    /** Diagnostic log shown on the Instruments screen: HID key events, adverts, GATT tables, notify bytes. */
    val rawLog = RawInputLog(clock)
    private val hidSink = HidKeySink(clock, rawLog)
    private val registry = DriverRegistry.default()
    private val bleFactory = BleInstrumentFactory(
        BleScanner(), registry, clock, rawLog, scope,
        canScan = { BlePermissions.missing(BlePermissions.grantedNow(app)).isEmpty() },
        idSalt = installSalt(app.filesDir),
    )
    private val hidFactory = HidWedgeInstrumentFactory(hidSink, AndroidHidKeyboards(app), registry, clock, rawLog)

    /** From `Activity.dispatchKeyEvent` and from every dialog, sheet and menu (`LocalKeyInterceptor`); true when the event is consumed. */
    fun onKeyEvent(event: android.view.KeyEvent): Boolean = hidSink.onKeyEvent(event)

    /** An external keyboard that typed numbers and is neither the caliper nor allowed to type (see [HidKeySink]). */
    val unknownKeyboard get() = hidSink.unknown
    fun dismissUnknownKeyboard() = hidSink.dismissUnknown()
    fun allowTyping(keyboard: io.github.bearyjd.metrologie.drivers.android.HidSourceInfo) = hidSink.allowTyping(keyboard)

    /** Scanning and key capture are foreground-only. */
    fun setForeground(visible: Boolean) = bleFactory.setForeground(visible)

    val filesDir: java.io.File = app.filesDir
    val cacheDir: java.io.File = app.cacheDir

    /** Archive path handed out by the share destination; the share sheet opens when the session reports it written. */
    @Volatile var pendingShareArchive: String? = null

    val session: ProjectSession = run {
        val root = app.filesDir.resolve("projects").also { it.mkdirs() }.toOkioPath()
        val factories = ArrayList<InstrumentFactory>()
        factories += hidFactory
        factories += bleFactory
        demo?.let { factories += it.factory }
        val version = runCatching { app.packageManager.getPackageInfo(app.packageName, 0).versionName }.getOrNull()
        ProjectSession.create(
            SessionConfig(
                fs = FileSystem.SYSTEM,
                projectsRoot = root,
                tool = ToolInfo("metrologie", version, BuildConfig.FLAVOUR, Build.MODEL),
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
        hidFactory.release()
        // Flush raw frames and close the project, then release the scope.
        scope.launch { session.shutdown() }.invokeOnCompletion { scope.cancel() }
    }
}

/**
 * Per-install random salt for hashing BLE addresses into instrument ids, so an id cannot be brute-forced back to a
 * MAC from its OUI. Kept in app-private storage, never exported.
 */
private fun installSalt(dir: java.io.File): String {
    val f = java.io.File(dir, "instrument-id-salt")
    if (f.isFile) f.readText().trim().takeIf { it.length >= 32 }?.let { return it }
    val bytes = ByteArray(24).also { java.security.SecureRandom().nextBytes(it) }
    val salt = bytes.joinToString("") { "%02x".format(it) }
    val tmp = java.io.File(dir, "instrument-id-salt.tmp")
    tmp.writeText(salt)
    if (!tmp.renameTo(f)) { f.writeText(salt); tmp.delete() }
    return salt
}
