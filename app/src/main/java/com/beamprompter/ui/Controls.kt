package com.beamprompter.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Snackbar
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** A titled group of settings; tap the title to fold or unfold it. */
@Composable
fun SettingsSection(
    title: String,
    initiallyExpanded: Boolean = true,
    summary: String? = null,
    content: @Composable () -> Unit
) {
    var expanded by rememberSaveable(title) { mutableStateOf(initiallyExpanded) }
    Column {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .clickable { expanded = !expanded }
                .padding(vertical = 12.dp, horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    title.uppercase(),
                    color = BeamColors.Primary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.sp
                )
                if (!expanded && summary != null) {
                    Text(summary, color = BeamColors.Label, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            FoldChevron(expanded, title)
        }
        AnimatedVisibility(visible = expanded, enter = FoldEnter, exit = FoldExit) {
            Column(Modifier.padding(start = 4.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                content()
            }
        }
        HorizontalDivider(color = BeamColors.Divider)
    }
}

// Folding: one short, eased motion. Height and fade move together; no spring overshoot or bounce.
private val FoldSpec = tween<IntSize>(durationMillis = 220, easing = FastOutSlowInEasing)
private val FoldEnter = expandVertically(FoldSpec, expandFrom = Alignment.Top) + fadeIn(tween(180, delayMillis = 40))
private val FoldExit = shrinkVertically(FoldSpec, shrinkTowards = Alignment.Top) + fadeOut(tween(120))

@Composable
private fun FoldChevron(expanded: Boolean, title: String) {
    val rotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(220, easing = FastOutSlowInEasing),
        label = "chevron"
    )
    Icon(
        Icons.Default.ExpandMore,
        contentDescription = if (expanded) "Collapse $title" else "Expand $title",
        tint = BeamColors.Label,
        modifier = Modifier.rotate(rotation)
    )
}

/** A smaller collapsible group inside a section. */
@Composable
fun SubSection(title: String, detail: String?, initiallyExpanded: Boolean = false, content: @Composable () -> Unit) {
    var expanded by rememberSaveable(title) { mutableStateOf(initiallyExpanded) }
    Column {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .clickable { expanded = !expanded }
                .padding(vertical = 8.dp, horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, color = Color.White, fontWeight = FontWeight.SemiBold)
                detail?.let { Text(it, color = BeamColors.Label, fontSize = 12.sp) }
            }
            FoldChevron(expanded, title)
        }
        AnimatedVisibility(visible = expanded, enter = FoldEnter, exit = FoldExit) {
            Column { content() }
        }
    }
}

/** Chips where any combination can be on, plus an "Off" chip that clears them all. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> MultiChoiceSetting(label: String, options: List<T>, selected: Set<T>, optionLabel: (T) -> String, onChange: (Set<T>) -> Unit) {
    Column(Modifier.padding(vertical = 4.dp)) {
        Text(label, color = BeamColors.Label, fontSize = 14.sp)
        Spacer(Modifier.height(4.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { option ->
                val on = option in selected
                FilterChip(
                    selected = on,
                    onClick = { onChange(if (on) selected - option else selected + option) },
                    label = { Text(optionLabel(option)) },
                    leadingIcon = if (on) {
                        { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                    } else null
                )
            }
            FilterChip(
                selected = selected.isEmpty(),
                onClick = { onChange(emptySet()) },
                label = { Text("Off") },
                leadingIcon = if (selected.isEmpty()) {
                    { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                } else null
            )
        }
    }
}

@Composable
fun SliderSetting(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
    steps: Int = 0
) {
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, color = BeamColors.Label, fontSize = 14.sp)
            Text(valueText, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        }
        Slider(value = value.coerceIn(range), onValueChange = onChange, valueRange = range, steps = steps)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> ChoiceSetting(label: String, options: List<T>, selected: T, optionLabel: (T) -> String, onSelect: (T) -> Unit) {
    Column(Modifier.padding(vertical = 4.dp)) {
        Text(label, color = BeamColors.Label, fontSize = 14.sp)
        Spacer(Modifier.height(4.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { option ->
                FilterChip(
                    selected = option == selected,
                    onClick = { onSelect(option) },
                    label = { Text(optionLabel(option)) },
                    leadingIcon = if (option == selected) {
                        { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                    } else null
                )
            }
        }
    }
}

@Composable
fun SwitchSetting(label: String, checked: Boolean, onChange: (Boolean) -> Unit, detail: String? = null) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onChange(!checked) }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, color = Color.White, fontSize = 14.sp)
            detail?.let { Text(it, color = BeamColors.Label, fontSize = 12.sp) }
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ColorSetting(label: String, colors: List<Long>, selected: Long, onSelect: (Long) -> Unit) {
    Column(Modifier.padding(vertical = 4.dp)) {
        Text(label, color = BeamColors.Label, fontSize = 14.sp)
        Spacer(Modifier.height(6.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            colors.forEach { argb ->
                val isSelected = argb == selected
                Box(
                    Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(Color(argb))
                        .border(
                            width = if (isSelected) 3.dp else 1.dp,
                            color = if (isSelected) BeamColors.Primary else Color.White.copy(alpha = 0.25f),
                            shape = CircleShape
                        )
                        .clickable { onSelect(argb) }
                )
            }
        }
    }
}

@Composable
fun LevelMeter(level: Float, modifier: Modifier = Modifier) {
    LinearProgressIndicator(
        progress = { level.coerceIn(0f, 1f) },
        modifier = modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
        color = if (level > 0.85f) BeamColors.Warn else BeamColors.Ready,
        trackColor = Color.White.copy(alpha = 0.1f)
    )
}

/** Asks for a name (new or renamed project or script). */
@Composable
fun NameDialog(title: String, initial: String, confirmLabel: String, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var value by remember { mutableStateOf(TextFieldValue(initial, TextRange(0, initial.length))) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (value.text.isNotBlank()) onConfirm(value.text) }),
                modifier = Modifier.focusRequester(focus)
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(value.text) }, enabled = value.text.isNotBlank()) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun ConfirmDialog(title: String, text: String, confirmLabel: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(confirmLabel, color = BeamColors.Error) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun MessageSnackbar(message: String, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    Snackbar(
        modifier = modifier.padding(16.dp).widthIn(max = 600.dp),
        action = { TextButton(onClick = onDismiss) { Text("Dismiss") } }
    ) {
        Text(message)
    }
}

@Composable
fun Hint(text: String) {
    Text(text, color = BeamColors.Label, style = MaterialTheme.typography.bodySmall)
}

/* Closing the on-screen keyboard when you tap outside a text field */

/** Where the text fields on screen are, in window coordinates. */
class TextFieldZones {
    internal val bounds = mutableMapOf<Any, Rect>()
}

private val sharedTextFieldZones = TextFieldZones()

/** Marks a text field: taps inside it keep the keyboard open. */
@Composable
fun Modifier.textFieldZone(): Modifier {
    val key = remember { Any() }
    DisposableEffect(key) { onDispose { sharedTextFieldZones.bounds.remove(key) } }
    return onGloballyPositioned { sharedTextFieldZones.bounds[key] = it.boundsInRoot() }
}

/** Put on a screen's root: touching anywhere but a text field closes the keyboard. */
@Composable
fun Modifier.dismissKeyboardOnTapOutside(): Modifier {
    val focusManager = LocalFocusManager.current
    val origin = remember { floatArrayOf(0f, 0f) }
    return this
        .onGloballyPositioned { coords ->
            val p = coords.positionInRoot()
            origin[0] = p.x
            origin[1] = p.y
        }
        .pointerInput(Unit) {
            awaitEachGesture {
                // Initial pass: see the touch before buttons and lists take it.
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                val p = Offset(down.position.x + origin[0], down.position.y + origin[1])
                if (sharedTextFieldZones.bounds.values.none { it.contains(p) }) focusManager.clearFocus()
            }
        }
}
