package com.beamprompter.data

import android.content.Context
import android.media.MediaRecorder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

enum class SyncMode { VOICE_SYNC, MANUAL_WPM }

enum class TextAlignChoice(val label: String) { LEFT("Left"), CENTER("Center"), JUSTIFY("Justify") }

enum class FontChoice(val label: String) { SANS("Sans"), CONDENSED("Condensed"), SERIF("Serif"), MONO("Mono") }

enum class WeightChoice(val label: String, val weight: Int) {
    LIGHT("Light", 300), REGULAR("Regular", 400), MEDIUM("Medium", 500), BOLD("Bold", 700)
}

/**
 * Ways the word being spoken is marked; any combination works, none means off. None of these change
 * the word's width, so lines never re-wrap.
 */
enum class HighlightStyle(val label: String) { COLOR("Color"), BOX("Box"), UNDERLINE("Underline") }

enum class EyeLineStyle(val label: String) {
    LINE_AND_ARROWS("Line + markers"), ARROWS("Markers"), LINE("Line"), OFF("Off")
}

enum class MarkerShape(val label: String) { TRIANGLE("Arrow"), CHEVRON("Chevron"), DOT("Dot"), BAR("Bar") }

enum class MarkerSides(val label: String) { BOTH("Both sides"), LEFT("Left"), RIGHT("Right") }

/** How far back voice sync looks when you repeat an earlier passage for a retake. */
enum class RetakeLookback(
    val label: String,
    val sentences: Int,
    val maxWords: Int,
    val detail: String
) {
    OFF(
        "Off", 0, 0,
        "Voice sync only moves forward. Scroll by hand or tap a word to go back."
    ),
    ONE_SENTENCE(
        "1 sentence", 1, 40,
        "Only looks back inside the sentence you're on (or just finished)."
    ),
    TWO_SENTENCES(
        "2 sentences", 2, 80,
        "Looks back across the last 2 sentences (up to 80 words without punctuation)."
    ),
    THREE_SENTENCES(
        "3 sentences", 3, 120,
        "Looks back across the last 3 sentences (up to 120 words without punctuation)."
    ),
    FIVE_SENTENCES(
        "5 sentences", 5, 200,
        "Covers roughly a full paragraph (last 5 sentences, up to 200 words)."
    ),
    TEN_SENTENCES(
        "10 sentences", 10, 350,
        "Covers a longer section (last 10 sentences, up to 350 words)."
    ),
    WHOLE_SCRIPT(
        "Whole script", Int.MAX_VALUE, Int.MAX_VALUE,
        "Looks all the way back to the start of the script."
    )
}

/** How much of a repeated phrase must match before voice sync jumps back. */
enum class RetakeSensitivity(
    val label: String,
    val nearWords: Int,
    val farWords: Int,
    val minScore: Float,
    val detail: String
) {
    QUICK(
        "Quick", 3, 3, 4.5f,
        "Jumps back after 3 matching words anywhere in range. Fastest pickup, more likely to jump on similar phrasing."
    ),
    BALANCED(
        "Balanced", 3, 4, 5.5f,
        "Needs 3 words nearby (within 40 words) or 4 further back, ignoring short filler phrases."
    ),
    STRICT(
        "Strict", 4, 5, 7.5f,
        "Needs 4 matching words nearby or 5 further back. Best with wider lookback ranges to avoid accidental jumps."
    )
}

/**
 * Which of Android's capture paths to record from. Each one tells the tablet's audio chip how much
 * of its own clean-up (automatic gain, noise suppression, mic selection) to apply before the app
 * hears anything.
 */
enum class AudioSourceChoice(val label: String, val source: Int, val detail: String) {
    SPEECH(
        "Speech", MediaRecorder.AudioSource.VOICE_RECOGNITION,
        "Android's path for speech recognition: an even level with little or no noise suppression, so words " +
            "aren't smeared. Best for the built-in mics and most external ones."
    ),
    UNPROCESSED(
        "Raw", MediaRecorder.AudioSource.UNPROCESSED,
        "The microphone exactly as it is: no gain control and no noise suppression. Quieter, and room noise " +
            "comes through. Best for a good lavalier or wireless mic close to your mouth."
    ),
    MIC(
        "Standard", MediaRecorder.AudioSource.MIC,
        "The everyday recording path. Most devices apply their own automatic gain and noise suppression, which " +
            "helps in a noisy room but can make the level pump and clip quiet word endings."
    ),
    CAMCORDER(
        "Camcorder", MediaRecorder.AudioSource.CAMCORDER,
        "Tuned for filming: prefers the mic beside the camera and may reduce wind noise. Try it if you " +
            "stand behind the tablet's camera side."
    )
}

data class PrompterSettings(
    // Rig
    val mirrorHorizontal: Boolean = false,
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
    val eyeLineColor: Long = 0xFFEF4444,
    val markerShape: MarkerShape = MarkerShape.TRIANGLE,
    val markerSides: MarkerSides = MarkerSides.BOTH,
    val markerSizeDp: Float = 18f,
    val eyeLineThicknessDp: Float = 1f,
    val eyeLineOpacity: Float = 0.25f,
    val eyeLineDashed: Boolean = false,
    /** A faint band across the screen at the eye-line, the height of one line of text. */
    val readingBand: Boolean = false,
    val showProgress: Boolean = true,

    // Colors
    val textColor: Long = 0xFFFFFFFF,
    val backgroundColor: Long = 0xFF000000,
    val highlightColor: Long = 0xFF38BDF8,
    val highlightStyles: Set<HighlightStyle> = setOf(HighlightStyle.COLOR),
    val readTextOpacity: Float = 0.35f,
    /** Color of [bracketed cues], which are shown but never waited for. */
    val cueColor: Long = 0xFFFBBF24,
    /** Cue text size as a share of the script's font size. */
    val cueScale: Float = 0.6f,
    val cueItalic: Boolean = true,
    val cueOpacity: Float = 0.85f,

    // Playback
    val syncMode: SyncMode = SyncMode.VOICE_SYNC,
    val manualWpm: Int = 150,
    val retakeLookback: RetakeLookback = RetakeLookback.TWO_SENTENCES,
    val retakeSensitivity: RetakeSensitivity = RetakeSensitivity.BALANCED,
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
        put("eyeLineColor", s.eyeLineColor)
        put("markerShape", s.markerShape.name)
        put("markerSides", s.markerSides.name)
        put("markerSizeDp", s.markerSizeDp.toDouble())
        put("eyeLineThicknessDp", s.eyeLineThicknessDp.toDouble())
        put("eyeLineOpacity", s.eyeLineOpacity.toDouble())
        put("eyeLineDashed", s.eyeLineDashed)
        put("readingBand", s.readingBand)
        put("showProgress", s.showProgress)
        put("textColor", s.textColor)
        put("backgroundColor", s.backgroundColor)
        put("highlightColor", s.highlightColor)
        put("highlightStyles", JSONArray(s.highlightStyles.map { it.name }))
        put("readTextOpacity", s.readTextOpacity.toDouble())
        put("cueColor", s.cueColor)
        put("cueScale", s.cueScale.toDouble())
        put("cueItalic", s.cueItalic)
        put("cueOpacity", s.cueOpacity.toDouble())
        put("syncMode", s.syncMode.name)
        put("manualWpm", s.manualWpm)
        put("retakeLookback", s.retakeLookback.name)
        put("retakeSensitivity", s.retakeSensitivity.name)
        put("countdownEnabled", s.countdownEnabled)
        put("countdownSeconds", s.countdownSeconds)
        put("scrollDurationMs", s.scrollDurationMs)
        put("micDeviceId", s.micDeviceId)
        put("audioSource", s.audioSource.name)
        put("activeModelId", s.activeModelId)
        put("recognitionLanguage", s.recognitionLanguage)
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
            eyeLineColor = o.optLong("eyeLineColor", d.eyeLineColor),
            markerShape = enumOr(o.optString("markerShape"), d.markerShape),
            markerSides = enumOr(o.optString("markerSides"), d.markerSides),
            markerSizeDp = f("markerSizeDp", d.markerSizeDp),
            eyeLineThicknessDp = f("eyeLineThicknessDp", d.eyeLineThicknessDp),
            eyeLineOpacity = f("eyeLineOpacity", d.eyeLineOpacity),
            eyeLineDashed = o.optBoolean("eyeLineDashed", d.eyeLineDashed),
            readingBand = o.optBoolean("readingBand", d.readingBand),
            showProgress = o.optBoolean("showProgress", d.showProgress),
            textColor = o.optLong("textColor", d.textColor),
            backgroundColor = o.optLong("backgroundColor", d.backgroundColor),
            highlightColor = o.optLong("highlightColor", d.highlightColor),
            highlightStyles = highlightStyles(o, d.highlightStyles),
            readTextOpacity = f("readTextOpacity", d.readTextOpacity),
            cueColor = o.optLong("cueColor", d.cueColor),
            cueScale = f("cueScale", d.cueScale),
            cueItalic = o.optBoolean("cueItalic", d.cueItalic),
            cueOpacity = f("cueOpacity", d.cueOpacity),
            syncMode = enumOr(o.optString("syncMode"), d.syncMode),
            manualWpm = o.optInt("manualWpm", d.manualWpm),
            retakeLookback = enumOr(o.optString("retakeLookback"), d.retakeLookback),
            retakeSensitivity = enumOr(o.optString("retakeSensitivity"), d.retakeSensitivity),
            countdownEnabled = o.optBoolean("countdownEnabled", d.countdownEnabled),
            countdownSeconds = o.optInt("countdownSeconds", d.countdownSeconds),
            scrollDurationMs = o.optInt("scrollDurationMs", d.scrollDurationMs),
            micDeviceId = o.optInt("micDeviceId", d.micDeviceId),
            audioSource = enumOr(o.optString("audioSource"), d.audioSource),
            activeModelId = o.optString("activeModelId", d.activeModelId),
            recognitionLanguage = o.optString("recognitionLanguage", d.recognitionLanguage),
            autoCheckUpdates = o.optBoolean("autoCheckUpdates", d.autoCheckUpdates),
            autoInstallUpdates = o.optBoolean("autoInstallUpdates", d.autoInstallUpdates)
        )
    }

    private fun highlightStyles(o: JSONObject, default: Set<HighlightStyle>): Set<HighlightStyle> {
        o.optJSONArray("highlightStyles")?.let { arr ->
            return (0 until arr.length()).mapNotNull { i -> HighlightStyle.entries.firstOrNull { it.name == arr.optString(i) } }.toSet()
        }
        // Builds 3-4 stored a single style, where NONE meant off.
        val single = o.optString("highlightStyle", "")
        if (single == "NONE") return emptySet()
        return HighlightStyle.entries.firstOrNull { it.name == single }?.let { setOf(it) } ?: default
    }

    private inline fun <reified E : Enum<E>> enumOr(name: String?, default: E): E =
        enumValues<E>().firstOrNull { it.name == name } ?: default
}

/** Keeps the rig and text setup between launches, so a mounted tablet comes back ready to go. */
class SettingsStore(context: Context) {

    private val prefs = context.getSharedPreferences("beamprompter_settings", Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(
        prefs.getString(KEY, null)?.let { saved ->
            val loaded = runCatching { SettingsJson.decode(saved) }.getOrNull() ?: defaultsFor(context)
            // Remove legacy credentials on first launch after upgrading, even if no setting is edited.
            if (saved.contains("\"githubToken\"")) {
                prefs.edit().putString(KEY, SettingsJson.encode(loaded)).apply()
            }
            loaded
        } ?: defaultsFor(context)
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
