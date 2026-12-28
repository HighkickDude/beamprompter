package com.beamprompter.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.video.Recorder
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.beamprompter.data.EyeLineStyle
import com.beamprompter.data.FontChoice
import com.beamprompter.data.HighlightStyle
import com.beamprompter.data.MarkerShape
import com.beamprompter.data.MarkerSides
import com.beamprompter.data.PrompterSettings
import com.beamprompter.data.SyncMode
import com.beamprompter.data.TextAlignChoice
import com.beamprompter.engine.ScriptMarkup
import com.beamprompter.engine.ScriptToken

private val CondensedFamily = FontFamily(android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.NORMAL))

private fun FontChoice.family(): FontFamily = when (this) {
    FontChoice.SANS -> FontFamily.SansSerif
    FontChoice.CONDENSED -> CondensedFamily
    FontChoice.SERIF -> FontFamily.Serif
    FontChoice.MONO -> FontFamily.Monospace
}

private fun TextAlignChoice.toTextAlign() = when (this) {
    TextAlignChoice.LEFT -> TextAlign.Start
    TextAlignChoice.CENTER -> TextAlign.Center
    TextAlignChoice.JUSTIFY -> TextAlign.Justify
}

/** Upper-cases without changing the text's length, so word positions still line up. */
private fun upperSameLength(text: String) = String(CharArray(text.length) { text[it].uppercaseChar() })

/**
 * Builds the prompter text. Every style here leaves letter widths alone (no bold for the current
 * word), so a word being highlighted can never push the line's last word onto the next line.
 * [Bracketed cues] get their own color and are never waited for.
 */
private fun styledScript(
    text: String,
    cues: List<IntRange>,
    cueBlocks: List<IntRange>,
    tokens: List<ScriptToken>,
    activeIndex: Int,
    s: PrompterSettings
) = buildAnnotatedString {
    append(text)
    val textColor = Color(s.textColor)
    val active = tokens.getOrNull(activeIndex)
    val readUntil = active?.rawStart?.coerceIn(0, text.length) ?: 0
    if (readUntil > 0) addStyle(SpanStyle(color = textColor.copy(alpha = s.readTextOpacity)), 0, readUntil)

    val cueColor = Color(s.cueColor)
    val cueSize = (s.fontSizeSp * s.cueScale).sp
    cues.forEach { cue ->
        val read = cue.last < readUntil
        addStyle(
            SpanStyle(
                color = cueColor.copy(alpha = s.cueOpacity * if (read) s.readTextOpacity else 1f),
                fontSize = cueSize,
                fontStyle = if (s.cueItalic) FontStyle.Italic else FontStyle.Normal
            ),
            cue.first, cue.last + 1
        )
    }
    // Lines holding nothing but cues get a line height to match their smaller size.
    cueBlocks.forEach { block ->
        addStyle(ParagraphStyle(lineHeight = (s.fontSizeSp * s.cueScale * s.lineSpacing).sp), block.first, block.last + 1)
    }

    if (active != null) {
        val end = active.rawEnd.coerceIn(readUntil, text.length)
        val highlight = Color(s.highlightColor)
        val styles = s.highlightStyles
        val activeStyle = SpanStyle(
            color = if (HighlightStyle.COLOR in styles) highlight else textColor,
            background = if (HighlightStyle.BOX in styles) {
                // A solid-colored word on a box of the same color would vanish; tint the box lighter.
                highlight.copy(alpha = if (HighlightStyle.COLOR in styles) 0.22f else 0.35f)
            } else Color.Unspecified,
            textDecoration = if (HighlightStyle.UNDERLINE in styles) TextDecoration.Underline else null
        )
        addStyle(activeStyle, readUntil, end)
    }
}

@Composable
fun PrompterScreen(
    state: UiState,
    viewModel: AppViewModel,
    hasMicPermission: Boolean,
    onRequestMicPermission: () -> Unit
) {
    val context = LocalContext.current
    var camera by remember { mutableStateOf(false) }
    var recorder by remember { mutableStateOf<Recorder?>(null) }
    val permissionRequest = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        camera = missingCameraPermissions(context).isEmpty()
        if (!camera) viewModel.showMessage("To film, allow camera, microphone and any requested storage access in app settings.")
    }
    // Let people read directly from the display without changing their saved rig settings.
    val s = if (camera) state.settings.copy(
        mirrorHorizontal = false, mirrorVertical = false,
        syncMode = state.recordingMode ?: if (state.engine.ready) state.settings.syncMode else SyncMode.MANUAL_WPM
    ) else state.settings
    var showHud by remember { mutableStateOf(true) }
    var showSettings by remember { mutableStateOf(false) }
    val scrollState = rememberScrollState()
    var textLayout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val focusRequester = remember { FocusRequester() }
    val density = LocalDensity.current
    val counting = state.countdownRemaining > 0
    val active = state.isRunning || counting

    val startOrStop: () -> Unit = {
        when {
            active -> viewModel.stopPrompting()
            camera && recorder == null -> viewModel.showMessage("Wait for the camera preview before recording.")
            camera -> viewModel.toggleStartStop(recorder)
            !hasMicPermission && s.syncMode == SyncMode.VOICE_SYNC -> onRequestMicPermission()
            else -> viewModel.toggleStartStop()
        }
    }

    LaunchedEffect(Unit) { focusRequester.requestFocus() }

    // Scrolling the script by hand: touching or dragging immediately stops auto-scroll and pauses
    // voice sync / fixed speed so the prompter never fights your finger. Once the scroll comes to
    // rest, the word on the eye-line becomes the new position without snapping the screen away.
    var fingerDown by remember { mutableStateOf(false) }
    var userDragging by remember { mutableStateOf(false) }
    var ignoreNextTap by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var autoScrollJob by remember { mutableStateOf<Job?>(null) }
    val currentTokens by rememberUpdatedState(state.tokens)
    val currentWord by rememberUpdatedState(state.activeWordIndex)

    fun cancelAutoScroll() {
        autoScrollJob?.cancel()
        autoScrollJob = null
    }

    DisposableEffect(viewModel) {
        onDispose {
            cancelAutoScroll()
            viewModel.setUserScrolling(false)
        }
    }

    LaunchedEffect(scrollState) {
        scrollState.interactionSource.interactions.collectLatest { interaction ->
            when (interaction) {
                is DragInteraction.Start -> {
                    userDragging = true
                    cancelAutoScroll()
                    viewModel.setUserScrolling(true)
                }
                is DragInteraction.Stop, is DragInteraction.Cancel -> {
                    delay(60) // let any fling begin
                    while (true) {
                        snapshotFlow { !fingerDown && !scrollState.isScrollInProgress }.first { it }
                        delay(80) // keep manual mode across quick multi-swipes
                        if (!fingerDown && !scrollState.isScrollInProgress) break
                    }
                    val layout = textLayout
                    val targetWord = if (layout != null && layout.lineCount > 0) {
                        // The text starts at the eye-line, so the scroll position is the eye-line's height in the text.
                        val line = layout.getLineForVerticalPosition(scrollState.value.toFloat())
                        wordOnLine(currentTokens, layout.getLineStart(line), layout.getLineEnd(line), currentWord)
                    } else null
                    viewModel.finishUserScroll(targetWord)
                    userDragging = false
                }
            }
        }
    }

    val displayText = remember(state.promptText, s.allCaps) {
        if (s.allCaps) upperSameLength(state.promptText) else state.promptText
    }
    val cues = remember(displayText) { ScriptMarkup.cueRanges(displayText) }
    val shrinkCueLines = s.cueScale < 1f
    val cueBlocks = remember(displayText, cues, shrinkCueLines) {
        if (shrinkCueLines) cueOnlyBlocks(displayText, cues) else emptyList()
    }
    val layoutText = remember(displayText, cueBlocks) { withCueParagraphBreaks(displayText, cueBlocks) }
    val styled = remember(layoutText, cues, cueBlocks, state.tokens, state.activeWordIndex, s) {
        styledScript(layoutText, cues, cueBlocks, state.tokens, state.activeWordIndex, s)
    }
    val textStyle = remember(s) {
        TextStyle(
            color = Color(s.textColor),
            fontSize = s.fontSizeSp.sp,
            lineHeight = (s.fontSizeSp * s.lineSpacing).sp,
            letterSpacing = s.letterSpacingEm.em,
            fontFamily = s.font.family(),
            fontWeight = FontWeight(s.weight.weight),
            textAlign = s.textAlign.toTextAlign(),
            lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)
        )
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(s.backgroundColor))
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.Spacebar, Key.Enter, Key.NumPadEnter, Key.MediaPlayPause -> { startOrStop(); true }
                    Key.DirectionDown, Key.PageDown, Key.VolumeDown -> { viewModel.nudgeWords(10); true }
                    Key.DirectionUp, Key.PageUp, Key.VolumeUp -> { viewModel.nudgeWords(-10); true }
                    Key.R -> { viewModel.resetToTop(); true }
                    else -> false
                }
            }
    ) {
        val viewportHeight = maxHeight
        // Phones (and split-screen) get a slimmer HUD and a full-width settings sheet.
        val compact = maxWidth < 600.dp
        // The eye-line sits at this height; the text column starts there.
        val topSpacer = viewportHeight * s.eyeLineRatio
        // Always leave at least 200 dp for the text, however wide the margins are set.
        val margin = s.sideMarginDp.dp.coerceAtMost(((maxWidth - 200.dp) / 2).coerceAtLeast(0.dp))

        // Glide the middle of the active line onto the eye-line only on programmatic moves or
        // layout changes, never fighting a finger touch, drag, fling, or manual scroll placement.
        LaunchedEffect(state.autoScrollToken, textLayout?.size, textLayout?.lineCount, s.eyeLineRatio) {
            if (fingerDown || userDragging) return@LaunchedEffect
            val layout = textLayout ?: return@LaunchedEffect
            val token = state.tokens.getOrNull(state.activeWordIndex)
            val target = if (token == null || layout.lineCount == 0) 0 else {
                val offset = token.rawStart.coerceIn(0, (layout.layoutInput.text.length - 1).coerceAtLeast(0))
                val line = layout.getLineForOffset(offset)
                ((layout.getLineTop(line) + layout.getLineBottom(line)) / 2).toInt()
            }
            cancelAutoScroll()
            if (scrollState.value == target) return@LaunchedEffect
            autoScrollJob = scope.launch {
                scrollState.animateScrollTo(target, tween(durationMillis = s.scrollDurationMs, easing = FastOutSlowInEasing))
            }
        }

        if (camera) {
            SelfieCamera(onReady = { recorder = it }, onFailure = {
                viewModel.stopPrompting()
                camera = false
                viewModel.showMessage("Front camera unavailable. Close other camera apps or continue without recording.")
            })
            Box(Modifier.fillMaxSize().background(Color(s.backgroundColor).copy(alpha = 0.45f)))
        }

        // 1. Mirrored viewport: script, eye-line and progress, flipped for the beamsplitter glass.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = if (s.mirrorHorizontal) -1f else 1f
                    scaleY = if (s.mirrorVertical) -1f else 1f
                }
        ) {
            val marginPx = with(density) { margin.toPx() }
            val topSpacerPx = with(density) { topSpacer.toPx() }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(viewModel) {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                val pressed = event.changes.any { it.pressed }
                                if (pressed && !fingerDown) {
                                    // Catching a fling shouldn't register as a tap on a word below.
                                    ignoreNextTap = userDragging
                                    fingerDown = true
                                    cancelAutoScroll()
                                    viewModel.setUserScrolling(true)
                                } else if (!pressed && fingerDown) {
                                    fingerDown = false
                                    if (!userDragging) viewModel.setUserScrolling(false)
                                }
                            }
                        }
                    }
                    .verticalScroll(scrollState)
                    .pointerInput(displayText, marginPx, topSpacerPx) {
                        // Tap a word to carry on from it; tap beside the text, or long-press anywhere,
                        // to show or hide the controls.
                        detectTapGestures(
                            onTap = { pos ->
                                if (ignoreNextTap) {
                                    ignoreNextTap = false
                                    return@detectTapGestures
                                }
                                val word = textLayout?.let { layout ->
                                    val local = pos - Offset(marginPx, topSpacerPx)
                                    if (local.y < 0f || local.y > layout.size.height) return@let null
                                    val line = layout.getLineForVerticalPosition(local.y)
                                    val slop = 24.dp.toPx()
                                    if (local.x < layout.getLineLeft(line) - slop || local.x > layout.getLineRight(line) + slop) {
                                        return@let null
                                    }
                                    wordAtOrAfter(currentTokens, layout.getOffsetForPosition(local))
                                }
                                if (word != null) viewModel.jumpToWord(word) else showHud = !showHud
                            },
                            onLongPress = { showHud = !showHud }
                        )
                    }
                    .padding(horizontal = margin)
            ) {
                Spacer(Modifier.height(topSpacer))
                Text(
                    text = styled,
                    style = textStyle,
                    onTextLayout = { textLayout = it },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(viewportHeight))
            }

            EyeLineGuide(s, lineHeightPx = with(density) { (s.fontSizeSp * s.lineSpacing).sp.toPx() }, Modifier.fillMaxSize())

            if (s.showProgress && state.tokens.isNotEmpty()) {
                val progress = (state.activeWordIndex + 1f) / state.tokens.size
                Box(
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth(progress.coerceIn(0f, 1f))
                        .height(4.dp)
                        .background(Color(s.highlightColor).copy(alpha = 0.7f))
                )
            }
        }

        // 2. Countdown (mirrored too, so it reads correctly on the glass).
        if (counting) {
            Box(
                modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.65f)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = state.countdownRemaining.toString(),
                    fontSize = 140.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    modifier = Modifier.graphicsLayer {
                        scaleX = if (s.mirrorHorizontal) -1f else 1f
                        scaleY = if (s.mirrorVertical) -1f else 1f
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
                    .padding(horizontal = if (compact) 4.dp else 16.dp, vertical = if (compact) 4.dp else 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f, fill = false)) {
                    IconButton(onClick = viewModel::exitPrompter) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to scripts", tint = Color.White)
                    }
                    Box(
                        modifier = Modifier
                            .size((10 + state.micLevel * 12).dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    state.isRunning && s.syncMode == SyncMode.VOICE_SYNC -> BeamColors.Ready
                                    state.isRunning -> Color(s.highlightColor)
                                    else -> Color.DarkGray
                                }
                            )
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = when {
                            camera && recorder == null -> "Opening camera…"
                            camera && !active -> if (s.syncMode == SyncMode.MANUAL_WPM) "Camera • ${s.manualWpm} WPM" else "Camera • Voice sync"
                            s.syncMode == SyncMode.MANUAL_WPM -> "Fixed speed ${s.manualWpm} WPM"
                            state.lastHeardText.isNotEmpty() -> "Heard: ${state.lastHeardText.takeLast(36)}"
                            else -> "Voice sync ready • tap a word to start there"
                        },
                        color = Color.LightGray,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (state.isRunning && s.syncMode == SyncMode.VOICE_SYNC && state.realTimeFactor > 0f) {
                        Spacer(Modifier.width(10.dp))
                        SpeedBadge(state.realTimeFactor)
                    }
                    if (!compact) {
                        Spacer(Modifier.width(10.dp))
                        HudBadge("%d:%02d".format(state.elapsedSeconds / 60, state.elapsedSeconds % 60))
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (!compact && !camera) MirrorButtons(s, viewModel)
                    if (!active) {
                        IconButton(onClick = {
                            val missing = missingCameraPermissions(context)
                            if (camera) camera = false
                            else if (missing.isEmpty()) camera = true
                            else permissionRequest.launch(missing.toTypedArray())
                        }) {
                            Icon(
                                if (camera) Icons.Default.VideocamOff else Icons.Default.Videocam,
                                contentDescription = if (camera) "Turn off camera" else "Record yourself",
                                tint = if (camera) BeamColors.Stop else Color.White
                            )
                        }
                    }
                    IconButton(onClick = { showSettings = !showSettings }) {
                        Icon(Icons.Default.Tune, contentDescription = "Prompter settings", tint = Color.White)
                    }
                }
            }
        }

        if (state.videoStatus != VideoStatus.IDLE) {
            Text(
                when (state.videoStatus) {
                    VideoStatus.RECORDING -> "● REC %d:%02d".format(state.elapsedSeconds / 60, state.elapsedSeconds % 60)
                    VideoStatus.SAVING -> "Saving video…"
                    else -> "Starting camera…"
                },
                color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp,
                modifier = Modifier.align(Alignment.TopCenter)
                    .padding(top = if (!showHud) 12.dp else if (compact) 60.dp else 72.dp)
                    .background(BeamColors.Stop, RoundedCornerShape(16.dp))
                    .padding(horizontal = 12.dp, vertical = 5.dp)
            )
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
                    .padding(bottom = if (compact) 12.dp else 20.dp)
                    .clip(RoundedCornerShape(32.dp))
                    .background(BeamColors.HudPanel)
                    .padding(horizontal = if (compact) 8.dp else 20.dp, vertical = if (compact) 6.dp else 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 12.dp)
            ) {
                IconButton(onClick = viewModel::resetToTop) {
                    Icon(Icons.Default.RestartAlt, contentDescription = "Back to the top", tint = Color.White)
                }

                val toggleSync = {
                    if (camera && !state.engine.ready) viewModel.showMessage("Download a speech model in Settings for voice sync.")
                    else viewModel.setSyncMode(if (s.syncMode == SyncMode.VOICE_SYNC) SyncMode.MANUAL_WPM else SyncMode.VOICE_SYNC)
                }
                val syncIcon = if (s.syncMode == SyncMode.VOICE_SYNC) Icons.Default.Mic else Icons.Default.Speed
                val syncLabel = if (s.syncMode == SyncMode.VOICE_SYNC) "Voice" else "${s.manualWpm} WPM"
                if (compact) {
                    FilledTonalIconButton(onClick = toggleSync, enabled = !camera || !active) { Icon(syncIcon, contentDescription = "Scrolling: $syncLabel") }
                } else {
                    FilledTonalButton(onClick = toggleSync, enabled = !camera || !active) {
                        Icon(syncIcon, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(syncLabel)
                    }
                }

                Button(
                    onClick = startOrStop,
                    enabled = active || !camera || (recorder != null && state.videoStatus == VideoStatus.IDLE),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (active || camera) BeamColors.Stop else BeamColors.Go,
                        contentColor = Color.White
                    )
                ) {
                    Icon(if (active) Icons.Default.Stop else if (camera) Icons.Default.FiberManualRecord else Icons.Default.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        when {
                            active -> "Stop"
                            camera -> "Record"
                            s.countdownEnabled -> "Start (${s.countdownSeconds}s)"
                            else -> "Start"
                        }
                    )
                }

                IconButton(onClick = { showHud = false; showSettings = false }) {
                    Icon(Icons.Default.VisibilityOff, contentDescription = "Hide controls", tint = Color.LightGray)
                }
            }
        }

        // Settings side panel: changes show live on the script behind it.
        if (showSettings && showHud) {
            Column(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(
                        top = if (compact) 56.dp else 68.dp,
                        start = if (compact) 8.dp else 0.dp,
                        end = if (compact) 8.dp else 12.dp,
                        bottom = if (compact) 80.dp else 96.dp // clear of the playback bar
                    )
                    .then(if (compact) Modifier.fillMaxWidth() else Modifier.width(400.dp))
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xF2141416))
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 20.dp, end = 4.dp, top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Prompter settings", fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.weight(1f))
                    IconButton(onClick = { showSettings = false }) {
                        Icon(Icons.Default.Close, contentDescription = "Close settings", tint = Color.White)
                    }
                }
                Column(
                    Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(start = 20.dp, end = 20.dp, bottom = 20.dp)
                ) {
                    val update = viewModel::updateSettings
                    TextSettings(s, update)
                    LayoutSettings(s, update)
                    EyeLineSettings(s, update)
                    ColorSettings(s, update)
                    CueSettings(s, update)
                    if (!camera || !active) PlaybackSettings(s, update)
                    if (!camera || !active) MicrophoneSettings(state, viewModel)
                    if (!camera) MirrorSettings(s, update)
                }
            }
        }

        state.message?.let { MessageSnackbar(it, viewModel::dismissMessage, Modifier.align(Alignment.BottomStart)) }
    }
}

/* ------------------------------------------------------------------------------------------ */
/* Pieces                                                                                     */
/* ------------------------------------------------------------------------------------------ */

@Composable
private fun MirrorButtons(s: PrompterSettings, viewModel: AppViewModel) {
    MirrorChip("Mirror H", s.mirrorHorizontal) { viewModel.updateSettings { it.copy(mirrorHorizontal = !it.mirrorHorizontal) } }
    Spacer(Modifier.width(8.dp))
    MirrorChip("Flip V", s.mirrorVertical) { viewModel.updateSettings { it.copy(mirrorVertical = !it.mirrorVertical) } }
    Spacer(Modifier.width(8.dp))
}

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
private fun HudBadge(text: String, color: Color = Color.LightGray) {
    Text(
        text = text,
        color = color,
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(Color.White.copy(alpha = 0.08f))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    )
}

/** Shows whether the model keeps up with speech: decode time divided by audio time. */
@Composable
private fun SpeedBadge(realTimeFactor: Float) {
    val color = when {
        realTimeFactor < 0.7f -> BeamColors.Ready
        realTimeFactor < 1.0f -> BeamColors.Warn
        else -> BeamColors.Error
    }
    HudBadge("RTF %.2f".format(realTimeFactor), color)
}

/** The eye-line: a line and/or markers at the height of the camera lens, plus an optional reading band. */
@Composable
private fun EyeLineGuide(s: PrompterSettings, lineHeightPx: Float, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val markerPx = with(density) { s.markerSizeDp.dp.toPx() }
    val thicknessPx = with(density) { s.eyeLineThicknessDp.dp.toPx() }
    val color = Color(s.eyeLineColor)
    val showLine = s.eyeLineStyle == EyeLineStyle.LINE_AND_ARROWS || s.eyeLineStyle == EyeLineStyle.LINE
    val showMarkers = s.eyeLineStyle == EyeLineStyle.LINE_AND_ARROWS || s.eyeLineStyle == EyeLineStyle.ARROWS
    if (!showLine && !showMarkers && !s.readingBand) return

    Canvas(modifier = modifier) {
        val y = size.height * s.eyeLineRatio
        if (s.readingBand) {
            drawRect(
                color = color.copy(alpha = 0.10f),
                topLeft = Offset(0f, y - lineHeightPx / 2),
                size = Size(size.width, lineHeightPx)
            )
        }
        if (showLine) {
            // The line stops a little short of each marker (or of the screen edge when a side has no
            // marker), so it never runs through a marker or touches the edges.
            val gap = maxOf(with(density) { 6.dp.toPx() }, markerPx * 0.35f)
            val reach = markerReach(s.markerShape, markerPx)
            val leftMarker = showMarkers && s.markerSides != MarkerSides.RIGHT
            val rightMarker = showMarkers && s.markerSides != MarkerSides.LEFT
            val startX = (if (leftMarker) reach else 0f) + gap
            val endX = size.width - (if (rightMarker) reach else 0f) - gap
            if (endX > startX) drawLine(
                color = color.copy(alpha = s.eyeLineOpacity),
                start = Offset(startX, y),
                end = Offset(endX, y),
                strokeWidth = thicknessPx,
                cap = StrokeCap.Round,
                pathEffect = if (s.eyeLineDashed) PathEffect.dashPathEffect(floatArrayOf(thicknessPx * 6, thicknessPx * 4)) else null
            )
        }
        if (showMarkers) {
            if (s.markerSides != MarkerSides.RIGHT) drawMarker(s.markerShape, edgeX = 0f, inward = 1f, y, markerPx, color)
            if (s.markerSides != MarkerSides.LEFT) drawMarker(s.markerShape, edgeX = size.width, inward = -1f, y, markerPx, color)
        }
    }
}

/** How far a marker reaches in from the screen edge. */
private fun markerReach(shape: MarkerShape, sizePx: Float): Float = when (shape) {
    MarkerShape.TRIANGLE -> sizePx
    MarkerShape.CHEVRON -> sizePx + sizePx * 0.11f // half the stroke width past the tip
    MarkerShape.DOT -> sizePx // centre at 0.6, radius 0.4
    MarkerShape.BAR -> sizePx * 1.4f
}

/** Draws one marker at a screen edge; [inward] is +1 on the left edge and -1 on the right. */
private fun DrawScope.drawMarker(shape: MarkerShape, edgeX: Float, inward: Float, y: Float, sizePx: Float, color: Color) {
    when (shape) {
        MarkerShape.TRIANGLE -> drawPath(
            Path().apply {
                moveTo(edgeX, y - sizePx * 0.7f)
                lineTo(edgeX + inward * sizePx, y)
                lineTo(edgeX, y + sizePx * 0.7f)
                close()
            },
            color = color
        )
        MarkerShape.CHEVRON -> drawPath(
            Path().apply {
                moveTo(edgeX + inward * sizePx * 0.15f, y - sizePx * 0.6f)
                lineTo(edgeX + inward * sizePx, y)
                lineTo(edgeX + inward * sizePx * 0.15f, y + sizePx * 0.6f)
            },
            color = color,
            style = Stroke(width = sizePx * 0.22f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        MarkerShape.DOT -> drawCircle(color = color, radius = sizePx * 0.4f, center = Offset(edgeX + inward * sizePx * 0.6f, y))
        MarkerShape.BAR -> drawRect(
            color = color,
            topLeft = Offset(if (inward > 0) edgeX else edgeX - sizePx * 1.4f, y - sizePx * 0.15f),
            size = Size(sizePx * 1.4f, sizePx * 0.3f)
        )
    }
}
