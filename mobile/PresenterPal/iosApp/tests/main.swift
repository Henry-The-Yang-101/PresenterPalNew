import XCTest

final class VolumeButtonTrackerTests: XCTestCase {
    func testAlternatingPressesBeforeResetEachSendOneCommand() {
        var tracker = VolumeButtonTracker()
        XCTAssertFalse(tracker.beginReset(from: 0.5))
        let volumes: [Float] = [0.5, 0.5625, 0.5, 0.4375, 0.5, 0.5625, 0.5]
        let commands = zip(volumes, volumes.dropFirst()).compactMap {
            tracker.changed(from: $0, to: $1)
        }
        XCTAssertEqual(commands, [.up, .down, .down, .up, .up, .down])
        // The buttons already returned to the baseline, so no reset is necessary.
        XCTAssertFalse(tracker.beginReset(from: 0.5))
        XCTAssertEqual(tracker.changed(from: 0.5, to: 0.4375), .down)
    }

    func testResetAcknowledgementsNeverSendCommandsOrSwallowFollowingPress() {
        var tracker = VolumeButtonTracker()
        XCTAssertFalse(tracker.beginReset(from: 0.5))
        for direction in [VolumeButtonTracker.Direction.up, .down, .up, .down] {
            let pressed: Float = direction == .up ? 0.5625 : 0.4375
            XCTAssertEqual(tracker.changed(from: 0.5, to: pressed), direction)
            XCTAssertTrue(tracker.beginReset(from: pressed))
            XCTAssertNil(tracker.changed(from: pressed, to: 0.5))
            XCTAssertNil(tracker.changed(from: 0.5, to: 0.5))
        }
    }

    func testRepeatedPressesDuringResetAreCountedWithoutOverlappingWrites() {
        var tracker = VolumeButtonTracker()
        XCTAssertFalse(tracker.beginReset(from: 0.5))
        XCTAssertEqual(tracker.changed(from: 0.5, to: 0.5625), .up)
        XCTAssertTrue(tracker.beginReset(from: 0.5625))
        XCTAssertEqual(tracker.changed(from: 0.5625, to: 0.625), .up)
        XCTAssertEqual(tracker.changed(from: 0.625, to: 0.5625), .down)
        XCTAssertFalse(tracker.beginReset(from: 0.5625))
        XCTAssertNil(tracker.changed(from: 0.5625, to: 0.5))
        XCTAssertEqual(tracker.changed(from: 0.5, to: 0.4375), .down)
        XCTAssertTrue(tracker.beginReset(from: 0.4375))
    }

    func testInitialCenteringFromVolumeLimitsDoesNotNavigate() {
        for startingVolume: Float in [0, 1] {
            var tracker = VolumeButtonTracker()
            XCTAssertNil(tracker.changed(from: startingVolume, to: startingVolume))
            XCTAssertTrue(tracker.beginReset(from: startingVolume))
            XCTAssertNil(tracker.changed(from: startingVolume, to: 0.5))
            XCTAssertEqual(tracker.changed(from: 0.5, to: 0.5625), .up)
            tracker = VolumeButtonTracker() // Suspension discards the old reset state.
            XCTAssertNil(tracker.changed(from: 0.5625, to: 0.5))
        }
    }
}

let suite = VolumeButtonTrackerTests.defaultTestSuite
suite.run()
guard let result = suite.testRun, result.executionCount == 4, result.hasSucceeded else { exit(1) }
