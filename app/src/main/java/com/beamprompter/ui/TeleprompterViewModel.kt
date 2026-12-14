package com.beamprompter.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.beamprompter.engine.OfflineSpeechEngine
import com.beamprompter.engine.ScriptToken
import com.beamprompter.engine.VoiceSyncAligner
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class AppMode { EDITOR, PROMPTER }
enum class SyncMode { VOICE_SYNC, MANUAL_WPM }

data class TeleprompterUiState(
    val mode: AppMode = AppMode.EDITOR,
    val script: String = DEFAULT_SCRIPT,
    val tokens: List<ScriptToken> = emptyList(),
    val activeWordIndex: Int = 0,

    // Optical rig mirroring (horizontal mirror on by default for a 45° beamsplitter)
    val mirrorHorizontal: Boolean = true,
    val mirrorVertical: Boolean = false,

    // Typography & framing
    val fontSizeSp: Float = 54f,
    val horizontalMarginDp: Float = 48f,
    val eyeLineRatio: Float = 0.30f, // where the camera lens sits, measured from the top

    // Playback & sync
    val syncMode: SyncMode = SyncMode.VOICE_SYNC,
    val manualWpm: Int = 150,
    val isRunning: Boolean = false,
    val countdownSeconds: Int = 0,

    // Speech recognition status
    val isModelLoading: Boolean = true,
    val isModelReady: Boolean = false,
    val modelLabel: String = "",
    val realTimeFactor: Float = 0f,
    val micLevel: Float = 0f,
    val lastHeardText: String = "",
    val errorMessage: String? = null
)

private val DEFAULT_SCRIPT = """
Welcome back to the studio. Today we are testing our new offline voice-synced teleprompter running right on the Galaxy Tab S8 Plus.

Because the speech recognition model runs completely offline on the tablet's processor, there is no internet latency and zero cloud subscription required.

If you pause to catch your breath, or go off-script for a moment to add a quick side note, the prompter simply waits for you. The moment you pick back up on the script, the text glides smoothly back into sync with your eye line.
""".trimIndent()

class TeleprompterViewModel(application: Application) : AndroidViewModel(application) {

    private val aligner = VoiceSyncAligner()
    private val speechEngine = OfflineSpeechEngine(application.assets)
    private val prefs = PrompterPrefs(application)

    private val _uiState = MutableStateFlow(prefs.load(TeleprompterUiState()))
    val uiState: StateFlow<TeleprompterUiState> = _uiState.asStateFlow()

    private var countdownJob: Job? = null
    private var manualScrollJob: Job? = null

    init {
        val tokens = aligner.loadScript(_uiState.value.script)
        _uiState.update { it.copy(tokens = tokens) }
        loadOfflineModel()
        persistSettings()
    }

    @OptIn(FlowPreview::class)
    private fun persistSettings() {
        viewModelScope.launch {
            _uiState
                .map { it.copy(tokens = emptyList(), activeWordIndex = 0, mode = AppMode.EDITOR,
                    isRunning = false, countdownSeconds = 0, isModelLoading = false, isModelReady = false,
                    modelLabel = "", realTimeFactor = 0f, micLevel = 0f, lastHeardText = "", errorMessage = null) }
                .distinctUntilChanged()
                .drop(1)
                .debounce(600)
                .collect { prefs.save(it) }
        }
    }

    private fun loadOfflineModel() {
        viewModelScope.launch {
            _uiState.update { it.copy(isModelLoading = true, errorMessage = null) }
            speechEngine.initialize()
                .onSuccess { info ->
                    _uiState.update { it.copy(isModelLoading = false, isModelReady = true, modelLabel = info.label) }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isModelLoading = false,
                            isModelReady = false,
                            errorMessage = "Speech model failed to load: ${err.message}. Manual speed mode still works."
                        )
                    }
                }
        }
    }

    fun updateScript(newText: String) {
        val tokens = aligner.loadScript(newText)
        _uiState.update { it.copy(script = newText, tokens = tokens, activeWordIndex = 0) }
    }

    fun enterPrompterMode() {
        val tokens = aligner.loadScript(_uiState.value.script)
        _uiState.update { it.copy(mode = AppMode.PROMPTER, tokens = tokens, activeWordIndex = 0, lastHeardText = "") }
    }

    fun exitPrompterMode() {
        stopPrompting()
        _uiState.update { it.copy(mode = AppMode.EDITOR) }
    }

    fun toggleHorizontalMirror() = _uiState.update { it.copy(mirrorHorizontal = !it.mirrorHorizontal) }
    fun toggleVerticalMirror() = _uiState.update { it.copy(mirrorVertical = !it.mirrorVertical) }
    fun setFontSize(sizeSp: Float) = _uiState.update { it.copy(fontSizeSp = sizeSp.coerceIn(28f, 96f)) }
    fun setHorizontalMargin(marginDp: Float) = _uiState.update { it.copy(horizontalMarginDp = marginDp.coerceIn(16f, 220f)) }
    fun setEyeLineRatio(ratio: Float) = _uiState.update { it.copy(eyeLineRatio = ratio.coerceIn(0.15f, 0.55f)) }
    fun dismissError() = _uiState.update { it.copy(errorMessage = null) }

    fun setSyncMode(mode: SyncMode) {
        val wasRunning = _uiState.value.isRunning
        if (wasRunning) stopPrompting()
        _uiState.update { it.copy(syncMode = mode) }
        if (wasRunning) startPrompting(withCountdown = false)
    }

    fun adjustManualWpm(delta: Int) {
        _uiState.update { it.copy(manualWpm = (it.manualWpm + delta).coerceIn(60, 320)) }
    }

    fun jumpToCharOffset(charOffset: Int) {
        val tokens = _uiState.value.tokens
        if (tokens.isEmpty()) return
        val matched = tokens.indexOfLast { it.rawStart <= charOffset }.coerceAtLeast(0)
        jumpToWord(matched)
    }

    fun nudgeWords(delta: Int) {
        val tokens = _uiState.value.tokens
        if (tokens.isEmpty()) return
        jumpToWord((_uiState.value.activeWordIndex + delta).coerceIn(0, tokens.lastIndex))
    }

    private fun jumpToWord(index: Int) {
        aligner.jumpToWord(index)
        _uiState.update { it.copy(activeWordIndex = aligner.cursor) }
    }

    fun resetToTop() {
        aligner.reset()
        _uiState.update { it.copy(activeWordIndex = 0, lastHeardText = "") }
    }

    fun toggleStartStop(withCountdown: Boolean = false) {
        if (_uiState.value.isRunning || _uiState.value.countdownSeconds > 0) stopPrompting()
        else startPrompting(withCountdown)
    }

    fun startPrompting(withCountdown: Boolean) {
        countdownJob?.cancel()
        if (withCountdown) {
            countdownJob = viewModelScope.launch {
                for (sec in 3 downTo 1) {
                    _uiState.update { it.copy(countdownSeconds = sec) }
                    delay(1000)
                }
                _uiState.update { it.copy(countdownSeconds = 0) }
                beginActiveSync()
            }
        } else {
            beginActiveSync()
        }
    }

    private fun beginActiveSync() {
        _uiState.update { it.copy(isRunning = true, errorMessage = null) }

        when (_uiState.value.syncMode) {
            SyncMode.VOICE_SYNC -> speechEngine.startListening(
                onUpdate = onUpdate@{ update ->
                    // A last chunk can still arrive just after Stop; ignore it.
                    if (!_uiState.value.isRunning) return@onUpdate
                    val newIndex = if (update.text.isNotEmpty() || update.isEndpoint) {
                        aligner.onTranscriptUpdate(update.text, update.isEndpoint)
                    } else {
                        aligner.cursor
                    }
                    _uiState.update {
                        it.copy(
                            activeWordIndex = newIndex,
                            micLevel = update.rmsLevel,
                            realTimeFactor = update.realTimeFactor,
                            lastHeardText = update.text.ifEmpty { it.lastHeardText }
                        )
                    }
                },
                onError = { err ->
                    _uiState.update { it.copy(isRunning = false, micLevel = 0f, errorMessage = err) }
                }
            )

            SyncMode.MANUAL_WPM -> {
                manualScrollJob?.cancel()
                manualScrollJob = viewModelScope.launch {
                    while (true) {
                        delay((60_000L / _uiState.value.manualWpm).coerceAtLeast(150L))
                        // Read the position after the delay so nudges made meanwhile aren't undone.
                        val state = _uiState.value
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

    fun stopPrompting() {
        countdownJob?.cancel()
        manualScrollJob?.cancel()
        speechEngine.stopListening()
        _uiState.update { it.copy(isRunning = false, countdownSeconds = 0, micLevel = 0f) }
    }

    override fun onCleared() {
        super.onCleared()
        speechEngine.release()
    }
}
