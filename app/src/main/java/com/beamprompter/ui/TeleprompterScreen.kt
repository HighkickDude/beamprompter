package com.beamprompter.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Snackbar
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun TeleprompterApp(
    viewModel: TeleprompterViewModel,
    hasMicPermission: Boolean,
    onRequestMicPermission: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    BeamPrompterTheme {
        Surface(modifier = Modifier.fillMaxSize(), color = Color.Black) {
            when (state.mode) {
                AppMode.EDITOR -> ScriptEditorScreen(
                    state = state,
                    hasMicPermission = hasMicPermission,
                    onRequestMicPermission = onRequestMicPermission,
                    onScriptChanged = viewModel::updateScript,
                    onLaunchPrompter = viewModel::enterPrompterMode,
                    onDismissError = viewModel::dismissError
                )
                AppMode.PROMPTER -> PrompterViewportScreen(
                    state = state,
                    hasMicPermission = hasMicPermission,
                    onRequestMicPermission = onRequestMicPermission,
                    viewModel = viewModel
                )
            }
        }
    }
}

/* ------------------------------------------------------------------------------------------ */
/* Script editor                                                                              */
/* ------------------------------------------------------------------------------------------ */

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScriptEditorScreen(
    state: TeleprompterUiState,
    hasMicPermission: Boolean,
    onRequestMicPermission: () -> Unit,
    onScriptChanged: (String) -> Unit,
    onLaunchPrompter: () -> Unit,
    onDismissError: () -> Unit
) {
    val context = LocalContext.current
    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let {
            context.contentResolver.openInputStream(it)?.bufferedReader()?.use { reader ->
                onScriptChanged(reader.readText())
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("BeamPrompter", fontWeight = FontWeight.Bold)
                        val status = when {
                            state.isModelLoading -> "Loading offline speech model…"
                            state.isModelReady -> "Offline ASR ready • ${state.modelLabel} • ${state.tokens.size} words"
                            else -> "Speech model unavailable • manual speed mode only"
                        }
                        Text(
                            text = status,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (state.isModelReady) BeamColors.Ready else BeamColors.Warn
                        )
                    }
                },
                actions = {
                    if (!hasMicPermission) {
                        TextButton(onClick = onRequestMicPermission) {
                            Text("Grant Mic", color = BeamColors.Error)
                        }
                    }
                    TextButton(onClick = { filePicker.launch(arrayOf("text/plain")) }) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Import .txt")
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = onLaunchPrompter, enabled = state.script.isNotBlank()) {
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
            OutlinedTextField(
                value = state.script,
                onValueChange = onScriptChanged,
                modifier = Modifier.fillMaxSize().padding(16.dp),
                textStyle = LocalTextStyle.current.copy(fontSize = 20.sp, lineHeight = 30.sp),
                placeholder = { Text("Paste or import your script here...") }
            )
            state.errorMessage?.let { err -> ErrorSnackbar(err, onDismissError, Modifier.align(Alignment.BottomStart)) }
        }
    }
}

/* ------------------------------------------------------------------------------------------ */
/* Prompter                                                                                   */
/* ------------------------------------------------------------------------------------------ */

@Composable
private fun PrompterViewportScreen(
    state: TeleprompterUiState,
    hasMicPermission: Boolean,
    onRequestMicPermission: () -> Unit,
    viewModel: TeleprompterViewModel
) {
    var showHud by remember { mutableStateOf(true) }
    var showSettings by remember { mutableStateOf(false) }
    val scrollState = rememberScrollState()
    var textLayout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val focusRequester = remember { FocusRequester() }
    val density = LocalDensity.current

    val startOrStop: (Boolean) -> Unit = { withCountdown ->
        if (!hasMicPermission && state.syncMode == SyncMode.VOICE_SYNC && !state.isRunning) {
            onRequestMicPermission()
        } else {
            viewModel.toggleStartStop(withCountdown)
        }
    }

    LaunchedEffect(Unit) { focusRequester.requestFocus() }

    // Dim what has been read, highlight the current word, keep what's ahead crisp white.
    val styledScript = remember(state.script, state.tokens, state.activeWordIndex) {
        buildAnnotatedString {
            val active = state.tokens.getOrNull(state.activeWordIndex)
            if (active == null) {
                withStyle(SpanStyle(color = Color.White)) { append(state.script) }
            } else {
                val start = active.rawStart.coerceIn(0, state.script.length)
                val end = active.rawEnd.coerceIn(start, state.script.length)
                withStyle(SpanStyle(color = BeamColors.SpokenText)) { append(state.script.substring(0, start)) }
                withStyle(SpanStyle(color = BeamColors.ActiveWord, fontWeight = FontWeight.Bold)) {
                    append(state.script.substring(start, end))
                }
                withStyle(SpanStyle(color = Color.White)) { append(state.script.substring(end)) }
            }
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.Spacebar, Key.Enter, Key.NumPadEnter, Key.MediaPlayPause -> { startOrStop(false); true }
                    Key.DirectionDown, Key.PageDown, Key.VolumeDown -> { viewModel.nudgeWords(10); true }
                    Key.DirectionUp, Key.PageUp, Key.VolumeUp -> { viewModel.nudgeWords(-10); true }
                    Key.R -> { viewModel.resetToTop(); true }
                    else -> false
                }
            }
    ) {
        val viewportHeight = maxHeight
        val lineHeightSp = state.fontSizeSp * 1.38f
        val lineHeightDp = with(density) { lineHeightSp.sp.toDp() }
        // The middle of the active line sits exactly on the eye-line.
        val topSpacer = (viewportHeight * state.eyeLineRatio - lineHeightDp / 2).coerceAtLeast(0.dp)
        val bottomSpacer = viewportHeight - topSpacer

        // Glide the active line onto the eye-line.
        LaunchedEffect(state.activeWordIndex, textLayout) {
            val layout = textLayout ?: return@LaunchedEffect
            val token = state.tokens.getOrNull(state.activeWordIndex)
            val target = if (token == null) 0 else {
                val offset = token.rawStart.coerceIn(0, (layout.layoutInput.text.length - 1).coerceAtLeast(0))
                layout.getLineTop(layout.getLineForOffset(offset)).toInt()
            }
            scrollState.animateScrollTo(target, tween(durationMillis = 320, easing = FastOutSlowInEasing))
        }

        // 1. Mirrored viewport: script and eye-line markers, flipped for the beamsplitter glass.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = if (state.mirrorHorizontal) -1f else 1f
                    scaleY = if (state.mirrorVertical) -1f else 1f
                }
        ) {
            val marginPx = with(density) { state.horizontalMarginDp.dp.toPx() }
            val topSpacerPx = with(density) { topSpacer.toPx() }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
                    .pointerInput(state.script, marginPx, topSpacerPx) {
                        detectTapGestures(
                            onTap = { showHud = !showHud },
                            onLongPress = { pos ->
                                textLayout?.let { layout ->
                                    val local = pos - Offset(marginPx, topSpacerPx)
                                    if (local.y >= 0f) viewModel.jumpToCharOffset(layout.getOffsetForPosition(local))
                                }
                            }
                        )
                    }
                    .padding(horizontal = state.horizontalMarginDp.dp)
            ) {
                Spacer(Modifier.height(topSpacer))
                Text(
                    text = styledScript,
                    fontSize = state.fontSizeSp.sp,
                    lineHeight = lineHeightSp.sp,
                    onTextLayout = { textLayout = it },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(bottomSpacer))
            }

            EyeLineGuide(eyeLineRatio = state.eyeLineRatio, modifier = Modifier.fillMaxSize())
        }

        // 2. Countdown (mirrored too, so it reads correctly on the glass).
        if (state.countdownSeconds > 0) {
            Box(
                modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.65f)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = state.countdownSeconds.toString(),
                    fontSize = 140.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    modifier = Modifier.graphicsLayer {
                        scaleX = if (state.mirrorHorizontal) -1f else 1f
                        scaleY = if (state.mirrorVertical) -1f else 1f
                    }
                )
            }
        }

        // 3. Operator HUD, not mirrored, so it reads directly on the tablet.
        AnimatedVisibility(
            visible = showHud,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.78f))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f, fill = false)) {
                    IconButton(onClick = viewModel::exitPrompterMode) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to editor", tint = Color.White)
                    }
                    Box(
                        modifier = Modifier
                            .size((10 + state.micLevel * 12).dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    state.isRunning && state.syncMode == SyncMode.VOICE_SYNC -> BeamColors.Ready
                                    state.isRunning -> BeamColors.ActiveWord
                                    else -> Color.DarkGray
                                }
                            )
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = when {
                            state.syncMode == SyncMode.MANUAL_WPM -> "Manual ${state.manualWpm} WPM"
                            state.lastHeardText.isNotEmpty() -> "Heard: ${state.lastHeardText.takeLast(36)}"
                            else -> "Voice Sync Ready (Long-press word to jump)"
                        },
                        color = Color.LightGray,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (state.isRunning && state.syncMode == SyncMode.VOICE_SYNC && state.realTimeFactor > 0f) {
                        Spacer(Modifier.width(10.dp))
                        SpeedBadge(state.realTimeFactor)
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    MirrorChip("Mirror H", state.mirrorHorizontal, viewModel::toggleHorizontalMirror)
                    Spacer(Modifier.width(8.dp))
                    MirrorChip("Flip V", state.mirrorVertical, viewModel::toggleVerticalMirror)
                    Spacer(Modifier.width(8.dp))
                    IconButton(onClick = { showSettings = !showSettings }) {
                        Icon(Icons.Default.Tune, contentDescription = "Rig and text settings", tint = Color.White)
                    }
                }
            }
        }

        // Bottom playback bar
        AnimatedVisibility(
            visible = showHud,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Row(
                modifier = Modifier
                    .padding(bottom = 20.dp)
                    .clip(RoundedCornerShape(32.dp))
                    .background(BeamColors.HudPanel)
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                IconButton(onClick = viewModel::resetToTop) {
                    Icon(Icons.Default.RestartAlt, contentDescription = "Back to the top", tint = Color.White)
                }

                FilledTonalButton(onClick = {
                    viewModel.setSyncMode(
                        if (state.syncMode == SyncMode.VOICE_SYNC) SyncMode.MANUAL_WPM else SyncMode.VOICE_SYNC
                    )
                }) {
                    Icon(
                        imageVector = if (state.syncMode == SyncMode.VOICE_SYNC) Icons.Default.Mic else Icons.Default.Speed,
                        contentDescription = null
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(if (state.syncMode == SyncMode.VOICE_SYNC) "Voice" else "${state.manualWpm} WPM")
                }

                val active = state.isRunning || state.countdownSeconds > 0
                Button(
                    onClick = { startOrStop(!active) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (active) BeamColors.Stop else BeamColors.Go,
                        contentColor = Color.White
                    )
                ) {
                    Icon(if (active) Icons.Default.Stop else Icons.Default.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(if (active) "Stop" else "Start (3s)")
                }

                IconButton(onClick = { showHud = false }) {
                    Icon(Icons.Default.VisibilityOff, contentDescription = "Hide controls", tint = Color.LightGray)
                }
            }
        }

        // Framing & typography panel
        if (showSettings && showHud) {
            Card(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 68.dp, end = 16.dp)
                    .width(320.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xF018181B))
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Rig & Text Settings", fontWeight = FontWeight.Bold, color = Color.White)

                    SettingLabel("Font Size: ${state.fontSizeSp.toInt()} sp")
                    Slider(value = state.fontSizeSp, onValueChange = viewModel::setFontSize, valueRange = 28f..96f)

                    SettingLabel("Side Margins: ${state.horizontalMarginDp.toInt()} dp")
                    Slider(value = state.horizontalMarginDp, onValueChange = viewModel::setHorizontalMargin, valueRange = 16f..220f)

                    SettingLabel("Eye-Line Height: ${(state.eyeLineRatio * 100).toInt()}%")
                    Slider(value = state.eyeLineRatio, onValueChange = viewModel::setEyeLineRatio, valueRange = 0.15f..0.55f)

                    if (state.syncMode == SyncMode.MANUAL_WPM) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            SettingLabel("Manual Speed: ${state.manualWpm} WPM")
                            Row {
                                IconButton(onClick = { viewModel.adjustManualWpm(-10) }) {
                                    Icon(Icons.Default.Remove, contentDescription = "Slower", tint = Color.White)
                                }
                                IconButton(onClick = { viewModel.adjustManualWpm(10) }) {
                                    Icon(Icons.Default.Add, contentDescription = "Faster", tint = Color.White)
                                }
                            }
                        }
                    }
                }
            }
        }

        state.errorMessage?.let { err ->
            ErrorSnackbar(err, viewModel::dismissError, Modifier.align(Alignment.BottomStart))
        }
    }
}

/* ------------------------------------------------------------------------------------------ */
/* Pieces                                                                                     */
/* ------------------------------------------------------------------------------------------ */

@Composable
private fun MirrorChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        leadingIcon = if (selected) {
            { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp)) }
        } else null
    )
}

@Composable
private fun SettingLabel(text: String) {
    Text(text, color = Color.LightGray, fontSize = 13.sp)
}

/** Shows whether the model keeps up with speech: decode time divided by audio time. */
@Composable
private fun SpeedBadge(realTimeFactor: Float) {
    val color = when {
        realTimeFactor < 0.7f -> BeamColors.Ready
        realTimeFactor < 1.0f -> BeamColors.Warn
        else -> BeamColors.Error
    }
    Text(
        text = "RTF %.2f".format(realTimeFactor),
        color = color,
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(Color.White.copy(alpha = 0.08f))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    )
}

@Composable
private fun ErrorSnackbar(message: String, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    Snackbar(
        modifier = modifier.padding(16.dp).widthIn(max = 560.dp),
        action = { TextButton(onClick = onDismiss) { Text("Dismiss") } }
    ) {
        Text(message)
    }
}

@Composable
private fun EyeLineGuide(eyeLineRatio: Float, modifier: Modifier = Modifier) {
    val markerSizePx = with(LocalDensity.current) { 18.dp.toPx() }
    Canvas(modifier = modifier) {
        val y = size.height * eyeLineRatio

        drawLine(
            color = Color.Red.copy(alpha = 0.22f),
            start = Offset(0f, y),
            end = Offset(size.width, y),
            strokeWidth = 2f
        )
        val left = Path().apply {
            moveTo(0f, y - markerSizePx * 0.7f)
            lineTo(markerSizePx, y)
            lineTo(0f, y + markerSizePx * 0.7f)
            close()
        }
        drawPath(left, color = BeamColors.EyeLine)
        val right = Path().apply {
            moveTo(size.width, y - markerSizePx * 0.7f)
            lineTo(size.width - markerSizePx, y)
            lineTo(size.width, y + markerSizePx * 0.7f)
            close()
        }
        drawPath(right, color = BeamColors.EyeLine)
    }
}
