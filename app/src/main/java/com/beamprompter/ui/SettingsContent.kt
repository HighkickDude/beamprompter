package com.beamprompter.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.beamprompter.data.AudioSourceChoice
import com.beamprompter.data.EyeLineStyle
import com.beamprompter.data.FontChoice
import com.beamprompter.data.HighlightStyle
import com.beamprompter.data.MarkerShape
import com.beamprompter.data.MarkerSides
import com.beamprompter.data.PrompterSettings
import com.beamprompter.data.SyncMode
import com.beamprompter.data.TextAlignChoice
import com.beamprompter.data.WeightChoice
import com.beamprompter.engine.ModelCatalog
import com.beamprompter.engine.ModelSpec
import com.beamprompter.engine.ModelState
import com.beamprompter.engine.ModelTier
import com.beamprompter.update.UpdateState
import kotlin.math.roundToInt

/* ------------------------------------------------------------------------------------------ */
/* Prompter look & behaviour: shown in the prompter's side panel and on the Settings screen    */
/* ------------------------------------------------------------------------------------------ */

@Composable
fun TextSettings(s: PrompterSettings, update: ((PrompterSettings) -> PrompterSettings) -> Unit) {
    SettingsSection("Text", summary = "${s.fontSizeSp.roundToInt()} sp · ${s.font.label} · ${s.weight.label} · ${s.textAlign.label}") {
        SliderSetting("Font size", "${s.fontSizeSp.roundToInt()} sp", s.fontSizeSp, 24f..160f,
            { v -> update { it.copy(fontSizeSp = v.roundToInt().toFloat()) } })
        SliderSetting("Line spacing", "%.2f×".format(s.lineSpacing), s.lineSpacing, 1.0f..2.4f,
            { v -> update { it.copy(lineSpacing = (v * 20).roundToInt() / 20f) } })
        SliderSetting("Letter spacing", "%+.2f".format(s.letterSpacingEm), s.letterSpacingEm, -0.05f..0.25f,
            { v -> update { it.copy(letterSpacingEm = (v * 100).roundToInt() / 100f) } })
        ChoiceSetting("Font", FontChoice.entries, s.font, { it.label }) { v -> update { it.copy(font = v) } }
        ChoiceSetting("Weight", WeightChoice.entries, s.weight, { it.label }) { v -> update { it.copy(weight = v) } }
        ChoiceSetting("Alignment", TextAlignChoice.entries, s.textAlign, { it.label }) { v -> update { it.copy(textAlign = v) } }
        SwitchSetting("ALL CAPS", s.allCaps, { v -> update { it.copy(allCaps = v) } })
    }
}

@Composable
fun LayoutSettings(s: PrompterSettings, update: ((PrompterSettings) -> PrompterSettings) -> Unit) {
    SettingsSection("Layout", summary = "Margins ${s.sideMarginDp.roundToInt()} dp") {
        SliderSetting("Side margins", "${s.sideMarginDp.roundToInt()} dp", s.sideMarginDp, 0f..480f,
            { v -> update { it.copy(sideMarginDp = (v / 4).roundToInt() * 4f) } })
        SwitchSetting("Progress bar", s.showProgress, { v -> update { it.copy(showProgress = v) } },
            detail = "A thin bar along the bottom showing how far through the script you are")
    }
}

@Composable
fun EyeLineSettings(s: PrompterSettings, update: ((PrompterSettings) -> PrompterSettings) -> Unit) {
    SettingsSection("Eye-line", summary = "${(s.eyeLineRatio * 100).roundToInt()}% from the top · ${s.eyeLineStyle.label}") {
        SliderSetting("Height", "${(s.eyeLineRatio * 100).roundToInt()}% from the top", s.eyeLineRatio, 0.10f..0.80f,
            { v -> update { it.copy(eyeLineRatio = (v * 100).roundToInt() / 100f) } })
        Hint("Set it so the markers sit level with the camera lens. The line you're reading stays there.")
        ChoiceSetting("Show", EyeLineStyle.entries, s.eyeLineStyle, { it.label }) { v -> update { it.copy(eyeLineStyle = v) } }
        ColorSetting("Color", ColorPresets.eyeLine, s.eyeLineColor) { v -> update { it.copy(eyeLineColor = v) } }
        val markers = s.eyeLineStyle == EyeLineStyle.LINE_AND_ARROWS || s.eyeLineStyle == EyeLineStyle.ARROWS
        val line = s.eyeLineStyle == EyeLineStyle.LINE_AND_ARROWS || s.eyeLineStyle == EyeLineStyle.LINE
        if (markers) {
            ChoiceSetting("Marker shape", MarkerShape.entries, s.markerShape, { it.label }) { v -> update { it.copy(markerShape = v) } }
            ChoiceSetting("Markers on", MarkerSides.entries, s.markerSides, { it.label }) { v -> update { it.copy(markerSides = v) } }
            SliderSetting("Marker size", "${s.markerSizeDp.roundToInt()} dp", s.markerSizeDp, 8f..48f,
                { v -> update { it.copy(markerSizeDp = v.roundToInt().toFloat()) } })
        }
        if (line) {
            SliderSetting("Line thickness", "${s.eyeLineThicknessDp.roundToInt()} dp", s.eyeLineThicknessDp, 1f..8f,
                { v -> update { it.copy(eyeLineThicknessDp = v.roundToInt().toFloat()) } }, steps = 6)
            SliderSetting("Line strength", "${(s.eyeLineOpacity * 100).roundToInt()}%", s.eyeLineOpacity, 0.1f..1f,
                { v -> update { it.copy(eyeLineOpacity = (v * 20).roundToInt() / 20f) } })
            SwitchSetting("Dashed line", s.eyeLineDashed, { v -> update { it.copy(eyeLineDashed = v) } })
        }
        SwitchSetting("Reading band", s.readingBand, { v -> update { it.copy(readingBand = v) } },
            detail = "A faint band one line tall across the eye-line")
    }
}

@Composable
fun ColorSettings(s: PrompterSettings, update: ((PrompterSettings) -> PrompterSettings) -> Unit) {
    SettingsSection("Colors & highlight", summary = "Current word: " +
        (s.highlightStyles.sortedBy { it.ordinal }.joinToString(" + ") { it.label }.ifEmpty { "off" })) {
        ColorSetting("Text", ColorPresets.text, s.textColor) { v -> update { it.copy(textColor = v) } }
        ColorSetting("Background", ColorPresets.background, s.backgroundColor) { v -> update { it.copy(backgroundColor = v) } }
        MultiChoiceSetting("Current word", HighlightStyle.entries, s.highlightStyles, { it.label }) { v ->
            update { it.copy(highlightStyles = v) }
        }
        if (s.highlightStyles.isNotEmpty()) {
            ColorSetting("Highlight color", ColorPresets.highlight, s.highlightColor) { v -> update { it.copy(highlightColor = v) } }
        }
        SliderSetting("Already-read text", "${(s.readTextOpacity * 100).roundToInt()}%", s.readTextOpacity, 0.1f..1f,
            { v -> update { it.copy(readTextOpacity = (v * 20).roundToInt() / 20f) } })
    }
}

@Composable
fun CueSettings(s: PrompterSettings, update: ((PrompterSettings) -> PrompterSettings) -> Unit) {
    SettingsSection(
        "Cues",
        summary = "${(s.cueScale * 100).roundToInt()}% size" + (if (s.cueItalic) " · italic" else "")
    ) {
        Hint("Directions in square brackets, like [SMILE] or [PAUSE], are shown but never waited for.")
        SliderSetting("Size", "${(s.cueScale * 100).roundToInt()}% of the text", s.cueScale, 0.3f..1f,
            { v -> update { it.copy(cueScale = (v * 20).roundToInt() / 20f) } })
        Hint("A line that holds only a cue shrinks with it, so cues take less room between paragraphs.")
        SwitchSetting("Italic", s.cueItalic, { v -> update { it.copy(cueItalic = v) } })
        ColorSetting("Color", ColorPresets.cue, s.cueColor) { v -> update { it.copy(cueColor = v) } }
        SliderSetting("Strength", "${(s.cueOpacity * 100).roundToInt()}%", s.cueOpacity, 0.2f..1f,
            { v -> update { it.copy(cueOpacity = (v * 20).roundToInt() / 20f) } })
    }
}

@Composable
fun PlaybackSettings(s: PrompterSettings, update: ((PrompterSettings) -> PrompterSettings) -> Unit) {
    SettingsSection(
        "Playback",
        summary = (if (s.syncMode == SyncMode.VOICE_SYNC) "Follows your voice" else "Fixed ${s.manualWpm} WPM") +
            " · countdown " + (if (s.countdownEnabled) "${s.countdownSeconds} s" else "off")
    ) {
        ChoiceSetting("Scrolling", SyncMode.entries, s.syncMode,
            { if (it == SyncMode.VOICE_SYNC) "Follow my voice" else "Fixed speed" }) { v -> update { it.copy(syncMode = v) } }
        if (s.syncMode == SyncMode.MANUAL_WPM) {
            SliderSetting("Fixed speed", "${s.manualWpm} WPM", s.manualWpm.toFloat(), 60f..320f,
                { v -> update { it.copy(manualWpm = (v / 5).roundToInt() * 5) } })
        }
        SwitchSetting("Countdown before start", s.countdownEnabled, { v -> update { it.copy(countdownEnabled = v) } })
        if (s.countdownEnabled) {
            SliderSetting("Countdown", "${s.countdownSeconds} s", s.countdownSeconds.toFloat(), 1f..10f,
                { v -> update { it.copy(countdownSeconds = v.roundToInt()) } }, steps = 8)
        }
        SliderSetting("Scroll smoothness", "${s.scrollDurationMs} ms", s.scrollDurationMs.toFloat(), 100f..1000f,
            { v -> update { it.copy(scrollDurationMs = (v / 10).roundToInt() * 10) } })
        Hint("Longer is gentler; shorter keeps up with fast talkers.")
    }
}

@Composable
fun MirrorSettings(s: PrompterSettings, update: ((PrompterSettings) -> PrompterSettings) -> Unit) {
    SettingsSection(
        "Mirror",
        summary = listOfNotNull("Horizontal".takeIf { s.mirrorHorizontal }, "Vertical flip".takeIf { s.mirrorVertical })
            .joinToString(" + ").ifEmpty { "Off" }
    ) {
        SwitchSetting("Mirror horizontally", s.mirrorHorizontal, { v -> update { it.copy(mirrorHorizontal = v) } },
            detail = "On for a standard 45° beamsplitter")
        SwitchSetting("Flip vertically", s.mirrorVertical, { v -> update { it.copy(mirrorVertical = v) } },
            detail = "For rigs where the tablet sits above the glass")
    }
}

@Composable
fun MicrophoneSettings(state: UiState, viewModel: AppViewModel) {
    val s = state.settings
    // The test only runs while this section is on screen.
    DisposableEffect(Unit) { onDispose { viewModel.stopMicTest() } }

    val micName = if (s.micDeviceId == 0) "Automatic" else state.mics.firstOrNull { it.id == s.micDeviceId }?.label ?: "Not connected"
    SettingsSection("Microphone", summary = "$micName · ${s.audioSource.label}") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Record from", color = BeamColors.Label, fontSize = 14.sp, modifier = Modifier.weight(1f))
            IconButton(onClick = viewModel::refreshMics) {
                Icon(Icons.Default.Refresh, contentDescription = "Refresh microphone list", tint = BeamColors.Label)
            }
        }
        MicRow("Automatic (Android chooses)", s.micDeviceId == 0) { viewModel.updateSettings { it.copy(micDeviceId = 0) } }
        state.mics.forEach { mic ->
            MicRow(mic.label, s.micDeviceId == mic.id) { viewModel.updateSettings { it.copy(micDeviceId = mic.id) } }
        }
        if (s.micDeviceId != 0 && state.mics.none { it.id == s.micDeviceId }) {
            Hint("The chosen microphone isn't connected; Android's default is used until it's back.")
        }
        if (state.mics.firstOrNull { it.id == s.micDeviceId }?.isBluetooth == true) {
            Hint("Bluetooth headsets record at phone-call quality. A USB-C or wireless receiver mic recognizes speech better.")
        }

        ChoiceSetting("Processing", AudioSourceChoice.entries, s.audioSource, { it.label }) { v ->
            viewModel.updateSettings { it.copy(audioSource = v) }
        }
        Hint(s.audioSource.detail)
        if (s.audioSource == AudioSourceChoice.UNPROCESSED && !state.supportsUnprocessed) {
            Text(
                "This device doesn't offer a raw path, so Android applies its usual processing instead.",
                color = BeamColors.Warn, fontSize = 13.sp
            )
        }
        if (state.mics.firstOrNull { it.id == s.micDeviceId }?.isBluetooth == true) {
            Hint("Bluetooth headsets always use the phone-call path, with its echo cancelling and noise suppression, whatever is set here.")
        }
        Hint("Use Test microphone below while speaking at your normal distance: aim for the bar to reach about the middle, never the end.")

        Spacer(Modifier.width(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val testing = state.micTestLevel != null
            OutlinedButton(
                onClick = { if (testing) viewModel.stopMicTest() else viewModel.startMicTest() },
                enabled = !state.isRunning
            ) { Text(if (testing) "Stop test" else "Test microphone") }
            if (testing) LevelMeter(state.micTestLevel ?: 0f, Modifier.weight(1f))
        }
    }
}

@Composable
private fun MicRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Text(label, color = Color.White, fontSize = 14.sp)
    }
}

/* ------------------------------------------------------------------------------------------ */
/* App settings: speech model, GitHub access, updates                                          */
/* ------------------------------------------------------------------------------------------ */

@Composable
fun GitHubAccessSettings(state: UiState, viewModel: AppViewModel) {
    val context = LocalContext.current
    var token by remember { mutableStateOf(state.settings.githubToken) }
    SettingsSection(
        "GitHub access",
        summary = if (state.hasToken) "Token saved" else "Needs a token"
    ) {
        Hint(
            "BeamPrompter gets its speech model and updates from your private repository's Releases page. " +
                "It needs a read-only token: on GitHub, create a fine-grained token with access to only the beamprompter " +
                "repository and the permission Contents: Read-only, then paste it here."
        )
        TextButton(onClick = {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/settings/personal-access-tokens/new")))
        }) { Text("Create a token on GitHub") }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(
                value = token,
                onValueChange = { token = it },
                label = { Text("GitHub token") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.weight(1f).textFieldZone()
            )
            Button(onClick = { viewModel.saveToken(token) }, enabled = token.isNotBlank()) { Text("Save") }
        }
        when (val check = state.tokenCheck) {
            TokenCheck.Checking -> Hint("Checking the token…")
            TokenCheck.Ok -> Text("Token works.", color = BeamColors.Ready, fontSize = 13.sp)
            is TokenCheck.Failed -> Text(check.message, color = BeamColors.Error, fontSize = 13.sp)
            null -> if (state.hasToken) Hint("A token is saved.")
        }
    }
}

@Composable
fun SpeechModelSettings(state: UiState, viewModel: AppViewModel) {
    val inUse = if (state.needsModelChoice) "None chosen yet" else "In use: ${state.activeModel.label}"
    SettingsSection("Speech model", initiallyExpanded = state.needsModelChoice, summary = inUse) {
        Hint(
            "Pick a model for the language you'll speak. Models download once and are kept when the app updates; " +
                "everything runs on this device, offline. If the RTF figure in the prompter turns red, pick a lighter model."
        )
        val active = state.activeModel
        if (active.languageOptions.isNotEmpty()) {
            LanguagePicker(active, state.settings.recognitionLanguage) { code ->
                viewModel.updateSettings { it.copy(recognitionLanguage = code) }
            }
        }
        if (!state.needsModelChoice) {
            Text(inUse, color = BeamColors.Ready, fontSize = 14.sp, modifier = Modifier.padding(vertical = 4.dp))
        }
        ModelTier.entries.forEach { tier ->
            val inTier = ModelCatalog.all.filter { it.tier == tier }
            if (inTier.isEmpty()) return@forEach
            val downloaded = inTier.count { state.models[it.id] == ModelState.Installed }
            SubSection(
                title = tier.title,
                detail = "${inTier.size} models" + (if (downloaded > 0) " · $downloaded downloaded" else "") + " · " + tier.detail
            ) {
                inTier.forEach { spec -> ModelCard(spec, state, viewModel) }
            }
        }
        state.engine.error?.let { Text(it, color = BeamColors.Error, fontSize = 13.sp) }
    }
}

@Composable
private fun LanguagePicker(spec: ModelSpec, selected: String, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val current = spec.languageOptions.firstOrNull { it.code == selected } ?: spec.languageOptions.first()
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
        Text("Language I'll speak", color = BeamColors.Label, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Box {
            OutlinedButton(onClick = { open = true }) { Text(current.label) }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                spec.languageOptions.forEach { option ->
                    DropdownMenuItem(text = { Text(option.label) }, onClick = { open = false; onSelect(option.code) })
                }
            }
        }
    }
    Hint("Setting the language is more reliable than detecting it, especially at the start of a take.")
}

@Composable
private fun ModelCard(spec: ModelSpec, state: UiState, viewModel: AppViewModel) {
    val modelState = state.models[spec.id] ?: ModelState.NotInstalled
    val active = state.activeModel.id == spec.id && !state.needsModelChoice
    Card(
        colors = CardDefaults.cardColors(containerColor = if (active) BeamColors.Selected else BeamColors.PanelRaised),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
    ) {
        Column(Modifier.padding(start = 4.dp, end = 14.dp, top = 10.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = active, onClick = { viewModel.selectModel(spec.id) })
                Column(Modifier.weight(1f)) {
                    Text(spec.label, color = Color.White, fontWeight = FontWeight.SemiBold)
                    Text(spec.languages, color = BeamColors.OnTonal, fontSize = 13.sp)
                    Text(spec.summary, color = BeamColors.Label, fontSize = 13.sp)
                    if (spec.tier == ModelTier.HEAVY && state.deviceRamGb < 5f) {
                        Text("This device may be too slow for it.", color = BeamColors.Warn, fontSize = 13.sp)
                    }
                }
            }
            Column(Modifier.padding(start = 12.dp)) {
                when (modelState) {
                    is ModelState.Downloading -> {
                        LinearProgressIndicator(progress = { modelState.progress }, modifier = Modifier.fillMaxWidth())
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Hint("Downloading ${modelState.doneMb} of ${modelState.totalMb} MB")
                            Spacer(Modifier.weight(1f))
                            TextButton(onClick = { viewModel.cancelModelDownload(spec) }) { Text("Pause") }
                        }
                    }
                    ModelState.Installed -> Row(verticalAlignment = Alignment.CenterVertically) {
                        val status = when {
                            active && state.engine.ready -> "In use"
                            active && state.engine.loading -> "Loading…"
                            else -> "Downloaded"
                        }
                        Text(status, color = BeamColors.Ready, fontSize = 13.sp)
                        Spacer(Modifier.weight(1f))
                        if (!active) TextButton(onClick = { viewModel.deleteModel(spec) }) { Text("Delete") }
                    }
                    ModelState.NotInstalled, is ModelState.Failed -> Row(verticalAlignment = Alignment.CenterVertically) {
                        if (modelState is ModelState.Failed) {
                            Text(modelState.message, color = BeamColors.Error, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        } else {
                            Hint("About ${spec.approxSizeMb} MB")
                            Spacer(Modifier.weight(1f))
                        }
                        TextButton(onClick = { viewModel.selectModel(spec.id) }, enabled = state.hasToken) {
                            Text(if (modelState is ModelState.Failed) "Retry" else "Download & use")
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun UpdateSettings(state: UiState, viewModel: AppViewModel) {
    val context = LocalContext.current
    val s = state.settings
    SettingsSection("Updates", summary = "Installed: build ${state.currentBuild}") {
        Text("Installed: build ${state.currentBuild}", color = Color.White, fontSize = 14.sp)
        val status = when (val u = state.update) {
            UpdateState.Idle -> if (state.hasToken) "Not checked yet." else "Add a GitHub token above to get updates."
            UpdateState.Checking -> "Checking…"
            is UpdateState.UpToDate -> "Up to date."
            is UpdateState.Available -> "Build ${u.build.number} is available (${u.build.apk.size / 1_000_000} MB)."
            is UpdateState.Downloading -> "Downloading build ${u.build.number}… ${(u.progress * 100).roundToInt()}%"
            is UpdateState.ReadyToInstall -> "Build ${u.build.number} is downloaded and ready to install."
            is UpdateState.Installing -> "Installing build ${u.build.number}… BeamPrompter will close and update."
            is UpdateState.Failed -> u.message
        }
        Text(status, color = if (state.update is UpdateState.Failed) BeamColors.Error else BeamColors.Label, fontSize = 13.sp)
        (state.update as? UpdateState.Downloading)?.let {
            LinearProgressIndicator(progress = { it.progress }, modifier = Modifier.fillMaxWidth())
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(
                onClick = { viewModel.checkForUpdates(auto = false) },
                enabled = state.hasToken && state.update !is UpdateState.Checking && state.update !is UpdateState.Downloading
            ) { Text("Check now") }
            when (state.update) {
                is UpdateState.Available -> Button(onClick = viewModel::downloadUpdate) { Text("Download update") }
                is UpdateState.ReadyToInstall -> Button(onClick = viewModel::installUpdate, enabled = state.canInstallUpdates) {
                    Text("Install now")
                }
                else -> Unit
            }
        }
        if (!state.canInstallUpdates) {
            Hint("Android needs your OK once before BeamPrompter can install its own updates.")
            TextButton(onClick = { context.startActivity(viewModel.installPermissionIntent()) }) {
                Text("Allow BeamPrompter to install updates")
            }
        }
        SwitchSetting("Check for updates automatically", s.autoCheckUpdates,
            { v -> viewModel.updateSettings { it.copy(autoCheckUpdates = v) } },
            detail = "Once each time the app starts. A new build downloads in the background.")
        SwitchSetting("Install updates automatically", s.autoInstallUpdates,
            { v -> viewModel.updateSettings { it.copy(autoInstallUpdates = v) } },
            detail = "Never during a take: waits until you're back in the script library.")
    }
}

/* ------------------------------------------------------------------------------------------ */
/* Settings screen                                                                             */
/* ------------------------------------------------------------------------------------------ */

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(state: UiState, viewModel: AppViewModel) {
    val update = viewModel::updateSettings
    Scaffold(
        modifier = Modifier.dismissKeyboardOnTapOutside(),
        topBar = {
            TopAppBar(
                title = { Text("Settings", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = viewModel::closeSettings) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to scripts")
                    }
                }
            )
        }
    ) { padding ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
            val appSettings: @Composable () -> Unit = {
                GitHubAccessSettings(state, viewModel)
                SpeechModelSettings(state, viewModel)
                MicrophoneSettings(state, viewModel)
                UpdateSettings(state, viewModel)
            }
            val displaySettings: @Composable () -> Unit = {
                TextSettings(state.settings, update)
                LayoutSettings(state.settings, update)
                EyeLineSettings(state.settings, update)
                ColorSettings(state.settings, update)
                CueSettings(state.settings, update)
                PlaybackSettings(state.settings, update)
                MirrorSettings(state.settings, update)
                Spacer(Modifier.padding(bottom = 32.dp))
            }
            if (maxWidth < 840.dp) {
                // Phones: one column.
                Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    appSettings()
                    displaySettings()
                }
            } else {
                Row(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 32.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(48.dp)
                ) {
                    Column(Modifier.weight(1f).widthIn(max = 560.dp)) { appSettings() }
                    Column(Modifier.weight(1f).widthIn(max = 560.dp)) { displaySettings() }
                }
            }
            state.message?.let { MessageSnackbar(it, viewModel::dismissMessage, Modifier.align(Alignment.BottomStart)) }
        }
    }
}
