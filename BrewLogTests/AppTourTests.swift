import XCTest
@testable import BrewLog

final class AppTourTests: XCTestCase {
    /// Rebuilding the Brew tab puts a second copy of each element in the same place before the old one goes away.
    func testAnOldCopyLeavingKeepsTheNewOne() {
        let tour = AppTour()
        tour.start(espresso: false)
        let old = UUID(), new = UUID()
        let frame = CGRect(x: 10, y: 50, width: 44, height: 44)
        tour.report("brew.mode", frame: frame, from: old)
        tour.report("brew.mode", frame: frame, from: new)
        tour.report("brew.mode", frame: frame.offsetBy(dx: 5, dy: 0), from: old)
        XCTAssertEqual(tour.currentFrame, frame, "the newest copy counts")
        tour.remove("brew.mode", from: old)
        XCTAssertEqual(tour.currentFrame, frame)
        XCTAssertFalse(tour.isWaiting)
        tour.remove("brew.mode", from: new)
        XCTAssertTrue(tour.isWaiting)
    }
}
