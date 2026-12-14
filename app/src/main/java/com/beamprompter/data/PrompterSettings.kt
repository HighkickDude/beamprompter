package com.beamprompter.data

import android.content.Context
import android.media.MediaRecorder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

enum class SyncMode { VOICE_SYNC, MANUAL_WPM }

enum class TextAlignChoice(val label: String) { LEFT("Left"), CENTER("Center"), JUSTIFY("Justify") }

enum class FontChoice(val label: String) { SANS("Sans"), CONDENSED("Condensed"), SERIF("Serif"), MONO("Mono") }

enum class WeightChoice(val label: String, val weight: Int) {
    LIGHT("Light", 300), REGULAR("Regular", 400), MEDIUM("Medium", 500), BOLD("Bold", 700)
}

/** How the word being spoken is marked. None of these change the word's width, so lines never re-wrap. */
enum class HighlightStyle(val label: String) { COLOR("Color"), BOX("Box"), UNDERLINE("Underline"), NONE("Off") }

enum class EyeLineStyle(val label: String) { LINE_AND_ARROWS("Line + arrows"), ARROWS("Arrows"), OFF("Off") }

enum class AudioSourceChoice(val label: String, val source: Int) {
    SPEECH("Speech", MediaRecorder.AudioSource.VOICE_RECOGNITION),
    UNPROCESSED("Raw", MediaRecorder.AudioSource.UNPROCESSED),
    MIC("Standard", MediaRecorder.AudioSource.MIC),
    CAMCORDER("Camcorder", MediaRecorder.AudioSource.CAMCORDER)
}

data class PrompterSettings(
    // Rig
    val mirrorHorizontal: Boolean = true,
    val mirrorVertical: Boolean = false,

    // Text
    val fontSizeSp: Float = 54f,
    val lineSpacing: Float = 1.35f,
    val letterSpacingEm: Float = 0f,
    val font: FontChoice = FontChoice.SANS,
    val weight: WeightChoice = WeightChoice.REGULAR,
    val textAlign: TextAlignChoice = TextAlignChoice.LEFT,
    val allCaps: Boolean = false,

    // Layout
    val sideMarginDp: Float = 48f,
    val eyeLineRatio: Float = 0.30f,
    val eyeLineStyle: EyeLineStyle = EyeLineStyle.LINE_AND_ARROWS,
    val showProgress: Boolean = true,

    // Colors
    val textColor: Long = 0xFFFFFFFF,
    val backgroundColor: Long = 0xFF000000,
    val highlightColor: Long = 0xFF38BDF8,
    val highlightStyle: HighlightStyle = HighlightStyle.COLOR,
    val readTextOpacity: Float = 0.35f,
    /** Color of [bracketed cues], which are shown but never waited for. */
    val cueColor: Long = 0xFFFBBF24,

    // Playback
    val syncMode: SyncMode = SyncMode.VOICE_SYNC,
    val manualWpm: Int = 150,
    val countdownEnabled: Boolean = true,
    val countdownSeconds: Int = 3,
    val scrollDurationMs: Int = 320,

    // Microphone (0 = let Android choose)
    val micDeviceId: Int = 0,
    val audioSource: AudioSourceChoice = AudioSourceChoice.SPEECH,

    // Speech model & updates
    val activeModelId: String = "",
    /** Language hint for models that take one (Nemotron 3.5); "auto" detects it. */
    val recognitionLanguage: String = "auto",
    val githubToken: String = "",
    val autoCheckUpdates: Boolean = true,
    val autoInstallUpdates: Boolean = true
)

object SettingsJson {
    fun encode(s: PrompterSettings): String = JSONObject().apply {
        put("mirrorHorizontal", s.mirrorHorizontal)
        put("mirrorVertical", s.mirrorVertical)
        put("fontSizeSp", s.fontSizeSp.toDouble())
        put("lineSpacing", s.lineSpacing.toDouble())
        put("letterSpacingEm", s.letterSpacingEm.toDouble())
        put("font", s.font.name)
        put("weight", s.weight.name)
        put("textAlign", s.textAlign.name)
        put("allCaps", s.allCaps)
        put("sideMarginDp", s.sideMarginDp.toDouble())
        put("eyeLineRatio", s.eyeLineRatio.toDouble())
        put("eyeLineStyle", s.eyeLineStyle.name)
        put("showProgress", s.showProgress)
        put("textColor", s.textColor)
        put("backgroundColor", s.backgroundColor)
        put("highlightColor", s.highlightColor)
        put("highlightStyle", s.highlightStyle.name)
        put("readTextOpacity", s.readTextOpacity.toDouble())
        put("cueColor", s.cueColor)
        put("syncMode", s.syncMode.name)
        put("manualWpm", s.manualWpm)
        put("countdownEnabled", s.countdownEnabled)
        put("countdownSeconds", s.countdownSeconds)
        put("scrollDurationMs", s.scrollDurationMs)
        put("micDeviceId", s.micDeviceId)
        put("audioSource", s.audioSource.name)
        put("activeModelId", s.activeModelId)
        put("recognitionLanguage", s.recognitionLanguage)
        put("githubToken", s.githubToken)
        put("autoCheckUpdates", s.autoCheckUpdates)
        put("autoInstallUpdates", s.autoInstallUpdates)
    }.toString()

    fun decode(json: String): PrompterSettings {
        val o = JSONObject(json)
        val d = PrompterSettings()
        fun f(key: String, def: Float) = o.optDouble(key, def.toDouble()).toFloat()
        return PrompterSettings(
            mirrorHorizontal = o.optBoolean("mirrorHorizontal", d.mirrorHorizontal),
            mirrorVertical = o.optBoolean("mirrorVertical", d.mirrorVertical),
            fontSizeSp = f("fontSizeSp", d.fontSizeSp),
            lineSpacing = f("lineSpacing", d.lineSpacing),
            letterSpacingEm = f("letterSpacingEm", d.letterSpacingEm),
            font = enumOr(o.optString("font"), d.font),
            weight = enumOr(o.optString("weight"), d.weight),
            textAlign = enumOr(o.optString("textAlign"), d.textAlign),
            allCaps = o.optBoolean("allCaps", d.allCaps),
            sideMarginDp = f("sideMarginDp", d.sideMarginDp),
            eyeLineRatio = f("eyeLineRatio", d.eyeLineRatio),
            eyeLineStyle = enumOr(o.optString("eyeLineStyle"), d.eyeLineStyle),
            showProgress = o.optBoolean("showProgress", d.showProgress),
            textColor = o.optLong("textColor", d.textColor),
            backgroundColor = o.optLong("backgroundColor", d.backgroundColor),
            highlightColor = o.optLong("highlightColor", d.highlightColor),
            highlightStyle = enumOr(o.optString("highlightStyle"), d.highlightStyle),
            readTextOpacity = f("readTextOpacity", d.readTextOpacity),
            cueColor = o.optLong("cueColor", d.cueColor),
            syncMode = enumOr(o.optString("syncMode"), d.syncMode),
            manualWpm = o.optInt("manualWpm", d.manualWpm),
            countdownEnabled = o.optBoolean("countdownEnabled", d.countdownEnabled),
            countdownSeconds = o.optInt("countdownSeconds", d.countdownSeconds),
            scrollDurationMs = o.optInt("scrollDurationMs", d.scrollDurationMs),
            micDeviceId = o.optInt("micDeviceId", d.micDeviceId),
            audioSource = enumOr(o.optString("audioSource"), d.audioSource),
            activeModelId = o.optString("activeModelId", d.activeModelId),
            recognitionLanguage = o.optString("recognitionLanguage", d.recognitionLanguage),
            githubToken = o.optString("githubToken", d.githubToken),
            autoCheckUpdates = o.optBoolean("autoCheckUpdates", d.autoCheckUpdates),
            autoInstallUpdates = o.optBoolean("autoInstallUpdates", d.autoInstallUpdates)
        )
    }

    private inline fun <reified E : Enum<E>> enumOr(name: String?, default: E): E =
        enumValues<E>().firstOrNull { it.name == name } ?: default
}

/** Keeps the rig and text setup between launches, so a mounted tablet comes back ready to go. */
class SettingsStore(context: Context) {

    private val prefs = context.getSharedPreferences("beamprompter_settings", Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(
        prefs.getString(KEY, null)?.let { runCatching { SettingsJson.decode(it) }.getOrNull() }
            ?: defaultsFor(context)
    )
    val settings: StateFlow<PrompterSettings> = _settings.asStateFlow()

    fun update(transform: (PrompterSettings) -> PrompterSettings) {
        val next = transform(_settings.value)
        if (next == _settings.value) return
        _settings.value = next
        prefs.edit().putString(KEY, SettingsJson.encode(next)).apply()
    }

    private companion object {
        const val KEY = "settings_v1"

        /** Phones start with text and margins sized for a small screen held closer to the camera. */
        fun defaultsFor(context: Context): PrompterSettings {
            val isPhone = context.resources.configuration.smallestScreenWidthDp < 600
            return if (isPhone) PrompterSettings(fontSizeSp = 34f, sideMarginDp = 16f, eyeLineRatio = 0.25f)
            else PrompterSettings()
        }
    }
}
