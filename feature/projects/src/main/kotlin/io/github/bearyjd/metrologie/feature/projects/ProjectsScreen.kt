package io.github.bearyjd.metrologie.feature.projects

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import io.github.bearyjd.metrologie.ui.design.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.github.bearyjd.metrologie.core.model.ExportProfile
import io.github.bearyjd.metrologie.core.model.ModelStatus
import io.github.bearyjd.metrologie.session.CommandResult
import io.github.bearyjd.metrologie.session.DiscreteOption
import io.github.bearyjd.metrologie.session.ProjectListItem
import io.github.bearyjd.metrologie.session.SessionViewState
import io.github.bearyjd.metrologie.session.TemplateOption
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.combinedClickable
import io.github.bearyjd.metrologie.ui.design.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import io.github.bearyjd.metrologie.perception.shape.ShapeAnalysis
import io.github.bearyjd.metrologie.perception.fiducial.BoardDetector
import io.github.bearyjd.metrologie.perception.fiducial.BoardLayout
import io.github.bearyjd.metrologie.perception.fiducial.GrayImage
import io.github.bearyjd.metrologie.perception.fiducial.StageRectifier
import io.github.bearyjd.metrologie.perception.shape.RoughSizes
import androidx.compose.material3.Switch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import io.github.bearyjd.metrologie.perception.shape.ShapeProposer
import io.github.bearyjd.metrologie.session.UserEvent
import kotlinx.coroutines.launch
import okio.Path

/**
 * Project list, new-project flow, open/close, import and share. Renders [state] only; every change is a [UserEvent].
 *
 * Extra parameters have defaults so the agreed signature stays compatible:
 * [shareDestination] gives the place to write a package (the app owns the file system and picker; null = none),
 * [pickImportArchive] asks the app for a `.metrologie` file and calls back with its path.
 */
@Composable
public fun ProjectsScreen(
    state: SessionViewState,
    send: suspend (UserEvent) -> CommandResult,
    onOpenGuided: () -> Unit,
    /** Called just before [onOpenGuided] when the phone wizard finished; `typeOnly` is true when the user chose to type the numbers. */
    onWizardFinished: (typeOnly: Boolean) -> Unit = {},
    /** Saved wizard entries (LF-6), owned by the caller so they outlive this screen. */
    draft: WizardDraft = WizardDraft.EMPTY,
    onDraftChange: (WizardDraft) -> Unit = {},
    modifier: Modifier = Modifier,
    shareDestination: () -> Path? = { null },
    pickImportArchive: ((onPicked: (Path) -> Unit) -> Unit)? = null,
    phoneAssist: PhoneAssist? = null,
    openPhoneCase: Boolean = false,
    onPhoneCaseOpened: () -> Unit = {},
    /** Called when the wizard is closed without creating a project (Back, outside tap, Cancel); the draft handling is unchanged. */
    onPhoneCaseClosed: () -> Unit = {},
    /** Slot for the app's non-blocking Bluetooth permission prompt, shown on the wizard's caliper step. */
    bluetoothPrompt: @Composable () -> Unit = {},
    /** Saved entries of "Photograph something" (ADR-0018), owned by the caller so they outlive this screen. */
    photoDraft: PhotoDraft = PhotoDraft.EMPTY,
    onPhotoDraftChange: (PhotoDraft) -> Unit = {},
    /** True asks this screen to open "Photograph something" (from Home); [onPhotoOpened] acknowledges it. */
    openPhoto: Boolean = false,
    onPhotoOpened: () -> Unit = {},
    /** Called when "Photograph something" is closed without a case (Back, Start over). */
    onPhotoClosed: () -> Unit = {},
    /** Called when "Photograph something" made its case files: the app shows the result screen. */
    onCaseMade: () -> Unit = {},
    /** The dimensions whose readings "Photograph something" shows now; empty when it shows none or is closed. */
    onPhotoReadingsShown: (Set<io.github.bearyjd.metrologie.core.model.PlanItemId>) -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var showNew by remember { mutableStateOf(false) }
    var showPhone by rememberSaveable { mutableStateOf(false) }
    var confirmReplace by rememberSaveable { mutableStateOf(false) }
    fun beginFresh() { onDraftChange(WizardDraft.EMPTY); showPhone = true }
    fun startFresh() { if (draft.isEmpty) beginFresh() else confirmReplace = true }
    if (confirmReplace) ReplaceDraftDialog(onConfirm = { confirmReplace = false; beginFresh() }, onDismiss = { confirmReplace = false })
    androidx.compose.runtime.LaunchedEffect(openPhoneCase) { if (openPhoneCase) { showPhone = true; onPhoneCaseOpened() } }
    var showPhoto by rememberSaveable { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(openPhoto) { if (openPhoto) { showPhoto = true; onPhotoOpened() } }
    // A project opened from the list goes to the flow that made it: one with a tapped outline to "Photograph something" at its list of
    // readings, any other to the measure screen. Decided when the session shows the project as open, not from the state of the tap.
    var routeOpened by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmReplacePhoto by rememberSaveable { mutableStateOf(false) }
    fun openPhotoProject() {
        val o = state.outline; val id = state.project?.id
        if (o != null && id != null) { onPhotoDraftChange(PhotoDraft.forProject(o.outline, id)); showPhoto = true }
    }
    fun continueProject() {
        val id = state.project?.id
        if (state.outline == null || id == null) { onOpenGuided(); return }
        // A draft in progress is never replaced silently: its own project continues it, and work that is in no project is asked about.
        when (photoOpen(photoDraft, id)) {
            PhotoOpen.RESUME -> showPhoto = true
            PhotoOpen.REPLACE -> openPhotoProject()
            PhotoOpen.ASK -> confirmReplacePhoto = true
        }
    }
    if (confirmReplacePhoto) ReplacePhotoDraftDialog(onConfirm = { confirmReplacePhoto = false; openPhotoProject() }, onDismiss = { confirmReplacePhoto = false })
    androidx.compose.runtime.LaunchedEffect(routeOpened, state.project?.id) {
        if (routeOpened != null && state.project?.id == routeOpened) { routeOpened = null; continueProject() }
    }
    // The project whose saved sketch is being changed. Its id, so the screen never opens over another project.
    var sketchOf by rememberSaveable { mutableStateOf<String?>(null) }
    val sketchProject = editableSketchProject(state)
    androidx.compose.runtime.LaunchedEffect(sketchProject) { if (sketchOf != sketchProject) sketchOf = null }
    var showShare by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<ProjectListItem?>(null) }
    var deleting by remember { mutableStateOf<ProjectListItem?>(null) }
    val noDestination = stringResource(R.string.projects_share_no_destination)
    val importUnavailable = stringResource(R.string.projects_import_unavailable)

    fun run(event: UserEvent, onDone: (CommandResult) -> Unit = {}) {
        scope.launch {
            busy = true
            val r = try {
                send(event)
            } finally {
                busy = false
            }
            message = resultText(r)
            onDone(r)
        }
    }

    val rows = projectRows(state.projects, state.project, state.templates)
    LazyColumn(modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.projects_title), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                var topMenu by remember { mutableStateOf(false) }
                val topLabel = stringResource(R.string.projects_top_menu)
                Box {
                    TextButton(onClick = { topMenu = true }, enabled = !busy, modifier = Modifier.semantics { contentDescription = topLabel }) { Text("\u22EE") }
                    DropdownMenu(expanded = topMenu, onDismissRequest = { topMenu = false }) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.phone_case_button)) }, onClick = { topMenu = false; startFresh() })
                        DropdownMenuItem(text = { Text(stringResource(R.string.photo_button)) }, onClick = { topMenu = false; showPhoto = true })
                        DropdownMenuItem(text = { Text(stringResource(R.string.projects_new_other)) }, onClick = { topMenu = false; showNew = true })
                        DropdownMenuItem(text = { Text(stringResource(R.string.projects_import)) }, onClick = {
                            topMenu = false
                            if (pickImportArchive == null) message = importUnavailable
                            else pickImportArchive { path -> run(UserEvent.ImportPackage(path)) }
                        })
                    }
                }
            }
        }
        message?.let { m -> item { Text(m, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) } }
        state.export.lastShare?.let { s ->
            item {
                val removed = if (s.redactions.isEmpty()) stringResource(R.string.projects_share_removed_none)
                else stringResource(R.string.projects_share_removed, s.redactions.joinToString())
                Text(stringResource(R.string.projects_share_done, s.profile, s.archive) + "\n" + removed, style = MaterialTheme.typography.bodySmall)
            }
        }
        state.export.lastImport?.let { i ->
            item {
                val extra = buildString {
                    if (i.warnings.isNotEmpty()) append("\n").append(stringResource(R.string.projects_import_warnings, i.warnings.joinToString("; ")))
                    i.reason?.let { append("\n").append(stringResource(R.string.projects_import_reason, it)) }
                }
                Text(stringResource(R.string.projects_import_done, i.outcome) + extra, style = MaterialTheme.typography.bodySmall)
            }
        }
        if (rows.isEmpty()) {
            item { EmptyState(onPhone = { startFresh() }) }
        } else {
            items(rows, key = { it.project.id }) { row ->
                ProjectRowCard(
                    row, busy,
                    onOpen = { run(UserEvent.OpenProject(row.project.id)) { if (it.ok) routeOpened = row.project.id } },
                    onContinue = { continueProject() },
                    onSketch = if (offersSketch(state, row.project)) ({ sketchOf = row.project.id }) else null,
                    onShare = { showShare = true },
                    onClose = { run(UserEvent.CloseProject) },
                    status = state.project?.takeIf { it.id == row.project.id }?.status,
                    onRename = { renaming = row.project },
                    onDelete = { deleting = row.project },
                )
            }
        }
    }

    if (showNew) {
        NewProjectDialog(
            templates = state.templates,
            onDismiss = { showNew = false },
            onCreate = { request ->
                showNew = false
                run(UserEvent.CreateProject(request)) { if (it.ok) onOpenGuided() }
            },
        )
    }
    if (showPhone) {
        var connectError by remember { mutableStateOf<ConnectRefusal?>(null) }
        PhoneWizard(
            assist = phoneAssist,
            instruments = state.instruments,
            onScan = { run(UserEvent.RefreshInstruments) },
            // The wizard covers this screen's message line, so it shows a refusal itself.
            onConnect = { id -> connectError = null; run(UserEvent.ConnectInstrument(id)) { r -> if (r is CommandResult.Rejected) connectError = ConnectRefusal(id.v, r.reasons.joinToString("; ")) } },
            connectError = connectError,
            bluetoothPrompt = bluetoothPrompt,
            onDismiss = { showPhone = false; onPhoneCaseClosed() },
            draft = draft,
            onDraftChange = onDraftChange,
            onCancel = { onDraftChange(WizardDraft.EMPTY); showPhone = false; onPhoneCaseClosed() },
            onCreate = { request, sketch, typeOnly ->
                onDraftChange(WizardDraft.EMPTY)
                showPhone = false
                // One coroutine: create, then save the sketch, then open guided measuring, so the save has finished (and its result
                // is known) before the next screen. A rejected sketch is reported, not dropped; the project itself still exists.
                scope.launch {
                    busy = true
                    try {
                        val created = send(UserEvent.CreateProject(request))
                        message = resultText(created)
                        if (created.ok) {
                            // The photo sketch (ESTIMATED, PROPOSED, no uncertainty) goes into the new project; export checks it against the measured block.
                            if (sketch != null) {
                                val saved = send(UserEvent.SaveSketch(sketch))
                                if (!saved.ok) {
                                    // Stay on this screen (the project is open and shown above) so the failure stays readable; do not navigate away.
                                    message = resultText(saved)
                                    return@launch
                                }
                            }
                            onWizardFinished(typeOnly)
                            onOpenGuided()
                        }
                    } finally {
                        busy = false
                    }
                }
            },
        )
    }
    if (showPhoto) {
        PhotoFlow(
            state = state, send = send, draft = photoDraft, onDraftChange = onPhotoDraftChange,
            onDismiss = { showPhoto = false; onPhotoClosed() },
            onCancel = { onPhotoDraftChange(PhotoDraft.EMPTY); showPhoto = false; onPhotoClosed() },
            onMade = { onPhotoDraftChange(PhotoDraft.EMPTY); showPhoto = false; onCaseMade() },
            onReadingsShown = onPhotoReadingsShown,
        )
    }
    val savedSketch = state.sketch
    if (sketchOf != null && sketchOf == sketchProject && savedSketch != null) SketchEditScreen(
        savedSketch, state.sketchSize, send,
        onSaved = { sketchOf = null; message = it }, onClose = { sketchOf = null },
    )
    renaming?.let { p ->
        RenameDialog(p.title, onDismiss = { renaming = null }, onSave = { t -> renaming = null; run(UserEvent.RenameProject(p.id, t)) })
    }
    deleting?.let { p ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.projects_delete_title, p.title)) },
            text = { Text(stringResource(R.string.projects_delete_body)) },
            confirmButton = { TextButton(onClick = { deleting = null; run(UserEvent.DeleteProject(p.id)) }) { Text(stringResource(R.string.projects_delete_confirm)) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.projects_cancel)) } },
        )
    }
    if (showShare) {
        ShareDialog(
            onDismiss = { showShare = false },
            onShare = { profile ->
                showShare = false
                val dest = shareDestination()
                if (dest == null) message = noDestination else run(UserEvent.SharePackage(profile, dest))
            },
        )
    }
}

@Composable
private fun EmptyState(onPhone: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.projects_empty_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.projects_empty_body), style = MaterialTheme.typography.bodyMedium)
            Button(onClick = onPhone) { Text(stringResource(R.string.phone_case_button)) }
        }
    }
}

/** Enum names are shown as words; the status text proper (with "determined is not verified") lives in guidance. */
private fun statusWords(s: ModelStatus): String = s.name.lowercase().replace('_', ' ')

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ProjectRowCard(
    row: ProjectRow, busy: Boolean, status: ModelStatus?,
    /** Opens the saved sketch; null when this project has none that can be changed. */
    onSketch: (() -> Unit)?,
    onOpen: () -> Unit, onContinue: () -> Unit, onShare: () -> Unit, onClose: () -> Unit, onRename: () -> Unit, onDelete: () -> Unit,
) {
    val p = row.project
    var menu by remember { mutableStateOf(false) }
    val menuLabel = stringResource(R.string.projects_menu_label)
    val template = row.templateLabel ?: stringResource(R.string.projects_template_unknown)
    Card(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) { customActions = listOf(CustomAccessibilityAction(menuLabel) { if (!busy) { menu = true; true } else false }) }
            .combinedClickable(onLongClickLabel = menuLabel, onLongClick = { if (!busy) menu = true }, onClick = { if (!busy) { if (row.isOpen) onContinue() else onOpen() } }),
    ) {
        Row(Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(p.title, style = MaterialTheme.typography.titleSmall)
                Text(template + " \u00B7 " + WallTimeFormat.format(p.createdWall), style = MaterialTheme.typography.bodySmall)
                if (row.isOpen) {
                    val st = status?.let { stringResource(R.string.projects_status_label, statusWords(it)) }
                    Text(listOfNotNull(stringResource(R.string.projects_open_badge), st).joinToString(" \u00B7 "), style = MaterialTheme.typography.labelSmall)
                }
                if (p.synthetic) Text(stringResource(R.string.projects_synthetic_short), style = MaterialTheme.typography.labelSmall)
            }
            Box {
                TextButton(onClick = { menu = true }, enabled = !busy, modifier = Modifier.semantics { contentDescription = menuLabel }) { Text("\u22EE") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    if (row.isOpen) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.projects_continue_guided)) }, onClick = { menu = false; onContinue() })
                        if (onSketch != null) DropdownMenuItem(text = { Text(stringResource(R.string.sketch_edit_open)) }, onClick = { menu = false; onSketch() })
                        DropdownMenuItem(text = { Text(stringResource(R.string.projects_share)) }, onClick = { menu = false; onShare() })
                        DropdownMenuItem(text = { Text(stringResource(R.string.projects_close)) }, onClick = { menu = false; onClose() })
                    } else {
                        DropdownMenuItem(text = { Text(stringResource(R.string.projects_open)) }, onClick = { menu = false; onOpen() })
                    }
                    DropdownMenuItem(text = { Text(stringResource(R.string.projects_rename)) }, onClick = { menu = false; onRename() })
                    DropdownMenuItem(text = { Text(stringResource(R.string.projects_delete)) }, onClick = { menu = false; onDelete() })
                }
            }
        }
    }
}

@Composable
private fun NewProjectDialog(templates: List<TemplateOption>, onDismiss: () -> Unit, onCreate: (io.github.bearyjd.metrologie.session.NewProjectRequest) -> Unit) {
    var name by remember { mutableStateOf("") }
    var templateId by remember { mutableStateOf(selectedTemplate(templates, null)?.id) }
    val template = selectedTemplate(templates, templateId)
    var pendingDiscrete by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var suggestionSeq by remember { mutableStateOf(0) }
    var photoSizes by remember { mutableStateOf<RoughSizes?>(null) }
    var proposedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var useSizes by remember { mutableStateOf(true) }
    var discrete by remember(template?.id, suggestionSeq) { mutableStateOf(template?.let(::initialDiscrete)?.plus(pendingDiscrete.filterKeys { k -> template.discrete.any { it.key == k } }) ?: emptyMap()) }
    val priors = if (useSizes && photoSizes != null && template != null && template.id in proposedIds) PhotoPriors.forTemplate(template.id, photoSizes!!, discrete["nx"] ?: 2, discrete["ny"] ?: 2) else emptyMap()
    val request = buildRequest(name, template, discrete, priors)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.projects_new_title)) },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    OutlinedTextField(
                        value = name, onValueChange = { name = it.take(MAX_NAME_LENGTH) },
                        label = { Text(stringResource(R.string.projects_new_name)) },
                        placeholder = { Text(stringResource(R.string.projects_new_name_hint)) },
                        singleLine = true, modifier = Modifier.fillMaxWidth(),
                    )
                }
                item { Text(stringResource(R.string.projects_new_template), style = MaterialTheme.typography.titleSmall) }
                if (templates.isEmpty()) item { Text(stringResource(R.string.projects_new_template_empty)) }
                item { PhotoSuggest(templates, onOutcome = { sizes, ids -> photoSizes = sizes; proposedIds = ids; if (sizes != null) useSizes = true }) { id, nd -> templateId = id; pendingDiscrete = nd; suggestionSeq++ } }
                if (priors.isNotEmpty()) item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.projects_photo_sizes_title), style = MaterialTheme.typography.titleSmall)
                            Text(priors.entries.filter { it.key != "d" || priors.keys.none { k -> k.startsWith("d_") } }.groupBy { friendlyPrior(it.key) }.entries.joinToString("; ") { (label, es) -> "$label about ${es.first().value.mm.roundToInt()} mm" }, style = MaterialTheme.typography.bodySmall)
                            Text(stringResource(R.string.projects_photo_sizes_note), style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(checked = useSizes, onCheckedChange = { useSizes = it })
                    }
                }
                item {
                    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        templates.chunked(2).forEach { pair ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                pair.forEach { t -> TemplateCard(t, t.id == template?.id, Modifier.weight(1f)) { templateId = t.id; pendingDiscrete = emptyMap() } }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
                if (template != null && !template.exportable) item { Text(stringResource(R.string.projects_new_not_exportable), style = MaterialTheme.typography.bodySmall) }
                if (template != null && template.discrete.isNotEmpty()) {
                    item { Text(stringResource(R.string.projects_new_params), style = MaterialTheme.typography.titleSmall) }
                    item { Text(stringResource(R.string.projects_new_params_note), style = MaterialTheme.typography.bodySmall) }
                    items(template.discrete, key = { it.key }) { o ->
                        DiscreteRow(o, discrete[o.key] ?: o.default) { delta -> discrete = adjustDiscrete(template, discrete, o.key, delta) }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { request?.let(onCreate) }, enabled = request != null) { Text(stringResource(R.string.projects_new_create)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.projects_cancel)) } },
    )
}

@Composable
private fun DiscreteRow(option: DiscreteOption, value: Int, onDelta: (Int) -> Unit) {
    val dec = stringResource(R.string.projects_param_decrease, option.label)
    val inc = stringResource(R.string.projects_param_increase, option.label)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.projects_param_value, option.label, value), Modifier.weight(1f))
        OutlinedButton(onClick = { onDelta(-1) }, enabled = value > option.min, modifier = Modifier.semantics { contentDescription = dec }) { Text("-") }
        OutlinedButton(onClick = { onDelta(1) }, enabled = value < option.max, modifier = Modifier.semantics { contentDescription = inc }) { Text("+") }
    }
}

@Composable
private fun ShareDialog(onDismiss: () -> Unit, onShare: (ExportProfile) -> Unit) {
    var profile by remember { mutableStateOf(ExportProfile.SHARE) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.projects_share_title)) },
        text = {
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.projects_share_intro), style = MaterialTheme.typography.bodyMedium)
                shareProfiles.forEach { p ->
                    val title = stringResource(if (p == ExportProfile.FULL) R.string.projects_share_full else R.string.projects_share_share)
                    val body = stringResource(if (p == ExportProfile.FULL) R.string.projects_share_full_body else R.string.projects_share_share_body)
                    val selected = p == profile
                    val desc = stringResource(if (selected) R.string.projects_profile_selected else R.string.projects_profile_not_selected, title)
                    Row(
                        Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = { profile = p })
                            .semantics { contentDescription = desc },
                        verticalAlignment = Alignment.Top,
                    ) {
                        RadioButton(selected = selected, onClick = null)
                        Column(Modifier.padding(start = 8.dp)) {
                            Text(title, style = MaterialTheme.typography.titleSmall)
                            Text(body, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onShare(profile) }) { Text(stringResource(R.string.projects_share_go)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.projects_cancel)) } },
    )
}

// ------------------------------------------------------------------ previews

private val previewTemplates = listOf(
    TemplateOption("plate", "Plate with holes", listOf(DiscreteOption("nx", "Holes in x", 1, 4, 2), DiscreteOption("ny", "Holes in y", 1, 4, 2)), true),
    TemplateOption("block", "Rectangular block", exportable = true),
    TemplateOption("lbracket", "L-bracket", exportable = false),
)
private val previewProjects = listOf(
    ProjectListItem("p2", "Mounting plate", "plate", "2026-12-06 09:12", false),
    ProjectListItem("p1", "Spacer", "cylinder", "2026-12-05 17:40", true),
)

@Preview(showBackground = true, name = "Projects empty")
@Composable
private fun PreviewEmpty() {
    MaterialTheme { ProjectsScreen(SessionViewState.EMPTY.copy(templates = previewTemplates), { CommandResult.Done() }, {}) }
}

@Preview(showBackground = true, name = "Projects list with open project")
@Composable
private fun PreviewList() {
    MaterialTheme {
        ProjectsScreen(
            SessionViewState.EMPTY.copy(templates = previewTemplates, projects = previewProjects, project = previewProjects[0].copy(status = ModelStatus.DETERMINED_UNVERIFIED)),
            { CommandResult.Done() }, {},
        )
    }
}

@Composable
private fun TemplateCard(t: TemplateOption, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val border = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
    val desc = stringResource(if (selected) R.string.projects_profile_selected else R.string.projects_profile_not_selected, t.label)
    Column(
        modifier.border(if (selected) 3.dp else 1.dp, border, RoundedCornerShape(12.dp))
            .selectable(selected, role = Role.RadioButton, onClick = onClick).padding(8.dp).semantics { contentDescription = desc },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        TemplatePictogram(t.id, Modifier.fillMaxWidth().height(64.dp))
        Text(t.label, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
    }
}

/** Outline drawings of each template family; schematic, not to scale. */
@Composable
internal fun TemplatePictogram(id: String, modifier: Modifier = Modifier) {
    val ink = MaterialTheme.colorScheme.onSurface
    val soft = MaterialTheme.colorScheme.onSurfaceVariant
    Canvas(modifier) {
        val w = size.width; val h = size.height
        val cx = w / 2; val cy = h / 2
        val st = Stroke(width = 3f)
        val u = h / 2 * 0.9f
        when (id) {
            "plate_rect_holes" -> {
                drawRect(ink, Offset(cx - u * 1.5f, cy - u), Size(u * 3f, u * 2f), style = st)
                for (dx in listOf(-0.8f, 0.8f)) for (dy in listOf(-0.4f, 0.4f)) drawCircle(soft, u * 0.2f, Offset(cx + dx * u, cy + dy * u), style = st)
            }
            "block" -> drawRect(ink, Offset(cx - u * 1.3f, cy - u * 0.8f), Size(u * 2.6f, u * 1.6f), style = st)
            "cylinder" -> { drawCircle(ink, u * 0.9f, Offset(cx, cy), style = st) }
            "cylinder_hollow" -> { drawCircle(ink, u * 0.9f, Offset(cx, cy), style = st); drawCircle(soft, u * 0.4f, Offset(cx, cy), style = st) }
            "cylinder_hollow_blind" -> {
                drawRect(ink, Offset(cx - u * 1.4f, cy - u * 0.8f), Size(u * 2.8f, u * 1.6f), style = st)
                drawRect(soft, Offset(cx - u * 0.2f, cy - u * 0.4f), Size(u * 1.6f, u * 0.8f), style = st)
            }
            "stepped_shaft" -> {
                val p = androidx.compose.ui.graphics.Path().apply {
                    moveTo(cx - u * 1.6f, cy - u * 0.8f); lineTo(cx - u * 0.6f, cy - u * 0.8f); lineTo(cx - u * 0.6f, cy - u * 0.5f)
                    lineTo(cx + u * 0.4f, cy - u * 0.5f); lineTo(cx + u * 0.4f, cy - u * 0.25f); lineTo(cx + u * 1.6f, cy - u * 0.25f)
                    lineTo(cx + u * 1.6f, cy + u * 0.25f); lineTo(cx + u * 0.4f, cy + u * 0.25f); lineTo(cx + u * 0.4f, cy + u * 0.5f)
                    lineTo(cx - u * 0.6f, cy + u * 0.5f); lineTo(cx - u * 0.6f, cy + u * 0.8f); lineTo(cx - u * 1.6f, cy + u * 0.8f); close()
                }
                drawPath(p, ink, style = st)
            }
            "l_bracket" -> {
                val p = androidx.compose.ui.graphics.Path().apply {
                    moveTo(cx - u * 1.1f, cy - u); lineTo(cx - u * 0.4f, cy - u); lineTo(cx - u * 0.4f, cy + u * 0.3f)
                    lineTo(cx + u * 1.1f, cy + u * 0.3f); lineTo(cx + u * 1.1f, cy + u); lineTo(cx - u * 1.1f, cy + u); close()
                }
                drawPath(p, ink, style = st)
            }
            "slot_plate" -> {
                drawRect(ink, Offset(cx - u * 1.5f, cy - u), Size(u * 3f, u * 2f), style = st)
                drawRoundRect(soft, Offset(cx - u * 0.9f, cy - u * 0.2f), Size(u * 1.8f, u * 0.4f), CornerRadius(u * 0.2f), style = st)
            }
            else -> drawRect(ink, Offset(cx - u, cy - u * 0.7f), Size(u * 2f, u * 1.4f), style = st)
        }
    }
}

/** What one analysed photo gave: proposals, and (only with the stage board found) rough sizes. */
internal class PhotoOutcome(val analysis: ShapeAnalysis, val sizes: RoughSizes?, val boardFound: Boolean)

/**
 * Photo suggestion (ADR-0013): a full photo of the part on the stage board is analysed in memory, then deleted. With the board
 * found the part is rectified to a fixed scale (rough sizes become ESTIMATED priors); without it only the outline is judged.
 */
@Composable
private fun PhotoSuggest(templates: List<TemplateOption>, onOutcome: (RoughSizes?, Set<String>) -> Unit, onPick: (String, Map<String, Int>) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var result by remember { mutableStateOf<PhotoOutcome?>(null) }
    var denied by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    val file = remember { java.io.File(context.cacheDir, "photo/stage.jpg") }
    var capturing by remember { mutableStateOf(false) }
    // A photo left behind by an earlier crash or process death is removed on entry, and again when this section leaves.
    androidx.compose.runtime.DisposableEffect(Unit) { file.delete(); onDispose { file.delete() } }
    val take = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.TakePicture()) { ok ->
        capturing = false
        if (!ok) { file.delete(); return@rememberLauncherForActivityResult } // keep the previous suggestion
        working = true
        scope.launch {
            val r = try {
                withContext(kotlinx.coroutines.Dispatchers.Default) { analysePhoto(file) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) { null } catch (_: OutOfMemoryError) { null } finally { file.delete(); working = false }
            result = r ?: PhotoOutcome(ShapeAnalysis(emptyList(), null), null, false)
            onOutcome(r?.sizes, r?.analysis?.proposals?.map { it.templateId }?.toSet() ?: emptySet())
        }
    }
    fun launch() {
        if (capturing) return
        capturing = true
        file.parentFile?.mkdirs(); file.delete()
        take.launch(androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file))
    }
    val ask = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { ok -> denied = !ok; if (ok) launch() }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedButton(onClick = {
            val granted = androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED
            if (granted) launch() else ask.launch(android.Manifest.permission.CAMERA)
        }, enabled = !working && !capturing, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.projects_photo_button)) }
        Text(stringResource(R.string.projects_photo_hint), style = MaterialTheme.typography.bodySmall)
        if (denied) Text(stringResource(R.string.projects_photo_denied), style = MaterialTheme.typography.bodySmall)
        if (working) Text(stringResource(R.string.projects_photo_working), style = MaterialTheme.typography.bodySmall)
        result?.let { r ->
            val usable = r.analysis.proposals.filter { p -> templates.any { it.id == p.templateId } }
            if (r.boardFound && r.sizes == null) Text(stringResource(R.string.projects_photo_no_sizes), style = MaterialTheme.typography.bodySmall)
            if (!r.boardFound && (usable.isNotEmpty() || r.analysis.note != null)) Text(stringResource(R.string.projects_photo_no_board), style = MaterialTheme.typography.bodySmall)
            if (usable.isEmpty()) Text(r.analysis.note ?: stringResource(R.string.projects_photo_none), style = MaterialTheme.typography.bodySmall)
            else {
                Text(stringResource(R.string.projects_photo_caveat), style = MaterialTheme.typography.bodySmall)
                usable.forEach { p ->
                    val label = templates.first { it.id == p.templateId }.label
                    OutlinedButton(onClick = { onPick(p.templateId, p.discrete) }, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.projects_photo_use, label))
                            Text(p.reason, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                r.analysis.note?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}

/** Decodes [file] (EXIF orientation applied), looks for the stage board, and analyses the stage or, failing that, the whole picture. */
private fun analysePhoto(file: java.io.File): PhotoOutcome {
    val bmp = android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(file)) { decoder, info, _ ->
        decoder.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
        val long = maxOf(info.size.width, info.size.height)
        if (long > 1600) { val k = 1600f / long; decoder.setTargetSize((info.size.width * k).toInt(), (info.size.height * k).toInt()) }
    }
    val px = IntArray(bmp.width * bmp.height)
    bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
    val gray = ByteArray(px.size) { i -> val c = px[i]; (((c shr 16 and 0xFF) * 299 + (c shr 8 and 0xFF) * 587 + (c and 0xFF) * 114) / 1000).toByte() }
    val img = GrayImage(bmp.width, bmp.height, gray)
    val stage = BoardLayout.STAGE
    val rect = StageRectifier.rectify(stage, img, BoardDetector(stage).detectMarkers(img))
    if (rect != null) {
        val w = rect.image.width; val h = rect.image.height
        return PhotoOutcome(ShapeProposer.propose(rect.image.pixels, w, h), ShapeProposer.roughSizes(rect.image.pixels, w, h, rect.pxPerMm), true)
    }
    // No board: judge the outline of the whole picture at a small size (no scale, so no sizes).
    val k = 160f / maxOf(bmp.width, bmp.height)
    val small = if (k < 1f) android.graphics.Bitmap.createScaledBitmap(bmp, (bmp.width * k).toInt().coerceAtLeast(1), (bmp.height * k).toInt().coerceAtLeast(1), true) else bmp
    val sp = IntArray(small.width * small.height)
    small.getPixels(sp, 0, small.width, 0, 0, small.width, small.height)
    val sg = ByteArray(sp.size) { i -> val c = sp[i]; (((c shr 16 and 0xFF) * 299 + (c shr 8 and 0xFF) * 587 + (c and 0xFF) * 114) / 1000).toByte() }
    return PhotoOutcome(ShapeProposer.propose(sg, small.width, small.height), null, false)
}

@Composable
private fun RenameDialog(current: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.projects_rename)) },
        text = {
            OutlinedTextField(
                value = name, onValueChange = { name = it.take(MAX_NAME_LENGTH) },
                label = { Text(stringResource(R.string.projects_new_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = { TextButton(onClick = { onSave(normaliseName(name)) }, enabled = isValidName(name)) { Text(stringResource(R.string.projects_rename_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.projects_cancel)) } },
    )
}

private fun friendlyPrior(key: String): String = when {
    key == "L" -> "length"; key == "W" -> "width"; key == "D" -> "diameter"; key == "Di" -> "bore"
    key == "d" || key.startsWith("d_") -> "hole diameter"
    else -> key
}

internal fun fmtMm(v: Double): String = (kotlin.math.round(v * 100) / 100.0).toString().removeSuffix(".0")

/** Asked before a saved phone draft is thrown away by starting a new one. */
@Composable
fun ReplaceDraftDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.wiz_replace_title)) },
        text = { Text(stringResource(R.string.wiz_replace_body)) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(R.string.wiz_replace_confirm)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.wiz_replace_keep)) } },
    )
}
