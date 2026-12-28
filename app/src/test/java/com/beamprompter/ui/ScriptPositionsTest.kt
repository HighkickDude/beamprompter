package com.beamprompter.ui

import com.beamprompter.engine.VoiceSyncAligner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScriptPositionsTest {

    private val text = "One two, [SMILE] three.\nFour five six."
    private val tokens = VoiceSyncAligner.tokenize(text)

    @Test
    fun aTapOnAWordPicksThatWord() {
        assertEquals(1, wordAtOrAfter(tokens, text.indexOf("two")))     // left half
        assertEquals(1, wordAtOrAfter(tokens, text.indexOf("two") + 3)) // right edge
    }

    @Test
    fun aTapBetweenWordsOrOnACuePicksTheNextWord() {
        assertEquals(2, wordAtOrAfter(tokens, text.indexOf("[SMILE]") + 3))
        assertEquals(2, wordAtOrAfter(tokens, text.indexOf(",") + 1))
        assertNull(wordAtOrAfter(tokens, text.length + 1))
    }

    @Test
    fun scrollingKeepsTheCurrentWordWhenItsLineIsOnTheEyeLine() {
        val secondLine = text.indexOf("Four")
        assertEquals(4, wordOnLine(tokens, secondLine, text.length, current = 4))
        // Another line: its first word.
        assertEquals(3, wordOnLine(tokens, secondLine, text.length, current = 1))
        assertEquals(0, wordOnLine(tokens, 0, secondLine, current = 4))
        // Trailing space past the last word falls back to the last word rather than null.
        assertEquals(tokens.lastIndex, wordOnLine(tokens, text.length, text.length, current = 1))
    }
}
