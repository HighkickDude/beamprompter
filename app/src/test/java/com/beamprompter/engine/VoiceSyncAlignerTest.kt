package com.beamprompter.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class VoiceSyncAlignerTest {

    private val script = """
        Welcome back to the studio. Today we are testing our new offline voice-synced teleprompter running right on the Galaxy Tab S8 Plus.

        Because the speech recognition model runs completely offline on the tablet's processor, there is no internet latency and zero cloud subscription required.

        If you pause to catch your breath, or go off-script for a moment to add a quick side note, the prompter simply waits for you.
    """.trimIndent()

    private lateinit var aligner: VoiceSyncAligner
    private lateinit var tokens: List<ScriptToken>

    @Before
    fun setUp() {
        aligner = VoiceSyncAligner()
        tokens = aligner.loadScript(script)
    }

    /** Feeds an utterance word by word, like a streaming recognizer, then closes it. */
    private fun speak(utterance: String): Int {
        val said = mutableListOf<String>()
        utterance.split(" ").forEach { word ->
            said += word
            aligner.onTranscriptUpdate(said.joinToString(" "), isEndpoint = false)
        }
        return aligner.onTranscriptUpdate(said.joinToString(" "), isEndpoint = true)
    }

    private fun indexOf(word: String, from: Int = 0) =
        tokens.indexOfFirst { it.index >= from && it.normalized == word }

    /** Speaks without the closing pause, so the cursor stays on the last word heard. */
    private fun speakWithoutPause(utterance: String): Int {
        val said = mutableListOf<String>()
        var index = 0
        utterance.split(" ").forEach { word ->
            said += word
            index = aligner.onTranscriptUpdate(said.joinToString(" "), isEndpoint = false)
        }
        return index
    }

    @Test
    fun followsTheScriptWordByWord() {
        assertEquals(indexOf("studio"), speakWithoutPause("WELCOME BACK TO THE STUDIO"))
        assertEquals(indexOf("offline"), speakWithoutPause("TODAY WE ARE TESTING OUR NEW OFFLINE"))
    }

    @Test
    fun aPauseAfterTheLastWordReadMovesToTheNextOne() {
        // Pausing at the end of a sentence brings up the next one.
        assertEquals(indexOf("today"), speak("WELCOME BACK TO THE STUDIO"))
        // ...and carrying on from there still follows normally.
        assertEquals(indexOf("voice"), speak("TODAY WE ARE TESTING OUR NEW OFFLINE"))
    }

    @Test
    fun toleratesMisheardWords() {
        speak("WELCOME BACK TO THE STUDIO")
        assertEquals(indexOf("voice"), speak("TODAY WE ARE TESTINGS OUR NEW OFFLINE"))
    }

    @Test
    fun holdsDuringAnAdLib() {
        speak("WELCOME BACK TO THE STUDIO")
        val before = speak("TODAY WE ARE TESTING OUR NEW OFFLINE")
        val after = speak("HONESTLY GUYS STILL CANNOT BELIEVE HOW SNAPPY EVERYTHING FEELS")
        assertEquals(before, after)
    }

    @Test
    fun catchesUpAfterASkippedPhrase() {
        speak("WELCOME BACK TO THE STUDIO")
        speak("TODAY WE ARE TESTING OUR NEW OFFLINE")
        // Skips "voice synced teleprompter running right on the"
        val index = speak("GALAXY TAB S EIGHT PLUS BECAUSE THE SPEECH")
        assertEquals(indexOf("recognition"), index)
    }

    @Test
    fun aLoneStopWordNeverJumpsFar() {
        val index = speak("THE")
        assertTrue("moved to $index", index <= 3)
    }

    @Test
    fun jumpToWordMovesTheCursorAndListeningResumesFromThere() {
        val target = indexOf("pause")
        aligner.jumpToWord(target)
        assertEquals(indexOf("or"), speak("PAUSE TO CATCH YOUR BREATH"))
    }

    /* Cues and other languages */

    private fun words(text: String) = VoiceSyncAligner.tokenize(text).map { it.normalized }

    @Test
    fun bracketedCuesAreNotWordsToFollow() {
        val text = "[CONVERSATIONAL, DIRECT] Most people try to copy a style.[COUNT 1-2-3 ON FINGERS] They steal the font."
        assertEquals(
            listOf("most", "people", "try", "to", "copy", "a", "style", "they", "steal", "the", "font"),
            words(text)
        )
        val cued = VoiceSyncAligner()
        val cuedTokens = cued.loadScript(text)
        listOf("MOST PEOPLE TRY TO COPY A STYLE", "THEY STEAL THE FONT").forEach { utterance ->
            val said = mutableListOf<String>()
            utterance.split(" ").forEach { said += it; cued.onTranscriptUpdate(said.joinToString(" "), false) }
            cued.onTranscriptUpdate(said.joinToString(" "), true)
        }
        assertEquals("font", cuedTokens[cued.cursor].normalized)
    }

    @Test
    fun cueRangesCoverTheBrackets() {
        val text = "Hi [SMILE] there [unclosed"
        assertEquals(listOf(3..9), ScriptMarkup.cueRanges(text))
    }

    @Test
    fun accentsAndOtherAlphabetsAreKept() {
        assertEquals(listOf("fur", "uber", "cafe", "dont"), words("Für Über café don't"))
        assertEquals(listOf("привет", "мир"), words("Привет, мир!"))
        assertEquals(listOf("नमसत", "दनय"), words("नमस्ते दुनिया"))
    }

    @Test
    fun unspacedScriptsAreMatchedPerCharacter() {
        assertEquals(listOf("今", "天", "很", "好"), words("今天很好。"))
        assertEquals(listOf("こ", "ん", "に", "ち", "は"), words("こんにちは"))
    }

    @Test
    fun followsAChineseScript() {
        val zh = VoiceSyncAligner()
        val zhTokens = zh.loadScript("大家好，欢迎来到我的频道。今天我们来聊一聊提词器。")
        zh.onTranscriptUpdate("大家好欢迎来到", false)
        zh.onTranscriptUpdate("大家好欢迎来到我的频道", true)
        // After the pause it has moved on to the first character of the next sentence.
        assertEquals("今", zhTokens[zh.cursor].normalized)
    }
}
