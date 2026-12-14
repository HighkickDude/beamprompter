package com.beamprompter.ui

/**
 * Runs of whole lines whose only visible text is cues (without the line breaks around them).
 * Back-to-back cue lines form one run.
 */
internal fun cueOnlyBlocks(text: String, cues: List<IntRange>): List<IntRange> {
    if (cues.isEmpty()) return emptyList()
    val blocks = mutableListOf<IntRange>()
    var start = 0
    while (start <= text.length) {
        val end = text.indexOf('\n', start).let { if (it < 0) text.length else it }
        var hasCue = false
        var onlyCues = true
        for (i in start until end) {
            if (text[i].isWhitespace()) continue
            if (cues.any { i in it }) hasCue = true else { onlyCues = false; break }
        }
        if (hasCue && onlyCues) {
            val last = blocks.lastOrNull()
            if (last != null && last.last + 2 == start) blocks[blocks.lastIndex] = last.first until end
            else blocks.add(start until end)
        }
        start = end + 1
    }
    return blocks
}

/**
 * Each cue run becomes its own paragraph (with a smaller line height). A paragraph already starts on
 * a new line, so the line breaks just outside a run become zero-width spaces; otherwise each would
 * add an empty line. The text keeps its length, so word positions still line up.
 */
internal fun withCueParagraphBreaks(text: String, blocks: List<IntRange>): String {
    if (blocks.isEmpty()) return text
    val chars = text.toCharArray()
    blocks.forEach { block ->
        if (block.first > 0 && chars[block.first - 1] == '\n') chars[block.first - 1] = '\u200B'
        if (block.last + 1 < chars.size && chars[block.last + 1] == '\n') chars[block.last + 1] = '\u200B'
    }
    return String(chars)
}
