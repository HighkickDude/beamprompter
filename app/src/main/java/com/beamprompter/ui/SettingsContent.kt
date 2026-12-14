package com.beamprompter.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import com.beamprompter.data.PrompterSettings
import com.beamprompter.data.SyncMode
import com.beamprompter.data.TextAlignChoice
import com.beamprompter.data.WeightChoice
import com.beamprompter.engine.ModelCatalog
import com.beamprompter.engine.ModelState
import com.beamprompter.update.UpdateState
import kotlin.math.roundToInt

/* ------------------------------------------------------------------------------------------ */
/* Prompter look & behaviour: shown in the prompter's side panel and on the Settings screen    */
/* ------------------------------------------------------------------------------------------ */

@Composable
fun TextSettings(s: PrompterSettings, update: ((PrompterSettings) -> PrompterSettings) -> Unit) {
    SettingsSection("Text") {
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
    SettingsSection("Layout") {
        SliderSetting("Side margins", "${s.sideMarginDp.roundToInt()} dp", s.sideMarginDp, 0f..480f,
            { v -> update { it.copy(sideMarginDp = (v / 4).roundToInt() * 4f) } })
        SliderSetting("Eye-line height", "${(s.eyeLineRatio * 100).roundToInt()}%", s.eyeLineRatio, 0.10f..0.80f,
            { v -> update { it.copy(eyeLineRatio = (v * 100).roundToInt() / 100f) } })
        ChoiceSetting("Eye-line marker", EyeLineStyle.entries, s.eyeLineStyle, { it.label }) { v -> update { it.copy(eyeLineStyle = v) } }
        SwitchSetting("Progress bar", s.showProgress, { v -> update { it.copy(showProgress = v) } },
            detail = "A thin bar along the bottom showing how far through the script you are")
    }
}

@Composable
fun ColorSettings(s: PrompterSettings, update: ((PrompterSettings) -> PrompterSettings) -> Unit) {
    SettingsSection("Colors & highlight") {
        ColorSetting("Text", ColorPresets.text, s.textColor) { v -> update { it.copy(textColor = v) } }
        ColorSetting("Background", ColorPresets.background, s.backgroundColor) { v -> update { it.copy(backgroundColor = v) } }
        ChoiceSetting("Current word", HighlightStyle.entries, s.highlightStyle, { it.label }) { v -> update { it.copy(highlightStyle = v) } }
        if (s.highlightStyle != HighlightStyle.NONE) {
            ColorSetting("Highlight color", ColorPresets.highlight, s.highlightColor) { v -> update { it.copy(highlightColor = v) } }
        }
        SliderSetting("Already-read text", "${(s.readTextOpacity * 100).roundToInt()}%", s.readTextOpacity, 0.1f..1f,
            { v -> update { it.copy(readTextOpacity = (v * 20).roundToInt() / 20f) } })
    }
}

@Composable
fun PlaybackSettings(s: PrompterSettings, update: ((PrompterSettings) -> PrompterSettings) -> Unit) {
    SettingsSection("Playback") {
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
    SettingsSection("Mirror") {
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

    SettingsSection("Microphone") {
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
        Hint("Speech suits most mics. Try Raw for a lavalier that already sounds clean.")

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
    SettingsSection("GitHub access") {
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
                modifier = Modifier.weight(1f)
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
    SettingsSection("Speech model") {
        Hint("Models are downloaded once and kept when the app updates. Everything runs on the tablet, offline.")
        ModelCatalog.all.forEach { spec ->
            val modelState = state.models[spec.id] ?: ModelState.NotInstalled
            val active = state.activeModel.id == spec.id
            Card(
                colors = CardDefaults.cardColors(containerColor = if (active) BeamColors.Selected else BeamColors.PanelRaised),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = active, onClick = { viewModel.selectModel(spec.id) })
                        Column(Modifier.weight(1f)) {
                            Text(spec.label, color = Color.White, fontWeight = FontWeight.SemiBold)
                            Text(spec.summary, color = BeamColors.Label, fontSize = 13.sp)
                        }
                    }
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
                            TextButton(onClick = { viewModel.downloadModel(spec) }, enabled = state.hasToken) {
                                Text(if (modelState is ModelState.Failed) "Retry" else "Download")
                            }
                        }
                    }
                }
            }
        }
        state.engine.error?.let { Text(it, color = BeamColors.Error, fontSize = 13.sp) }
    }
}

@Composable
fun UpdateSettings(state: UiState, viewModel: AppViewModel) {
    val context = LocalContext.current
    val s = state.settings
    SettingsSection("Updates") {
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
            detail = "When the app opens, and every 15 minutes it's in use. New builds download in the background.")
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
        Box(Modifier.fillMaxSize().padding(padding)) {
            Row(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 32.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(48.dp)
            ) {
                Column(Modifier.weight(1f).widthIn(max = 560.dp)) {
                    GitHubAccessSettings(state, viewModel)
                    SpeechModelSettings(state, viewModel)
                    MicrophoneSettings(state, viewModel)
                    UpdateSettings(state, viewModel)
                }
                Column(Modifier.weight(1f).widthIn(max = 560.dp)) {
                    TextSettings(state.settings, update)
                    LayoutSettings(state.settings, update)
                    ColorSettings(state.settings, update)
                    PlaybackSettings(state.settings, update)
                    MirrorSettings(state.settings, update)
                    Spacer(Modifier.padding(bottom = 32.dp))
                }
            }
            state.message?.let { MessageSnackbar(it, viewModel::dismissMessage, Modifier.align(Alignment.BottomStart)) }
        }
    }
}
