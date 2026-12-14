package com.beamprompter.ui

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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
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
    cues.forEach { cue ->
        val read = cue.last < readUntil
        addStyle(SpanStyle(color = if (read) cueColor.copy(alpha = s.readTextOpacity) else cueColor), cue.first, cue.last + 1)
    }

    if (active != null) {
        val end = active.rawEnd.coerceIn(readUntil, text.length)
        val highlight = Color(s.highlightColor)
        val activeStyle = when (s.highlightStyle) {
            HighlightStyle.COLOR -> SpanStyle(color = highlight)
            HighlightStyle.BOX -> SpanStyle(color = textColor, background = highlight.copy(alpha = 0.35f))
            HighlightStyle.UNDERLINE -> SpanStyle(color = highlight, textDecoration = TextDecoration.Underline)
            HighlightStyle.NONE -> SpanStyle(color = textColor)
        }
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
    val s = state.settings
    var showHud by remember { mutableStateOf(true) }
    var showSettings by remember { mutableStateOf(false) }
    val scrollState = rememberScrollState()
    var textLayout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val focusRequester = remember { FocusRequester() }
    val density = LocalDensity.current
    val counting = state.countdownRemaining > 0
    val active = state.isRunning || counting

    val startOrStop: () -> Unit = {
        if (!hasMicPermission && s.syncMode == SyncMode.VOICE_SYNC && !active) onRequestMicPermission()
        else viewModel.toggleStartStop()
    }

    LaunchedEffect(Unit) { focusRequester.requestFocus() }

    val displayText = remember(state.promptText, s.allCaps) {
        if (s.allCaps) upperSameLength(state.promptText) else state.promptText
    }
    val cues = remember(displayText) { ScriptMarkup.cueRanges(displayText) }
    val styled = remember(displayText, cues, state.tokens, state.activeWordIndex, s) {
        styledScript(displayText, cues, state.tokens, state.activeWordIndex, s)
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

        // Glide the middle of the active line onto the eye-line.
        LaunchedEffect(state.activeWordIndex, textLayout, s.eyeLineRatio) {
            val layout = textLayout ?: return@LaunchedEffect
            val token = state.tokens.getOrNull(state.activeWordIndex)
            val target = if (token == null || layout.lineCount == 0) 0 else {
                val offset = token.rawStart.coerceIn(0, (layout.layoutInput.text.length - 1).coerceAtLeast(0))
                val line = layout.getLineForOffset(offset)
                ((layout.getLineTop(line) + layout.getLineBottom(line)) / 2).toInt()
            }
            scrollState.animateScrollTo(target, tween(durationMillis = s.scrollDurationMs, easing = FastOutSlowInEasing))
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
                    .verticalScroll(scrollState)
                    .pointerInput(displayText, marginPx, topSpacerPx) {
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

            if (s.eyeLineStyle != EyeLineStyle.OFF) {
                EyeLineGuide(s.eyeLineRatio, showLine = s.eyeLineStyle == EyeLineStyle.LINE_AND_ARROWS, Modifier.fillMaxSize())
            }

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
                            s.syncMode == SyncMode.MANUAL_WPM -> "Fixed speed ${s.manualWpm} WPM"
                            state.lastHeardText.isNotEmpty() -> "Heard: ${state.lastHeardText.takeLast(36)}"
                            else -> "Voice sync ready • long-press a word to jump"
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
                    if (!compact) MirrorButtons(s, viewModel)
                    IconButton(onClick = { showSettings = !showSettings }) {
                        Icon(Icons.Default.Tune, contentDescription = "Prompter settings", tint = Color.White)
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
                    viewModel.setSyncMode(if (s.syncMode == SyncMode.VOICE_SYNC) SyncMode.MANUAL_WPM else SyncMode.VOICE_SYNC)
                }
                val syncIcon = if (s.syncMode == SyncMode.VOICE_SYNC) Icons.Default.Mic else Icons.Default.Speed
                val syncLabel = if (s.syncMode == SyncMode.VOICE_SYNC) "Voice" else "${s.manualWpm} WPM"
                if (compact) {
                    FilledTonalIconButton(onClick = toggleSync) { Icon(syncIcon, contentDescription = "Scrolling: $syncLabel") }
                } else {
                    FilledTonalButton(onClick = toggleSync) {
                        Icon(syncIcon, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(syncLabel)
                    }
                }

                Button(
                    onClick = startOrStop,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (active) BeamColors.Stop else BeamColors.Go,
                        contentColor = Color.White
                    )
                ) {
                    Icon(if (active) Icons.Default.Stop else Icons.Default.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        when {
                            active -> "Stop"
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
                    ColorSettings(s, update)
                    PlaybackSettings(s, update)
                    MicrophoneSettings(state, viewModel)
                    MirrorSettings(s, update)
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

@Composable
private fun EyeLineGuide(eyeLineRatio: Float, showLine: Boolean, modifier: Modifier = Modifier) {
    val markerSizePx = with(LocalDensity.current) { 18.dp.toPx() }
    Canvas(modifier = modifier) {
        val y = size.height * eyeLineRatio
        if (showLine) {
            drawLine(
                color = Color.Red.copy(alpha = 0.22f),
                start = Offset(0f, y),
                end = Offset(size.width, y),
                strokeWidth = 2f
            )
        }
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
