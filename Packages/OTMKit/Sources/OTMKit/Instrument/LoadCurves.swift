/// The CPU history as two curves: the whole load, and the top app's part of
/// it, a sample a point with the newest last.
///
/// One of these is kept and updated once per sample; its buffers are reused,
/// so nothing is allocated after the first.
public struct LoadCurves: Sendable {
    /// Two minutes at a sample a second, and never fewer however narrow the page.
    public static let samples = 120
    /// The points a chart of two minutes draws: one at each end, and one more
    /// that's on its way out at the left while the history glides a sample's
    /// width. Without it the chart would open at its left edge every sample.
    public static let points = samples + 2

    /// Shares of the whole CPU, 0 where nothing was recorded or read.
    public private(set) var whole: [Double]
    /// The leader's part, never more than the whole.
    public private(set) var leader: [Double]
    /// How many points, from the newest, hold a sample.
    public private(set) var recorded = 0

    public init(points: Int = LoadCurves.points) {
        whole = [Double](repeating: 0, count: max(points, 1))
        leader = whole
    }

    /// Takes the histories as they stand after a sample. `leader` is the top
    /// app's, whose `share` of the whole CPU is a fraction as the total's
    /// is; it may be shorter (an app just launched) or nil. Both are aligned
    /// on their newest sample.
    public mutating func update<Element>(total history: History<Double>, leader app: History<Element>?, share: (Element) -> Double) {
        Self.clear(&whole)
        Self.clear(&leader)
        history.addValues(to: &whole) { $0.isFinite ? min(max($0, 0), 1) : 0 }
        app?.addValues(to: &leader) {
            let share = share($0)
            return share.isFinite ? max(share, 0) : 0
        }
        recorded = min(history.count, whole.count)
        capLeader()
    }

    private static func clear(_ buffer: inout [Double]) {
        // A while loop over a pointer, as `GraphMath.monotoneTangents` explains; the index stays inside the buffer.
        buffer.withUnsafeMutableBufferPointer { values in
            guard let value = values.baseAddress else { return }
            var index = 0
            while index < values.count {
                unsafe value[index] = 0
                index += 1
            }
        }
    }

    /// Read in the same tick but not the same instant, so an app's share can pass the whole's.
    private mutating func capLeader() {
        // Both arrays have the same count, stay borrowed here and are read and written only inside it.
        let count = whole.count
        whole.withUnsafeBufferPointer { wholeBuffer in
            leader.withUnsafeMutableBufferPointer { leaderBuffer in
                guard let all = wholeBuffer.baseAddress, let part = leaderBuffer.baseAddress else { return }
                var index = 0
                while index < count {
                    if unsafe part[index] > all[index] { unsafe part[index] = all[index] }
                    index += 1
                }
            }
        }
    }
}
