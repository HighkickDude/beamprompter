package com.beamprompter.ui

import com.beamprompter.engine.ScriptToken

/**
 * The word a tap at character [offset] lands on: the word itself, or the next one when the tap hits
 * a space, punctuation or a cue. Null past the last word.
 */
internal fun wordAtOrAfter(tokens: List<ScriptToken>, offset: Int): Int? =
    tokens.indexOfFirst { it.rawEnd >= offset }.takeIf { it >= 0 }

/**
 * The word to carry on from once the line spanning characters [lineStart] until [lineEnd] has been
 * scrolled onto the eye-line by hand: [current] if it's on that line, otherwise the line's first word
 * (or the next word for an empty/cue line, falling back to the last word past the end).
 */
internal fun wordOnLine(tokens: List<ScriptToken>, lineStart: Int, lineEnd: Int, current: Int): Int? {
    if (tokens.isEmpty()) return null
    tokens.getOrNull(current)?.let { if (it.rawStart in lineStart until lineEnd) return current }
    return tokens.indexOfFirst { it.rawStart >= lineStart }.takeIf { it >= 0 } ?: tokens.lastIndex
}
