import AppKit
import OTMKit

/// What the Overview's regions share from one sample to the next: who is
/// using the most of each resource and the verdict, held steady enough to
/// read, and the CPU axis's bound. Whichever region draws first after a
/// sample brings it up to date for the rest. Not observed: it changes while
/// bodies run, and the model they read is what redraws them.
@MainActor
final class OverviewReadings {
    /// An app beside a resource it uses.
    struct Leader {
        var name: String
        var icon: NSImage
        /// As last read, unless `isLately` (or, for the CPU's, unless that
        /// would put the names in another order).
        var value: Double
        var identity: ProcessIdentity?
        /// It used nothing just now, so `value` is its average over the last
        /// few seconds, which is what it's still named for.
        var isLately = false
    }

    let bounds = AutoScaleBounds()
    private(set) var cpu: [Leader] = []
    private(set) var memory: Leader?
    private(set) var gpu: Leader?
    private(set) var power: Leader?
    private(set) var disk: Leader?
    private(set) var network: Leader?
    private(set) var verdict = InstrumentVerdict(nil)
    /// Whether apps' rates have been read, so that nobody named means idle.
    private(set) var hasRates = false

    private var sample: TimeInterval?
    private var wasPaused = false
    private var scale: CPUScale?
    private var cpuUse = UsageLeaders<ProcessIdentity>(floor: 1, step: 1)
    // The steps are what each figure shows; under the floors one reads as nothing.
    private var memoryUse = UsageLeaders<ProcessIdentity>(count: 1, floor: 1_048_576, step: 52_428_800)
    private var gpuUse = UsageLeaders<ProcessIdentity>(count: 1, floor: 0.005, step: 0.005)
    private var powerUse = UsageLeaders<ProcessIdentity>(count: 1, floor: 0.05, step: 0.05)
    private var diskUse = UsageLeaders<ProcessIdentity>(count: 1, floor: 10_240, step: 102_400)
    private var networkUse = UsageLeaders<Int32>(count: 1, floor: 1024, step: 10_240)
    private var steady = SteadyVerdict()

    /// Itself, once it has the model's latest sample. Each panel asks in its
    /// body, and the first to do so works out the figures for them all.
    func updated(by model: AppModel) -> OverviewReadings {
        update(model)
        return self
    }

    private func update(_ model: AppModel) {
        guard let snapshot = model.snapshot else { return }
        let paused = model.isPaused, scale = model.cpuScale
        guard snapshot.uptime != sample || paused != wasPaused || scale != self.scale else { return }
        if scale != self.scale {
            self.scale = scale
            cpuUse = .cpu(scale)
        }
        // Nobody led through a sleep or a pause.
        if let sample, snapshot.uptime < sample || snapshot.uptime - sample > max(snapshot.interval * 3, 10) { reset() }
        (sample, wasPaused) = (snapshot.uptime, paused)
        verdict = steady.update(InstrumentVerdict(SystemPressureReport(snapshot), isPaused: paused), at: snapshot.uptime)
        let groups = model.appGroups
        // The first samples have no apps, then their footprints but no rates, then this
        // app's rate alone. Taken as read, they'd say every other app is idle.
        hasRates = hasRates || groups.lazy.filter { $0.totals.cpuPercent > 0 }.prefix(2).count == 2
        if snapshot.interval > 0, hasRates {
            rank(groups, at: snapshot.uptime)
            networkUse.update(model.networkActivity.apps.latest.lazy.map { (id: $0.key, value: $0.value.total) }, at: snapshot.uptime)
        }
        if !groups.isEmpty { memoryUse.update(Self.use(groups) { Double($0.memory) }, at: snapshot.uptime) }
        name(groups, model)
    }

    private func reset() {
        hasRates = false
        cpuUse.reset()
        memoryUse.reset()
        gpuUse.reset()
        powerUse.reset()
        diskUse.reset()
        networkUse.reset()
    }

    private static func use(_ groups: [ProcessNode], of metric: @escaping (ProcessTotals) -> Double)
        -> some Sequence<(id: ProcessIdentity, value: Double)> {
        groups.lazy.compactMap { group in group.process.map { (id: $0.identity, value: metric(group.totals)) } }
    }

    private func rank(_ groups: [ProcessNode], at time: TimeInterval) {
        cpuUse.update(Self.use(groups, of: \.cpuPercent), at: time)
        gpuUse.update(Self.use(groups, of: \.gpuFraction), at: time)
        powerUse.update(Self.use(groups, of: \.powerWatts), at: time)
        diskUse.update(Self.use(groups, of: \.diskRate), at: time)
    }

    /// Puts names, icons and figures to the leaders, in one walk over the apps.
    private func name(_ groups: [ProcessNode], _ model: AppModel) {
        let wanted = Set(cpuUse.entries.map(\.id) + [memoryUse, gpuUse, powerUse, diskUse].compactMap(\.entries.first?.id))
        var found: [ProcessIdentity: (leader: Leader, totals: ProcessTotals)] = [:]
        for group in groups where found.count < wanted.count {
            guard let process = group.process, wanted.contains(process.identity) else { continue }
            let icon = IconCache.icon(for: process, app: model.regularApps[process.pid])
            found[process.identity] = (Leader(name: model.displayName(for: process), icon: icon, value: 0, identity: process.identity),
                                       group.totals)
        }
        func leader(_ use: UsageLeaders<ProcessIdentity>, _ metric: (ProcessTotals) -> Double) -> Leader? {
            guard let entry = use.entries.first, let app = found[entry.id] else { return nil }
            return Self.reading(app.leader, metric(app.totals), entry.value, floor: use.floor)
        }
        cpu = cpuUse.latest { found[$0]?.totals.cpuPercent }.compactMap { entry in
            guard var leader = found[entry.id]?.leader else { return nil }
            leader.value = entry.value
            return leader
        }
        memory = leader(memoryUse) { Double($0.memory) }
        gpu = leader(gpuUse, \.gpuFraction)
        power = leader(powerUse, \.powerWatts)
        disk = leader(diskUse, \.diskRate)
        network = networkUse.entries.first.map { entry in
            let app = model.networkActivity.identity(entry.id)
            let now = model.networkActivity.apps.latest[entry.id]?.total ?? 0
            return Self.reading(Leader(name: app.name, icon: app.icon, value: now), now, entry.value, floor: networkUse.floor)
        }
    }

    /// A leader at what it uses `now`, or, in a lull, at the average that
    /// keeps its place: its name beside a zero would say nothing true.
    private static func reading(_ leader: Leader, _ now: Double, _ average: Double, floor: Double) -> Leader {
        var leader = leader
        leader.isLately = now < floor / 2 && average > now
        leader.value = leader.isLately ? average : now
        return leader
    }
}
