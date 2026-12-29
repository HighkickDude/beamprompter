package com.beamprompter.engine

import com.beamprompter.data.RetakeLookback
import com.beamprompter.data.RetakeSensitivity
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

    /* Retakes */

    private fun readEverythingUpTo(lastUtterance: String) {
        speak("WELCOME BACK TO THE STUDIO")
        speak("TODAY WE ARE TESTING OUR NEW OFFLINE VOICE SYNCED TELEPROMPTER RUNNING RIGHT ON THE GALAXY TAB S8 PLUS")
        speak(lastUtterance)
    }

    @Test
    fun startingASentenceOverGoesBackToIt() {
        readEverythingUpTo("BECAUSE THE SPEECH RECOGNITION MODEL RUNS COMPLETELY OFFLINE ON THE TABLET'S PROCESSOR THERE IS NO INTERNET LATENCY AND ZERO CLOUD SUBSCRIPTION REQUIRED")
        assertEquals(indexOf("recognition"), speakWithoutPause("BECAUSE THE SPEECH RECOGNITION"))
    }

    @Test
    fun retakeReachesTwoSentencesBackRightAfterFinishingASentence() {
        // After finishing sentence 2 and pausing, cursor is at the start of sentence 3,
        // so the last two sentences read are sentence 2 and sentence 1.
        readEverythingUpTo("BECAUSE THE SPEECH RECOGNITION MODEL RUNS COMPLETELY OFFLINE ON THE TABLET'S PROCESSOR THERE IS NO INTERNET LATENCY AND ZERO CLOUD SUBSCRIPTION REQUIRED")
        assertEquals(indexOf("testing"), speakWithoutPause("TODAY WE ARE TESTING"))
    }

    @Test
    fun retakeDoesNotJumpPastLastTwoSentences() {
        // After finishing sentence 2 (cursor at start of sentence 3), sentence 0 is three sentences back.
        readEverythingUpTo("BECAUSE THE SPEECH RECOGNITION MODEL RUNS COMPLETELY OFFLINE ON THE TABLET'S PROCESSOR THERE IS NO INTERNET LATENCY AND ZERO CLOUD SUBSCRIPTION REQUIRED")
        val atStartOfSentence3 = aligner.cursor
        assertEquals(atStartOfSentence3, speakWithoutPause("WELCOME BACK TO THE STUDIO"))

        // Once speaking inside sentence 3, the last two sentences are sentence 3 and sentence 2,
        // so repeating a phrase from sentence 1 does not pull the prompter back.
        speak("IF YOU PAUSE TO CATCH YOUR BREATH OR GO OFF SCRIPT FOR A MOMENT")
        val midSentence3 = aligner.cursor
        assertEquals(midSentence3, speakWithoutPause("TODAY WE ARE TESTING OUR NEW OFFLINE"))
        // Repeating from sentence 2 (the previous sentence) still works.
        assertEquals(indexOf("recognition"), speakWithoutPause("BECAUSE THE SPEECH RECOGNITION"))
    }

    @Test
    fun retakeBeyondNearDistanceWithinTwoSentencesTakesFourWords() {
        val longTwoSentences = VoiceSyncAligner()
        val filler = List(45) { "then" }.joinToString(" ")
        val longTokens = longTwoSentences.loadScript(
            "Every little detail counts right now. $filler final word."
        )
        longTwoSentences.jumpToWord(longTokens.lastIndex)
        val before = longTwoSentences.cursor
        // Three words aren't enough beyond 40 words back, even within the last two sentences...
        assertEquals(before, longTwoSentences.onTranscriptUpdate("EVERY LITTLE DETAIL", isEndpoint = false))
        // ...a fourth is.
        assertEquals(3, longTwoSentences.onTranscriptUpdate("EVERY LITTLE DETAIL COUNTS", isEndpoint = false))
    }

    @Test
    fun cuesAndDecimalsDoNotSplitSentencesButBlankLinesDo() {
        val text = """
            First sentence costs 3.50 dollars [WAIT 2.0 SEC! SMILE.] and keeps going right here.
            Second sentence follows smoothly.

            Third section without punctuation

            Fourth section without punctuation
        """.trimIndent()
        val parsed = VoiceSyncAligner.tokenize(text)
        fun sentenceOf(word: String) = parsed.first { it.normalized == word }.sentenceIndex

        assertEquals(0, sentenceOf("first"))
        assertEquals(0, sentenceOf("3"))
        assertEquals(0, sentenceOf("50"))
        assertEquals(0, sentenceOf("keeps"))
        assertEquals(1, sentenceOf("second"))
        assertEquals(2, sentenceOf("third"))
        assertEquals(3, sentenceOf("fourth"))
    }

    @Test
    fun unpunctuatedScriptCapsRetakeLookback() {
        val wall = VoiceSyncAligner()
        val filler = List(110) { "filler" }.joinToString(" ")
        val wallTokens = wall.loadScript("Every little detail counts $filler end")
        wall.jumpToWord(wallTokens.lastIndex)
        val before = wall.cursor
        assertEquals(before, wall.onTranscriptUpdate("EVERY LITTLE DETAIL COUNTS", isEndpoint = false))
    }

    @Test
    fun jumpingMidUtteranceIgnoresPreJumpWords() {
        speakWithoutPause("WELCOME BACK TO THE STUDIO")
        val target = indexOf("today")
        aligner.jumpToWord(target)
        // A stale repeat of the pre-jump partial transcript must not pull the cursor back.
        assertEquals(target, aligner.onTranscriptUpdate("WELCOME BACK TO THE STUDIO", isEndpoint = false))
        // New words spoken after the jump in the same utterance still advance from the new spot.
        assertEquals(
            indexOf("testing"),
            aligner.onTranscriptUpdate("WELCOME BACK TO THE STUDIO TODAY WE ARE TESTING", isEndpoint = false)
        )
    }

    @Test
    fun wordsHeardDuringManualScrollDoNotSnapCursorAfterRelease() {
        readEverythingUpTo("BECAUSE THE SPEECH RECOGNITION MODEL RUNS COMPLETELY OFFLINE ON THE TABLET'S PROCESSOR THERE IS NO INTERNET LATENCY AND ZERO CLOUD SUBSCRIPTION REQUIRED")
        val beforeScroll = aligner.cursor
        // Speech arriving while the user's finger is scrolling must not move the cursor...
        aligner.notePartialDuringScroll("IF YOU PAUSE TO CATCH YOUR BREATH", isEndpoint = false)
        assertEquals(beforeScroll, aligner.cursor)
        // ...and once scrolling settles higher up, repeating that partial must not push it back down.
        val higherTarget = indexOf("welcome")
        aligner.jumpToWord(higherTarget)
        assertEquals(
            higherTarget,
            aligner.onTranscriptUpdate("IF YOU PAUSE TO CATCH YOUR BREATH", isEndpoint = false)
        )
        assertEquals(
            indexOf("studio"),
            aligner.onTranscriptUpdate("IF YOU PAUSE TO CATCH YOUR BREATH WELCOME BACK TO THE STUDIO", isEndpoint = false)
        )
    }

    @Test
    fun retakeLookbackSettingControlsHowFarBackVoiceSyncCanJump() {
        readEverythingUpTo("BECAUSE THE SPEECH RECOGNITION MODEL RUNS COMPLETELY OFFLINE ON THE TABLET'S PROCESSOR THERE IS NO INTERNET LATENCY AND ZERO CLOUD SUBSCRIPTION REQUIRED")
        val atSentence3 = aligner.cursor

        // Off never jumps back, even to the sentence just finished.
        aligner.configureRetake(RetakeLookback.OFF, RetakeSensitivity.BALANCED)
        assertEquals(atSentence3, speakWithoutPause("BECAUSE THE SPEECH RECOGNITION"))

        // 1 sentence covers sentence 2 (just finished), not sentence 1.
        aligner.configureRetake(RetakeLookback.ONE_SENTENCE, RetakeSensitivity.BALANCED)
        assertEquals(atSentence3, speakWithoutPause("TODAY WE ARE TESTING"))
        assertEquals(indexOf("recognition"), speakWithoutPause("BECAUSE THE SPEECH RECOGNITION"))

        // Whole script reaches all the way back to sentence 0 from mid-sentence 3.
        aligner.jumpToWord(atSentence3)
        speak("IF YOU PAUSE TO CATCH YOUR BREATH OR GO OFF SCRIPT FOR A MOMENT")
        aligner.configureRetake(RetakeLookback.WHOLE_SCRIPT, RetakeSensitivity.BALANCED)
        assertEquals(indexOf("studio"), speakWithoutPause("WELCOME BACK TO THE STUDIO"))
    }

    @Test
    fun retakeSensitivityAdjustsRequiredWordCount() {
        readEverythingUpTo("BECAUSE THE SPEECH RECOGNITION MODEL RUNS COMPLETELY OFFLINE ON THE TABLET'S PROCESSOR THERE IS NO INTERNET LATENCY AND ZERO CLOUD SUBSCRIPTION REQUIRED")
        val atSentence3 = aligner.cursor

        // Strict needs 4 matching words even nearby, so 3 words won't jump back...
        aligner.configureRetake(RetakeLookback.TWO_SENTENCES, RetakeSensitivity.STRICT)
        assertEquals(atSentence3, speakWithoutPause("BECAUSE THE SPEECH"))
        // ...and 4 words does.
        assertEquals(indexOf("recognition"), speakWithoutPause("BECAUSE THE SPEECH RECOGNITION"))

        // Quick jumps back with 3 words even beyond 40 words back.
        val longAligner = VoiceSyncAligner()
        val filler = List(45) { "then" }.joinToString(" ")
        val longTokens = longAligner.loadScript("Every little detail counts right now. $filler final word.")
        longAligner.configureRetake(RetakeLookback.TWO_SENTENCES, RetakeSensitivity.QUICK)
        longAligner.jumpToWord(longTokens.lastIndex)
        assertEquals(2, longAligner.onTranscriptUpdate("EVERY LITTLE DETAIL", isEndpoint = false))
    }

    @Test
    fun aCommonPhraseInAnAdLibDoesNotPullItBack() {
        readEverythingUpTo("BECAUSE THE SPEECH RECOGNITION MODEL RUNS COMPLETELY OFFLINE ON THE TABLET'S PROCESSOR THERE IS NO INTERNET LATENCY AND ZERO CLOUD SUBSCRIPTION REQUIRED")
        val before = aligner.cursor
        assertEquals(before, speak("IT SITS RIGHT HERE ON THE TABLET"))
    }

    @Test
    fun aLineTheScriptRepeatsIsReadForwards() {
        val repeating = VoiceSyncAligner()
        val repeatTokens = repeating.loadScript(
            "Keep the camera rolling please. Now a short pause here. Keep the camera rolling please. Thanks."
        )
        fun say(utterance: String) {
            val said = mutableListOf<String>()
            utterance.split(" ").forEach { said += it; repeating.onTranscriptUpdate(said.joinToString(" "), false) }
        }
        say("KEEP THE CAMERA ROLLING PLEASE")
        repeating.onTranscriptUpdate("KEEP THE CAMERA ROLLING PLEASE", true)
        say("NOW A SHORT PAUSE HERE")
        repeating.onTranscriptUpdate("NOW A SHORT PAUSE HERE", true)
        say("KEEP THE CAMERA ROLLING")
        val secondRolling = repeatTokens.indexOfLast { it.normalized == "rolling" }
        assertEquals(secondRolling, repeating.cursor)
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
