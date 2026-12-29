package com.beamprompter.engine

import com.beamprompter.data.RetakeLookback
import com.beamprompter.data.RetakeSensitivity
import java.text.Normalizer
import kotlin.math.max
import kotlin.math.min

data class ScriptToken(
    val index: Int,
    val normalized: String,
    val rawStart: Int,
    val rawEnd: Int,
    val sentenceIndex: Int = 0
)

/** Stage directions written in square brackets, like [SMILE] or [PAUSE]: shown, but not spoken. */
object ScriptMarkup {
    private val CUE = Regex("\\[[^\\[\\]]*\\]")

    fun cueRanges(text: String): List<IntRange> = CUE.findAll(text).map { it.range }.toList()
}

/**
 * Follows the speaker through the script.
 *
 * The script is split into normalized words that remember their character range. Every recognizer
 * update is matched against a window just behind and ahead of the current word using fuzzy word
 * similarity, so a misheard word, an ad-lib or a skipped sentence doesn't throw the prompter off:
 * ad-libs score too low to move it, and skips are accepted once a few spoken words agree. Starting a
 * passage over is recognized too: a phrase already read, said again, moves the prompter back to it.
 *
 * Recognizer updates arrive on the audio thread while jumps come from the UI thread, so every
 * method that touches the cursor is synchronized.
 */
class VoiceSyncAligner {

    private var scriptTokens: List<ScriptToken> = emptyList()
    private var sentenceStarts: IntArray = IntArray(0)
    private val committedSpokenHistory = ArrayDeque<String>()
    private var lastPartialWords: List<String> = emptyList()
    private var ignoredPartialPrefix: List<String> = emptyList()
    private var currentCursor: Int = 0
    private var retakeLookback: RetakeLookback = RetakeLookback.TWO_SENTENCES
    private var retakeSensitivity: RetakeSensitivity = RetakeSensitivity.BALANCED

    companion object {
        // Scripts written without spaces between words (Chinese, Japanese, Thai, Lao, Khmer, Myanmar)
        // are matched character by character; everything else word by word.
        private val UNSPACED_SCRIPTS = setOf(
            Character.UnicodeScript.HAN, Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA,
            Character.UnicodeScript.THAI, Character.UnicodeScript.LAO, Character.UnicodeScript.KHMER,
            Character.UnicodeScript.MYANMAR
        )
        private val MARKS = Regex("\\p{M}+")
        private val CLEAN_REGEX = Regex("[^\\p{L}\\p{N}]")

        // Common short words get a low weight so a lone "the" never causes a jump.
        private val STOP_WORDS = setOf(
            "the", "a", "an", "and", "or", "but", "to", "of", "in", "on", "at",
            "for", "with", "is", "are", "was", "were", "be", "it", "this", "that",
            "i", "you", "we", "they", "he", "she", "so", "as", "by", "from"
        )

        private const val LOOKAHEAD_WINDOW = 18
        private const val LOOKBACK_WINDOW = 2
        private const val MAX_HISTORY = 12
        private const val MATCH_CONTEXT_WORDS = 4

        // Distance within which RetakeSensitivity.nearWords suffices; further back uses farWords.
        private const val RETAKE_NEAR = 40

        /** Splits a script into words to follow, skipping [bracketed cues]. */
        fun tokenize(rawText: String): List<ScriptToken> {
            val cues = ScriptMarkup.cueRanges(rawText)
            var cueIndex = 0
            var breakCueIndex = 0
            var sentenceIndex = 0
            val tokens = mutableListOf<ScriptToken>()
            for (word in splitWords(rawText)) {
                val start = word.first
                while (cueIndex < cues.size && cues[cueIndex].last < start) cueIndex++
                if (cueIndex < cues.size && start in cues[cueIndex]) continue
                val norm = normalize(rawText.substring(word))
                if (norm.isNotEmpty()) {
                    if (tokens.isNotEmpty()) {
                        val prevEnd = tokens.last().rawEnd
                        while (breakCueIndex < cues.size && cues[breakCueIndex].last < prevEnd) breakCueIndex++
                        if (hasSentenceBreak(rawText, prevEnd, start, cues, breakCueIndex)) {
                            sentenceIndex += 1
                        }
                    }
                    tokens.add(ScriptToken(tokens.size, norm, start, word.last + 1, sentenceIndex))
                }
            }
            return tokens
        }

        private fun isSentenceEndingPunctuation(ch: Char): Boolean = when (ch) {
            '.', '!', '?', '…', '。', '！', '？', '।', '॥', '؟', '۔', '։', '።' -> true
            else -> false
        }

        private fun isAsciiAlphaNum(ch: Char): Boolean =
            ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9'

        /**
         * True when the raw text between two spoken tokens ends a sentence: sentence-ending
         * punctuation outside [bracketed cues], or a blank line separating paragraphs/sections.
         */
        private fun hasSentenceBreak(
            rawText: String,
            prevEnd: Int,
            nextStart: Int,
            cues: List<IntRange>,
            cueStart: Int
        ): Boolean {
            if (prevEnd >= nextStart) return false
            // A lone "." glued between ASCII letters/digits is a decimal or domain (3.50, example.com).
            if (nextStart - prevEnd == 1 && rawText[prevEnd] == '.' &&
                prevEnd > 0 && isAsciiAlphaNum(rawText[prevEnd - 1]) &&
                isAsciiAlphaNum(rawText[nextStart])
            ) {
                return false
            }

            var cueIdx = cueStart
            var sawNewline = false
            for (i in prevEnd until nextStart) {
                val ch = rawText[i]
                if (ch == '\n') {
                    if (sawNewline) return true
                    sawNewline = true
                } else if (ch != ' ' && ch != '\t' && ch != '\r') {
                    sawNewline = false
                }

                while (cueIdx < cues.size && cues[cueIdx].last < i) cueIdx++
                if (cueIdx < cues.size && i in cues[cueIdx]) continue

                if (isSentenceEndingPunctuation(ch)) return true
            }
            return false
        }

        /** Character ranges of the words in [text]; each character of an unspaced script is its own word. */
        fun splitWords(text: String): List<IntRange> {
            val words = mutableListOf<IntRange>()
            var i = 0
            while (i < text.length) {
                val cp = text.codePointAt(i)
                val size = Character.charCount(cp)
                when {
                    !isWordChar(cp) -> i += size
                    isUnspaced(cp) -> {
                        words.add(i until i + size)
                        i += size
                    }
                    else -> {
                        val start = i
                        while (i < text.length) {
                            val c = text.codePointAt(i)
                            if (isWordChar(c) && !isUnspaced(c)) {
                                i += Character.charCount(c)
                            } else if ((c == '\''.code || c == '’'.code) && i + 1 < text.length &&
                                isWordChar(text.codePointAt(i + 1)) && !isUnspaced(text.codePointAt(i + 1))
                            ) {
                                i += 1 // an apostrophe inside a word: don't, l'homme
                            } else break
                        }
                        words.add(start until i)
                    }
                }
            }
            return words
        }

        private fun isWordChar(cp: Int): Boolean = Character.isLetterOrDigit(cp) || when (Character.getType(cp)) {
            Character.NON_SPACING_MARK.toInt(), Character.COMBINING_SPACING_MARK.toInt(), Character.ENCLOSING_MARK.toInt() -> true
            else -> false
        }

        private fun isUnspaced(cp: Int) = Character.UnicodeScript.of(cp) in UNSPACED_SCRIPTS

        /** Lower-case, without accents or punctuation, so "Café" and "cafe" match. */
        fun normalize(word: String): String {
            val decomposed = Normalizer.normalize(word.lowercase(), Normalizer.Form.NFD)
            return CLEAN_REGEX.replace(MARKS.replace(decomposed, ""), "")
        }

        private fun isUnspacedChar(word: String) =
            word.codePointCount(0, word.length) == 1 && isUnspaced(word.codePointAt(0))
    }

    val cursor: Int @Synchronized get() = currentCursor

    @Synchronized
    fun configureRetake(lookback: RetakeLookback, sensitivity: RetakeSensitivity) {
        retakeLookback = lookback
        retakeSensitivity = sensitivity
    }

    @Synchronized
    fun loadScript(rawText: String): List<ScriptToken> {
        scriptTokens = tokenize(rawText)
        sentenceStarts = buildSentenceStarts(scriptTokens)
        currentCursor = 0
        committedSpokenHistory.clear()
        lastPartialWords = emptyList()
        ignoredPartialPrefix = emptyList()
        return scriptTokens
    }

    @Synchronized
    fun reset() {
        currentCursor = 0
        committedSpokenHistory.clear()
        ignoredPartialPrefix = lastPartialWords
    }

    @Synchronized
    fun jumpToWord(wordIndex: Int) {
        if (scriptTokens.isEmpty()) return
        currentCursor = wordIndex.coerceIn(0, scriptTokens.lastIndex)
        committedSpokenHistory.clear()
        ignoredPartialPrefix = lastPartialWords
    }

    /** Clears active utterance tracking when the microphone session stops without an endpoint. */
    @Synchronized
    fun endUtterance() {
        lastPartialWords = emptyList()
        ignoredPartialPrefix = emptyList()
    }

    /**
     * Records recognizer updates arriving while the user is scrolling by hand without moving the
     * cursor, so any words spoken before release are ignored once [jumpToWord] commits the new spot.
     */
    @Synchronized
    fun notePartialDuringScroll(partialTranscript: String, isEndpoint: Boolean) {
        if (isEndpoint) {
            lastPartialWords = emptyList()
            ignoredPartialPrefix = emptyList()
        } else {
            val rawPartialWords = tokenizeRaw(partialTranscript)
            if (rawPartialWords.isNotEmpty()) lastPartialWords = rawPartialWords
        }
    }

    private fun buildSentenceStarts(tokens: List<ScriptToken>): IntArray {
        if (tokens.isEmpty()) return IntArray(0)
        val starts = IntArray(tokens.last().sentenceIndex + 1)
        var nextSentence = 0
        for (token in tokens) {
            if (token.sentenceIndex == nextSentence) {
                starts[nextSentence] = token.index
                nextSentence += 1
            }
        }
        return starts
    }

    /**
     * Called on every recognizer update.
     * @param partialTranscript Text of the current utterance so far.
     * @param isEndpoint True when the recognizer closes the utterance after a pause.
     * @return The script word index the speaker is on.
     */
    @Synchronized
    fun onTranscriptUpdate(partialTranscript: String, isEndpoint: Boolean): Int {
        if (scriptTokens.isEmpty()) return 0

        val rawPartialWords = tokenizeRaw(partialTranscript)
        val partialWords = stripIgnoredPrefix(rawPartialWords)
        if (isEndpoint) {
            lastPartialWords = emptyList()
            ignoredPartialPrefix = emptyList()
        } else if (rawPartialWords.isNotEmpty()) {
            lastPartialWords = rawPartialWords
        }

        val allRecent = buildList {
            addAll(committedSpokenHistory)
            addAll(partialWords)
        }
        val combined = allRecent.takeLast(MATCH_CONTEXT_WORDS)
        val retakeContext = allRecent.takeLast(max(MATCH_CONTEXT_WORDS, retakeSensitivity.farWords))

        if (isEndpoint && partialWords.isNotEmpty()) {
            partialWords.forEach { word ->
                committedSpokenHistory.addLast(word)
                if (committedSpokenHistory.size > MAX_HISTORY) committedSpokenHistory.removeFirst()
            }
        }

        if (combined.isEmpty()) return currentCursor

        val windowStart = if (retakeLookback == RetakeLookback.OFF) currentCursor else max(0, currentCursor - LOOKBACK_WINDOW)
        val windowEnd = min(scriptTokens.lastIndex, currentCursor + LOOKAHEAD_WINDOW)

        var bestIndex = currentCursor
        var bestScore = Float.NEGATIVE_INFINITY
        var bestAheadMatch = 0f // the strongest raw match from the cursor onwards, for the retake check
        var bestAheadCandidate = -1

        for (candidate in windowStart..windowEnd) {
            val match = phraseMatch(combined, candidate, windowStart) ?: continue
            val alignmentScore = match.score
            if (candidate >= currentCursor && alignmentScore > bestAheadMatch) {
                bestAheadMatch = alignmentScore
                bestAheadCandidate = candidate
            }

            // Prefer smooth forward progress.
            val delta = candidate - currentCursor
            val distancePenalty = when {
                delta < 0 -> (-delta) * 0.65f   // strong resistance to jittering backwards
                delta <= 2 -> 0f                // the natural next-word zone
                else -> (delta - 2) * 0.22f     // mild penalty for bigger skips
            }

            val totalScore = alignmentScore - distancePenalty
            if (totalScore > bestScore) {
                bestScore = totalScore
                bestIndex = candidate
            }
        }

        // Bigger jumps need more evidence than stepping one or two words forward.
        val jumpDistance = bestIndex - currentCursor
        val threshold = when {
            jumpDistance in 0..2 -> 1.15f
            jumpDistance in 3..6 -> 2.10f
            jumpDistance > 6 -> 3.20f
            else -> 2.80f // moving backwards needs strong phrase evidence
        }

        if (bestScore >= threshold) currentCursor = bestIndex

        // Starting a passage over: a phrase already read, said again, takes the prompter back there.
        // (Only on fresh words: an update without any would just find the phrase finished last time.)
        if (partialWords.isNotEmpty()) {
            val aheadForRetake = if (retakeContext.size > combined.size && bestAheadCandidate >= 0) {
                max(bestAheadMatch, phraseMatch(retakeContext, bestAheadCandidate, windowStart)?.score ?: 0f)
            } else bestAheadMatch
            findRetake(retakeContext, aheadForRetake)?.let { currentCursor = it }
        }

        // A pause right after saying the word the cursor is on means that word is done: step on to
        // the next one, so the end of a sentence or section scrolls away instead of staying put
        // until the next word is heard. (A pause after an ad-lib doesn't end on the cursor's word,
        // so it doesn't move anything.)
        if (isEndpoint && partialWords.isNotEmpty() && currentCursor < scriptTokens.lastIndex &&
            wordSimilarity(partialWords.last(), scriptTokens[currentCursor].normalized) >= 0.70f
        ) {
            currentCursor += 1
        }
        return currentCursor
    }

    private class PhraseMatch(val score: Float, val words: Int)

    /**
     * How well the trailing spoken words line up with the script when the last of them is script
     * word [candidate], looking no further back than [floor]. One skipped or inserted word is allowed
     * along the way. Null when the last spoken word isn't [candidate] at all.
     */
    private fun phraseMatch(spoken: List<String>, candidate: Int, floor: Int, unbroken: Boolean = false): PhraseMatch? {
        val lastSpoken = spoken.last()
        val anchorSim = wordSimilarity(lastSpoken, scriptTokens[candidate].normalized)
        if (anchorSim < 0.70f) return null

        var score = weightForWord(lastSpoken) * anchorSim
        var words = 1
        var scriptBack = candidate - 1
        for (k in spoken.lastIndex - 1 downTo 0) {
            if (scriptBack < floor) break
            val spokenWord = spoken[k]
            val directSim = wordSimilarity(spokenWord, scriptTokens[scriptBack].normalized)
            val skipSim = if (scriptBack - 1 >= floor) {
                wordSimilarity(spokenWord, scriptTokens[scriptBack - 1].normalized) * 0.85f
            } else 0f

            if (directSim >= 0.72f && directSim >= skipSim) {
                score += weightForWord(spokenWord) * directSim
                words += 1
                scriptBack -= 1
            } else if (skipSim >= 0.72f) {
                score += weightForWord(spokenWord) * skipSim
                words += 1
                scriptBack -= 2
            } else if (unbroken) {
                break
            }
        }
        return PhraseMatch(score, words)
    }

    /**
     * A retake: the speaker went back and is saying a passage they already read. Returns the script
     * word to move back to, or null.
     *
     * Lookback range and match strictness follow [retakeLookback] and [retakeSensitivity]. The same
     * phrase must not also fit from the current word onwards ([aheadMatch]), so a line the script
     * repeats is read forwards rather than backwards.
     */
    private fun findRetake(spoken: List<String>, aheadMatch: Float): Int? {
        if (retakeLookback == RetakeLookback.OFF || currentCursor == 0) return null
        if (spoken.size < retakeSensitivity.nearWords) return null
        val floor = retakeFloor(currentCursor)
        val minUnspaced = when (retakeSensitivity) {
            RetakeSensitivity.QUICK -> 3
            RetakeSensitivity.BALANCED -> 4
            RetakeSensitivity.STRICT -> 5
        }
        var best: Int? = null
        var bestScore = aheadMatch + 0.5f
        // Nearest first, so when the phrase was read more than once, the latest reading wins a tie.
        for (candidate in currentCursor - 1 downTo floor) {
            val match = phraseMatch(spoken, candidate, floor, unbroken = true) ?: continue
            val minWords = if (currentCursor - candidate > RETAKE_NEAR) retakeSensitivity.farWords else retakeSensitivity.nearWords
            if (match.words < minWords) continue
            val strong = match.score >= retakeSensitivity.minScore ||
                (isUnspacedChar(spoken.last()) && match.words >= minUnspaced)
            if (strong && match.score > bestScore) {
                bestScore = match.score
                best = candidate
            }
        }
        return best
    }

    private fun retakeFloor(cursor: Int): Int {
        if (cursor <= 0 || scriptTokens.isEmpty()) return 0
        if (retakeLookback == RetakeLookback.WHOLE_SCRIPT) return 0
        val lastReadSentence = scriptTokens[cursor - 1].sentenceIndex
        val minSentence = max(0, lastReadSentence - (retakeLookback.sentences - 1))
        return max(sentenceStarts[minSentence], max(0, cursor - retakeLookback.maxWords))
    }

    private fun stripIgnoredPrefix(rawPartial: List<String>): List<String> {
        if (ignoredPartialPrefix.isEmpty() || rawPartial.isEmpty()) return rawPartial

        val prefixSize = ignoredPartialPrefix.size
        if (rawPartial.size < prefixSize) {
            val stillPrefix = rawPartial.indices.all { i ->
                val p = ignoredPartialPrefix[i]
                val r = rawPartial[i]
                r == p || (i == rawPartial.lastIndex && (p.startsWith(r) || r.startsWith(p)))
            }
            if (stillPrefix) return emptyList()
            ignoredPartialPrefix = emptyList()
            return rawPartial
        }

        val matchesHead = (0 until prefixSize - 1).all { i -> rawPartial[i] == ignoredPartialPrefix[i] }
        val lastIgnored = ignoredPartialPrefix.last()
        val lastRaw = rawPartial[prefixSize - 1]
        if (matchesHead && (lastRaw == lastIgnored || lastRaw.startsWith(lastIgnored))) {
            if (lastRaw != lastIgnored) {
                ignoredPartialPrefix = rawPartial.subList(0, prefixSize).toList()
            }
            return rawPartial.subList(prefixSize, rawPartial.size)
        }

        ignoredPartialPrefix = emptyList()
        return rawPartial
    }

    private fun weightForWord(word: String): Float = when {
        isUnspacedChar(word) -> 1.0f // single characters repeat a lot, so it takes a few to move
        word in STOP_WORDS -> 1.2f
        word.length <= 3 -> 1.8f
        else -> 2.8f
    }

    private fun tokenizeRaw(text: String): List<String> =
        splitWords(text).map { normalize(text.substring(it)) }.filter { it.isNotEmpty() }

    /** Normalized Levenshtein similarity in [0, 1]. */
    private fun wordSimilarity(a: String, b: String): Float {
        if (a == b) return 1f
        if (a.length < 3 || b.length < 3) return 0f
        val maxLen = max(a.length, b.length)
        return 1f - (levenshtein(a, b).toFloat() / maxLen)
    }

    private fun levenshtein(a: String, b: String): Int {
        var prev = IntArray(b.length + 1) { it }
        var curr = IntArray(b.length + 1)
        for (i in 1..a.length) {
            curr[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                curr[j] = min(min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost)
            }
            val tmp = prev
            prev = curr
            curr = tmp
        }
        return prev[b.length]
    }
}
