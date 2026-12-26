import Foundation

/// The Overview's core meters, one bar for each logical CPU: how tall it
/// stands and where its two-minute peak is marked. In points over its foot.
public enum CoreMeter {
    /// A core that's idle but read shows this much, so it differs from one not read.
    static let least = 2.0
    /// A peak closer to the bar's top than this has nothing to add.
    static let clear = 3.0

    /// A bar's height for a load, on a meter `full` tall: nil for one not read.
    public static func height(_ usage: Double?, of full: Double) -> Double? {
        guard let usage, usage.isFinite else { return nil }
        return min(max(min(usage, 1) * full, least), full)
    }

    /// Where a peak is marked, or nil where the bar all but reaches it.
    public static func peakHeight(_ peak: Double, over bar: Double, of full: Double) -> Double? {
        guard let height = height(peak, of: full), height >= bar + clear else { return nil }
        return height
    }
}

/// One core type's meters: which CPUs, in the order they're numbered, and
/// what the bracket under them says.
public struct CoreMeterGroup: Sendable, Hashable {
    public let label: String
    public let cpus: [Int]

    /// The CPUs by type, fastest first. A CPU whose type isn't known joins
    /// the last group rather than going missing, and a Mac with one type, or
    /// none reported, has one bracket: "8 cores".
    public static func groups(_ topology: CPUTopology) -> [CoreMeterGroup] {
        groups(tiers: topology.tiers.map { ($0.level, $0.name) }, tierForCPU: topology.tierForCPU, count: topology.logicalCores)
    }

    static func groups(tiers: [(level: Int, name: String)], tierForCPU: [Int], count: Int) -> [CoreMeterGroup] {
        guard count > 0 else { return [] }
        var found: [(name: String, cpus: [Int])] = tiers.map { ($0.name, []) }
        for cpu in 0..<count {
            let level = tierForCPU.indices.contains(cpu) ? tierForCPU[cpu] : nil
            guard let index = tiers.firstIndex(where: { $0.level == level }) ?? tiers.indices.last else { break }
            found[index].cpus.append(cpu)
        }
        found.removeAll { $0.cpus.isEmpty }
        guard found.count > 1 else {
            return [CoreMeterGroup(label: count == 1 ? "1 core" : "\(count) cores", cpus: Array(0..<count))]
        }
        return found.map { CoreMeterGroup(label: "\($0.cpus.count) \($0.name.lowercased())", cpus: $0.cpus) }
    }
}

/// Where the meters stand in a row `width` wide: one width for every meter,
/// with a wider gap between core types.
public struct CoreMeterLayout: Equatable, Sendable {
    /// Room at the left for "100", "50" and "0".
    public static let axisWidth = 32.0
    static let groupGap = 14.0
    /// The gap's share of a meter's pitch.
    static let gapShare = 0.28
    /// A few cores in a wide window stop short rather than turn into slabs.
    static let widest = 56.0
    /// Air between two numbers before they read as one.
    static let numberGap = 2.0

    public let meterWidth: Double
    /// Each meter's left edge, a group at a time in the order given.
    public let positions: [[Double]]
    /// Whether every core's figure fits under its meter. All or none: a row
    /// with some missing would read as cores not reporting.
    public let showsNumbers: Bool

    /// `counts` is how many meters each group has; `numberWidth` how wide
    /// "100" is set. Edges land on whole device pixels at `scale`, as does the
    /// pitch, so every gap is the same; what's left over stays at the right.
    public init(counts: [Int], width: Double, numberWidth: Double, scale: Double = 2) {
        let counts = counts.filter { $0 > 0 }
        let total = counts.reduce(0, +)
        guard total > 0 else {
            (meterWidth, positions, showsNumbers) = (0, [], false)
            return
        }
        let room = max(width - Self.axisWidth - Self.groupGap * Double(counts.count - 1), 1)
        let fitting = min(room / (Double(total) - Self.gapShare), Self.widest)
        // Two pixels at least: a meter and its gap.
        let pitch = max((fitting * scale).rounded(.down), 2) / scale
        meterWidth = max((pitch * (1 - Self.gapShare) * scale).rounded(.down), 1) / scale
        var (index, places) = (0, [[Double]]())
        for (group, count) in counts.enumerated() {
            places.append((0..<count).map { Self.axisWidth + Double(index + $0) * pitch + Double(group) * Self.groupGap })
            index += count
        }
        positions = places
        showsNumbers = pitch >= numberWidth + Self.numberGap
    }

    /// The bracket under a group.
    public func bracket(_ group: Int) -> (start: Double, end: Double) {
        guard positions.indices.contains(group), let first = positions[group].first, let last = positions[group].last else { return (0, 0) }
        return (first, last + meterWidth)
    }

    /// Centres for the brackets' labels, `widths` wide: each under the middle
    /// of its bracket, pushed along only as far as it takes to clear the one
    /// before ("2 super" is wider than two meters) and stay within `width`.
    public func labelCentres(widths: [Double], width: Double, gap: Double = 8) -> [Double] {
        var centres: [Double] = []
        var end = -gap
        for (group, label) in widths.enumerated() {
            let (start, stop) = bracket(group)
            centres.append(max((start + stop) / 2, end + gap + label / 2))
            end = (centres.last ?? 0) + label / 2
        }
        // Back from the right edge, for a last label pushed past it.
        var limit = width
        for group in widths.indices.reversed() {
            centres[group] = min(centres[group], limit - widths[group] / 2)
            limit = centres[group] - widths[group] / 2 - gap
        }
        return centres
    }
}

extension History where Element == Double {
    /// The largest finite value among the newest `count`, or 0 when there's none.
    public func peak(last count: Int) -> Double {
        var tail = [Double](repeating: 0, count: Swift.max(Swift.min(count, self.count), 0))
        addValues(to: &tail) { $0 }
        return GraphMath.finitePeak(tail)
    }
}
