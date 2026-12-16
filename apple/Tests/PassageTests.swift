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
}
