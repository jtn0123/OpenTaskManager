import Foundation

/// The Overview's memory meter: one bar as long as the Mac's memory, a
/// stretch of it for each kind, as long as its share.
public struct MemoryBar: Equatable, Sendable {
    public enum Kind: Sendable, Equatable, CaseIterable { case app, wired, compressed, remaining }

    public struct Stretch: Equatable, Sendable {
        public let start: Double
        public let width: Double
    }

    /// Glass between two kinds.
    static let gap = 2.0
    /// A kind with anything in it is never shorter than this, so its form shows.
    static let least = 5.0

    public let gigabytes: Int
    /// Each kind's stretch in `Kind`'s order, on whole device pixels, and nil for one with nothing in it.
    public let stretches: [Stretch?]
    private let width: Double

    public init(_ memory: MemorySample, width: Double, scale: Double = 2) {
        self.init(physical: Double(memory.physical), app: Double(memory.app), wired: Double(memory.wired),
                  compressed: Double(memory.compressed), width: width, scale: scale)
    }

    public init(physical: Double, app: Double, wired: Double, compressed: Double, width: Double, scale: Double = 2) {
        gigabytes = max(Int((physical / 1_073_741_824).rounded(.up)), 1)
        self.width = max(width, 1)
        let used = [app, wired, compressed].map { $0.isFinite ? max($0, 0) : 0 }
        let parts = used + [max(physical - used.reduce(0, +), 0)]
        let lengths = Self.lengths(of: parts, in: self.width)
        let last = lengths.lastIndex { $0 > 0 }
        var end = 0.0
        stretches = lengths.enumerated().map { index, length in
            guard length > 0 else { return nil }
            let start = (end * scale).rounded() / scale
            end += length
            let stop = (end * scale).rounded() / scale - (index == last ? 0 : Self.gap)
            return Stretch(start: start, width: max(stop - start, 1 / scale))
        }
    }

    /// Each part's share of `width`. One that would be too short to see takes what it needs from the longest.
    private static func lengths(of parts: [Double], in width: Double) -> [Double] {
        let whole = parts.reduce(0, +)
        guard whole > 0 else { return parts.map { _ in 0 } }
        var lengths = parts.map { $0 / whole * width }
        guard width >= (least + gap) * Double(parts.count) * 2 else { return lengths }
        for index in lengths.indices where parts[index] > 0 && lengths[index] < least + gap {
            guard let longest = lengths.indices.max(by: { lengths[$0] < lengths[$1] }) else { break }
            lengths[longest] -= least + gap - lengths[index]
            lengths[index] = least + gap
        }
        return lengths
    }

    public subscript(kind: Kind) -> Stretch? {
        Kind.allCases.firstIndex(of: kind).flatMap { stretches[$0] }
    }

    /// The marks under the meter, in gigabytes, both ends included: quarters
    /// where they're whole gigabytes, else thirds or halves, else the ends alone.
    public var ticks: [Int] {
        let parts = [4, 3, 2].first { gigabytes % $0 == 0 } ?? 1
        return (0...parts).map { gigabytes / parts * $0 }
    }

    /// Where a tick stands.
    public func position(ofTick gigabytes: Int) -> Double {
        width * Double(gigabytes) / Double(self.gigabytes)
    }

    /// "48 GB" at the end, plain figures before it.
    public func label(ofTick gigabytes: Int) -> String {
        gigabytes == self.gigabytes ? "\(gigabytes) GB" : "\(gigabytes)"
    }
}
