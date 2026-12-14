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

    @Test
    fun followsTheScriptWordByWord() {
        assertEquals(indexOf("studio"), speak("WELCOME BACK TO THE STUDIO"))
        assertEquals(indexOf("offline"), speak("TODAY WE ARE TESTING OUR NEW OFFLINE"))
    }

    @Test
    fun toleratesMisheardWords() {
        speak("WELCOME BACK TO THE STUDIO")
        assertEquals(indexOf("offline"), speak("TODAY WE ARE TESTINGS OUR NEW OFFLINE"))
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
        assertEquals(indexOf("speech"), index)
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
        assertEquals(indexOf("breath"), speak("PAUSE TO CATCH YOUR BREATH"))
    }
}
