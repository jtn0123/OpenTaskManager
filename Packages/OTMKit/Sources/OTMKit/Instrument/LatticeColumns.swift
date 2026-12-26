import CoreGraphics

/// The CPU history as columns of dots, one per sample with the newest at the
/// right: how many dots each lights, and the rectangles the panel's two dot
/// bitmaps show through.
///
/// The top app's share stands at the foot in bright dots and the rest of the
/// load on it in dimmer ones. A recorded sample lights at least one dot, so
/// an idle stretch never looks like one that wasn't recorded, which lights
/// none. One of these is kept and updated once per sample; its buffers are
/// reused, so nothing is allocated after the first.
public struct LatticeColumns: Sendable {
    /// Shares under this light no dots for the leader: it did nothing to speak of.
    static let leaderFloor = 0.003

    public let columns: Int
    public private(set) var rows: Int
    /// Dots lit in each column, leader and rest together; 0 where nothing was recorded.
    public private(set) var total: [Int]
    /// The part of `total` that is the leader's.
    public private(set) var leader: [Int]
    /// The load behind each column, 0 where unrecorded.
    public private(set) var shares: [Double]
    /// How many columns, from the right, hold a sample.
    public private(set) var recorded = 0
    /// What the bright and the dim dots show through, bottom left origin,
    /// neighbours of one height joined. In points at the pitch last given.
    public private(set) var leaderRects: [CGRect] = []
    public private(set) var restRects: [CGRect] = []

    private var leaderShares: [Double]

    public init(columns: Int = LatticeColumns.samples, rows: Int = LatticeColumns.standardRows) {
        self.columns = max(columns, 1)
        self.rows = max(rows, 1)
        total = [Int](repeating: 0, count: self.columns)
        leader = total
        shares = [Double](repeating: 0, count: self.columns)
        leaderShares = shares
        leaderRects.reserveCapacity(self.columns)
        restRects.reserveCapacity(self.columns)
    }

    /// Two minutes at a sample a second, and never fewer however narrow the page.
    public static let samples = 120
    public static let standardRows = 36

    /// Dots a load of `share` lights on a scale topping out at `top`: at
    /// least one, since it was read, and nil for a figure that wasn't.
    public static func litRows(share: Double, top: Double, rows: Int) -> Int? {
        guard share.isFinite, top > 0 else { return nil }
        return min(max(Int((min(max(share / top, 0), 1) * Double(rows)).rounded()), 1), rows)
    }

    /// Takes the histories as they stand after a sample. `leader` is the top
    /// app's, whose `share` of the whole CPU is a fraction as the total's
    /// is; it may be shorter (an app just launched) or nil. Both are aligned
    /// on their newest sample. True when any dot changed.
    @discardableResult
    public mutating func update<Element>(total history: History<Double>, leader app: History<Element>?, top: Double,
                                         rows newRows: Int? = nil, pitch: Double, share: (Element) -> Double) -> Bool {
        rows = max(newRows ?? rows, 1)
        Self.clear(&shares)
        Self.clear(&leaderShares)
        history.addValues(to: &shares) { $0 }
        app?.addValues(to: &leaderShares, share)
        recorded = min(history.count, columns)
        let changed = light(top: top)
        rebuildRects(pitch: pitch)
        return changed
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

    /// Turns the shares into lit dots.
    private mutating func light(top: Double) -> Bool {
        // The four arrays all have `columns` elements, stay borrowed here and are read and written only inside them.
        let (columns, rows, first) = (columns, rows, columns - recorded)
        var changed = false
        shares.withUnsafeBufferPointer { shareBuffer in
            leaderShares.withUnsafeBufferPointer { appBuffer in
                total.withUnsafeMutableBufferPointer { totalBuffer in
                    leader.withUnsafeMutableBufferPointer { leaderBuffer in
                        guard let share = shareBuffer.baseAddress, let app = appBuffer.baseAddress,
                              let all = totalBuffer.baseAddress, let lead = leaderBuffer.baseAddress else { return }
                        var column = 0
                        while column < columns {
                            let lit = column < first ? 0 : unsafe Self.litRows(share: share[column], top: top, rows: rows) ?? 0
                            let own = unsafe app[column]
                            // Read in the same tick but not the same instant, so an app's can pass the whole's.
                            let bright = lit == 0 || own < Self.leaderFloor ? 0
                                : min(Self.litRows(share: own, top: top, rows: rows) ?? 0, lit)
                            if unsafe all[column] != lit || lead[column] != bright { changed = true }
                            unsafe all[column] = lit
                            unsafe lead[column] = bright
                            column += 1
                        }
                    }
                }
            }
        }
        return changed
    }

    /// The rectangles at `pitch`, which `update` builds; again after a resize.
    public mutating func rebuildRects(pitch: Double) {
        leaderRects.removeAll(keepingCapacity: true)
        restRects.removeAll(keepingCapacity: true)
        // Both arrays have `columns` elements; a run's end is read only while inside them.
        let columns = columns
        total.withUnsafeBufferPointer { totalBuffer in
            leader.withUnsafeBufferPointer { leaderBuffer in
                guard let all = totalBuffer.baseAddress, let lead = leaderBuffer.baseAddress else { return }
                func rect(_ start: Int, _ end: Int, from low: Int, to high: Int) -> CGRect {
                    CGRect(x: Double(start) * pitch, y: Double(low) * pitch,
                           width: Double(end - start) * pitch, height: Double(high - low) * pitch)
                }
                var start = 0
                while start < columns {
                    let (height, bright) = unsafe (all[start], lead[start])
                    var end = start + 1
                    while end < columns, unsafe all[end] == height, unsafe lead[end] == bright { end += 1 }
                    if bright > 0 { leaderRects.append(rect(start, end, from: 0, to: bright)) }
                    if height > bright { restRects.append(rect(start, end, from: bright, to: height)) }
                    start = end
                }
            }
        }
    }
}
