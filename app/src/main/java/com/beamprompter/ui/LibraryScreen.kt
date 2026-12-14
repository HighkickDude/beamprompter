package com.beamprompter.ui

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.beamprompter.data.Project
import com.beamprompter.data.Script
import com.beamprompter.engine.ModelState
import com.beamprompter.engine.ScriptMarkup
import com.beamprompter.update.UpdateState
import java.text.DateFormat
import java.util.Date
import kotlin.math.ceil

private sealed interface LibraryDialog {
    data object NewProject : LibraryDialog
    data class RenameProject(val project: Project) : LibraryDialog
    data class DeleteProject(val project: Project, val scriptCount: Int) : LibraryDialog
    data class DeleteScript(val script: Script) : LibraryDialog
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    state: UiState,
    viewModel: AppViewModel,
    hasMicPermission: Boolean,
    onRequestMicPermission: () -> Unit
) {
    val context = LocalContext.current
    var dialog by remember { mutableStateOf<LibraryDialog?>(null) }
    // On a phone the editor takes the whole screen; this says whether it's open.
    var phoneEditorOpen by rememberSaveable { mutableStateOf(false) }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        val body = runCatching {
            context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
        }.getOrNull()
        if (body == null) viewModel.showMessage("Couldn't read that file.")
        else {
            viewModel.createScript(title = displayName(context, uri) ?: "", body = body)
            phoneEditorOpen = true
        }
    }

    val script = state.selectedScript

    Scaffold(
        modifier = Modifier.dismissKeyboardOnTapOutside(),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("BeamPrompter", fontWeight = FontWeight.Bold)
                        val (status, color) = speechStatus(state)
                        Text(status, style = MaterialTheme.typography.labelMedium, color = color, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                    }
                },
                actions = {
                    if (!hasMicPermission) {
                        TextButton(onClick = onRequestMicPermission) { Text("Grant Mic", color = BeamColors.Error) }
                    }
                    IconButton(onClick = viewModel::openSettings) {
                        Icon(Icons.Default.Settings, contentDescription = "Settings")
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = viewModel::openPrompter, enabled = script?.body?.isNotBlank() == true) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Prompt")
                    }
                    Spacer(Modifier.width(12.dp))
                }
            )
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            Column(Modifier.fillMaxSize()) {
                Banners(state, viewModel)
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    val wide = maxWidth >= 1000.dp
                    val phone = maxWidth < 700.dp
                    if (phone) {
                        if (phoneEditorOpen && script != null) {
                            BackHandler { phoneEditorOpen = false }
                            EditorPane(state, script, viewModel, Modifier.fillMaxSize(), onBack = { phoneEditorOpen = false })
                        } else {
                            ScriptsPane(
                                state = state,
                                showProjectPicker = true,
                                viewModel = viewModel,
                                onNewProject = { dialog = LibraryDialog.NewProject },
                                onImport = { filePicker.launch(arrayOf("text/*")) },
                                onDeleteScript = { dialog = LibraryDialog.DeleteScript(it) },
                                onOpenScript = { phoneEditorOpen = true },
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    } else Row(Modifier.fillMaxSize()) {
                        if (wide) {
                            ProjectsPane(
                                state = state,
                                onSelect = viewModel::selectProject,
                                onNew = { dialog = LibraryDialog.NewProject },
                                onRename = { dialog = LibraryDialog.RenameProject(it) },
                                onDelete = { dialog = LibraryDialog.DeleteProject(it, state.library.countIn(it.id)) },
                                modifier = Modifier.width(250.dp).fillMaxHeight()
                            )
                            VerticalDivider(color = BeamColors.Divider)
                        }
                        ScriptsPane(
                            state = state,
                            showProjectPicker = !wide,
                            viewModel = viewModel,
                            onNewProject = { dialog = LibraryDialog.NewProject },
                            onImport = { filePicker.launch(arrayOf("text/*")) },
                            onDeleteScript = { dialog = LibraryDialog.DeleteScript(it) },
                            modifier = Modifier.width(if (wide) 330.dp else 300.dp).fillMaxHeight()
                        )
                        VerticalDivider(color = BeamColors.Divider)
                        EditorPane(state, script, viewModel, Modifier.weight(1f).fillMaxHeight())
                    }
                }
            }
            state.message?.let { MessageSnackbar(it, viewModel::dismissMessage, Modifier.align(Alignment.BottomStart)) }
        }
    }

    when (val d = dialog) {
        LibraryDialog.NewProject -> NameDialog("New project", "", "Create", { viewModel.createProject(it); dialog = null }, { dialog = null })
        is LibraryDialog.RenameProject -> NameDialog("Rename project", d.project.name, "Rename",
            { viewModel.renameProject(d.project.id, it); dialog = null }, { dialog = null })
        is LibraryDialog.DeleteProject -> ConfirmDialog(
            title = "Delete “${d.project.name}”?",
            text = if (d.scriptCount == 0) "The project is empty." else "Its ${d.scriptCount} script(s) will be deleted too.",
            confirmLabel = "Delete",
            onConfirm = { viewModel.deleteProject(d.project.id); dialog = null },
            onDismiss = { dialog = null }
        )
        is LibraryDialog.DeleteScript -> ConfirmDialog(
            title = "Delete “${d.script.displayTitle}”?",
            text = "This can't be undone.",
            confirmLabel = "Delete",
            onConfirm = { viewModel.deleteScript(d.script.id); dialog = null },
            onDismiss = { dialog = null }
        )
        null -> Unit
    }
}

private fun speechStatus(state: UiState): Pair<String, Color> {
    val model = state.activeModelState
    return when {
        state.needsModelChoice -> "Pick a speech model for your language • see Settings" to BeamColors.Warn
        state.engine.ready -> "Offline ASR ready • ${state.engine.label}" to BeamColors.Ready
        state.engine.loading -> "Loading speech model…" to BeamColors.Warn
        model is ModelState.Downloading -> "Downloading speech model • ${(model.progress * 100).toInt()}%" to BeamColors.Warn
        state.engine.error != null -> "Speech model failed to load • fixed-speed mode still works" to BeamColors.Error
        model is ModelState.Failed -> "Speech model download failed • see Settings" to BeamColors.Error
        !state.hasToken -> "Voice sync needs a one-time setup • see Settings" to BeamColors.Warn
        else -> "Speech model not downloaded • see Settings" to BeamColors.Warn
    }
}

@Composable
private fun Banners(state: UiState, viewModel: AppViewModel) {
    val needsSetup = !state.hasToken && !state.engine.ready && !state.engine.loading
    val update = state.update
    when {
        needsSetup -> Banner(
            text = "One-time setup: add your GitHub token so BeamPrompter can download its speech model and future updates.",
            action = "Set up",
            onAction = viewModel::openSettings
        )
        state.needsModelChoice -> Banner(
            text = "Pick a speech model for the language you'll speak. Light models suit phones; heavy ones are the most accurate.",
            action = "Choose",
            onAction = viewModel::openSettings
        )
        update is UpdateState.ReadyToInstall -> Banner(
            text = "Build ${update.build.number} is ready to install.",
            action = if (state.canInstallUpdates) "Install now" else "Settings",
            onAction = if (state.canInstallUpdates) viewModel::installUpdate else viewModel::openSettings,
            icon = true
        )
        update is UpdateState.Available -> Banner(
            text = "Build ${update.build.number} is available.",
            action = "Download",
            onAction = viewModel::downloadUpdate,
            icon = true
        )
        update is UpdateState.Downloading -> Banner(
            text = "Downloading build ${update.build.number}… ${(update.progress * 100).toInt()}%",
            action = null,
            onAction = {},
            icon = true
        )
    }
}

@Composable
private fun Banner(text: String, action: String?, onAction: () -> Unit, icon: Boolean = false) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(BeamColors.Selected)
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon) {
            Icon(Icons.Default.SystemUpdate, contentDescription = null, tint = BeamColors.OnTonal, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
        }
        Text(text, color = BeamColors.OnTonal, fontSize = 14.sp, modifier = Modifier.weight(1f))
        action?.let { TextButton(onClick = onAction) { Text(it) } }
    }
}

/* ------------------------------------------------------------------------------------------ */
/* Projects                                                                                   */
/* ------------------------------------------------------------------------------------------ */

@Composable
private fun ProjectsPane(
    state: UiState,
    onSelect: (String) -> Unit,
    onNew: () -> Unit,
    onRename: (Project) -> Unit,
    onDelete: (Project) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier.background(BeamColors.Panel)) {
        PaneHeader("Projects") {
            IconButton(onClick = onNew) { Icon(Icons.Default.Add, contentDescription = "New project") }
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(8.dp)) {
            items(state.library.projects, key = { it.id }) { project ->
                val selected = project.id == state.selectedProjectId
                var menu by remember { mutableStateOf(false) }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (selected) BeamColors.Selected else Color.Transparent)
                        .clickable { onSelect(project.id) }
                        .padding(start = 12.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        if (selected) Icons.Default.FolderOpen else Icons.Default.Folder,
                        contentDescription = null,
                        tint = if (selected) BeamColors.Primary else BeamColors.Label,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        project.name,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text("${state.library.countIn(project.id)}", color = BeamColors.Label, fontSize = 13.sp)
                    Box {
                        IconButton(onClick = { menu = true }) {
                            Icon(Icons.Default.MoreVert, contentDescription = "Project options", tint = BeamColors.Label)
                        }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(
                                text = { Text("Rename") },
                                leadingIcon = { Icon(Icons.Default.Edit, null) },
                                onClick = { menu = false; onRename(project) }
                            )
                            DropdownMenuItem(
                                text = { Text("Delete") },
                                leadingIcon = { Icon(Icons.Default.Delete, null) },
                                enabled = state.library.projects.size > 1,
                                onClick = { menu = false; onDelete(project) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PaneHeader(title: String, actions: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().height(56.dp).padding(start = 20.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, fontWeight = FontWeight.SemiBold, color = Color.White, modifier = Modifier.weight(1f), maxLines = 1,
            overflow = TextOverflow.Ellipsis)
        actions()
    }
}

/* ------------------------------------------------------------------------------------------ */
/* Scripts                                                                                    */
/* ------------------------------------------------------------------------------------------ */

@Composable
private fun ScriptsPane(
    state: UiState,
    showProjectPicker: Boolean,
    viewModel: AppViewModel,
    onNewProject: () -> Unit,
    onImport: () -> Unit,
    onDeleteScript: (Script) -> Unit,
    modifier: Modifier = Modifier,
    onOpenScript: () -> Unit = {}
) {
    val project = state.library.project(state.selectedProjectId)
    val scripts = state.library.scriptsIn(state.selectedProjectId)
    Column(modifier) {
        if (showProjectPicker) {
            var open by remember { mutableStateOf(false) }
            Box {
                Row(
                    Modifier.fillMaxWidth().height(56.dp).clickable { open = true }.padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.FolderOpen, null, tint = BeamColors.Primary, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(project?.name ?: "", color = Color.White, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Icon(Icons.Default.ArrowDropDown, null)
                }
                DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                    state.library.projects.forEach { p ->
                        DropdownMenuItem(text = { Text("${p.name}  (${state.library.countIn(p.id)})") },
                            onClick = { open = false; viewModel.selectProject(p.id) })
                    }
                    HorizontalDivider()
                    DropdownMenuItem(text = { Text("New project…") }, leadingIcon = { Icon(Icons.Default.Add, null) },
                        onClick = { open = false; onNewProject() })
                }
            }
        } else {
            PaneHeader(project?.name ?: "Scripts")
        }

        Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = { viewModel.createScript(); onOpenScript() }, modifier = Modifier.weight(1f)) {
                Icon(Icons.Default.Add, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("New script")
            }
            TextButton(onClick = onImport) { Text("Import .txt") }
        }
        Spacer(Modifier.height(8.dp))

        if (scripts.isEmpty()) {
            Text(
                "No scripts in this project yet.",
                color = BeamColors.Label,
                modifier = Modifier.padding(20.dp)
            )
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(8.dp)) {
            items(scripts, key = { it.id }) { script ->
                ScriptRow(
                    script = script,
                    selected = script.id == state.selectedScriptId,
                    otherProjects = state.library.projects.filter { it.id != script.projectId },
                    wpm = state.settings.manualWpm,
                    onClick = { viewModel.selectScript(script.id); onOpenScript() },
                    onDuplicate = { viewModel.duplicateScript(script.id) },
                    onMove = { viewModel.moveScript(script.id, it) },
                    onDelete = { onDeleteScript(script) }
                )
            }
        }
    }
}

@Composable
private fun ScriptRow(
    script: Script,
    selected: Boolean,
    otherProjects: List<Project>,
    wpm: Int,
    onClick: () -> Unit,
    onDuplicate: () -> Unit,
    onMove: (String) -> Unit,
    onDelete: () -> Unit
) {
    var menu by remember { mutableStateOf(false) }
    var moveMenu by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) BeamColors.Selected else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(start = 12.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Default.Description, null, tint = if (selected) BeamColors.Primary else BeamColors.Label,
            modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(script.displayTitle, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis,
                fontWeight = FontWeight.Medium)
            Text(
                "${script.wordCount} words · ${readingTime(script.wordCount, wpm)} · ${shortDate(script.updatedAt)}",
                color = BeamColors.Label, fontSize = 12.sp, maxLines = 1
            )
        }
        Box {
            IconButton(onClick = { menu = true }) {
                Icon(Icons.Default.MoreVert, contentDescription = "Script options", tint = BeamColors.Label)
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("Duplicate") }, leadingIcon = { Icon(Icons.Default.ContentCopy, null) },
                    onClick = { menu = false; onDuplicate() })
                if (otherProjects.isNotEmpty()) {
                    DropdownMenuItem(text = { Text("Move to…") }, leadingIcon = { Icon(Icons.AutoMirrored.Filled.DriveFileMove, null) },
                        onClick = { menu = false; moveMenu = true })
                }
                DropdownMenuItem(text = { Text("Delete") }, leadingIcon = { Icon(Icons.Default.Delete, null) },
                    onClick = { menu = false; onDelete() })
            }
            DropdownMenu(expanded = moveMenu, onDismissRequest = { moveMenu = false }) {
                otherProjects.forEach { p ->
                    DropdownMenuItem(text = { Text(p.name) }, leadingIcon = { Icon(Icons.Default.Folder, null) },
                        onClick = { moveMenu = false; onMove(p.id) })
                }
            }
        }
    }
}

/* ------------------------------------------------------------------------------------------ */
/* Editor                                                                                     */
/* ------------------------------------------------------------------------------------------ */

@Composable
private fun EditorPane(
    state: UiState,
    script: Script?,
    viewModel: AppViewModel,
    modifier: Modifier,
    onBack: (() -> Unit)? = null
) {
    if (script == null) {
        Column(modifier, verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Text("No script selected", color = BeamColors.Label)
            Spacer(Modifier.height(12.dp))
            FilledTonalButton(onClick = { viewModel.createScript() }) { Text("New script") }
        }
        return
    }

    // Local text state keeps typing smooth; every change is saved to the library.
    var title by remember(script.id) { mutableStateOf(TextFieldValue(script.title)) }
    var body by remember(script.id) { mutableStateOf(TextFieldValue(script.body)) }

    val cueHighlight = remember(state.settings.cueColor) { CueHighlight(Color(state.settings.cueColor)) }

    Column(modifier.padding(horizontal = if (onBack != null) 8.dp else 20.dp, vertical = 8.dp)) {
        if (onBack != null) {
            TextButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(state.library.project(script.projectId)?.name ?: "Scripts")
            }
        }
        val plainField = TextFieldDefaults.colors(
            focusedContainerColor = Color.Transparent,
            unfocusedContainerColor = Color.Transparent,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent
        )
        androidx.compose.material3.TextField(
            value = title,
            onValueChange = {
                title = it
                viewModel.updateScriptTitle(script.id, it.text)
            },
            singleLine = true,
            placeholder = { Text(script.displayTitle.takeIf { script.title.isBlank() && script.body.isNotBlank() } ?: "Title", fontSize = 22.sp) },
            textStyle = MaterialTheme.typography.titleLarge.copy(fontSize = 22.sp, fontWeight = FontWeight.SemiBold),
            colors = plainField,
            modifier = Modifier.fillMaxWidth().textFieldZone()
        )
        Text(
            "${script.wordCount} words · about ${readingTime(script.wordCount, state.settings.manualWpm)} at ${state.settings.manualWpm} WPM" +
                " · text in [brackets] is a cue: shown in color, never spoken",
            color = BeamColors.Label,
            fontSize = 12.sp,
            modifier = Modifier.padding(start = 16.dp, bottom = 8.dp)
        )
        OutlinedTextField(
            value = body,
            onValueChange = {
                body = it
                viewModel.updateScriptBody(script.id, it.text)
            },
            // The field draws its own rounded outline and fill, so nothing clips its corners.
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = BeamColors.Panel,
                unfocusedContainerColor = BeamColors.Panel
            ),
            modifier = Modifier.fillMaxSize().padding(bottom = 4.dp).textFieldZone(),
            visualTransformation = cueHighlight,
            textStyle = MaterialTheme.typography.bodyLarge.copy(fontSize = 20.sp, lineHeight = 30.sp),
            placeholder = { Text("Paste or type your script here…") }
        )
    }
}

/** Colors [bracketed cues] in the editor the way the prompter shows them. */
private class CueHighlight(private val color: Color) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val cues = ScriptMarkup.cueRanges(text.text)
        if (cues.isEmpty()) return TransformedText(text, OffsetMapping.Identity)
        val styled = buildAnnotatedString {
            append(text)
            cues.forEach { addStyle(SpanStyle(color = color), it.first, it.last + 1) }
        }
        return TransformedText(styled, OffsetMapping.Identity)
    }
}

private fun readingTime(words: Int, wpm: Int): String {
    val minutes = words.toFloat() / wpm.coerceAtLeast(1)
    return if (minutes < 1f) "${ceil(minutes * 60).toInt()} s" else "${ceil(minutes).toInt()} min"
}

private fun shortDate(millis: Long): String = DateFormat.getDateInstance(DateFormat.SHORT).format(Date(millis))

private fun displayName(context: Context, uri: Uri): String? = runCatching {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0)?.substringBeforeLast('.') else null
    }
}.getOrNull()
