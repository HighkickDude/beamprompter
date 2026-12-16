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
    }

    let text: String
    let words: [Word]
    let cues: [NSRange]

    private static let tokens = try! NSRegularExpression(
        pattern: #"\[[^\[\]]*\]|[\p{Han}\p{Hiragana}\p{Katakana}\p{Thai}]\p{M}*|[\p{L}\p{N}\p{M}&&[^\p{Han}\p{Hiragana}\p{Katakana}\p{Thai}]]+(?:['’][\p{L}\p{N}\p{M}]+)*"#
    )

    init(_ text: String) {
        self.text = text
        let raw = text as NSString
        var words = [Word]()
        var cues = [NSRange]()
        for token in Self.tokens.matches(in: text, range: NSRange(location: 0, length: raw.length)) {
            let item = raw.substring(with: token.range)
            if item.hasPrefix("[") {
                cues.append(token.range)
            } else {
                let key = item.folding(options: [.diacriticInsensitive, .caseInsensitive], locale: nil)
                    .filter { $0 != "’" && $0 != "'" }
                words.append(Word(value: key, range: token.range))
            }
        }
        self.words = words
        self.cues = cues
    }

    /// Prefer the closest forward reading. A retake needs three consecutive
    /// words nearby, four farther back, and more than a few short filler words.
    func follow(_ transcript: String, from cursor: Int) -> Int {
        let spoken = Passage(String(transcript.suffix(160))).words.suffix(5).reversed().map(\.value)
        guard let last = spoken.first, words.indices.contains(cursor) else { return cursor }
        var best = cursor
        var strength = 0
        for i in max(0, cursor - 400)...min(cursor + 18, words.count - 1) where words[i].value == last {
            var count = 0
            var length = 0
            for key in spoken {
                guard i >= count, words[i - count].value == key else { break }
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
