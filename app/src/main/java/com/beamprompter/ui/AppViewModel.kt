package com.beamprompter.ui

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.content.Intent
import android.media.AudioDeviceCallback
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.beamprompter.BuildConfig
import com.beamprompter.data.Library
import com.beamprompter.data.PrompterSettings
import com.beamprompter.data.ScriptLibrary
import com.beamprompter.data.SettingsStore
import com.beamprompter.data.SyncMode
import com.beamprompter.engine.MicDevices
import com.beamprompter.engine.MicOption
import com.beamprompter.engine.MicSelection
import com.beamprompter.engine.ModelCatalog
import com.beamprompter.engine.ModelLocation
import com.beamprompter.engine.ModelSpec
import com.beamprompter.engine.ModelState
import com.beamprompter.engine.OfflineSpeechEngine
import com.beamprompter.engine.ScriptToken
import com.beamprompter.engine.SpeechModels
import com.beamprompter.engine.VoiceSyncAligner
import com.beamprompter.update.AppUpdater
import com.beamprompter.update.GitHubReleases
import com.beamprompter.update.UpdateState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class Screen { LIBRARY, PROMPTER, SETTINGS }

data class EngineStatus(
    val loading: Boolean = false,
    val ready: Boolean = false,
    val label: String = "",
    val error: String? = null
)

sealed interface TokenCheck {
    data object Checking : TokenCheck
    data object Ok : TokenCheck
    data class Failed(val message: String) : TokenCheck
}

data class UiState(
    val screen: Screen = Screen.LIBRARY,

    // Library
    val library: Library,
    val selectedProjectId: String? = null,
    val selectedScriptId: String? = null,

    val settings: PrompterSettings,

    // Prompter
    val promptText: String = "",
    val tokens: List<ScriptToken> = emptyList(),
    val activeWordIndex: Int = 0,
    val isRunning: Boolean = false,
    val countdownRemaining: Int = 0,
    val elapsedSeconds: Int = 0,

    // Speech
    val engine: EngineStatus = EngineStatus(),
    val models: Map<String, ModelState> = emptyMap(),
    val realTimeFactor: Float = 0f,
    val micLevel: Float = 0f,
    val lastHeardText: String = "",
    val mics: List<MicOption> = emptyList(),
    val micTestLevel: Float? = null,
    val supportsUnprocessed: Boolean = true,

    /** Total memory of this device, to flag models that may be too heavy for it. */
    val deviceRamGb: Float = 8f,

    // Updates
    val update: UpdateState = UpdateState.Idle,
    val currentBuild: Int = BuildConfig.VERSION_CODE,
    val canInstallUpdates: Boolean = false,
    val tokenCheck: TokenCheck? = null,

    val message: String? = null
) {
    val selectedScript get() = library.script(selectedScriptId)
    val activeModel: ModelSpec get() = ModelCatalog.byId(settings.activeModelId)
    val activeModelState: ModelState? get() = models[activeModel.id]
    val hasToken: Boolean get() = settings.githubToken.isNotBlank()

    /** A fresh install where no speech model has been picked yet. */
    val needsModelChoice: Boolean
        get() = settings.activeModelId.isBlank() && !engine.ready && !engine.loading &&
            models[ModelCatalog.LEGACY_DEFAULT_ID] !is ModelState.Installed &&
            models[ModelCatalog.LEGACY_DEFAULT_ID] !is ModelState.Downloading
}

class AppViewModel(app: Application) : AndroidViewModel(app) {

    private val settingsStore = SettingsStore(app)
    private val library = ScriptLibrary(File(app.filesDir, "library.json"), viewModelScope)
    private val github = GitHubReleases(BuildConfig.GITHUB_REPO) { settingsStore.settings.value.githubToken }
    private val models = run {
        ModelCatalog.load(app)
        SpeechModels(app, github)
    }
    private val updater = AppUpdater(app, github, BuildConfig.VERSION_CODE).also { AppUpdater.instance = it }
    private val micDevices = MicDevices(app)
    private val engine = OfflineSpeechEngine(app)
    private val aligner = VoiceSyncAligner()

    private val _ui = MutableStateFlow(
        UiState(library = library.library.value, settings = settingsStore.settings.value).let { s ->
            val project = s.library.projects.first()
            s.copy(
                selectedProjectId = project.id,
                selectedScriptId = s.library.scriptsIn(project.id).firstOrNull()?.id
            )
        }
    )
    val ui: StateFlow<UiState> = _ui.asStateFlow()

    private val settings get() = settingsStore.settings.value

    private var countdownJob: Job? = null
    private var manualScrollJob: Job? = null
    private var elapsedJob: Job? = null
    private val modelJobs = mutableMapOf<String, Job>()
    private var updateJob: Job? = null
    private val micCallback: AudioDeviceCallback

    init {
        viewModelScope.launch { library.library.collect { lib -> _ui.update { it.copy(library = lib).withValidSelection() } } }
        viewModelScope.launch { settingsStore.settings.collect { s -> _ui.update { it.copy(settings = s) } } }
        viewModelScope.launch { models.states.collect { m -> _ui.update { it.copy(models = m) } } }
        viewModelScope.launch {
            updater.state.collect { u ->
                _ui.update { it.copy(update = u) }
                if (u is UpdateState.ReadyToInstall) maybeAutoInstall()
            }
        }
        refreshMics()
        micCallback = micDevices.watch { refreshMics() }
        val memory = ActivityManager.MemoryInfo().also {
            (app.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(it)
        }
        _ui.update {
            it.copy(
                canInstallUpdates = updater.canInstall(),
                deviceRamGb = memory.totalMem / 1e9f,
                supportsUnprocessed = micDevices.supportsUnprocessed
            )
        }

        prepareSpeechModel()
        if (settings.hasTokenAndAutoCheck()) checkForUpdates(auto = true)
    }

    private fun PrompterSettings.hasTokenAndAutoCheck() = githubToken.isNotBlank() && autoCheckUpdates

    /* ---------------------------------------------------------------------------------------- */
    /* Library                                                                                  */
    /* ---------------------------------------------------------------------------------------- */

    private fun UiState.withValidSelection(): UiState {
        val projectId = library.project(selectedProjectId)?.id ?: library.projects.first().id
        val scriptId = library.script(selectedScriptId)?.takeIf { it.projectId == projectId }?.id
            ?: library.scriptsIn(projectId).firstOrNull()?.id
        return copy(selectedProjectId = projectId, selectedScriptId = scriptId)
    }

    fun selectProject(id: String) = _ui.update {
        it.copy(selectedProjectId = id, selectedScriptId = it.library.scriptsIn(id).firstOrNull()?.id)
    }

    fun createProject(name: String) {
        val project = library.createProject(name)
        _ui.update { it.copy(selectedProjectId = project.id, selectedScriptId = null) }
    }

    fun renameProject(id: String, name: String) = library.renameProject(id, name)

    fun deleteProject(id: String) {
        if (_ui.value.library.projects.size <= 1) {
            showMessage("Keep at least one project. Rename this one instead.")
            return
        }
        library.deleteProject(id)
    }

    fun selectScript(id: String) = _ui.update { it.copy(selectedScriptId = id) }

    fun createScript(title: String = "", body: String = "") {
        val projectId = _ui.value.selectedProjectId ?: return
        val script = library.createScript(projectId, title, body)
        _ui.update { it.copy(selectedScriptId = script.id) }
    }

    fun updateScriptTitle(id: String, title: String) = library.updateScript(id, title = title)
    fun updateScriptBody(id: String, body: String) = library.updateScript(id, body = body)

    fun duplicateScript(id: String) {
        library.duplicateScript(id)?.let { copy -> _ui.update { it.copy(selectedScriptId = copy.id) } }
    }

    fun moveScript(id: String, projectId: String) {
        library.moveScript(id, projectId)
        _ui.update { it.copy(selectedProjectId = projectId, selectedScriptId = id) }
    }

    fun deleteScript(id: String) = library.deleteScript(id)

    /* ---------------------------------------------------------------------------------------- */
    /* Settings                                                                                 */
    /* ---------------------------------------------------------------------------------------- */

    fun updateSettings(transform: (PrompterSettings) -> PrompterSettings) {
        val before = settings
        settingsStore.update(transform)
        val after = settings
        if (before.syncMode != after.syncMode && _ui.value.isRunning) {
            stopPrompting()
            startPrompting(withCountdown = false)
            return
        }
        val micChanged = before.micDeviceId != after.micDeviceId || before.audioSource != after.audioSource ||
            before.recognitionLanguage != after.recognitionLanguage
        if (micChanged) {
            val state = _ui.value
            if (state.isRunning && after.syncMode == SyncMode.VOICE_SYNC) startListening()
            if (state.micTestLevel != null) startMicTest()
        }
    }

    fun openSettings() {
        stopPrompting()
        _ui.update { it.copy(screen = Screen.SETTINGS, canInstallUpdates = updater.canInstall()) }
    }

    fun closeSettings() {
        stopMicTest()
        _ui.update { it.copy(screen = Screen.LIBRARY, tokenCheck = null) }
        maybeAutoInstall()
    }

    fun saveToken(token: String) {
        updateSettings { it.copy(githubToken = token.trim()) }
        _ui.update { it.copy(tokenCheck = TokenCheck.Checking) }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { github.verifyAccess() } }
            _ui.update {
                it.copy(tokenCheck = result.fold({ TokenCheck.Ok }, { e -> TokenCheck.Failed(e.message ?: "Token check failed") }))
            }
            if (result.isSuccess) {
                prepareSpeechModel()
                checkForUpdates(auto = false)
            }
        }
    }

    fun refreshMics() = _ui.update { it.copy(mics = micDevices.list()) }

    private fun micSelection() = MicSelection(micDevices.find(settings.micDeviceId), settings.audioSource.source)

    fun startMicTest() {
        if (_ui.value.isRunning) return
        _ui.update { it.copy(micTestLevel = 0f) }
        engine.startMicTest(
            micSelection(),
            onLevel = { level -> _ui.update { if (it.micTestLevel == null) it else it.copy(micTestLevel = level) } },
            onError = { err -> _ui.update { it.copy(micTestLevel = null, message = err) } }
        )
    }

    fun stopMicTest() {
        if (_ui.value.micTestLevel == null) return
        engine.stopListening()
        _ui.update { it.copy(micTestLevel = null) }
    }

    /* ---------------------------------------------------------------------------------------- */
    /* Speech model                                                                             */
    /* ---------------------------------------------------------------------------------------- */

    /** Loads the chosen model, downloading it first if needed (and possible). */
    fun prepareSpeechModel() {
        val spec = ModelCatalog.byId(settings.activeModelId)
        val location = models.locate(spec.id)
        when {
            location != null -> loadModel(location)
            // A fresh install waits for the user to pick a model for their language and device.
            settings.activeModelId.isBlank() -> _ui.update { it.copy(engine = EngineStatus()) }
            settings.githubToken.isNotBlank() -> downloadModel(spec)
            else -> _ui.update { it.copy(engine = EngineStatus()) }
        }
    }

    fun selectModel(id: String) {
        if (id == settings.activeModelId && _ui.value.engine.ready) return
        stopPrompting()
        updateSettings { it.copy(activeModelId = id) }
        prepareSpeechModel()
    }

    fun downloadModel(spec: ModelSpec) {
        if (modelJobs[spec.id]?.isActive == true) return
        modelJobs[spec.id] = viewModelScope.launch {
            models.download(spec).onSuccess {
                if (spec.id == ModelCatalog.byId(settings.activeModelId).id) {
                    models.locate(spec.id)?.let { loadModel(it) }
                }
            }
        }
    }

    fun cancelModelDownload(spec: ModelSpec) {
        modelJobs[spec.id]?.cancel()
    }

    fun deleteModel(spec: ModelSpec) {
        if (_ui.value.engine.ready && (engine.loaded as? ModelLocation.Downloaded)?.spec?.id == spec.id) {
            showMessage("That model is in use. Switch to another model first.")
            return
        }
        models.delete(spec)
    }

    private fun loadModel(location: ModelLocation) {
        viewModelScope.launch {
            _ui.update { it.copy(engine = EngineStatus(loading = true, label = location.label)) }
            engine.load(location)
                .onSuccess { _ui.update { it.copy(engine = EngineStatus(ready = true, label = location.label)) } }
                .onFailure { err ->
                    _ui.update {
                        it.copy(engine = EngineStatus(label = location.label, error = "Speech model failed to load: ${err.message}"))
                    }
                }
        }
    }

    /* ---------------------------------------------------------------------------------------- */
    /* Updates                                                                                  */
    /* ---------------------------------------------------------------------------------------- */

    fun checkForUpdates(auto: Boolean) {
        if (updateJob?.isActive == true) return
        updateJob = viewModelScope.launch {
            val state = updater.check()
            // Automatic checks fetch the update right away; it installs when you're not mid-take.
            if (auto && state is UpdateState.Available) updater.download(state.build)
        }
    }

    fun downloadUpdate() {
        val state = _ui.value.update as? UpdateState.Available ?: return
        if (updateJob?.isActive == true) return
        updateJob = viewModelScope.launch { updater.download(state.build) }
    }

    fun installUpdate() {
        val ready = _ui.value.update as? UpdateState.ReadyToInstall ?: return
        if (!updater.canInstall()) {
            _ui.update { it.copy(canInstallUpdates = false) }
            showMessage("Allow BeamPrompter to install updates first (Settings → Updates).")
            return
        }
        stopPrompting()
        library.flush()
        viewModelScope.launch { updater.install(ready) }
    }

    fun installPermissionIntent(): Intent = updater.installPermissionIntent()

    private fun maybeAutoInstall() {
        val state = _ui.value
        if (!settings.autoInstallUpdates) return
        if (state.screen == Screen.PROMPTER || state.isRunning || state.countdownRemaining > 0) return
        if (state.update !is UpdateState.ReadyToInstall || !updater.canInstall()) return
        installUpdate()
    }

    /* ---------------------------------------------------------------------------------------- */
    /* App lifecycle                                                                            */
    /* ---------------------------------------------------------------------------------------- */

    /** Updates are checked once per app start (in init); coming back to the app only installs a ready one. */
    fun onForeground() {
        refreshMics()
        _ui.update { it.copy(canInstallUpdates = updater.canInstall()) }
        maybeAutoInstall()
    }

    fun onBackground() {
        // Android cuts background apps off from the mic, so stop cleanly instead of going deaf.
        stopPrompting()
        stopMicTest()
        library.flush()
    }

    fun showMessage(text: String) = _ui.update { it.copy(message = text) }
    fun dismissMessage() = _ui.update { it.copy(message = null) }

    /* ---------------------------------------------------------------------------------------- */
    /* Prompter                                                                                 */
    /* ---------------------------------------------------------------------------------------- */

    fun openPrompter() {
        val script = _ui.value.selectedScript ?: return
        if (script.body.isBlank()) return
        stopMicTest()
        val tokens = aligner.loadScript(script.body)
        _ui.update {
            it.copy(
                screen = Screen.PROMPTER, promptText = script.body, tokens = tokens,
                activeWordIndex = 0, lastHeardText = "", elapsedSeconds = 0
            )
        }
    }

    fun exitPrompter() {
        stopPrompting()
        stopMicTest()
        _ui.update { it.copy(screen = Screen.LIBRARY) }
        maybeAutoInstall()
    }

    fun setSyncMode(mode: SyncMode) {
        val wasRunning = _ui.value.isRunning
        if (wasRunning) stopPrompting()
        updateSettings { it.copy(syncMode = mode) }
        if (wasRunning) startPrompting(withCountdown = false)
    }

    fun adjustManualWpm(delta: Int) = updateSettings { it.copy(manualWpm = (it.manualWpm + delta).coerceIn(60, 320)) }

    fun jumpToCharOffset(charOffset: Int) {
        val tokens = _ui.value.tokens
        if (tokens.isEmpty()) return
        jumpToWord(tokens.indexOfLast { it.rawStart <= charOffset }.coerceAtLeast(0))
    }

    fun nudgeWords(delta: Int) {
        val tokens = _ui.value.tokens
        if (tokens.isEmpty()) return
        jumpToWord((_ui.value.activeWordIndex + delta).coerceIn(0, tokens.lastIndex))
    }

    private fun jumpToWord(index: Int) {
        aligner.jumpToWord(index)
        _ui.update { it.copy(activeWordIndex = aligner.cursor) }
    }

    fun resetToTop() {
        aligner.reset()
        _ui.update { it.copy(activeWordIndex = 0, lastHeardText = "", elapsedSeconds = 0) }
    }

    fun toggleStartStop() {
        val s = _ui.value
        if (s.isRunning || s.countdownRemaining > 0) stopPrompting()
        else startPrompting(withCountdown = settings.countdownEnabled)
    }

    fun startPrompting(withCountdown: Boolean) {
        stopMicTest()
        countdownJob?.cancel()
        if (withCountdown && settings.countdownSeconds > 0) {
            countdownJob = viewModelScope.launch {
                for (sec in settings.countdownSeconds downTo 1) {
                    _ui.update { it.copy(countdownRemaining = sec) }
                    delay(1000)
                }
                _ui.update { it.copy(countdownRemaining = 0) }
                beginActiveSync()
            }
        } else {
            beginActiveSync()
        }
    }

    private fun beginActiveSync() {
        _ui.update { it.copy(isRunning = true) }
        elapsedJob?.cancel()
        elapsedJob = viewModelScope.launch {
            while (true) {
                delay(1000)
                _ui.update { it.copy(elapsedSeconds = it.elapsedSeconds + 1) }
            }
        }

        when (settings.syncMode) {
            SyncMode.VOICE_SYNC -> startListening()
            SyncMode.MANUAL_WPM -> {
                manualScrollJob?.cancel()
                manualScrollJob = viewModelScope.launch {
                    while (true) {
                        delay((60_000L / settings.manualWpm).coerceAtLeast(150L))
                        // Read the position after the delay so nudges made meanwhile aren't undone.
                        val state = _ui.value
                        if (state.activeWordIndex < state.tokens.lastIndex) {
                            jumpToWord(state.activeWordIndex + 1)
                        } else {
                            stopPrompting()
                            break
                        }
                    }
                }
            }
        }
    }

    private fun startListening() {
        if (!engine.isReady) {
            stopPrompting()
            showMessage(
                if (_ui.value.engine.loading) "The speech model is still loading. Try again in a moment, or use manual speed."
                else "No speech model yet. Set it up in Settings, or switch to manual speed."
            )
            return
        }
        val spec = ModelCatalog.byId(settings.activeModelId)
        val language = settings.recognitionLanguage.takeIf {
            spec.languageOptions.isNotEmpty() && it != "auto" && spec.languageOptions.any { o -> o.code == it }
        }
        engine.startListening(
            micSelection(),
            language,
            onUpdate = onUpdate@{ update ->
                // A last chunk can still arrive just after Stop; ignore it.
                if (!_ui.value.isRunning) return@onUpdate
                val newIndex = if (update.text.isNotEmpty() || update.isEndpoint) {
                    aligner.onTranscriptUpdate(update.text, update.isEndpoint)
                } else {
                    aligner.cursor
                }
                _ui.update {
                    it.copy(
                        activeWordIndex = newIndex,
                        micLevel = update.rmsLevel,
                        realTimeFactor = update.realTimeFactor,
                        lastHeardText = update.text.ifEmpty { it.lastHeardText }
                    )
                }
            },
            onError = { err ->
                elapsedJob?.cancel()
                _ui.update { it.copy(isRunning = false, micLevel = 0f, message = err) }
            }
        )
    }

    fun stopPrompting() {
        countdownJob?.cancel()
        manualScrollJob?.cancel()
        elapsedJob?.cancel()
        if (_ui.value.isRunning) engine.stopListening()
        _ui.update { it.copy(isRunning = false, countdownRemaining = 0, micLevel = 0f) }
    }

    override fun onCleared() {
        super.onCleared()
        micDevices.unwatch(micCallback)
        library.flush()
        engine.release()
        if (AppUpdater.instance === updater) AppUpdater.instance = null
    }
}
