package io.github.bearyjd.metrologie

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import io.github.bearyjd.metrologie.session.ExportFileView
import io.github.bearyjd.metrologie.session.CommandResult
import io.github.bearyjd.metrologie.session.UserEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okio.Path
import okio.Path.Companion.toOkioPath
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.bearyjd.metrologie.feature.export.CaseResultScreen
import io.github.bearyjd.metrologie.feature.export.ComparePrintScreen
import io.github.bearyjd.metrologie.feature.export.ExportScreen
import io.github.bearyjd.metrologie.feature.guided.GuidedScreen
import io.github.bearyjd.metrologie.feature.instruments.InstrumentsScreen
import io.github.bearyjd.metrologie.assist.phoneAssistFor
import io.github.bearyjd.metrologie.feature.projects.CaliperPairingSheet
import io.github.bearyjd.metrologie.feature.projects.MeasureHeader
import io.github.bearyjd.metrologie.feature.projects.ProjectsScreen
import io.github.bearyjd.metrologie.feature.projects.WizardDraft
import io.github.bearyjd.metrologie.feature.viewfinder.BoardDetectionHooks
import io.github.bearyjd.metrologie.feature.viewfinder.ViewfinderScreen
import io.github.bearyjd.metrologie.perception.PerceptionConfig
import io.github.bearyjd.metrologie.perception.markeronly.MarkerOnlyPerception
import io.github.bearyjd.metrologie.ui.design.Glyph
import io.github.bearyjd.metrologie.ui.design.GlyphIcon
import io.github.bearyjd.metrologie.ui.design.MetrologieTheme

/** Top-level destinations. Simple saved state is enough: four screens, no deep links yet. */
internal enum class Dest(val label: Int, val glyph: Glyph) {
    HOME(R.string.nav_home, Glyph.PLAY),
    PROJECTS(R.string.nav_library, Glyph.EMPTY_CIRCLE),
    SETTINGS(R.string.nav_settings, Glyph.FX),
    GUIDED(R.string.nav_guided, Glyph.PLAY),
    CAMERA(R.string.nav_camera, Glyph.HALF_CIRCLE),
    INSTRUMENTS(R.string.nav_instruments, Glyph.FX),
    EXPORT(R.string.nav_export, Glyph.SHIELD_CHECK),
    RESULT(R.string.nav_export, Glyph.SHIELD_CHECK),
    COMPARE(R.string.nav_compare, Glyph.EMPTY_CIRCLE),
    REVIEW(R.string.nav_review, Glyph.EMPTY_CIRCLE);

    /** The tab that is highlighted while this destination is shown: tools belong to Settings. */
    val tab: Dest get() = when (this) { HOME, PROJECTS, SETTINGS -> this; GUIDED, RESULT, REVIEW -> PROJECTS; else -> SETTINGS }
}

/** Where closing the phone wizard (Back, outside tap, Cancel) lands: Home when it was opened from Home, else the Library it sits on. */
internal fun phoneWizardCloseDest(openedFrom: Dest?): Dest = if (openedFrom == Dest.HOME) Dest.HOME else Dest.PROJECTS

internal val Tabs = listOf(Dest.HOME, Dest.PROJECTS, Dest.SETTINGS)

/** Width at which navigation moves from a bottom bar to a rail (unfolded foldable, tablet). */
private val RailWidth = 600.dp

@Composable
fun AppRoot(highContrast: Boolean, vm: SessionViewModel = viewModel()) {
    MetrologieTheme(highContrast = highContrast, dynamicColor = false) {
    androidx.compose.runtime.CompositionLocalProvider(io.github.bearyjd.metrologie.ui.design.LocalKeyInterceptor provides vm::onKeyEvent) {
        val state by vm.state.collectAsStateWithLifecycle()
        var dest by rememberSaveable { mutableStateOf(Dest.HOME) }
        var confirmReplaceDraft by rememberSaveable { mutableStateOf(false) }
        var launchPhoneCase by rememberSaveable { mutableStateOf(false) }
        // Set when the wizard was opened from Home, so closing it returns there; null when opened from the Library.
        var phoneCaseFrom by rememberSaveable { mutableStateOf<Dest?>(null) }
        androidx.compose.runtime.LaunchedEffect(dest) { if (dest != Dest.PROJECTS) phoneCaseFrom = null }
        // LF-6: the phone wizard's entries live here so Back, rotation and process death keep them; Cancel clears them.
        var wizardDraft by rememberSaveable(stateSaver = androidx.compose.runtime.saveable.listSaver<WizardDraft, String>(save = { it.encode() }, restore = { WizardDraft.decode(it) })) { mutableStateOf(WizardDraft.EMPTY) }
        // "Photograph something" (ADR-0018): its step, taps and project id live here like the wizard draft. The photo is not part of it.
        var photoDraft by rememberSaveable(stateSaver = androidx.compose.runtime.saveable.listSaver<io.github.bearyjd.metrologie.feature.projects.PhotoDraft, String>(save = { it.encode() }, restore = { io.github.bearyjd.metrologie.feature.projects.PhotoDraft.decode(it) })) { mutableStateOf(io.github.bearyjd.metrologie.feature.projects.PhotoDraft.EMPTY) }
        var launchPhoto by rememberSaveable { mutableStateOf(false) }
        var confirmReplacePhoto by rememberSaveable { mutableStateOf(false) }
        var photoFrom by rememberSaveable { mutableStateOf<Dest?>(null) }
        androidx.compose.runtime.LaunchedEffect(dest) { if (dest != Dest.PROJECTS) photoFrom = null }
        // Set when measuring continues the phone wizard (it keeps the step dots and, if the user chose to type, no Connect button); cleared on leaving.
        var wizardRun by rememberSaveable { mutableStateOf<Boolean?>(null) } // null: not from the wizard; else typeOnly
        // Any way out of the measure screen (Back, See case, demo, tab bar) ends the wizard run, so a later unrelated open never inherits it.
        // The table of readings is a look aside: coming back continues the same run.
        androidx.compose.runtime.LaunchedEffect(dest) { if (dest != Dest.GUIDED && dest != Dest.REVIEW) wizardRun = null }
        var reviewFrom by rememberSaveable { mutableStateOf(Dest.EXPORT) }
        BackHandler(enabled = dest != Dest.HOME) { dest = when (dest) { Dest.REVIEW -> reviewFrom; Dest.GUIDED -> { wizardRun = null; Dest.PROJECTS }; Dest.RESULT, Dest.COMPARE -> Dest.EXPORT; else -> Dest.HOME } }
        val send: suspend (io.github.bearyjd.metrologie.session.UserEvent) -> io.github.bearyjd.metrologie.session.CommandResult = vm::send
        // While a print is compared, a connected caliper's readings are of the print: the session captures none of them. Keyed on the
        // destination, so a rotation does not open the gate for a moment, and any way out of the screen closes the comparison.
        LaunchedEffect(dest) { send(UserEvent.SetPrintComparison(dest == Dest.COMPARE)) }
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        androidx.compose.runtime.LaunchedEffect(Unit) { java.io.File(context.cacheDir, "photo").deleteRecursively() } // a picture left by a crash or process death never stays
        val chooserPackage = stringResource(R.string.share_chooser_package)
        val chooserFile = stringResource(R.string.share_chooser_file)
        val chooserBoard = stringResource(R.string.share_chooser_board)

        // Instruments and Home (the caliper pill): re-read the offers every 2 s while it is visible (this also starts the BLE scan once the
        // Nearby devices permission is held).
        // Only while the app is STARTED: the loop (and the BLE scan it drives) pauses when the app is stopped.
        val lifecycleOwner = LocalLifecycleOwner.current
        LaunchedEffect(dest, lifecycleOwner) {
            if (dest == Dest.INSTRUMENTS || dest == Dest.HOME) {
                lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                    while (true) { vm.send(UserEvent.RefreshInstruments); delay(2_000) }
                }
            }
        }

        // A reading that arrives with no project open is not stored. Say so on whatever screen is up, a dialog or a sheet too.
        val unusedReading = state.unusedReading
        LaunchedEffect(unusedReading) { if (unusedReading != null) Toast.makeText(context, unusedReading.text, Toast.LENGTH_LONG).show() }

        // A reading that goes into the open project while this screen does not show it: say so, and which project it is.
        var photoShown by remember { mutableStateOf(io.github.bearyjd.metrologie.feature.projects.PhotoReadingsShown.NONE) }
        val unseen = remember { UnseenReadings() }
        LaunchedEffect(state.project?.id, state.captures) {
            val new = unseen.next(state) { showsReading(dest, photoShown, state.captures, it) }
            if (new.isNotEmpty()) {
                val title = state.project?.title.orEmpty()
                val (c, replaced) = new.last()
                val text = when {
                    new.size > 1 -> context.getString(R.string.readings_saved_unseen, new.size, title)
                    // Confirmed by the timer, or about to be: "not confirmed" would be wrong a moment later.
                    c.status == io.github.bearyjd.metrologie.session.CaptureStatus.CONFIRMED || c.autoConfirmInMs != null -> context.getString(R.string.reading_saved_timed, c.valueText, title)
                    replaced != null -> context.getString(R.string.reading_saved_replaced, c.valueText, title, replaced.valueText)
                    else -> context.getString(R.string.reading_saved_unseen, c.valueText, title)
                }
                Toast.makeText(context, text, Toast.LENGTH_LONG).show()
            }
        }

        // Share: the session writes the package to the destination we handed out; then open the share sheet once.
        val lastShare = state.export.lastShare
        LaunchedEffect(lastShare) {
            val pending = vm.pendingShareArchive
            if (lastShare != null && pending != null && lastShare.archive == pending) {
                vm.pendingShareArchive = null
                val f = java.io.File(pending)
                if (f.isFile) context.startActivity(ShareFiles.sendIntent(context, f, "application/octet-stream", chooserPackage))
            }
        }
        val shareDestination: () -> Path? = {
            ShareFiles.newShareDestination(vm.cacheDir, System.currentTimeMillis()).toOkioPath().also { vm.pendingShareArchive = it.toString() }
        }

        // Import: system document picker (no storage permission), copied into the cache before the session reads it.
        var onPicked by remember { mutableStateOf<((Path) -> Unit)?>(null) }
        val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            val callback = onPicked
            onPicked = null
            if (uri != null && callback != null) scope.launch {
                val copy = withContext(Dispatchers.IO) {
                    runCatching {
                        val target = ShareFiles.newImportCopy(vm.cacheDir, System.currentTimeMillis())
                        val input = context.contentResolver.openInputStream(uri) ?: error("cannot open $uri")
                        ShareFiles.copy(input, target)
                        target
                    }.getOrNull()
                }
                if (copy == null) Toast.makeText(context, R.string.import_read_failed, Toast.LENGTH_LONG).show() else callback(copy.toOkioPath())
            }
        }
        val pickImportArchive: (onPicked: (Path) -> Unit) -> Unit = { cb -> onPicked = cb; picker.launch(arrayOf("*/*")) }

        val shareBoard: (io.github.bearyjd.metrologie.perception.fiducial.PageSize, io.github.bearyjd.metrologie.feature.viewfinder.BoardFormat, io.github.bearyjd.metrologie.feature.viewfinder.BoardKind) -> Unit = { page, format, kind ->
            val layout = if (kind == io.github.bearyjd.metrologie.feature.viewfinder.BoardKind.STAGE) io.github.bearyjd.metrologie.perception.fiducial.BoardLayout.STAGE else io.github.bearyjd.metrologie.perception.fiducial.BoardLayout.PLACEHOLDER
            val now = System.currentTimeMillis()
            val file = when (format) {
                io.github.bearyjd.metrologie.feature.viewfinder.BoardFormat.PDF ->
                    ShareFiles.writeBoardPdf(vm.cacheDir, page.name, io.github.bearyjd.metrologie.perception.fiducial.BoardPdf.render(layout, page), now)
                io.github.bearyjd.metrologie.feature.viewfinder.BoardFormat.SVG ->
                    ShareFiles.writeBoardSvg(vm.cacheDir, page.name, io.github.bearyjd.metrologie.perception.fiducial.BoardSvg.render(layout, page), now)
            }
            context.startActivity(ShareFiles.sendIntent(context, file, ShareFiles.mimeFor(file.name), chooserBoard))
        }
        // The one way a single exported file leaves the app (every share button of the Export and result screens): the session writes a
        // copy without serials and addresses. When it cannot, nothing is shared; the stored file is never handed out.
        val shareExportFile: (ExportFileView) -> Unit = { f ->
            val last = state.export.last
            if (last != null) scope.launch {
                val copy = withContext(Dispatchers.IO) {
                    runCatching { ShareFiles.newStagedFile(context.cacheDir, f.path.substringAfterLast('/'), last.placeholderLabelled, System.currentTimeMillis()) }.getOrNull()
                }
                if (copy == null || !send(UserEvent.ShareExportFile(last.exportId, f.path, copy.toOkioPath())).ok) Toast.makeText(context, R.string.share_stage_failed, Toast.LENGTH_LONG).show()
                else context.startActivity(ShareFiles.sendIntent(context, copy, ShareFiles.mimeFor(copy.name), chooserFile))
            }
        }

        // The phone-case STL of the latest export, read back from disk and simplified (vertex-clustered) into a shape cue; thin features are not preserved.
        // Read and coarsened off the main thread (the file is tens of MB); null until ready.
        val caseMeshKey = state.project?.id to state.export.last?.exportId
        val caseMesh by androidx.compose.runtime.produceState<io.github.bearyjd.metrologie.geometry.Mesh?>(null, caseMeshKey) {
            value = null
            value = withContext(Dispatchers.Default) { loadCaseMesh(state, java.io.File(vm.filesDir, "projects")) }
        }

        var showPairing by rememberSaveable { mutableStateOf(false) }
        var pairingError by remember { mutableStateOf<io.github.bearyjd.metrologie.feature.projects.ConnectRefusal?>(null) }
        if (showPairing) CaliperPairingSheet(
            instruments = state.instruments,
            onScan = { scope.launch { send(UserEvent.RefreshInstruments) } },
            onConnect = { id ->
                pairingError = null
                scope.launch {
                    val r = send(UserEvent.ConnectInstrument(id))
                    if (r is CommandResult.Rejected) {
                        val why = r.reasons.joinToString("; ")
                        // The sheet may be closed by now; then a toast has to do.
                        if (showPairing) pairingError = io.github.bearyjd.metrologie.feature.projects.ConnectRefusal(id.v, why) else Toast.makeText(context, why, Toast.LENGTH_LONG).show()
                    }
                }
            },
            connectError = pairingError,
            bluetoothPrompt = { BluetoothPermissionBanner() },
            onDismiss = { showPairing = false; pairingError = null },
        )

        // Asked over whatever is open: its keys are ignored until the user says what it is.
        val unknownKeyboard by vm.unknownKeyboard.collectAsStateWithLifecycle()
        unknownKeyboard?.let { k ->
            io.github.bearyjd.metrologie.ui.design.AlertDialog(
                onDismissRequest = vm::dismissUnknownKeyboard,
                title = { Text(stringResource(R.string.unknown_keyboard_title, k.name?.ifBlank { null } ?: stringResource(R.string.unknown_keyboard_no_name))) },
                text = { Text(stringResource(R.string.unknown_keyboard_body)) },
                confirmButton = {
                    androidx.compose.material3.TextButton(onClick = {
                        vm.dismissUnknownKeyboard()
                        scope.launch {
                            val r = send(UserEvent.ConnectInstrument(io.github.bearyjd.metrologie.drivers.android.HidWedgeInstrumentFactory.idFor(k)))
                            if (r is CommandResult.Rejected) Toast.makeText(context, r.reasons.joinToString("; "), Toast.LENGTH_LONG).show()
                        }
                    }) { Text(stringResource(R.string.unknown_keyboard_connect)) }
                },
                dismissButton = { androidx.compose.material3.TextButton(onClick = { vm.allowTyping(k) }) { Text(stringResource(R.string.unknown_keyboard_allow)) } },
            )
        }

        BoxWithConstraints(Modifier.fillMaxSize()) {
            val rail = maxWidth >= RailWidth
            Scaffold(
                bottomBar = {
                    if (!rail && dest != Dest.GUIDED) NavigationBar {
                        Tabs.forEach { d ->
                            NavigationBarItem(
                                selected = dest.tab == d, onClick = { dest = d },
                                icon = { GlyphIcon(d.glyph, androidx.compose.material3.LocalContentColor.current) },
                                label = { Text(stringResource(d.label), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
                            )
                        }
                    }
                },
            ) { inner ->
                Row(Modifier.fillMaxSize().padding(inner).consumeWindowInsets(inner)) { // consume, so imePadding below does not add the nav bar height again
                    if (rail && dest != Dest.GUIDED) NavigationRail {
                        Tabs.forEach { d ->
                            NavigationRailItem(
                                selected = dest.tab == d, onClick = { dest = d },
                                icon = { GlyphIcon(d.glyph, androidx.compose.material3.LocalContentColor.current) },
                                label = { Text(stringResource(d.label)) },
                            )
                        }
                    }
                    Column(Modifier.weight(1f).fillMaxSize()) {
                        // The Bluetooth permission is asked in context only (LF-3): the wizard caliper step and the pairing sheet carry their own prompt,
                        // and Instruments (the Settings caliper row) is the caliper screen. Home and Settings show only the pill. Never on measure or result.
                        if (showsBluetoothBanner(dest)) BluetoothPermissionBanner()
                        // (debug builds only; kept on the measure screen because its Simulate button is the only way to feed the demo caliper there)
                        if (dest != Dest.RESULT && dest != Dest.COMPARE) vm.demo?.let { DemoBar(it, state, send, onStarted = { dest = Dest.GUIDED }) }
                        // Measuring is a step of the flow, not a tab: no tab bar, a header with Back (and the wizard's dots when it came from there).
                        if (dest == Dest.GUIDED) MeasureHeader(fromWizard = wizardRun != null, onBack = { wizardRun = null; dest = Dest.PROJECTS })
                        val body = Modifier.weight(1f).fillMaxSize()
                        if (confirmReplaceDraft) io.github.bearyjd.metrologie.feature.projects.ReplaceDraftDialog(
                            onConfirm = { confirmReplaceDraft = false; wizardDraft = WizardDraft.EMPTY; phoneCaseFrom = Dest.HOME; launchPhoneCase = true; dest = Dest.PROJECTS },
                            onDismiss = { confirmReplaceDraft = false },
                        )
                        fun openPhotoProject() {
                            val o = state.outline; val id = state.project?.id
                            if (o != null && id != null) { photoDraft = io.github.bearyjd.metrologie.feature.projects.PhotoDraft.forProject(o.outline, id); photoFrom = Dest.HOME; launchPhoto = true; dest = Dest.PROJECTS }
                        }
                        if (confirmReplacePhoto) io.github.bearyjd.metrologie.feature.projects.ReplacePhotoDraftDialog(
                            onConfirm = { confirmReplacePhoto = false; openPhotoProject() },
                            onDismiss = { confirmReplacePhoto = false },
                        )
                        when (dest) {
                            Dest.HOME -> HomeScreen(state, draft = wizardDraft, photoDraft = photoDraft, onPhoto = { photoFrom = Dest.HOME; launchPhoto = true; dest = Dest.PROJECTS }, onStart = { if (wizardDraft.isEmpty) { phoneCaseFrom = Dest.HOME; launchPhoneCase = true; dest = Dest.PROJECTS } else confirmReplaceDraft = true }, onResumeDraft = { phoneCaseFrom = Dest.HOME; launchPhoneCase = true; dest = Dest.PROJECTS }, onResumeProject = {
                                // A photographed part continues in its own flow (its readings are asked there by what they are); any other project in the measure screen.
                                val id = state.project?.id
                                if (state.outline == null || id == null) dest = Dest.GUIDED
                                // A draft in progress is never replaced silently: its own project continues it, and work that is in no project is asked about.
                                else when (io.github.bearyjd.metrologie.feature.projects.photoOpen(photoDraft, id)) {
                                    io.github.bearyjd.metrologie.feature.projects.PhotoOpen.RESUME -> { photoFrom = Dest.HOME; launchPhoto = true; dest = Dest.PROJECTS }
                                    io.github.bearyjd.metrologie.feature.projects.PhotoOpen.REPLACE -> openPhotoProject()
                                    io.github.bearyjd.metrologie.feature.projects.PhotoOpen.ASK -> confirmReplacePhoto = true
                                }
                            }, onOpenLibrary = { dest = Dest.PROJECTS }, onPairCaliper = { showPairing = true }, modifier = body)
                            Dest.SETTINGS -> SettingsScreen(onOpen = { dest = it }, modifier = body)
                            Dest.PROJECTS -> ProjectsScreen(state, send, draft = wizardDraft, onDraftChange = { wizardDraft = it }, bluetoothPrompt = { BluetoothPermissionBanner() }, openPhoneCase = launchPhoneCase, onPhoneCaseOpened = { launchPhoneCase = false }, onPhoneCaseClosed = { dest = phoneWizardCloseDest(phoneCaseFrom); phoneCaseFrom = null }, onOpenGuided = { dest = Dest.GUIDED }, onWizardFinished = { wizardRun = it }, photoDraft = photoDraft, onPhotoDraftChange = { photoDraft = it }, openPhoto = launchPhoto, onPhotoOpened = { launchPhoto = false }, onPhotoClosed = { dest = phoneWizardCloseDest(photoFrom); photoFrom = null }, onCaseMade = { dest = Dest.RESULT }, onPhotoReadingsShown = { photoShown = it }, modifier = body, shareDestination = shareDestination, pickImportArchive = pickImportArchive, phoneAssist = remember { phoneAssistFor(context) })
                            Dest.GUIDED -> GuidedScreen(state, send, modifier = body, onSeeCase = { dest = Dest.RESULT }, offerConnect = wizardRun != true, onReview = { reviewFrom = Dest.GUIDED; dest = Dest.REVIEW })
                            Dest.REVIEW -> io.github.bearyjd.metrologie.feature.guided.ReviewScreen(state, send, onBack = { dest = reviewFrom }, modifier = body)
                            Dest.CAMERA -> CameraDestination(state, body, shareBoard)
                            Dest.INSTRUMENTS -> InstrumentsScreen(state, send, modifier = body, rawLog = vm.rawLog.lines, onClearRawLog = vm.rawLog::clear)
                            Dest.EXPORT -> ExportScreen(state, send, modifier = body, onShare = shareExportFile, caseMesh = caseMesh, onShowResult = { dest = Dest.RESULT }, onComparePrint = { dest = Dest.COMPARE }, onReview = { reviewFrom = Dest.EXPORT; dest = Dest.REVIEW })
                            Dest.COMPARE -> ComparePrintScreen(state, onBack = { dest = Dest.EXPORT }, modifier = body)
                            Dest.RESULT -> CaseResultScreen(state, caseMesh, onShare = shareExportFile, onBack = { dest = Dest.EXPORT }, modifier = body)
                        }
                    }
                }
            }
        }
    }
    }
}

/**
 * Optional camera destination (its own tab, so the guided content is never shrunk). The marker-only provider has no
 * detector wired yet, so registration stays UNREGISTERED and the overlay says it is a schematic. The provider only
 * exists while this tab is shown.
 */
@Composable
private fun CameraDestination(state: io.github.bearyjd.metrologie.session.SessionViewState, modifier: Modifier, shareBoard: (io.github.bearyjd.metrologie.perception.fiducial.PageSize, io.github.bearyjd.metrologie.feature.viewfinder.BoardFormat, io.github.bearyjd.metrologie.feature.viewfinder.BoardKind) -> Unit) {
    val perception = remember { MarkerOnlyPerception() }
    LaunchedEffect(perception) { perception.start(PerceptionConfig()) }
    androidx.compose.runtime.DisposableEffect(perception) { onDispose { perception.close() } }
    val registration by perception.registration.collectAsStateWithLifecycle()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val hooks = remember(perception) {
        BoardDetectionHooks(
            onObservation = perception::onObservation,
            onTick = perception::tick,
            onStopped = { scope.launch { perception.pause(); perception.resume() } }, // resume() clears the registration
        )
    }
    ViewfinderScreen(state, registration, modifier, detection = hooks, onShareBoard = shareBoard)
}

private const val MaxPreviewStlBytes = 150L * 1024 * 1024

/**
 * Reads the `*_phone_case.stl` of the latest export as a coarse preview mesh (about 12k triangles, vertex-clustered), or
 * null (no export, no case, unreadable, too large, or not a valid STL). Blocking: call off the main thread. A default
 * case is about 737k triangles / 37 MB (DEMONSTRATED on the JVM, step 0.3 mm), so the full mesh is never built here.
 */
private fun loadCaseMesh(state: io.github.bearyjd.metrologie.session.SessionViewState, projectsRoot: java.io.File): io.github.bearyjd.metrologie.geometry.Mesh? {
    val pid = state.project?.id ?: return null
    val last = state.export.last ?: return null
    // The case of a tapped outline that is not a box is `_outline_case.stl` (ADR-0018); a bundle holds one of the two, never both.
    val f = last.files.firstOrNull { it.path.endsWith("_phone_case.stl") || it.path.endsWith("_outline_case.stl") } ?: return null
    val file = ShareFiles.resolveExportFile(projectsRoot, pid, last.exportId, f.path) ?: return null
    if (file.length() > MaxPreviewStlBytes) return null
    return runCatching { io.github.bearyjd.metrologie.export.Stl.parseBinaryPreview(file.readBytes()) }.getOrNull()
}
