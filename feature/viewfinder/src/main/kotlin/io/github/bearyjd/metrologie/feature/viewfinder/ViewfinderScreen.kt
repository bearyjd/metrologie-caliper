package io.github.bearyjd.metrologie.feature.viewfinder

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import android.os.SystemClock
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.core.content.ContextCompat
import io.github.bearyjd.metrologie.perception.Registration
import io.github.bearyjd.metrologie.perception.fiducial.BoardDetector
import io.github.bearyjd.metrologie.perception.fiducial.PageSize
import io.github.bearyjd.metrologie.perception.markeronly.RegistrationPolicy
import io.github.bearyjd.metrologie.session.SessionViewState
import io.github.bearyjd.metrologie.ui.design.PlaceholderBanner
import io.github.bearyjd.metrologie.ui.design.StatusChip
import io.github.bearyjd.metrologie.ui.design.StatusKind

private const val PREFS = "camera_permission"
private const val ASKED = "asked"

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * Optional camera panel: live preview with the guided session's annotations over it. Renders [state] and
 * [registration] only; it sends nothing and reaches no session internals (the guided screen owns every UserEvent).
 * The camera is never required: every non-granted state shows a card, and the rest of the app is unaffected.
 *
 * Board detection ([detection] non-null) is OFF until the user turns it on; while on, camera frames are analysed in
 * memory only (never stored, logged or sent). UNVERIFIED on device: preview, analysis, permission dialogs, overlay legibility.
 */
@Composable
fun ViewfinderScreen(state: SessionViewState, registration: Registration, modifier: Modifier = Modifier, detection: BoardDetectionHooks? = null, onShareBoard: ((PageSize, BoardFormat, BoardKind) -> Unit)? = null) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }
    val hasCamera = remember { context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) }
    fun granted() = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    var isGranted by remember { mutableStateOf(granted()) }
    var asked by remember { mutableStateOf(prefs.getBoolean(ASKED, false)) }
    var runtime by remember { mutableStateOf(CameraRuntime()) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        isGranted = ok
        asked = true
        prefs.edit().putBoolean(ASKED, true).apply()
    }
    // Returning from the system settings page changes the grant without a result callback.
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) isGranted = granted() }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    val access = CameraPermissionLogic.decide(
        hasCamera = hasCamera, granted = isGranted, askedBefore = asked,
        shouldShowRationale = context.findActivity()?.shouldShowRequestPermissionRationale(Manifest.permission.CAMERA) ?: false,
    )
    val overlay = OverlayModel.of(state, registration)
    // Plain remember, not rememberSaveable: the label says detection is off by default, so it must not restore ON after process death.
    var detecting by remember { mutableStateOf(false) }
    val hooks = rememberUpdatedState(detection)
    // A latched runtime failure must not hide a permission problem that appeared since (e.g. the grant was revoked).
    val cameraFailed = runtime.failed && access == CameraAccess.Granted
    val cameraUp = access == CameraAccess.Granted && !cameraFailed
    val analyzing = detecting && cameraUp && detection != null
    // Each analyzer owns its frame counters (a late frame from a replaced analyzer cannot touch a new one's);
    // the 250 ms poll reads them, so there is no per-frame recomposition and no state write during composition.
    var nowNs by remember { mutableStateOf(SystemClock.elapsedRealtimeNanos()) }
    var framesShown by remember { mutableStateOf(0L) }
    val analyzer = remember(analyzing) {
        if (analyzing) BoardFrameAnalyzer(BoardDetector(), BoardDetectionHooks(
            onObservation = { hooks.value?.onObservation?.invoke(it) },
            onTick = {}, onStopped = {},
        )) else null
    }
    // Plain value (not state) captured when the analyzer is created: the reference point for "no frame yet".
    val startedNs = remember(analyzer) { SystemClock.elapsedRealtimeNanos() }
    // Silent detector (board out of view) degrades the registration; leaving analysis drops it.
    LaunchedEffect(analyzing) {
        if (analyzing) {
            nowNs = SystemClock.elapsedRealtimeNanos(); framesShown = 0
            try {
                while (true) { kotlinx.coroutines.delay(250); val t = SystemClock.elapsedRealtimeNanos(); nowNs = t; framesShown = analyzer?.stats?.frames ?: 0; hooks.value?.onTick?.invoke(t) }
            } finally {
                // Order matters: silence the analyzer first (a frame may still be inside detect()), then reset perception.
                analyzer?.deactivate()
                hooks.value?.onStopped?.invoke()
            }
        }
    }

    // One column: the ADR-0001 banner is pinned on top (outside the scroll region, so it is visible in every state);
    // everything else scrolls as a single region, so nothing can overlap or clip. imePadding keeps the focused input above the keyboard.
    Column(modifier.fillMaxSize().imePadding().testTag("viewfinder")) {
        overlay.banner?.let { Surface(Modifier.fillMaxWidth().testTag("overlay_banner"), color = MaterialTheme.colorScheme.surface) { Box(Modifier.padding(10.dp)) { PlaceholderBanner(it) } } }
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
        val previewHeight = PreviewSizing.heightDp(maxWidth.value, maxHeight.value).dp
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            if (access == CameraAccess.Granted && !cameraFailed) {
                // Explicit height (not weight-based) so the preview never collapses, and never exceeds the viewport on wide screens.
                Box(Modifier.fillMaxWidth().height(previewHeight).testTag("camera_preview_box")) {
                    CameraPreview(onError = { runtime = runtime.fail() }, retryKey = runtime.attempt, modifier = Modifier.fillMaxSize(), analyzer = analyzer)
                    if (detection != null) {
                        Row(
                            Modifier.align(Alignment.TopEnd).padding(8.dp).testTag("detect_toggle"),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Surface(color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f), shape = MaterialTheme.shapes.small) {
                                Text(stringResource(R.string.vf_detect_label), Modifier.padding(6.dp), style = MaterialTheme.typography.labelMedium)
                            }
                            Switch(detecting, { detecting = it })
                        }
                    }
                }
                if (detection != null) {
                    val last = analyzer?.stats?.lastNs ?: 0L
                    val ageMs = (nowNs - (if (last > 0) last else startedNs)) / 1_000_000
                    DetectionStatusLine(DetectionStatusLogic.of(analyzing, registration, framesShown, ageMs, RegistrationPolicy().maxResidualPx))
                    if (analyzing) analyzer?.stats?.meanDetectMs?.let {
                        Text(stringResource(R.string.vf_det_timing, it), Modifier.padding(horizontal = 12.dp).testTag("detection_timing"), style = MaterialTheme.typography.labelSmall)
                    }
                }
            } else {
                PermissionCard(access, cameraFailed, onRetry = { runtime = runtime.retry() }, onRequest = { launcher.launch(Manifest.permission.CAMERA) }, onSettings = {
                    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
                })
            }
            ShareBoardSection(onShareBoard)
            var verifyKind by rememberSaveable { mutableStateOf(BoardKind.GRID) }
            androidx.compose.runtime.key(verifyKind) {
                VerifyBoardSection(
                    layout = if (verifyKind == BoardKind.STAGE) io.github.bearyjd.metrologie.perception.fiducial.BoardLayout.STAGE else io.github.bearyjd.metrologie.perception.fiducial.BoardLayout.PLACEHOLDER,
                    boardChoice = {
                        Text(stringResource(R.string.vf_verify_which), style = MaterialTheme.typography.labelLarge)
            Row(Modifier.padding(horizontal = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(verifyKind == BoardKind.GRID, { verifyKind = BoardKind.GRID }, { Text(stringResource(R.string.vf_verify_board_grid)) }, Modifier.testTag("verify_board_grid"))
                            FilterChip(verifyKind == BoardKind.STAGE, { verifyKind = BoardKind.STAGE }, { Text(stringResource(R.string.vf_verify_board_stage)) }, Modifier.testTag("verify_board_stage"))
                        }
                    },
                )
            }
            OverlayLayer(overlay, registration)
        }
        }
    }
}

/** Compact detection status under the preview, independent of any open project. */
@Composable
private fun DetectionStatusLine(s: DetectionStatus, modifier: Modifier = Modifier) {
    val text = when (s.kind) {
        DetectionStatusKind.OFF -> stringResource(R.string.vf_det_off)
        DetectionStatusKind.STALLED -> stringResource(R.string.vf_det_stalled, s.stalledSeconds.toInt())
        DetectionStatusKind.RUNNING -> stringResource(
            R.string.vf_det_running,
            when (s.state) {
                io.github.bearyjd.metrologie.perception.RegistrationState.UNREGISTERED -> stringResource(R.string.vf_det_state_unregistered)
                io.github.bearyjd.metrologie.perception.RegistrationState.ACQUIRING -> stringResource(R.string.vf_det_state_acquiring)
                io.github.bearyjd.metrologie.perception.RegistrationState.REGISTERED -> stringResource(R.string.vf_det_state_registered)
                io.github.bearyjd.metrologie.perception.RegistrationState.BRIDGED -> stringResource(R.string.vf_det_state_bridged)
                io.github.bearyjd.metrologie.perception.RegistrationState.REACQUIRE -> stringResource(R.string.vf_det_state_reacquire)
                io.github.bearyjd.metrologie.perception.RegistrationState.OBJECT_MOVED -> stringResource(R.string.vf_det_state_object_moved)
            },
            s.markerCount, s.residualText, s.framesAnalysed.toInt(),
        )
    }
    Text(text, modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).testTag("detection_status"), style = MaterialTheme.typography.labelMedium)
}

/** Preview height: portrait 3:4 box, but never taller than 85% of the viewport (wide/landscape layouts). */
internal object PreviewSizing {
    fun heightDp(widthDp: Float, viewportHeightDp: Float): Float {
        val portrait = widthDp * 4f / 3f
        val cap = viewportHeightDp * 0.85f
        return if (widthDp <= 0f || viewportHeightDp <= 0f) 0f else minOf(portrait, cap)
    }
}

@Composable
private fun PermissionCard(access: CameraAccess, failed: Boolean, onRetry: () -> Unit, onRequest: () -> Unit, onSettings: () -> Unit, modifier: Modifier = Modifier) {
    Surface(modifier.fillMaxWidth().padding(12.dp).testTag("camera_card"), color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.medium) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(if (failed) R.string.vf_camera_error_title else R.string.vf_perm_title), style = MaterialTheme.typography.titleSmall)
            when {
                failed -> {
                    Text(stringResource(R.string.vf_camera_error), style = MaterialTheme.typography.bodyMedium)
                    Button(onRetry, Modifier.heightIn(min = 48.dp).testTag("camera_retry")) { Text(stringResource(R.string.vf_camera_retry)) }
                }
                access == CameraAccess.NoCamera -> Text(stringResource(R.string.vf_no_camera), style = MaterialTheme.typography.bodyMedium)
                access == CameraAccess.PermanentlyDenied -> {
                    Text(stringResource(R.string.vf_perm_settings_body), style = MaterialTheme.typography.bodyMedium)
                    Button(onSettings, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.vf_perm_settings)) }
                }
                access is CameraAccess.NeedsRequest -> {
                    Text(stringResource(if (access.showRationale) R.string.vf_perm_rationale else R.string.vf_perm_body), style = MaterialTheme.typography.bodyMedium)
                    Button(onRequest, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.vf_perm_grant)) }
                }
                else -> Unit
            }
        }
    }
}

/** Overlay rows sit on an opaque-ish panel (the halo of VIEWFINDER_UX 3.4 rule 3) so they stay legible over any image. */
@Composable
private fun OverlayLayer(overlay: ViewfinderOverlay, registration: Registration, modifier: Modifier = Modifier) {
    Surface(modifier.fillMaxWidth().testTag("overlay"), color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)) {
        // The banner is pinned by the caller, above the scroll region.
        Column(Modifier.padding(10.dp)) { OverlayScrollBody(overlay, registration) }
    }
}

@Composable
private fun OverlayScrollBody(overlay: ViewfinderOverlay, registration: Registration) {
Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (!overlay.projectOpen) {
            Text(stringResource(R.string.vf_no_project), style = MaterialTheme.typography.bodyMedium)
            return@Column
        }
        Text(
            stringResource(R.string.vf_reg_title) + ": " + stringResource(
                when (overlay.placement) {
                    PlacementNote.SCHEMATIC_NOT_REGISTERED -> R.string.vf_reg_unregistered
                    PlacementNote.SCHEMATIC_ACQUIRING -> R.string.vf_reg_acquiring
                    PlacementNote.REGISTERED_NOT_YET_PROJECTED -> R.string.vf_reg_registered
                },
            ),
            style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("registration_note"),
        )
        if (registration.markerCount > 0) {
            Text(
                stringResource(R.string.vf_reg_quality, registration.markerCount, ResidualText.of(registration.residualPx, RegistrationPolicy().maxResidualPx)),
                style = MaterialTheme.typography.labelSmall, modifier = Modifier.testTag("registration_quality"),
            )
        }
        overlay.rows.forEach { OverlayRowView(it) }
        Text(stringResource(R.string.vf_overlay_caption), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun jawText(m: io.github.bearyjd.metrologie.core.model.ContactMode) = m.name.lowercase().replace('_', ' ')

@Composable
private fun OverlayRowView(row: OverlayRow) {
    if (row.role == OverlayRole.PENDING_SUMMARY) {
        Text(stringResource(R.string.vf_pending_more, row.pendingCount), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    val kind = row.status?.let { StatusKind.of(it) } ?: StatusKind.PENDING
    val active = row.role == OverlayRole.ACTIVE
    val reading = when (row.value) {
        OverlayValue.NONE -> stringResource(R.string.vf_no_reading)
        OverlayValue.MEASURED -> stringResource(R.string.vf_value_mm, row.valueText.orEmpty()) + " · " + stringResource(R.string.vf_measured)
        OverlayValue.NOT_MEASURED -> stringResource(R.string.vf_value_mm, row.valueText.orEmpty())
        OverlayValue.UNCONFIRMED -> stringResource(R.string.vf_value_mm, row.valueText.orEmpty()) + " ? · " + stringResource(R.string.vf_unconfirmed)
        OverlayValue.CONFLICTING -> "! " + stringResource(R.string.vf_value_mm, row.valueText.orEmpty()) + " · " + stringResource(R.string.vf_conflict)
    }
    val sourceNote = when (row.note) {
        null -> null
        SourceNote.SIMULATED -> stringResource(R.string.vf_source_simulated)
        SourceNote.NOT_INSTRUMENT_OR_TYPED -> stringResource(R.string.vf_source_other)
    }
    val valueLine = listOfNotNull(reading, sourceNote).joinToString(" · ")
    val desc = stringResource(R.string.vf_row_description, row.label, stringResource(kind.label), valueLine)
    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = desc }) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatusChip(kind, tone = row.chipTone)
            if (active) Text(stringResource(R.string.vf_next), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            Text(row.label, style = MaterialTheme.typography.bodyMedium, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal)
        }
        Text(valueLine, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
        if (active) {
            row.jaw?.let { Text(stringResource(R.string.vf_jaws, jawText(it)), style = MaterialTheme.typography.bodySmall) }
            if (row.contacts.isNotEmpty()) Text(stringResource(R.string.vf_contacts, row.contacts.joinToString(", ")), style = MaterialTheme.typography.bodySmall)
        }
    }
}
