import Foundation

struct Script: Identifiable, Codable, Equatable {
    var id = UUID()
    var title = ""
    var text = ""

    var name: String {
        let trimmed = title.trimmingCharacters(in: .whitespacesAndNewlines)
        return trimmed.isEmpty ? "Untitled script" : trimmed
    }

    static let sample = Script(title: "Your first take", text: """
    [LOOK AT THE LENS]
    Welcome to BeamPrompter. The words in blue show where you are in the script.

    [SMILE]
    Take your time. Tap a word to pick up from there, or drag an earlier line back to the markers.

    To film yourself, turn on the camera before you start. Only you and your voice appear in the video.

    [PAUSE]
    And that's a wrap.
    """)
}

/// UTF-16 offsets match TextKit even when a cue contains emoji.
struct Passage {
    struct Word {
        let value: String
        let range: NSRange
        let sentence: Int
    }

    let text: String
    let words: [Word]
    let cues: [NSRange]
    let sentenceStarts: [Int]

    private static let retakeSentences = 2
    private static let retakeMaxWords = 80
    private static let sentenceEnders: Set<unichar> = [
        0x002E, 0x0021, 0x003F, 0x2026, // . ! ? …
        0x3002, 0xFF01, 0xFF1F,         // 。 ！ ？
        0x0964, 0x0965, 0x061F, 0x06D4, // । ॥ ؟ ۔
        0x0589, 0x1362                  // ։ ።
    ]

    private static let tokens = try! NSRegularExpression(
        pattern: #"\[[^\[\]]*\]|[\p{Han}\p{Hiragana}\p{Katakana}\p{Thai}]\p{M}*|[\p{L}\p{N}\p{M}&&[^\p{Han}\p{Hiragana}\p{Katakana}\p{Thai}]]+(?:['’][\p{L}\p{N}\p{M}]+)*"#
    )

    init(_ text: String) {
        self.text = text
        let raw = text as NSString
        var words = [Word]()
        var cues = [NSRange]()
        var sentenceStarts = [Int]()
        var sentence = 0
        var breakCueIndex = 0
        for token in Self.tokens.matches(in: text, range: NSRange(location: 0, length: raw.length)) {
            let item = raw.substring(with: token.range)
            if item.hasPrefix("[") {
                cues.append(token.range)
            } else {
                let key = item.folding(options: [.diacriticInsensitive, .caseInsensitive], locale: nil)
                    .filter { $0 != "’" && $0 != "'" }
                if let prev = words.last {
                    let prevEnd = NSMaxRange(prev.range)
                    while breakCueIndex < cues.count && NSMaxRange(cues[breakCueIndex]) <= prevEnd {
                        breakCueIndex += 1
                    }
                    if Self.hasSentenceBreak(in: raw, from: prevEnd, to: token.range.location,
                                             cues: cues, cueStart: breakCueIndex) {
                        sentence += 1
                        sentenceStarts.append(words.count)
                    }
                } else {
                    sentenceStarts.append(0)
                }
                words.append(Word(value: key, range: token.range, sentence: sentence))
            }
        }
        self.words = words
        self.cues = cues
        self.sentenceStarts = sentenceStarts
    }

    private static func isAsciiAlphaNum(_ unit: unichar) -> Bool {
        (unit >= 0x30 && unit <= 0x39) || (unit >= 0x41 && unit <= 0x5A) || (unit >= 0x61 && unit <= 0x7A)
    }

    private static func hasSentenceBreak(
        in raw: NSString,
        from prevEnd: Int,
        to nextStart: Int,
        cues: [NSRange],
        cueStart: Int
    ) -> Bool {
        guard prevEnd < nextStart else { return false }
        if nextStart - prevEnd == 1, raw.character(at: prevEnd) == 0x002E,
           prevEnd > 0, isAsciiAlphaNum(raw.character(at: prevEnd - 1)),
           isAsciiAlphaNum(raw.character(at: nextStart)) {
            return false
        }
        var cueIdx = cueStart
        var sawNewline = false
        for i in prevEnd..<nextStart {
            let unit = raw.character(at: i)
            if unit == 0x000A {
                if sawNewline { return true }
                sawNewline = true
            } else if unit != 0x0020 && unit != 0x0009 && unit != 0x000D {
                sawNewline = false
            }
            while cueIdx < cues.count && NSMaxRange(cues[cueIdx]) <= i { cueIdx += 1 }
            if cueIdx < cues.count && NSLocationInRange(i, cues[cueIdx]) { continue }
            if sentenceEnders.contains(unit) { return true }
        }
        return false
    }

    private func retakeFloor(from cursor: Int) -> Int {
        guard cursor > 0, !words.isEmpty else { return 0 }
        let lastReadSentence = words[cursor - 1].sentence
        let minSentence = max(0, lastReadSentence - (Self.retakeSentences - 1))
        return max(sentenceStarts[minSentence], max(0, cursor - Self.retakeMaxWords))
    }

    /// Prefer the closest forward reading. A retake only looks back across the
    /// last two sentences (capped for unpunctuated text) and needs three
    /// consecutive words nearby, four farther back, and more than filler words.
    func follow(_ transcript: String, from cursor: Int) -> Int {
        let spoken = Passage(String(transcript.suffix(160))).words.suffix(5).reversed().map(\.value)
        guard let last = spoken.first, words.indices.contains(cursor) else { return cursor }
        let floor = retakeFloor(from: cursor)
        var best = cursor
        var strength = 0
        for i in floor...min(cursor + 18, words.count - 1) where words[i].value == last {
            let minMatchIndex = i < cursor ? floor : 0
            var count = 0
            var length = 0
            for key in spoken {
                guard i >= count, i - count >= minMatchIndex, words[i - count].value == key else { break }
                count += 1
                length += key.count
            }
            if i < cursor {
                guard count >= (cursor - i <= 40 ? 3 : 4),
                      length >= 12 || (count >= 4 && length == count) else { continue }
            } else if i > cursor + 2 && count < (i > cursor + 6 ? 3 : 2) {
                continue
            }
            if count > strength || (count == strength && best < cursor) {
                strength = count
                best = i
            }
        }
        return best
    }
}
