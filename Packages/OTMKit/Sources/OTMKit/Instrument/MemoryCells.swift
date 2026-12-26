import Foundation

/// Shares out a row of cells among amounts.
public enum CellShares {
    /// Whole cells for each of `parts`, `cells` of them in all: each part's
    /// share rounded down, with the cells left over going to the largest
    /// remainders, so they always add up. A part that isn't zero gets at
    /// least one, from whichever has the most, while there are cells enough.
    public static func allocate(_ parts: [Double], cells: Int) -> [Int] {
        let parts = parts.map { $0.isFinite ? max($0, 0) : 0 }
        let whole = parts.reduce(0, +)
        guard cells > 0, whole > 0 else { return parts.map { _ in 0 } }
        let exact = parts.map { $0 / whole * Double(cells) }
        var shares = exact.map { Int($0) }
        let byRemainder = parts.indices.sorted {
            let (left, right) = (exact[$0] - Double(shares[$0]), exact[$1] - Double(shares[$1]))
            return left == right ? $0 < $1 : left > right
        }
        for index in byRemainder.prefix(max(cells - shares.reduce(0, +), 0)) { shares[index] += 1 }
        for index in parts.indices.sorted(by: { parts[$0] > parts[$1] }) where parts[index] > 0 && shares[index] == 0 {
            guard let richest = shares.indices.max(by: { shares[$0] < shares[$1] }), shares[richest] > 1 else { break }
            shares[richest] -= 1
            shares[index] = 1
        }
        return shares
    }
}

/// The Overview's memory meter: a cell for each gigabyte where they fit.
public struct MemoryCells: Equatable, Sendable {
    public enum Kind: Sendable, Equatable, CaseIterable { case app, wired, compressed, remaining }

    /// Narrower than this from cell to cell, an outlined one closes up.
    static let leastPitch = 6.5
    /// The gap's share of a cell's pitch.
    static let gapShare = 0.237
    /// A few wide cells stand no further apart than this, in points.
    static let widestGap = 4.0

    public let gigabytes: Int
    public let gigabytesPerCell: Int
    /// Cells of each kind, in `Kind`'s order.
    public let shares: [Int]
    public let cellWidth: Double
    private let pitch: Double
    private let gap: Double
    private let scale: Double

    public var count: Int { shares.reduce(0, +) }

    public init(_ memory: MemorySample, width: Double, scale: Double = 2) {
        self.init(physical: Double(memory.physical), app: Double(memory.app), wired: Double(memory.wired),
                  compressed: Double(memory.compressed), width: width, scale: scale)
    }

    public init(physical: Double, app: Double, wired: Double, compressed: Double, width: Double, scale: Double = 2) {
        gigabytes = max(Int((physical / 1_073_741_824).rounded(.up)), 1)
        gigabytesPerCell = Self.gigabytesPerCell(gigabytes, width: width)
        let cells = (gigabytes + gigabytesPerCell - 1) / gigabytesPerCell
        let remaining = max(physical - app - wired - compressed, 0)
        shares = CellShares.allocate([app, wired, compressed, remaining], cells: cells)
        self.scale = scale
        gap = min(max(width, 1) / (Double(cells) - Self.gapShare) * Self.gapShare, Self.widestGap)
        pitch = (max(width, 1) + gap) / Double(cells)
        cellWidth = max(((pitch - gap) * scale).rounded(.down), 1) / scale
    }

    /// The fewest gigabytes to a cell that leave cells wide enough to tell
    /// apart: 1, 2, 4 and so on, always a whole share of a Mac's memory.
    static func gigabytesPerCell(_ gigabytes: Int, width: Double) -> Int {
        var each = 1
        while each < gigabytes, width / Double((gigabytes + each - 1) / each) < leastPitch { each *= 2 }
        return each
    }

    public func kind(of cell: Int) -> Kind {
        var end = 0
        for (kind, share) in zip(Kind.allCases, shares) {
            end += share
            if cell < end { return kind }
        }
        return .remaining
    }

    /// A cell's left edge, on a whole device pixel.
    public func position(of cell: Int) -> Double {
        (Double(cell) * pitch * scale).rounded() / scale
    }

    /// The marks under the meter, in gigabytes, both ends included: quarters
    /// where they're whole cells, else thirds or halves, else the ends alone.
    public var ticks: [Int] {
        let parts = [4, 3, 2].first { gigabytes % $0 == 0 && gigabytes / $0 % gigabytesPerCell == 0 } ?? 1
        return (0...parts).map { gigabytes / parts * $0 }
    }

    /// Where a tick stands: in the gap before its cell, and at the last
    /// cell's end for the whole.
    public func position(ofTick gigabytes: Int) -> Double {
        guard gigabytes > 0 else { return 0 }
        let cell = gigabytes / gigabytesPerCell
        guard cell < count else { return position(of: count - 1) + cellWidth }
        return position(of: cell) - gap / 2
    }

    /// "48 GB" at the end, plain figures before it.
    public func label(ofTick gigabytes: Int) -> String {
        gigabytes == self.gigabytes ? "\(gigabytes) GB" : "\(gigabytes)"
    }

    /// Said under the meter when a cell isn't a gigabyte.
    public var unitCaption: String? {
        gigabytesPerCell == 1 ? nil : "Each cell is \(gigabytesPerCell) GB"
    }
}
