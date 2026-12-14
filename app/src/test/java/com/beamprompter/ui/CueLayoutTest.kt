package com.beamprompter.ui

import com.beamprompter.engine.ScriptMarkup
import org.junit.Assert.assertEquals
import org.junit.Test

class CueLayoutTest {

    private fun blocks(text: String) = cueOnlyBlocks(text, ScriptMarkup.cueRanges(text))

    @Test
    fun `a cue on its own line is a block, a cue inside a sentence is not`() {
        val text = "Intro line.\n[SMILE]\nThey steal [BEAT] the font."
        assertEquals(listOf(12..18), blocks(text))
    }

    @Test
    fun `back-to-back cue lines form one block`() {
        val text = "[A]\n  [B] [C]\nWords"
        assertEquals(listOf(0..12), blocks(text))
    }

    @Test
    fun `line breaks around a block become zero-width and the length stays`() {
        val text = "One.\n\n[PAUSE]\nTwo."
        val b = blocks(text)
        val out = withCueParagraphBreaks(text, b)
        assertEquals(text.length, out.length)
        assertEquals("One.\n​[PAUSE]​Two.", out)
    }

    @Test
    fun `no cues leaves the text alone`() {
        val text = "Plain\ntext"
        assertEquals(text, withCueParagraphBreaks(text, blocks(text)))
    }
}
