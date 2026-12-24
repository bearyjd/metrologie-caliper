package io.github.bearyjd.metrologie.feature.projects

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.Paint
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import io.github.bearyjd.metrologie.ui.design.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import io.github.bearyjd.metrologie.ui.design.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import io.github.bearyjd.metrologie.core.model.InstrumentCapability
import io.github.bearyjd.metrologie.export.CaseSketch
import io.github.bearyjd.metrologie.core.model.PlanItemId
import io.github.bearyjd.metrologie.session.CaptureStatus
import io.github.bearyjd.metrologie.session.CommandResult
import io.github.bearyjd.metrologie.session.ExportRequest
import io.github.bearyjd.metrologie.session.MarkKind
import io.github.bearyjd.metrologie.session.NeedItem
import io.github.bearyjd.metrologie.session.NeedKind
import io.github.bearyjd.metrologie.session.NeedState
import io.github.bearyjd.metrologie.session.NewProjectRequest
import io.github.bearyjd.metrologie.session.OutlineDerived
import io.github.bearyjd.metrologie.session.OutlinePoint
import io.github.bearyjd.metrologie.session.OutlineShape
import io.github.bearyjd.metrologie.session.OutlineView
import io.github.bearyjd.metrologie.session.PhotoOutline
import io.github.bearyjd.metrologie.session.SessionViewState
import io.github.bearyjd.metrologie.session.TappedOutline
import io.github.bearyjd.metrologie.session.UserEvent
import io.github.bearyjd.metrologie.ui.design.LargeTitle
import io.github.bearyjd.metrologie.ui.design.ListCard
import io.github.bearyjd.metrologie.ui.design.PrimaryButton
import io.github.bearyjd.metrologie.ui.design.SecondaryButton
import io.github.bearyjd.metrologie.ui.design.Space
import io.github.bearyjd.metrologie.ui.design.StepDots
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The photo of the flow in progress. Process memory only: it is never written to the project or to disk by this flow (ADR-0018
 * decision 6, the default until OQ-44 is decided), it is dropped when the flow is finished or started over, and it does not survive
 * the process. Held outside the composition so that turning the phone does not lose it, under the token of the draft it belongs to
 * ([PhotoDraft.photo]): it is shown only to that draft, never under the points of another piece of work.
 */
internal val PhotoMemory = PhotoSlot<Bitmap>()

private val Halo = Color(0xFF000000)
private val Line = Color(0xFFFFD600)
private val MarkLine = Color(0xFF40C4FF)

/**
 * "Photograph something" (ADR-0018 step F4): photo, tap the outline, needs-a-reading list, make the case. One question per screen.
 * The taps give the shape only; every size comes from a caliper reading stored in the project by the same session commands as the
 * measure screen (typed entry, live value, confirm, retake). Nothing tap-derived is shown or stored as measured.
 */
@Composable
internal fun PhotoFlow(
    state: SessionViewState,
    send: suspend (UserEvent) -> CommandResult,
    /** Entries the flow starts from (a draft being resumed, a project opened from the Library, or empty). Read once. */
    draft: PhotoDraft,
    onDraftChange: (PhotoDraft) -> Unit,
    /** System Back on a step: the draft is kept. */
    onDismiss: () -> Unit,
    /** Start over: the caller clears the draft and closes. A project that was already created stays in the Library. */
    onCancel: () -> Unit,
    /** The case files were made: the caller shows the result screen. */
    onMade: () -> Unit,
    /** The dimensions whose readings are on the screen now; empty on the steps that show none and when the flow leaves. */
    onReadingsShown: (Set<PlanItemId>) -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    var step by rememberSaveable { mutableIntStateOf(photoResumeStep(draft)) }
    var editor by remember { mutableStateOf(draft.outline?.let { TapEditor(it) }) }
    var projectId by rememberSaveable { mutableStateOf(draft.projectId) }
    var photo by rememberSaveable { mutableStateOf(draft.photo) }
    // Only the picture these taps were made on is shown. A picture that belongs to no draft any more is dropped here.
    var picture by remember {
        mutableStateOf(
            PhotoMemory.get(draft.photo)?.takeIf { b -> draft.outline?.let { it.imageWidth == b.width && it.imageHeight == b.height } == true }
                .also { if (it == null) PhotoMemory.clear() },
        )
    }
    // Side readings that a changed outline would leave on another edge: asked about before the outline is saved.
    var retake by remember { mutableStateOf<List<NeedKind>?>(null) }
    var capturing by rememberSaveable { mutableStateOf<Int?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val latest by rememberUpdatedState(state)
    val partName = stringResource(R.string.photo_part_name)
    val projectGone = stringResource(R.string.photo_project_gone)
    val makeFailed = stringResource(R.string.photo_make_failed)
    LaunchedEffect(step, editor?.outline, projectId, photo) { onDraftChange(PhotoDraft(step, editor?.outline, projectId, photo)) }
    // A resumed draft whose project is not the open one (the app was restarted, or another project was opened since): open it again.
    LaunchedEffect(Unit) {
        val id = projectId
        if (id != null && latest.project?.id != id && !send(UserEvent.OpenProject(id)).ok) { projectId = null; step = step.coerceAtMost(PHOTO_STEP_TAP); message = projectGone }
    }

    fun act(block: suspend () -> Unit) { if (!busy) scope.launch { busy = true; try { block() } finally { busy = false } } }
    /** Sends [e]; a refusal is shown in the session's own words. */
    suspend fun tell(e: UserEvent): Boolean { val r = send(e); message = if (r.ok) null else resultText(r); return r.ok }
    /**
     * Saves [o] into the project (creating it first) and keeps the tap screen in step with what was saved. The session refuses a
     * change that leaves a side reading on another edge than it was taken on, unless [retakeMoved] says to take those readings again.
     */
    suspend fun save(o: TappedOutline, retakeMoved: Boolean = false): Boolean {
        var id = projectId
        if (id == null) {
            val r = send(UserEvent.CreateProject(NewProjectRequest(partName, "block")))
            id = (r as? CommandResult.Done)?.message
            if (id == null) { message = resultText(r); return false }
            projectId = id
        } else if (latest.project?.id != id && !tell(UserEvent.OpenProject(id))) return false
        if (!tell(UserEvent.SaveTappedOutline(o, retakeMoved))) return false
        editor = editor?.copy(outline = o, note = null) ?: TapEditor(o)
        return true
    }

    val view = state.outline?.takeIf { state.project?.id == projectId }
    val shownItems = if (step == PHOTO_STEP_READINGS && view != null) photoShownItems(view, capturing) else emptySet()
    val tellShown by rememberUpdatedState(onReadingsShown)
    DisposableEffect(shownItems) { tellShown(shownItems); onDispose { tellShown(emptySet()) } }
    Dialog(
        onDismissRequest = { if (capturing != null) capturing = null else onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.systemBarsPadding().imePadding().padding(horizontal = Space.m)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { PhotoMemory.clear(); onCancel() }) { Text(stringResource(R.string.photo_start_over)) }
                    StepDots(PHOTO_STEPS, step, Modifier.weight(1f))
                    Spacer(Modifier.padding(Space.xl))
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.s)) {
                    val cap = capturing
                    when {
                        step == PHOTO_STEP_PHOTO -> PhotoStep(
                            points = editor?.outline?.taps?.size ?: 0, hasPicture = picture != null,
                            onPicture = { bmp -> val token = java.util.UUID.randomUUID().toString(); PhotoMemory.put(token, bmp); photo = token; picture = bmp; editor = TapEditor(TappedOutline(bmp.width, bmp.height, emptyList())); message = null; step = PHOTO_STEP_TAP },
                        )
                        step == PHOTO_STEP_TAP -> editor?.let { e -> TapStep(e, picture) { a -> editor = reduce(editor ?: e, a) } }
                        step == PHOTO_STEP_READINGS && view != null && cap != null && cap in view.evaluation.needs.indices ->
                            CaptureStep(
                                state, view, cap, busy,
                                // Commands go one after the other and stop at the first refusal, which is shown.
                                onSend = { events -> act { for (e in events) if (!tell(e)) break } },
                                onSelect = { item -> scope.launch { send(UserEvent.SelectItem(item)) } },
                                onSave = { o -> act { save(o) } },
                            )
                        step == PHOTO_STEP_READINGS && view != null -> ReadingsStep(view) { capturing = it; message = null }
                        step == PHOTO_STEP_MAKE && view != null -> MakeStep(view, state)
                        else -> Text(stringResource(R.string.photo_working), style = MaterialTheme.typography.bodyMedium)
                    }
                    // Refusals are shown as text (and marked by the error colour), in the session's words.
                    message?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
                }
                Column(Modifier.padding(vertical = Space.m), verticalArrangement = Arrangement.spacedBy(Space.s)) {
                    val shape = editor?.outline?.let { PhotoOutline.shape(it) }
                    when {
                        step == PHOTO_STEP_PHOTO -> if (editor != null && editor!!.outline.taps.isNotEmpty()) PrimaryButton(stringResource(R.string.photo_keep), onClick = { step = PHOTO_STEP_TAP })
                        step == PHOTO_STEP_TAP -> PrimaryButton(
                            stringResource(R.string.wiz_next), enabled = !busy && shape != null && shape !is OutlineShape.Invalid,
                            onClick = {
                                editor?.outline?.let { o ->
                                    act {
                                        // Which readings were already taken is known only with the project open.
                                        val id = projectId
                                        if (id != null && latest.project?.id != id && !tell(UserEvent.OpenProject(id))) return@act
                                        val saved = latest.outline?.takeIf { id != null && latest.project?.id == id }
                                        val again = readingsToRetake(saved?.outline, saved?.evaluation?.needs.orEmpty(), o)
                                        // The session refuses such a save on its own; asking first lets the user keep the readings and put the points back.
                                        if (again.isNotEmpty()) retake = again else if (save(o)) step = PHOTO_STEP_READINGS
                                    }
                                }
                            },
                        )
                        step == PHOTO_STEP_READINGS && capturing != null -> PrimaryButton(stringResource(R.string.photo_cap_back), onClick = { capturing = null; message = null })
                        step == PHOTO_STEP_READINGS -> PrimaryButton(stringResource(R.string.wiz_next), onClick = { message = null; step = PHOTO_STEP_MAKE })
                        else -> PrimaryButton(
                            stringResource(if (state.export.running) R.string.photo_working else R.string.photo_make), enabled = !busy && !state.export.running,
                            onClick = {
                                act {
                                    // The session refuses while a reading is missing or not confirmed, or a check fails, and says why (ADR-0018 decision 7).
                                    when (val r = send(UserEvent.Export(ExportRequest()))) {
                                        is CommandResult.Rejected -> message = r.reasons.filter { it.isNotBlank() }.joinToString("\n").ifEmpty { makeFailed }
                                        is CommandResult.Done -> { PhotoMemory.clear(); onMade() }
                                    }
                                }
                            },
                        )
                    }
                    if (step > PHOTO_STEP_PHOTO && capturing == null) SecondaryButton(stringResource(R.string.wiz_back), onClick = { message = null; step -= 1 }, enabled = !busy)
                    Spacer(Modifier.height(Space.xs))
                }
            }
        }
        retake?.let { kinds ->
            AlertDialog(
                onDismissRequest = { retake = null },
                title = { Text(stringResource(R.string.photo_retake_title)) },
                text = {
                    Text(stringResource(when { kinds.size > 1 -> R.string.photo_retake_both; kinds.first() == NeedKind.FIRST_SIDE -> R.string.photo_retake_a; else -> R.string.photo_retake_b }))
                },
                confirmButton = {
                    TextButton(onClick = { retake = null; editor?.outline?.let { o -> act { if (save(o, retakeMoved = true)) step = PHOTO_STEP_READINGS } } }) { Text(stringResource(R.string.photo_retake_confirm)) }
                },
                dismissButton = { TextButton(onClick = { retake = null }) { Text(stringResource(R.string.photo_retake_keep)) } },
            )
        }
    }
}

/** Asked before a "Photograph something" in progress, with points or changes that are in no project, is replaced by opening a saved one. */
@Composable
fun ReplacePhotoDraftDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.photo_replace_title)) },
        text = { Text(stringResource(R.string.photo_replace_body)) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(R.string.photo_replace_confirm)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.photo_replace_keep)) } },
    )
}

// ------------------------------------------------------------------ step 1: the photo

@Composable
private fun PhotoStep(points: Int, hasPicture: Boolean, onPicture: (Bitmap) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val file = remember { File(context.cacheDir, "photo/outline.jpg") }
    // The camera's file is deleted as soon as it has been read into memory, and again when this step leaves.
    DisposableEffect(Unit) { onDispose { file.delete() } }
    var working by remember { mutableStateOf(false) }
    var launching by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    val badPhoto = stringResource(R.string.phone_lookup_bad_photo)
    val noCamera = stringResource(R.string.phone_lookup_no_camera)
    val denied = stringResource(R.string.projects_photo_denied)

    fun read(source: () -> ImageDecoder.Source, after: () -> Unit) {
        working = true; note = null
        scope.launch {
            val r = try {
                withContext(Dispatchers.Default) { decodeGray(source(), 1600) }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (_: Exception) { null } catch (_: OutOfMemoryError) { null } finally { after() }
            working = false
            if (r == null) note = badPhoto else onPicture(toBitmap(r.first, r.second, r.third))
        }
    }
    val take = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        launching = false
        if (!ok) file.delete() else read({ ImageDecoder.createSource(file) }) { file.delete() }
    }
    // The system picker hands over one picture the user chose; it needs no permission and nothing is copied to disk.
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        launching = false
        if (uri != null) read({ ImageDecoder.createSource(context.contentResolver, uri) }) {}
    }
    fun shoot() {
        if (launching) return
        launching = true; file.parentFile?.mkdirs(); file.delete()
        try { take.launch(FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)) }
        catch (_: ActivityNotFoundException) { launching = false; note = noCamera }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) shoot() else note = denied }

    LargeTitle(stringResource(R.string.photo_step_photo_title), subtitle = stringResource(R.string.photo_step_photo_body))
    if (points > 0) {
        Text(stringResource(if (hasPicture) R.string.photo_have_picture else R.string.photo_have_points_only, points), style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.photo_new_clears), style = MaterialTheme.typography.bodySmall)
    }
    SecondaryButton(stringResource(R.string.photo_take), enabled = !working && !launching, onClick = {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) shoot() else ask.launch(Manifest.permission.CAMERA)
    })
    SecondaryButton(stringResource(R.string.photo_pick), enabled = !working && !launching, onClick = {
        launching = true
        try { pick.launch("image/*") } catch (_: ActivityNotFoundException) { launching = false; note = badPhoto }
    })
    if (working) Text(stringResource(R.string.ask_app_working), style = MaterialTheme.typography.bodySmall)
    note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
}

// ------------------------------------------------------------------ step 2: tap the outline

private enum class TapMode(val label: Int, val mark: MarkKind?) {
    OUTLINE(R.string.photo_mode_outline, null), BACK(R.string.photo_mode_back, MarkKind.OPENING_BACK),
    SIDE(R.string.photo_mode_side, MarkKind.OPENING_SIDE), OUT(R.string.photo_mode_out, MarkKind.STANDS_OUT),
}

private fun markLabel(kind: MarkKind): Int = when (kind) {
    MarkKind.OPENING_BACK -> R.string.photo_mode_back; MarkKind.OPENING_SIDE -> R.string.photo_mode_side; MarkKind.STANDS_OUT -> R.string.photo_mode_out
}

@Composable
private fun shapeText(shape: OutlineShape): String = when (shape) {
    is OutlineShape.Invalid -> stringResource(R.string.photo_shape_none, shape.message)
    is OutlineShape.Box -> if (shape.roundedCorners == 0) stringResource(R.string.photo_shape_box_sharp) else stringResource(R.string.photo_shape_box_round, shape.roundedCorners)
    is OutlineShape.Polygon -> stringResource(R.string.photo_shape_polygon, shape.whyNotABox, shape.vertices.size)
}

@Composable
private fun TapStep(e: TapEditor, picture: Bitmap?, onAction: (TapAction) -> Unit) {
    val o = e.outline
    var mode by rememberSaveable { mutableStateOf(TapMode.OUTLINE) }
    var box by remember { mutableStateOf(IntSize.Zero) }
    var dragFrom by remember { mutableStateOf<Offset?>(null) }
    var dragTo by remember { mutableStateOf<Offset?>(null) }
    val hitPx = with(LocalDensity.current) { 24.dp.toPx() }
    val textPx = with(LocalDensity.current) { 14.dp.toPx() }
    val modeLabel = stringResource(R.string.photo_mode_label)
    val canvasLabel = stringResource(R.string.photo_canvas_label, o.taps.size, o.marks.size)
    val act by rememberUpdatedState(onAction)
    val shape = remember(o) { PhotoOutline.shape(o) }

    LargeTitle(stringResource(R.string.photo_step_tap_title), subtitle = stringResource(R.string.photo_step_tap_body))
    // Said before anything is tapped: a plug traced into the outline changes the edges the readings are taken on.
    Text(stringResource(R.string.photo_tap_body_only), style = MaterialTheme.typography.bodyMedium)
    Row(Modifier.horizontalScroll(rememberScrollState()).semantics { contentDescription = modeLabel }, horizontalArrangement = Arrangement.spacedBy(Space.s)) {
        TapMode.entries.forEach { m -> FilterChip(selected = mode == m, onClick = { mode = m }, label = { Text(stringResource(m.label)) }, modifier = Modifier.heightIn(min = 48.dp)) }
    }
    Text(stringResource(when (mode) { TapMode.OUTLINE -> R.string.photo_hint_outline; TapMode.OUT -> R.string.photo_hint_out; else -> R.string.photo_hint_mark }), style = MaterialTheme.typography.bodySmall)
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        // The whole picture is shown, as large as fits: at most the screen's width and 440 dp high, so the buttons below stay in reach.
        val ratio = o.imageWidth.toFloat() / o.imageHeight
        val w = if (maxWidth / ratio > 440.dp) 440.dp * ratio else maxWidth
        val img = remember(picture) { picture?.asImageBitmap() }
        val surface = MaterialTheme.colorScheme.surfaceVariant
        Canvas(
            Modifier.size(w, w / ratio).background(surface).semantics { contentDescription = canvasLabel }
                .pointerInput(o.imageWidth, o.imageHeight, mode) {
                    detectTapGestures { p ->
                        if (mode == TapMode.OUTLINE && size.width > 0) { val k = o.imageWidth.toDouble() / size.width; act(TapAction.Tap(OutlinePoint(p.x * k, p.y * k), hitPx * k)) }
                    }
                }
                .pointerInput(o.imageWidth, o.imageHeight, mode) {
                    fun k() = o.imageWidth.toDouble() / size.width.coerceAtLeast(1)
                    detectDragGestures(
                        onDragStart = { p -> if (mode == TapMode.OUTLINE) act(TapAction.BeginMove(OutlinePoint(p.x * k(), p.y * k()), hitPx * 1.5 * k())) else { dragFrom = p; dragTo = p } },
                        onDrag = { change, _ -> if (mode == TapMode.OUTLINE) act(TapAction.MoveTo(OutlinePoint(change.position.x * k(), change.position.y * k()))) else dragTo = change.position },
                        onDragEnd = {
                            val p = dragFrom; val q = dragTo; val kind = mode.mark
                            dragFrom = null; dragTo = null
                            if (mode == TapMode.OUTLINE) act(TapAction.EndMove)
                            if (p != null && q != null && kind != null) act(TapAction.AddMark(kind, OutlinePoint(p.x * k(), p.y * k()), OutlinePoint(q.x * k(), q.y * k())))
                        },
                        onDragCancel = { dragFrom = null; dragTo = null; if (mode == TapMode.OUTLINE) act(TapAction.EndMove) },
                    )
                },
        ) {
            if (img != null) drawImage(img, dstSize = IntSize(size.width.toInt(), size.height.toInt()))
            val k = size.width / o.imageWidth
            drawOutline(o.taps.map { Offset(it.x.toFloat() * k, it.y.toFloat() * k) }, e.selected, textPx)
            o.marks.forEachIndexed { i, m -> drawMark(Offset(m.a.x.toFloat() * k, m.a.y.toFloat() * k), Offset(m.b.x.toFloat() * k, m.b.y.toFloat() * k), (i + 1).toString(), textPx) }
            val p = dragFrom; val q = dragTo
            if (p != null && q != null) drawRect(Line, Offset(minOf(p.x, q.x), minOf(p.y, q.y)), Size(kotlin.math.abs(q.x - p.x), kotlin.math.abs(q.y - p.y)), style = Stroke(3f))
        }
    }
    if (picture == null) Text(stringResource(R.string.photo_no_picture), style = MaterialTheme.typography.bodySmall)
    // What the taps are read as, in words. A box is recognised by a heuristic with stated limits, so the user is asked to check the line.
    Text(shapeText(shape), style = MaterialTheme.typography.bodyMedium)
    e.selected?.takeIf { it in o.taps.indices }?.let { Text(stringResource(R.string.photo_selected, it + 1, o.taps.size), style = MaterialTheme.typography.bodySmall) }
    e.note?.let { n ->
        Text(stringResource(when (n) { TapNote.TOO_MANY_POINTS -> R.string.photo_note_too_many_points; TapNote.TOO_MANY_MARKS -> R.string.photo_note_too_many_marks; TapNote.MARK_TOO_SMALL -> R.string.photo_note_mark_small }), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
        TextButton(onClick = { onAction(TapAction.Undo) }, enabled = e.canUndo, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.photo_undo)) }
        TextButton(onClick = { onAction(TapAction.DeleteSelected) }, enabled = e.selected != null, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.photo_delete_point)) }
        TextButton(onClick = { onAction(TapAction.Clear) }, enabled = o.taps.isNotEmpty() || o.marks.isNotEmpty(), modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.photo_clear)) }
    }
    o.marks.forEachIndexed { i, m ->
        val deleteLabel = stringResource(R.string.photo_mark_delete_label, i + 1)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.photo_mark_row, i + 1, stringResource(markLabel(m.kind))), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = { onAction(TapAction.DeleteMark(i)) }, modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = deleteLabel }) { Text(stringResource(R.string.photo_mark_delete)) }
        }
    }
}

private fun textPaint(sizePx: Float, argb: Int) = Paint().apply { isAntiAlias = true; textSize = sizePx; color = argb; textAlign = Paint.Align.CENTER; isFakeBoldText = true }

/** A number or letter on a dark disc: readable on any photo, and a channel that is not colour. */
private fun DrawScope.label(text: String, at: Offset, textPx: Float) {
    drawCircle(Halo, textPx * 0.85f, at)
    drawContext.canvas.nativeCanvas.drawText(text, at.x, at.y + textPx * 0.35f, textPaint(textPx, android.graphics.Color.WHITE))
}

/** The outline as tapped: a closed line (dark under bright, so it shows on any photo), every point numbered, the highlighted one a square. */
private fun DrawScope.drawOutline(pts: List<Offset>, selected: Int?, textPx: Float, thick: Int? = null, thickLabel: String? = null, numbers: Boolean = true) {
    for (i in pts.indices) {
        if (pts.size < 2 || (pts.size == 2 && i == 1)) break
        val a = pts[i]; val b = pts[(i + 1) % pts.size]
        val wide = i == thick
        drawLine(Halo, a, b, if (wide) 16f else 8f); drawLine(Line, a, b, if (wide) 10f else 4f)
        if (wide && thickLabel != null) label(thickLabel, Offset((a.x + b.x) / 2, (a.y + b.y) / 2), textPx * 1.2f)
    }
    if (!numbers) return
    pts.forEachIndexed { i, p ->
        val r = textPx * 0.55f
        if (i == selected) { drawRect(Halo, Offset(p.x - r - 3, p.y - r - 3), Size(2 * r + 6, 2 * r + 6)); drawRect(Line, Offset(p.x - r, p.y - r), Size(2 * r, 2 * r)) }
        else { drawCircle(Halo, r + 3, p); drawCircle(Line, r, p) }
        label((i + 1).toString(), Offset(p.x + textPx * 1.3f, p.y - textPx * 1.3f), textPx * 0.8f)
    }
}

/** A marked feature: a dashed box (the outline is a solid line) with its number. */
private fun DrawScope.drawMark(a: Offset, b: Offset, text: String, textPx: Float) {
    val tl = Offset(minOf(a.x, b.x), minOf(a.y, b.y)); val sz = Size(kotlin.math.abs(b.x - a.x), kotlin.math.abs(b.y - a.y))
    drawRect(Halo, tl, sz, style = Stroke(7f))
    drawRect(MarkLine, tl, sz, style = Stroke(4f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(16f, 10f))))
    label(text, Offset(tl.x + sz.width / 2, tl.y + sz.height / 2), textPx * 0.9f)
}

// ------------------------------------------------------------------ step 3: the needs-a-reading list

@Composable
private fun needTitle(n: NeedItem, box: Boolean): String = when (n.kind) {
    NeedKind.FIRST_SIDE -> stringResource(if (box) R.string.photo_need_first_box else R.string.photo_need_first_poly)
    NeedKind.SECOND_SIDE -> stringResource(if (box) R.string.photo_need_second_box else R.string.photo_need_second_poly)
    NeedKind.HEIGHT -> stringResource(R.string.photo_need_height)
    NeedKind.STANDS_OUT -> stringResource(R.string.photo_need_out, (n.markIndex ?: 0) + 1)
}

/** A caliper reading is shown as it was read; a typed feature number as it was typed. Neither is rounded here. */
private fun readingText(mm: Double): String = mm.toString().removeSuffix(".0")

@Composable
private fun needState(n: NeedItem): String = when (n.state) {
    NeedState.MISSING -> stringResource(R.string.photo_state_missing)
    NeedState.NOT_CONFIRMED -> stringResource(if (n.kind == NeedKind.STANDS_OUT) R.string.photo_state_pending_typed_feature else R.string.photo_state_pending, readingText(n.valueMm ?: 0.0))
    NeedState.DONE -> stringResource(if (n.kind == NeedKind.STANDS_OUT) R.string.photo_state_done_typed_feature else R.string.photo_state_done, readingText(n.valueMm ?: 0.0))
}

@Composable
private fun Estimates(d: OutlineDerived?) {
    if (d == null) return
    val r = d.cornerRadiusMm
    val text = when {
        r != null && d.cornerRadiusAssumed -> stringResource(R.string.photo_est_sharp)
        r != null -> stringResource(R.string.photo_est_radius, estimateText(r))
        else -> stringResource(R.string.photo_est_size, estimateText(d.verticesMm.maxOf { it.x } - d.verticesMm.minOf { it.x }), estimateText(d.verticesMm.maxOf { it.y } - d.verticesMm.minOf { it.y }))
    }
    Text(text, style = MaterialTheme.typography.bodyMedium)
}

/** The outline was moved to meet the caliper readings by more than the silent limit: said in plain words with the numbers. Not an error. */
@Composable
private fun AdjustmentNoticeText(d: OutlineDerived?) {
    val n = adjustmentNotice(d?.adjustment) ?: return
    Text(stringResource(R.string.photo_adjust_title), style = MaterialTheme.typography.titleSmall)
    Text(
        when (n.kind) {
            AdjustmentNoticeKind.STRETCHED -> stringResource(R.string.photo_adjust_stretched, n.disagreement, n.stretch.orEmpty())
            AdjustmentNoticeKind.SQUEEZED -> stringResource(R.string.photo_adjust_squeezed, n.disagreement, n.stretch.orEmpty())
            AdjustmentNoticeKind.BOX -> stringResource(R.string.photo_adjust_box, n.disagreement)
        } + " " + stringResource(R.string.photo_adjust_why),
        style = MaterialTheme.typography.bodyMedium,
    )
}

@Composable
private fun Problems(problems: List<String>) {
    if (problems.isEmpty()) return
    Text(stringResource(R.string.photo_problems_title), style = MaterialTheme.typography.titleSmall)
    problems.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }
}

@Composable
private fun ReadingsStep(view: OutlineView, onOpen: (Int) -> Unit) {
    val ev = view.evaluation
    val box = ev.shape is OutlineShape.Box
    LargeTitle(stringResource(R.string.photo_step_readings_title), subtitle = stringResource(R.string.photo_step_readings_body))
    ev.needs.forEachIndexed { i, n -> ListCard(needTitle(n, box), needState(n), onClick = { onOpen(i) }) }
    val open = openNeeds(ev.needs)
    Text(if (open == 0) stringResource(R.string.photo_needs_all) else stringResource(R.string.photo_needs_open, open), style = MaterialTheme.typography.bodyMedium)
    Estimates(ev.derived)
    // Reasons beyond "a reading is missing" (the tilt check, a feature that does not fit) are said here, not only at the last step.
    if (open == 0) Problems(ev.problems)
}

@Composable
private fun OutlineDiagram(shape: OutlineShape, edge: Int?, letter: String) {
    val label = stringResource(R.string.photo_diagram_label, letter)
    val textPx = with(LocalDensity.current) { 14.dp.toPx() }
    val surface = MaterialTheme.colorScheme.surfaceVariant
    Canvas(Modifier.fillMaxWidth().height(200.dp).background(surface).semantics { contentDescription = label }) {
        val v = shape.vertices
        if (v.isEmpty()) return@Canvas
        val minX = v.minOf { it.x }; val maxX = v.maxOf { it.x }; val minY = v.minOf { it.y }; val maxY = v.maxOf { it.y }
        val pad = textPx * 2
        val k = minOf((size.width - 2 * pad) / (maxX - minX).coerceAtLeast(1.0), (size.height - 2 * pad) / (maxY - minY).coerceAtLeast(1.0)).toFloat()
        val ox = (size.width - (maxX - minX).toFloat() * k) / 2; val oy = (size.height - (maxY - minY).toFloat() * k) / 2
        drawOutline(v.map { Offset(ox + (it.x - minX).toFloat() * k, oy + (it.y - minY).toFloat() * k) }, null, textPx, thick = edge, thickLabel = letter, numbers = false)
    }
}

@Composable
private fun CaptureStep(
    state: SessionViewState, view: OutlineView, index: Int, busy: Boolean,
    onSend: (List<UserEvent>) -> Unit, onSelect: (PlanItemId) -> Unit, onSave: (TappedOutline) -> Unit,
) {
    val ev = view.evaluation
    val need = ev.needs[index]
    val box = ev.shape is OutlineShape.Box
    var typed by rememberSaveable(index) { mutableStateOf("") }
    LargeTitle(needTitle(need, box))

    if (need.kind == NeedKind.STANDS_OUT) {
        val mark = need.markIndex ?: return
        Text(stringResource(R.string.photo_cap_out, mark + 1), style = MaterialTheme.typography.bodyLarge)
        Text(stringResource(R.string.photo_cap_out_note), style = MaterialTheme.typography.bodySmall)
        // The text that waits for the one-line check that it is in millimetres (a number above the limit that needs the question).
        var asking by rememberSaveable(index) { mutableStateOf<String?>(null) }
        val checkAbove = limitText(CaseSketch.PROTRUSION_CHECK_ABOVE)
        val stored = need.valueMm
        if (stored != null && need.state == NeedState.DONE) Text(stringResource(R.string.photo_cap_done, readingText(stored)), style = MaterialTheme.typography.titleMedium)
        // Just typed, or stored earlier without the check (a project from before the check existed): asked here, never assumed.
        val toCheck = asking?.let(::typedMm) ?: stored?.takeIf { need.state == NeedState.NOT_CONFIRMED }
        if (toCheck != null) {
            Text(stringResource(R.string.photo_cap_out_check, readingText(toCheck), checkAbove), style = MaterialTheme.typography.titleMedium)
            SecondaryButton(stringResource(R.string.photo_cap_confirm), enabled = !busy, onClick = { onSave(withTypedOut(view.outline, mark, toCheck, confirmedMm = true)); asking = null; typed = "" })
            if (asking != null) SecondaryButton(stringResource(R.string.photo_cap_out_retype), enabled = !busy, onClick = { asking = null })
        }
        if (asking == null) {
            val entry = typedOut(typed)
            OutlinedTextField(typed, { typed = it.take(8) }, label = { Text(stringResource(R.string.photo_cap_field)) }, singleLine = true, isError = entry == TypedOut.OUT_OF_RANGE, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
            // A number outside the limits is refused here, where it is typed, with the limits said; it is not stored.
            if (entry == TypedOut.OUT_OF_RANGE) Text(stringResource(R.string.photo_cap_out_range, limitText(CaseSketch.MIN_PROTRUSION), limitText(CaseSketch.MAX_PROTRUSION)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            SecondaryButton(stringResource(R.string.photo_cap_use_typed), enabled = !busy && (entry == TypedOut.USE || entry == TypedOut.ASK_UNIT), onClick = {
                val mm = typedMm(typed) ?: return@SecondaryButton
                if (entry == TypedOut.ASK_UNIT) asking = typed else { onSave(withTypedOut(view.outline, mark, mm, confirmedMm = false)); typed = "" }
            })
        }
        return
    }

    val item: PlanItemId? = when (need.kind) { NeedKind.FIRST_SIDE -> view.firstItem; NeedKind.SECOND_SIDE -> view.secondItem; else -> view.heightItem }
    if (item == null) { Text(stringResource(R.string.photo_working)); return }
    // While this screen shows, the item is the one awaiting a reading, so a press of the caliper's own button lands here.
    LaunchedEffect(item) { onSelect(item) }
    val letter = sideLetter(need.kind)
    if (letter != null) OutlineDiagram(ev.shape, need.edge, letter)
    Text(
        stringResource(when (need.kind) {
            NeedKind.FIRST_SIDE -> if (box) R.string.photo_cap_first_box else R.string.photo_cap_first_poly
            NeedKind.SECOND_SIDE -> if (box) R.string.photo_cap_second_box else R.string.photo_cap_second_poly
            else -> R.string.photo_cap_height
        }),
        style = MaterialTheme.typography.bodyLarge,
    )
    val mine = state.captures.filter { it.planItemId == item }
    val confirmed = mine.lastOrNull { it.status == CaptureStatus.CONFIRMED }
    val pending = mine.lastOrNull { it.status == CaptureStatus.AWAITING_CONFIRMATION }
    when {
        confirmed != null -> {
            Text(stringResource(R.string.photo_cap_done, confirmed.valueText), style = MaterialTheme.typography.titleMedium)
            SecondaryButton(stringResource(R.string.photo_cap_again), enabled = !busy, onClick = { onSend(listOf(UserEvent.RetakeCapture(confirmed.id))) })
        }
        pending != null -> {
            Text(stringResource(R.string.photo_cap_pending, pending.valueText), style = MaterialTheme.typography.titleMedium)
            SecondaryButton(stringResource(R.string.photo_cap_confirm), enabled = !busy, onClick = { onSend(listOf(UserEvent.ConfirmCapture(pending.id))) })
            SecondaryButton(stringResource(R.string.photo_cap_retake), enabled = !busy, onClick = { onSend(listOf(UserEvent.RetakeCapture(pending.id))) })
        }
        else -> {
            OutlinedTextField(typed, { typed = it.take(10) }, label = { Text(stringResource(R.string.photo_cap_field)) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
            SecondaryButton(stringResource(R.string.photo_cap_use_typed), enabled = !busy && typed.isNotBlank(), onClick = { onSend(listOf(UserEvent.EnterManualReading(typed.trim().replace(',', '.'), item))); typed = "" })
            val caliper = state.instruments.filter { usable(it) && InstrumentCapability.LENGTH_SOURCE in it.capabilities }.maxByOrNull { it.live?.kind == "LIVE" }
            val live = caliper?.live?.takeIf { it.kind == "LIVE" }   // a value sent on a press is a reading already, not a live value
            if (caliper == null) Text(stringResource(R.string.photo_cap_no_caliper), style = MaterialTheme.typography.bodySmall)
            else {
                if (live != null) Text(stringResource(R.string.photo_cap_live, live.text, live.unit), style = MaterialTheme.typography.bodyMedium)
                SecondaryButton(stringResource(R.string.photo_cap_use_live), enabled = !busy && live != null, onClick = { onSend(listOf(UserEvent.SelectItem(item), UserEvent.CaptureLive(caliper.id))) })
            }
            // A reading that came in without a place (sent while another line was open, or with another jaw declared) is offered, never bound silently.
            state.captures.filter { it.status == CaptureStatus.NEEDS_ASSIGNMENT }.forEach { c ->
                Text(stringResource(R.string.photo_cap_loose, c.valueText), style = MaterialTheme.typography.bodyMedium)
                SecondaryButton(stringResource(R.string.photo_cap_use_loose, c.valueText), enabled = !busy, onClick = { onSend(listOf(UserEvent.AssignCapture(c.id, item))) })
            }
            // Only while this line has no reading: a reading belongs to the edge it was taken on.
            if (!box) TextButton(onClick = { onSave(withNextEdge(view.outline, ev.shape, need.kind == NeedKind.FIRST_SIDE)) }, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.photo_cap_other_edge)) }
        }
    }
}

// ------------------------------------------------------------------ step 4: make the case

@Composable
private fun MakeStep(view: OutlineView, state: SessionViewState) {
    val ev = view.evaluation
    LargeTitle(stringResource(R.string.photo_step_make_title), subtitle = stringResource(R.string.photo_step_make_body))
    Text(shapeText(ev.shape), style = MaterialTheme.typography.bodyMedium)
    val box = ev.shape is OutlineShape.Box
    ev.needs.forEach { n -> Text(needTitle(n, box) + ": " + needState(n), style = MaterialTheme.typography.bodyMedium) }
    Estimates(ev.derived)
    AdjustmentNoticeText(ev.derived)
    // A "sticks out" box that missed the edge by a few millimetres: the bulge is built at the nearest edge, and the user is told. Not an error.
    if (ev.nearMisses.isNotEmpty()) {
        Text(stringResource(R.string.photo_bump_notice_title), style = MaterialTheme.typography.titleSmall)
        ev.nearMisses.forEach { Text(plugNotice(it), style = MaterialTheme.typography.bodyMedium) }
    }
    Problems(ev.problems)
    Text(stringResource(R.string.photo_make_caveat), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (state.export.running) Text(stringResource(R.string.photo_working), style = MaterialTheme.typography.bodyMedium)
}
