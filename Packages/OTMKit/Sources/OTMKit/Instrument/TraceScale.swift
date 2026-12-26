import Foundation

/// The scale of the Overview's small traces, printed under each: "Top 40 W".
/// The tops are the ones the app's other graphs stop at.
public enum TraceScale: Sendable, Hashable {
    /// A share of the whole, as a fraction.
    case share
    case watts
    /// Bytes a second, shown in bytes.
    case bytes

    /// The least a scale tops out at, so an idle trace isn't noise at full height.
    var least: Double {
        switch self {
        case .share: 0.1
        case .watts: 5
        case .bytes: 1_048_576
        }
    }

    /// The round figure over a trace peaking at `peak`.
    public func top(peak: Double) -> Double {
        let peak = peak.isFinite ? max(peak, 0) : 0
        return switch self {
        case .share: AutoScale.bound(for: peak)
        case .watts: GraphMath.ceiling(peak: peak, floor: least)
        case .bytes: GraphMath.ceiling(peak: peak, floor: least, units: .binaryBytes)
        }
    }

    public func caption(top: Double) -> String {
        switch self {
        case .share: "Top \(Format.percent(top))"
        case .watts: "Top \(Self.trimmed(top)) W"
        case .bytes: "Top \(Self.bytes(top))/s"
        }
    }

    private static func bytes(_ value: Double) -> String {
        // Tops are round in their own unit, so "1.25 MB" keeps its figures and "40 MB" has none to spare.
        let text = Format.bytes(value).split(separator: " ")
        guard let figure = text.first.flatMap({ Double($0) }), let unit = text.last else { return Format.bytes(value) }
        return "\(trimmed(figure)) \(unit)"
    }

    private static func trimmed(_ value: Double) -> String {
        let digits = (0...2).first { abs(value * pow(10, Double($0)) - (value * pow(10, Double($0))).rounded()) < 1e-6 } ?? 2
        return Format.fixed(value, digits)
    }
}

/// Two series on one scale, the first a line above zero and the second a
/// block hung below it, as Disk and Network draw theirs.
public struct PairedTraceScale: Sendable, Hashable {
    /// The value at the top of the upper part, which the caption prints.
    public let top: Double
    /// Where zero lies, as a share of the height from the top.
    public let base: Double

    /// Zero's places: low for the usual busier first series, higher when
    /// the second needs the room.
    static let bases = [0.68, 0.5, 0.32]

    /// The value at the bottom.
    public var bottom: Double { top * (1 - base) / base }

    /// The place for zero that lets both peaks fit under the lowest top, the
    /// lower place where they tie. A value is as tall below as above.
    public init(_ scale: TraceScale, firstPeak: Double, secondPeak: Double) {
        let options = Self.bases.map { base in
            let second = secondPeak.isFinite ? max(secondPeak, 0) : 0
            return (base: base, top: scale.top(peak: max(firstPeak.isFinite ? firstPeak : 0, second * base / (1 - base))))
        }
        // Points a unit of value gets: base over top, the more the better.
        let best = options.dropFirst().reduce(options[0]) { $1.base / $1.top > $0.base / $0.top * (1 + 1e-9) ? $1 : $0 }
        (top, base) = (best.top, best.base)
    }
}
