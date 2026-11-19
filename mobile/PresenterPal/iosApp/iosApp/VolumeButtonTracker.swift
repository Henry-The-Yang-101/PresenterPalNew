/// Separates our volume writes from observed button changes, without a cooldown.
struct VolumeButtonTracker {
    enum Direction { case up, down }

    let baseline: Float = 0.5
    private var ready = false
    private var resetInFlight = false

    /// Call immediately before writing the baseline, never when merely scheduling it.
    mutating func beginReset(from volume: Float) -> Bool {
        if isBaseline(volume) {
            ready = true // No write, so no reset notification to consume.
            return false
        }
        guard !resetInFlight else { return false }
        resetInFlight = true
        return true
    }

    mutating func changed(from old: Float, to new: Float) -> Direction? {
        if resetInFlight, isBaseline(new) {
            resetInFlight = false
            ready = true
            return nil
        }
        guard ready, abs(new - old) > 0.001 else { return nil }
        // A button can return the volume to 50% before our scheduled reset runs.
        // That is still a press, not an acknowledgement of a write we haven't made.
        return new > old ? .up : .down
    }

    private func isBaseline(_ volume: Float) -> Bool { abs(volume - baseline) < 0.001 }
}
