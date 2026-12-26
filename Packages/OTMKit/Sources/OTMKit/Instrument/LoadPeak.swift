import Foundation

/// Who used the most CPU in one sample, kept in a ring beside the CPU's own
/// history so a spike can be put to a name after its app has quit. One
/// small value a sample, whatever is running.
public struct LoadLeader: Sendable, Hashable {
    public let name: String
    /// Its share of the whole CPU, a fraction as the CPU's usage is.
    public let share: Double

    public init(name: String, share: Double) {
        self.name = name
        self.share = share
    }

    /// "mostly swift-frontend" when it was at least half of a load of
    /// `total`, otherwise "led by swift-frontend": the largest of many is
    /// not the cause of the whole. Nil without a name or a share to go by.
    public func attribution(ofTotal total: Double) -> String? {
        guard !name.isEmpty, share.isFinite, total.isFinite, share > 0, total > 0 else { return nil }
        return (share >= total / 2 ? "mostly " : "led by ") + name
    }
}

/// The one spike worth pointing at in the CPU history: the highest sample,
/// where it stands clear of the usual load and has already passed.
public struct LoadPeak: Sendable, Equatable {
    public let share: Double
    /// How many samples before the newest it was.
    public let ago: Int

    public init(share: Double, ago: Int) {
        self.share = share
        self.ago = ago
    }

    /// Fewer samples than this say little about what's usual.
    static let minimumSamples = 12
    /// Until this many samples have followed it, a high load may still be
    /// rising, and the live figure beside it says the same.
    static let settledAfter = 3

    /// The peak of the last `recorded` of `shares` (oldest first), on a scale
    /// topping out at `top`. Nil when nothing stands out: a peak is half as
    /// high again as the median, and clear of it by a sixth of the scale and
    /// by five points. The newest of equals wins.
    public static func find(in shares: [Double], recorded: Int, top: Double) -> LoadPeak? {
        let recent = shares.suffix(max(recorded, 0)).filter(\.isFinite)
        guard recent.count >= minimumSamples, recent.count == min(recorded, shares.count) else { return nil }
        var peak = LoadPeak(share: -.infinity, ago: 0)
        for (index, share) in recent.enumerated() where share >= peak.share {
            peak = LoadPeak(share: share, ago: recent.count - 1 - index)
        }
        let median = recent.sorted()[recent.count / 2]
        guard peak.ago >= settledAfter, peak.share >= median * 1.5,
              peak.share - median >= max(top / 6, 0.05) else { return nil }
        return peak
    }

    /// What the note says, the fullest wording first: the figure, set
    /// stronger, and what follows it. "61%" and ", 56 s ago, mostly
    /// swift-frontend", then without the name where that's too long.
    public func wordings(interval: TimeInterval, leader: LoadLeader?) -> [Wording] {
        let when = ", \(Format.timeSpan((Double(ago) * interval).rounded())) ago"
        let figure = Format.percent(share)
        let plain = Wording(figure: figure, rest: when)
        guard let who = leader?.attribution(ofTotal: share) else { return [plain] }
        return [Wording(figure: figure, rest: "\(when), \(who)"), plain]
    }

    public struct Wording: Sendable, Hashable {
        public let figure: String
        public let rest: String
        public var text: String { figure + rest }
    }
}
