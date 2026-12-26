#if DEBUG
import Foundation

/// Made-up samples for the Overview (`-overviewFixture easy`, debug builds):
/// the readings a design is judged on, the same every run, to go through the
/// app's own ingestion in place of the sampler's. Values only: nothing here
/// reads this Mac or writes anywhere.
public struct OverviewFixture: Sendable {
    public enum Kind: String, CaseIterable, Sendable {
        /// Nothing needs attention: the usual look.
        case easy
        /// Memory short, with swap growing.
        case tight
        /// Every core at its limit, long names, and more than one volume and disk.
        case busy
        /// A virtual machine that reports no GPU load, power or sensors, 40 seconds in.
        case bare
    }

    public let kind: Kind
    public let topology: CPUTopology
    /// Oldest first, a second apart, the last at the time given.
    public let snapshots: [SystemSnapshot]
    /// Empty where the Mac has none.
    public let sensors: SensorSample
    /// The newest reading of traffic by app.
    public let network: [ProcessNetworkRate]

    /// `volumes` counts how many to have mounted, instead of the kind's own.
    /// `bundlePath` finds an installed app to lend a made-up one its icon.
    public init(_ kind: Kind, now: Date, volumes count: Int? = nil, bundlePath: (String) -> String? = { _ in nil }) {
        self.kind = kind
        let isBare = kind == .bare
        topology = isBare ? Self.virtualTopology : Self.topology
        sensors = isBare ? SensorSample(temperatures: [], fans: []) : Self.sensors
        let traces = OverviewFixtureTraces()
        let apps = Self.apps(kind)
        let paths = Dictionary(uniqueKeysWithValues: apps.map { ($0.pid, bundlePath($0.name).map { "\($0)/Contents/MacOS/App" }) })
        let first = isBare ? OverviewFixtureTraces.samples - 40 : 0
        let topology = topology
        let volumes = count.map { Array(Self.manyVolumes.prefix(max($0, 0))) } ?? Self.volumes(kind)
        snapshots = (first..<OverviewFixtureTraces.samples).map { index in
            let moment = Moment(kind: kind, index: index, traces: traces, cores: topology.logicalCores)
            let ago = Double(OverviewFixtureTraces.samples - 1 - index)
            return SystemSnapshot(
                timestamp: now.addingTimeInterval(-ago), interval: 1, uptime: Self.uptime - ago,
                cpu: moment.cpu, memory: moment.memory, disks: moment.disks, volumes: volumes,
                network: [moment.link], gpus: [moment.gpu], power: moment.power,
                processes: apps.map { moment.process($0, path: paths[$0.pid] ?? nil) }
            )
        }
        network = apps.filter { $0.received + $0.sent > 0 }.map {
            ProcessNetworkRate(pid: $0.pid, name: $0.name, bytesInPerSecond: $0.received * Self.megabyte,
                               bytesOutPerSecond: $0.sent * Self.megabyte)
        }
    }

    static let megabyte = 1_048_576.0
    static let gigabyte = 1_073_741_824.0
    /// "1d 19h".
    static let uptime: TimeInterval = 43 * 3600 + 12 * 60

    static func bytes(_ gigabytes: Double) -> UInt64 { UInt64(gigabytes * gigabyte) }

    private static let topology = CPUTopology(
        brand: "Apple M5 Pro", architecture: "arm64", physicalCores: 18, logicalCores: 18,
        tiers: [.init(level: 0, name: "Super", logicalCPUs: 6, physicalCPUs: 6, l2CacheBytes: nil),
                .init(level: 1, name: "Performance", logicalCPUs: 12, physicalCPUs: 12, l2CacheBytes: nil)],
        tierForCPU: [Int](repeating: 0, count: 6) + [Int](repeating: 1, count: 12),
        l1DataCacheBytes: nil, l1InstructionCacheBytes: nil, l2CacheBytes: nil, l3CacheBytes: nil, isAppleSilicon: true
    )

    private static let virtualTopology = CPUTopology(
        brand: "Apple M5 Pro (Virtual)", architecture: "arm64", physicalCores: 4, logicalCores: 4, tiers: [], tierForCPU: [],
        l1DataCacheBytes: nil, l1InstructionCacheBytes: nil, l2CacheBytes: nil, l3CacheBytes: nil, isAppleSilicon: true
    )

    private static let sensors = SensorSample(
        temperatures: SensorModel.temperatures(from: [("PMU tdie1", 54.2), ("PMU tdie2", 51.8), ("NAND CH0 temp", 38.5)]),
        fans: [.init(id: 0, rpm: 1620, minimumRPM: 1400, maximumRPM: 6500)]
    )

    private static func volume(_ name: String, at mount: String, used: Double, total: Double, disk: String,
                               isInternal: Bool = true) -> VolumeInfo {
        VolumeInfo(name: name, mountPoint: mount, fileSystem: "apfs", totalBytes: bytes(total), availableBytes: bytes(total - used),
                   freeBytes: bytes((total - used) * 0.9), isInternal: isInternal, isRemovable: !isInternal, isRoot: mount == "/",
                   physicalDisk: disk)
    }

    /// For a page with several: roomy, long-named, low on space, and more than have a column each.
    private static let manyVolumes = [
        volume("Macintosh HD", at: "/", used: 588, total: 1000, disk: "disk0"),
        volume("Photography Archive 2019–2026", at: "/Volumes/Archive", used: 2900, total: 4000, disk: "disk4", isInternal: false),
        volume("Backup", at: "/Volumes/Backup", used: 1890, total: 2000, disk: "disk5", isInternal: false),
        volume("Scratch", at: "/Volumes/Scratch", used: 60, total: 500, disk: "disk6", isInternal: false),
        volume("Installers", at: "/Volumes/Installers", used: 121, total: 128, disk: "disk7", isInternal: false),
        volume("Media", at: "/Volumes/Media", used: 5200, total: 8000, disk: "disk8", isInternal: false),
    ]

    private static func volumes(_ kind: Kind) -> [VolumeInfo] {
        switch kind {
        case .easy, .tight: [volume("Macintosh HD", at: "/", used: 588, total: 1000, disk: "disk0")]
        case .bare: [volume("Macintosh HD", at: "/", used: 31, total: 64, disk: "disk0")]
        case .busy: [volume("Macintosh HD", at: "/", used: 953, total: 1000, disk: "disk0"),
                     volume("Photography Archive 2019–2026", at: "/Volumes/Archive", used: 2900, total: 4000, disk: "disk4", isInternal: false)]
        }
    }
}

extension OverviewFixture {
    /// A made-up app and its figures at the newest sample.
    struct App: Sendable {
        let pid: Int32
        let name: String
        /// Whose history it has in `OverviewFixtureTraces`, or a steady share of the CPU, in percent.
        let trace: String?
        var share = 0.0
        /// Gigabytes.
        let memory: Double
        var gpu: Double?
        var watts: Double?
        /// Megabytes a second.
        var disk = 0.0
        var received = 0.0
        var sent = 0.0
        /// Whether it's one of the system's, whose figures are its CPU and memory alone.
        var isSystem = false
    }

    private static func apps(_ kind: Kind) -> [App] {
        switch kind {
        case .easy: usualApps(emulatorMemory: 3.8)
        case .tight: usualApps(emulatorMemory: 21.4)
        case .busy: longNamedApps
        case .bare: virtualApps
        }
    }

    private static func usualApps(emulatorMemory: Double) -> [App] {
        [
            App(pid: 4182, name: "Xcode", trace: "Xcode", memory: 3.2, gpu: 0.021, watts: 6.2, disk: 9.4),
            App(pid: 5310, name: "Android Emulator", trace: "Android Emulator", memory: emulatorMemory, gpu: 0.118, watts: 3.4, disk: 3.1,
                received: 0.6, sent: 0.2),
            App(pid: 9127, name: "swift-frontend", trace: "swift-frontend", memory: 0.91, gpu: 0, watts: 1.6, disk: 14.2),
            App(pid: 391, name: "WindowServer", trace: "WindowServer", memory: 1.2, isSystem: true),
            App(pid: 2204, name: "Safari", trace: "Safari", memory: 2, gpu: 0.034, watts: 0.5, disk: 0.6, received: 3.4, sent: 0.5),
            App(pid: 6018, name: "OpenTaskManager", trace: "OpenTaskManager", memory: 0.1, gpu: 0.012, watts: 0.2),
            App(pid: 733, name: "Spotlight", trace: "Spotlight", memory: 0.36, gpu: 0, watts: 0.1, disk: 4.8),
            App(pid: 618, name: "mds_stores", trace: "mds_stores", memory: 0.21, isSystem: true),
            App(pid: 751, name: "Everything else", trace: "Everything else", memory: 0.4, gpu: 0, watts: 0.1, disk: 1.5,
                received: 0.6, sent: 0.4),
        ]
    }

    private static let longNamedApps = [
        App(pid: 4182, name: "Example Professional Video Editor 2027 (Background Rendering)", trace: nil, share: 63.8, memory: 17.6,
            gpu: 0.71, watts: 41.2, disk: 412),
        App(pid: 5310, name: "Integrated Development Environment Preview", trace: nil, share: 21.4, memory: 8.3, gpu: 0.09, watts: 9.8,
            disk: 86, received: 0.1, sent: 0.1),
        App(pid: 9127, name: "com.example.media.transcoding.service", trace: nil, share: 12.3, memory: 2.1, gpu: 0.12, watts: 5.1, disk: 140),
        App(pid: 2204, name: "Example Cloud Storage Synchronisation Helper", trace: nil, share: 1.6, memory: 0.8, gpu: 0, watts: 0.4,
            disk: 12, received: 88, sent: 31),
        App(pid: 391, name: "WindowServer", trace: nil, share: 0.9, memory: 1.4, isSystem: true),
    ]

    private static let virtualApps = [
        App(pid: 512, name: "Safari", trace: nil, share: 9.4, memory: 0.9),
        App(pid: 733, name: "Spotlight", trace: nil, share: 2.1, memory: 0.3),
        App(pid: 391, name: "WindowServer", trace: nil, share: 1.2, memory: 0.4, isSystem: true),
    ]
}
#endif
