import Foundation

/// The labels round the CPU history: its scale at the right, the two live
/// figures among them, and the time under it.
public enum HistoryAxis {
    /// The scale's middle label: the round step nearest half of `top`, so
    /// 75% is marked at 50% rather than at 37.5%, and half itself where no
    /// step is under the top.
    public static func middle(top: Double) -> Double {
        let half = top / 2
        return AutoScale.steps.filter { $0 < top - 1e-9 }
            .min { left, right in
                let (near, far) = (abs(left - half), abs(right - half))
                return abs(near - far) < 1e-9 ? left > right : near < far
            } ?? half
    }

    /// "2 min ago" and "1 min", which stand before "now", from how far apart
    /// samples really are: at 5 s the same columns reach back ten minutes.
    public static func times(columns: Int, interval: TimeInterval) -> (start: String, middle: String) {
        let span = Double(columns) * interval
        return ("\(Format.timeSpan(span)) ago", Format.timeSpan(span / 2))
    }
}

/// Where the labels at the history's right edge stand, so that none overlaps
/// another. The scale's own stay put; the live ones ("28% in all" and
/// "14% Xcode", always in that order) stand as near their level as there's
/// room for. Heights are points down from the history's top, of centres.
public struct EndLabels: Equatable, Sendable {
    public let top: Double
    /// Nil when the live labels need its room.
    public let middle: Double?
    public let bottom: Double
    public let total: Double?
    /// Nil without a leader, or when the history is too short for both.
    public let leader: Double?
    /// Which gap of the scale each live label is in, to keep it there.
    private let gaps: [Int]

    /// `height` is the history's, `line` the least two centres may be apart.
    /// The levels are where each label would stand by its value, down from
    /// the top. `previous` is the last sample's answer: a load hovering at a
    /// scale label stays on the side of it that it was on until the other is
    /// clearly nearer.
    public init(height: Double, line: Double, middleLevel: Double, totalLevel: Double?, leaderLevel: Double?,
                inset: Double = 6, previous: EndLabels? = nil) {
        top = inset
        bottom = height - inset
        let ends = [inset, bottom]
        let wanted = [totalLevel, leaderLevel].compactMap { $0 }
        let marks = [inset, middleLevel, bottom]
        // The middle label goes before a live one does, and the leader before the total.
        if let places = Self.place(wanted, among: marks, line: line, previous: previous?.gaps) {
            (middle, gaps) = (middleLevel, places.gaps)
            total = totalLevel == nil ? nil : places.centres.first
            leader = leaderLevel == nil ? nil : places.centres.last
        } else if let places = Self.place(wanted, among: ends, line: line, previous: nil) {
            (middle, gaps) = (nil, [])
            total = totalLevel == nil ? nil : places.centres.first
            leader = leaderLevel == nil ? nil : places.centres.last
        } else {
            (middle, gaps) = (nil, [])
            total = Self.place(Array(wanted.prefix(1)), among: ends, line: line, previous: nil)?.centres.first
            leader = nil
        }
    }

    /// Whether each live label stands between the same two of the scale's as in `other`,
    /// so one can move to its new place without crossing any.
    public func sharesGaps(with other: EndLabels) -> Bool {
        gaps == other.gaps && (middle == nil) == (other.middle == nil)
    }

    private typealias Places = (centres: [Double], gaps: [Int])

    /// The nearest spots to `wanted` (one or two, the first the higher)
    /// between `marks`, or nil when they don't fit.
    private static func place(_ wanted: [Double], among marks: [Double], line: Double, previous: [Int]?) -> Places? {
        let gaps = zip(marks, marks.dropFirst()).map { (low: $0 + line, high: $1 - line) }
        guard let first = wanted.first else { return ([], []) }
        var best: (cost: Double, places: Places)?
        func offer(_ centres: [Double], _ indices: [Int]) {
            var cost = zip(centres, wanted).reduce(0) { $0 + ($1.0 - $1.1) * ($1.0 - $1.1) }
            if let previous, previous.count == indices.count {
                cost += zip(previous, indices).reduce(0) { $0 + ($1.0 == $1.1 ? 0 : line * line * 2) }
            }
            if best.map({ cost < $0.cost }) ?? true { best = (cost, (centres, indices)) }
        }
        for (upper, gap) in gaps.enumerated() where gap.low <= gap.high {
            let high = min(max(first, gap.low), gap.high)
            guard wanted.count > 1 else {
                offer([high], [upper])
                continue
            }
            let second = wanted[1]
            for (lower, under) in gaps.enumerated() where lower >= upper && under.low <= under.high {
                let low = min(max(second, under.low), under.high)
                if low - high >= line {
                    offer([high, low], [upper, lower])
                } else if lower == upper, gap.high - gap.low >= line {
                    // Both give way by the same, either side of where they'd meet.
                    let above = min(max((first + second - line) / 2, gap.low), gap.high - line)
                    offer([above, above + line], [upper, lower])
                }
            }
        }
        return best?.places
    }
}
