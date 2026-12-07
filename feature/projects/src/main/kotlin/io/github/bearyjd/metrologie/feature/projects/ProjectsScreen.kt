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
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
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
    modifier: Modifier = Modifier,
    shareDestination: () -> Path? = { null },
    pickImportArchive: ((onPicked: (Path) -> Unit) -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var showNew by remember { mutableStateOf(false) }
    var showShare by remember { mutableStateOf(false) }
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
            Text(stringResource(R.string.projects_title), style = MaterialTheme.typography.headlineSmall)
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { showNew = true }, enabled = !busy) { Text(stringResource(R.string.projects_new)) }
                OutlinedButton(
                    onClick = {
                        if (pickImportArchive == null) message = importUnavailable
                        else pickImportArchive { path -> run(UserEvent.ImportPackage(path)) }
                    },
                    enabled = !busy,
                ) { Text(stringResource(R.string.projects_import)) }
            }
        }
        message?.let { m -> item { Text(m, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) } }
        state.project?.let { open ->
            item {
                OpenProjectCard(
                    open, busy,
                    onGuided = onOpenGuided,
                    onClose = { run(UserEvent.CloseProject) },
                    onShare = { showShare = true },
                )
            }
        }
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
            item { EmptyState() }
        } else {
            items(rows, key = { it.project.id }) { row ->
                ProjectRowCard(row, busy, onOpen = { run(UserEvent.OpenProject(row.project.id)) { if (it.ok) onOpenGuided() } })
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
private fun EmptyState() {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.projects_empty_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.projects_empty_body), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun OpenProjectCard(project: ProjectListItem, busy: Boolean, onGuided: () -> Unit, onClose: () -> Unit, onShare: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.projects_open_badge), style = MaterialTheme.typography.labelMedium)
            Text(project.title, style = MaterialTheme.typography.titleMedium)
            project.status?.let { Text(stringResource(R.string.projects_status_label, statusWords(it)), style = MaterialTheme.typography.bodySmall) }
            if (project.synthetic) Text(stringResource(R.string.projects_synthetic_badge), style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onGuided) { Text(stringResource(R.string.projects_continue_guided)) }
                OutlinedButton(onClick = onShare, enabled = !busy) { Text(stringResource(R.string.projects_share)) }
                TextButton(onClick = onClose, enabled = !busy) { Text(stringResource(R.string.projects_close)) }
            }
        }
    }
}

/** Enum names are shown as words; the status text proper (with "determined is not verified") lives in guidance. */
private fun statusWords(s: ModelStatus): String = s.name.lowercase().replace('_', ' ')

@Composable
private fun ProjectRowCard(row: ProjectRow, busy: Boolean, onOpen: () -> Unit) {
    val p = row.project
    val template = row.templateLabel ?: stringResource(R.string.projects_template_unknown)
    val desc = stringResource(R.string.projects_row_description, p.title, template)
    Card(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = desc }) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Text(p.title, style = MaterialTheme.typography.titleSmall)
                Text(template, style = MaterialTheme.typography.bodySmall)
                Text(stringResource(R.string.projects_created, p.createdWall), style = MaterialTheme.typography.bodySmall)
                if (p.synthetic) Text(stringResource(R.string.projects_synthetic_short), style = MaterialTheme.typography.labelSmall)
                if (row.isOpen) Text(stringResource(R.string.projects_open_badge), style = MaterialTheme.typography.labelSmall)
            }
            if (!row.isOpen) {
                val openDesc = stringResource(R.string.projects_row_open_description, p.title)
                OutlinedButton(
                    onClick = onOpen,
                    enabled = !busy,
                    modifier = Modifier.semantics { contentDescription = openDesc },
                ) { Text(stringResource(R.string.projects_open)) }
            }
        }
    }
}

@Composable
private fun NewProjectDialog(templates: List<TemplateOption>, onDismiss: () -> Unit, onCreate: (io.github.bearyjd.metrologie.session.NewProjectRequest) -> Unit) {
    var name by remember { mutableStateOf("") }
    var templateId by remember { mutableStateOf(selectedTemplate(templates, null)?.id) }
    val template = selectedTemplate(templates, templateId)
    var discrete by remember(template?.id) { mutableStateOf(template?.let(::initialDiscrete) ?: emptyMap()) }
    val request = buildRequest(name, template, discrete)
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
                item {
                    Column(Modifier.selectableGroup()) {
                        templates.forEach { t ->
                            Row(
                                Modifier.fillMaxWidth().selectable(t.id == template?.id, role = Role.RadioButton, onClick = { templateId = t.id }),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(selected = t.id == template?.id, onClick = null)
                                Text(t.label, Modifier.padding(start = 8.dp, top = 8.dp, bottom = 8.dp))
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
