package com.beamprompter.engine

import java.text.Normalizer
import kotlin.math.max
import kotlin.math.min

data class ScriptToken(
    val index: Int,
    val normalized: String,
    val rawStart: Int,
    val rawEnd: Int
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
 * ad-libs score too low to move it, and skips are accepted once a few spoken words agree.
 *
 * Recognizer updates arrive on the audio thread while jumps come from the UI thread, so every
 * method that touches the cursor is synchronized.
 */
class VoiceSyncAligner {

    private var scriptTokens: List<ScriptToken> = emptyList()
    private val committedSpokenHistory = ArrayDeque<String>()
    private var currentCursor: Int = 0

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

        /** Splits a script into words to follow, skipping [bracketed cues]. */
        fun tokenize(rawText: String): List<ScriptToken> {
            val cues = ScriptMarkup.cueRanges(rawText)
            var cueIndex = 0
            val tokens = mutableListOf<ScriptToken>()
            for (word in splitWords(rawText)) {
                val start = word.first
                while (cueIndex < cues.size && cues[cueIndex].last < start) cueIndex++
                if (cueIndex < cues.size && start in cues[cueIndex]) continue
                val norm = normalize(rawText.substring(word))
                if (norm.isNotEmpty()) {
                    tokens.add(ScriptToken(tokens.size, norm, start, word.last + 1))
                }
            }
            return tokens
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
    fun loadScript(rawText: String): List<ScriptToken> {
        scriptTokens = tokenize(rawText)
        reset()
        return scriptTokens
    }

    @Synchronized
    fun reset() {
        currentCursor = 0
        committedSpokenHistory.clear()
    }

    @Synchronized
    fun jumpToWord(wordIndex: Int) {
        if (scriptTokens.isEmpty()) return
        currentCursor = wordIndex.coerceIn(0, scriptTokens.lastIndex)
        committedSpokenHistory.clear()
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

        val partialWords = tokenizeRaw(partialTranscript)
        val combined = buildList {
            addAll(committedSpokenHistory)
            addAll(partialWords)
        }.takeLast(MATCH_CONTEXT_WORDS)

        if (isEndpoint && partialWords.isNotEmpty()) {
            partialWords.forEach { word ->
                committedSpokenHistory.addLast(word)
                if (committedSpokenHistory.size > MAX_HISTORY) committedSpokenHistory.removeFirst()
            }
        }

        if (combined.isEmpty()) return currentCursor

        val windowStart = max(0, currentCursor - LOOKBACK_WINDOW)
        val windowEnd = min(scriptTokens.lastIndex, currentCursor + LOOKAHEAD_WINDOW)

        var bestIndex = currentCursor
        var bestScore = Float.NEGATIVE_INFINITY
        val lastSpoken = combined.last()

        for (candidate in windowStart..windowEnd) {
            val anchorSim = wordSimilarity(lastSpoken, scriptTokens[candidate].normalized)
            if (anchorSim < 0.70f) continue

            // How well does the trailing spoken phrase line up, ending at `candidate`?
            var alignmentScore = weightForWord(lastSpoken) * anchorSim

            var scriptBack = candidate - 1
            for (k in combined.lastIndex - 1 downTo 0) {
                if (scriptBack < windowStart) break
                val spokenWord = combined[k]

                // Allow one skipped or inserted word while checking the context.
                val directSim = wordSimilarity(spokenWord, scriptTokens[scriptBack].normalized)
                val skipSim = if (scriptBack - 1 >= windowStart) {
                    wordSimilarity(spokenWord, scriptTokens[scriptBack - 1].normalized) * 0.85f
                } else 0f

                if (directSim >= 0.72f && directSim >= skipSim) {
                    alignmentScore += weightForWord(spokenWord) * directSim
                    scriptBack -= 1
                } else if (skipSim >= 0.72f) {
                    alignmentScore += weightForWord(spokenWord) * skipSim
                    scriptBack -= 2
                }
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
