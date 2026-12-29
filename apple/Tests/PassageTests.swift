import XCTest
@testable import BeamPrompter

final class PassageTests: XCTestCase {
    func testOffsetsAndCues() {
        let passage = Passage("[🎬 OPEN]Café[WAIT] isn't over.你好")
        XCTAssertEqual(passage.words.map(\.value), ["cafe", "isnt", "over", "你", "好"])
        XCTAssertEqual(passage.cues.count, 2)
        XCTAssertEqual((passage.text as NSString).substring(with: passage.words[0].range), "Café")
        XCTAssertTrue(Passage("[LOOK UP]").words.isEmpty)
    }

    func testFollowAndRetake() {
        let passage = Passage("every little detail counts [SMILE] as you finish the last line")
        XCTAssertEqual(passage.follow("detail counts as you", from: 2), 5)
        XCTAssertEqual(passage.follow("little detail", from: 9), 9)
        XCTAssertEqual(passage.follow("every little detail", from: 9), 2)
        XCTAssertEqual(passage.follow("off script completely", from: 8), 8)
    }

    func testRepeatedLineFavorsForwardReading() {
        let passage = Passage("start the camera again start the camera")
        XCTAssertEqual(passage.follow("start the camera", from: 4), 6)
    }

    func testDistantRetakeNeedsFourWords() {
        let passage = Passage("every little detail counts " + String(repeating: "then ", count: 60))
        XCTAssertEqual(passage.follow("every little detail", from: 60), 60)
        XCTAssertEqual(passage.follow("every little detail counts", from: 60), 3)
    }

    func testRetakeStopsAfterTwoSentences() {
        let passage = Passage("""
            Welcome back to the studio today. Every little detail costs 3.50 dollars [WAIT 2.0!] right now. \
            Because the model runs offline on device. If you pause to catch your breath we wait.
            """)
        let startOfSentence3 = passage.words.firstIndex { $0.value == "if" }!
        let midSentence3 = passage.words.firstIndex { $0.value == "breath" }!
        let detailCounts = passage.words.firstIndex { $0.value == "costs" }!
        let runsOffline = passage.words.firstIndex { $0.value == "offline" }!

        // At the start of sentence 3, sentence 1 is two sentences back (allowed), sentence 0 is three back (ignored).
        XCTAssertEqual(passage.follow("welcome back to the studio", from: startOfSentence3), startOfSentence3)
        XCTAssertEqual(passage.follow("every little detail costs", from: startOfSentence3), detailCounts)

        // Inside sentence 3, only sentence 3 and sentence 2 are in the retake window.
        XCTAssertEqual(passage.follow("every little detail costs", from: midSentence3), midSentence3)
        XCTAssertEqual(passage.follow("the model runs offline", from: midSentence3), runsOffline)
    }

    func testUnpunctuatedRetakeIsCapped() {
        let passage = Passage("every little detail counts " + String(repeating: "then ", count: 110))
        XCTAssertEqual(passage.follow("every little detail counts", from: 110), 110)
        XCTAssertEqual(passage.follow("every little detail counts", from: 110, lookback: .wholeScript), 3)
    }

    func testRetakeLookbackAndSensitivityOptions() {
        let passage = Passage("Welcome back to the studio today. Every little detail counts right now. Because the model runs offline on device. If you pause we wait.")
        let startOfSentence3 = passage.words.firstIndex { $0.value == "if" }!
        let runsOffline = passage.words.firstIndex { $0.value == "offline" }!
        let studio = passage.words.firstIndex { $0.value == "studio" }!

        XCTAssertEqual(passage.follow("the model runs offline", from: startOfSentence3, lookback: .off), startOfSentence3)
        XCTAssertEqual(passage.follow("every little detail counts", from: startOfSentence3, lookback: .oneSentence), startOfSentence3)
        XCTAssertEqual(passage.follow("the model runs offline", from: startOfSentence3, lookback: .oneSentence), runsOffline)
        XCTAssertEqual(passage.follow("welcome back to the studio", from: startOfSentence3, lookback: .threeSentences), studio)
        XCTAssertEqual(passage.follow("model runs offline", from: startOfSentence3, lookback: .twoSentences, sensitivity: .strict), startOfSentence3)
        XCTAssertEqual(passage.follow("the model runs offline", from: startOfSentence3, lookback: .twoSentences, sensitivity: .strict), runsOffline)
    }
}
