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

    func testTwentyRapidPressesPerDirectionRecenterWithoutExtraCommands() {
        for direction in [VolumeButtonTracker.Direction.up, .down] {
            var tracker = VolumeButtonTracker()
            var commands: [VolumeButtonTracker.Direction] = []
            let step: Float = direction == .up ? 0.0625 : -0.0625
            XCTAssertFalse(tracker.beginReset(from: 0.5))
            for _ in 0..<10 {
                if let first = tracker.changed(from: 0.5, to: 0.5 + step) { commands.append(first) }
                XCTAssertTrue(tracker.beginReset(from: 0.5 + step))
                // Another press arrives while the reset is still being applied.
                if let second = tracker.changed(from: 0.5 + step, to: 0.5 + 2 * step) { commands.append(second) }
                XCTAssertFalse(tracker.beginReset(from: 0.5 + 2 * step))
                XCTAssertNil(tracker.changed(from: 0.5 + 2 * step, to: 0.5))
            }
            XCTAssertEqual(commands, Array(repeating: direction, count: 20))
            XCTAssertFalse(tracker.beginReset(from: 0.5))
            // A burst must not leave the first opposite-direction press suppressed.
            let opposite: VolumeButtonTracker.Direction = direction == .up ? .down : .up
            XCTAssertEqual(tracker.changed(from: 0.5, to: 0.5 - step), opposite)
            XCTAssertTrue(tracker.beginReset(from: 0.5 - step))
            XCTAssertEqual(tracker.changed(from: 0.5 - step, to: 0.5 - 2 * step), opposite)
            XCTAssertEqual(tracker.changed(from: 0.5 - 2 * step, to: 0.5 - step), direction)
            XCTAssertNil(tracker.changed(from: 0.5 - step, to: 0.5))
        }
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
