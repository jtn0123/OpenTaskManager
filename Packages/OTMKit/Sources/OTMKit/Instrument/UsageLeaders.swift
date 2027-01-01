import Foundation

/// Who is using the most of a resource, held steady enough to read: the names
/// on the Overview don't trade places with every sample.
///
/// Figures are averaged over the last few seconds, and an app takes another's
/// place only once it has been ahead for `hold`, twice that below the first.
/// While two are changing over, the names and figures last shown stay as they
/// were, so the page never says one app uses the most beside a larger figure.
public struct UsageLeaders<ID: Hashable & Sendable>: Sendable {
    public struct Entry: Sendable, Equatable {
        public let id: ID
        /// Its use, averaged over the last few seconds, in the caller's unit.
        public let value: Double
    }

    /// How many are named.
    public let count: Int
    /// The least use that's worth a name: under it an app is idle.
    public let floor: Double
    /// The least difference that shows, under which two are level.
    public let step: Double
    public let hold: TimeInterval
    /// The most first. Empty when every app is idle.
    public private(set) var entries: [Entry] = []

    private var averages: [ID: Double] = [:]
    private var lastTime: TimeInterval?
    /// Since when the names shown haven't been the ones in the lead.
    private var overtakenSince: TimeInterval?

    /// Seconds over which a figure mostly forgets what it was.
    static var memory: TimeInterval { 3 }

    public init(count: Int = 3, floor: Double, step: Double, hold: TimeInterval = 3) {
        self.count = max(count, 1)
        self.floor = floor
        self.step = step
        self.hold = hold
    }

    /// Takes one sample: every app's use now, in any order, at `time` in
    /// seconds on a steady clock. The same sample again changes nothing.
    /// Leave out a sample without a baseline, whose rates are all zero.
    public mutating func update(_ usage: some Sequence<(id: ID, value: Double)>, at time: TimeInterval) {
        guard time != lastTime else { return }
        let ranked = average(usage, at: time)
        let isFirst = lastTime == nil
        lastTime = time
        let leading = ranked.prefix { $0.value >= floor }.prefix(count).map(\.id)
        if isFirst || entries.contains(where: { averages[$0.id] == nil }) {
            // Nothing shown yet, or a name whose app has quit.
            adopt(leading)
        } else if holdsTrue(against: ranked) {
            adopt(entries.map(\.id))
        } else {
            let since = overtakenSince ?? time
            overtakenSince = since
            if time - since >= (leading.first == entries.first?.id ? hold * 2 : hold) { adopt(leading) }
        }
    }

    /// The names with what each uses `now`, so they agree with the whole they're
    /// a part of. Where that would rank them differently, or read as nothing,
    /// the lesser names keep the averages they're named by. Those may stand a
    /// `step` out of order, being level, so only the first is held above the
    /// rest: it keeps its average too just when that would no longer be so.
    public func latest(_ now: (ID) -> Double?) -> [Entry] {
        let read = entries.map { Entry(id: $0.id, value: now($0.id) ?? 0) }
        if read.allSatisfy({ $0.value >= floor / 2 }), zip(read, read.dropFirst()).allSatisfy({ $0.value >= $1.value }) { return read }
        let rest = entries.dropFirst()
        guard let first = read.first, first.value >= floor / 2, rest.allSatisfy({ first.value >= $0.value }) else { return entries }
        return [first] + rest
    }

    /// Forgets everything, as after a pause or sleep.
    public mutating func reset() {
        self = UsageLeaders(count: count, floor: floor, step: step, hold: hold)
    }

    private mutating func average(_ usage: some Sequence<(id: ID, value: Double)>, at time: TimeInterval) -> [Entry] {
        // By time, not by sample, so half-second updates are no jumpier than
        // 2 s ones, and what's remembered over a gap counts for nothing.
        let weight = lastTime.map { time > $0 ? 1 - exp(-(time - $0) / Self.memory) : 1 } ?? 1
        var next: [ID: Double] = [:]
        next.reserveCapacity(averages.count)
        var ranked: [Entry] = []
        for (id, value) in usage where value.isFinite {
            let before = averages[id] ?? 0
            let average = before + (max(value, 0) - before) * weight
            // Idle and never named: not worth following.
            guard average >= floor / 10 || entries.contains(where: { $0.id == id }) else { continue }
            next[id] = average
            if average >= floor / 2 { ranked.append(Entry(id: id, value: average)) }
        }
        averages = next
        return ranked.sorted { $0.value > $1.value }
    }

    /// Whether the names shown are still in order, with nobody else clearly
    /// ahead of the last, and none missing for want of a place.
    private func holdsTrue(against ranked: [Entry]) -> Bool {
        let shown = entries.map { averages[$0.id] ?? 0 }
        guard shown.allSatisfy({ $0 >= floor / 2 }), zip(shown, shown.dropFirst()).allSatisfy({ $0 >= $1 - step }) else { return false }
        let other = ranked.first { entry in !entries.contains { $0.id == entry.id } }?.value ?? 0
        return entries.count < count ? other < floor : other <= (shown.last ?? 0) + step
    }

    private mutating func adopt(_ ids: [ID]) {
        entries = ids.map { Entry(id: $0, value: averages[$0] ?? 0) }
        overtakenSince = nil
    }
}

extension UsageLeaders {
    /// The leaders in CPU, in per-core percent as processes' figures are:
    /// idle under half a percent of the whole CPU, level within what a tenth
    /// of a percent of the chosen scale shows.
    public static func cpu(_ scale: CPUScale, count: Int = 3) -> UsageLeaders {
        UsageLeaders(count: count, floor: 0.5 * Double(max(scale.logicalCores, 1)), step: scale.shownStep)
    }
}
