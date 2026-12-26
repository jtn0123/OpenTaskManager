#if DEBUG
import Foundation

extension OverviewFixture {
    /// One made-up second: each reading as the sampler would have given it.
    struct Moment {
        let kind: Kind
        let index: Int
        let traces: OverviewFixtureTraces
        let cores: Int

        private var last: Int { OverviewFixtureTraces.samples - 1 }
        /// A small steady wobble, 0 at the newest sample, for the kinds with no traces of their own.
        private var wobble: Double { Double(last - index) == 0 ? 0 : sin(Double(index) * 0.9) * 0.5 + sin(Double(index) * 2.3) * 0.5 }

        /// The whole CPU's load, a fraction.
        private var load: Double {
            switch kind {
            case .easy, .tight: traces.cpu[index] / 100
            // It climbs to the limit in the first half and stays.
            case .busy: min(1, 0.55 + Double(index) / Double(last) * 0.9)
            case .bare: 0.127 + 0.02 * wobble
            }
        }

        var cpu: CPUSample {
            let final = Self.coreLoads(kind, cores: cores), peaks = Self.corePeaks(kind, cores: cores)
            let now = traces.cpu[last] / 100, most = traces.cpu[OverviewFixtureTraces.peak] / 100
            let usage = (0..<cores).map { core -> Double in
                guard kind == .easy || kind == .tight else { return min(final[core] * load / Self.finalLoad(kind), peaks[core]) }
                // Between its load now and its peak as the whole CPU goes, so its peak falls where the CPU's does.
                return load <= now ? final[core] * load / now
                    : final[core] + (peaks[core] - final[core]) * min((load - now) / (most - now), 1)
            }
            return CPUSample(usage: load, user: load * 0.75, system: load * 0.25, coreUsage: usage, coreSystem: usage.map { $0 * 0.25 },
                             loadAverage: kind == .busy ? [31.6, 24.8, 14.2] : kind == .bare ? [0.42, 0.61, 0.38] : [2.41, 2.88, 2.6])
        }

        private static func finalLoad(_ kind: Kind) -> Double { kind == .busy ? 1 : 0.127 }

        private static func coreLoads(_ kind: Kind, cores: Int) -> [Double] {
            switch kind {
            case .easy, .tight: [71, 64, 58, 41, 33, 22, 38, 31, 27, 24, 22, 19, 17, 15, 12, 9, 7, 4].map { $0 / 100 }
            case .busy: [Double](repeating: 1, count: cores)
            case .bare: [0.21, 0.15, 0.1, 0.05]
            }
        }

        private static func corePeaks(_ kind: Kind, cores: Int) -> [Double] {
            switch kind {
            case .easy, .tight: [98, 97, 95, 92, 88, 84, 72, 68, 64, 59, 56, 52, 49, 46, 42, 38, 35, 31].map { $0 / 100 }
            case .busy, .bare: [Double](repeating: 1, count: cores)
            }
        }

        /// Gigabytes.
        private struct MemoryUse {
            var physical = 48.0
            let app: Double
            let wired: Double
            let compressed: Double
            var swap = 0.0
        }

        var memory: MemorySample {
            let use = switch kind {
            case .easy: MemoryUse(app: 16.7, wired: 5.9, compressed: 4.3, swap: 488.0 / 1024)
            case .tight: MemoryUse(app: 31.2, wired: 6.1, compressed: 6.8, swap: 6.2 - 1.1 * Double(last - index) / Double(last))
            case .busy: MemoryUse(app: 24.1, wired: 6.4, compressed: 2.2)
            case .bare: MemoryUse(physical: 8, app: 3.1, wired: 1.2, compressed: 0.4)
            }
            let physical = use.physical, used = use.app + use.wired + use.compressed
            let left = OverviewFixture.bytes(physical - used)
            return MemorySample(
                physical: OverviewFixture.bytes(physical), used: OverviewFixture.bytes(used), app: OverviewFixture.bytes(use.app),
                wired: OverviewFixture.bytes(use.wired), compressed: OverviewFixture.bytes(use.compressed), cached: left / 2, free: left / 4,
                swapUsed: OverviewFixture.bytes(use.swap), swapTotal: OverviewFixture.bytes(use.swap > 0 ? 8 : 0),
                pressure: kind == .tight ? .warning : .normal, availablePercent: Int(((physical - used) / physical * 100).rounded()),
                pageIns: 0, pageOuts: 0, swapIns: 0, swapOuts: 0, pageInRate: 0, pageOutRate: 0, swapInRate: 0, swapOutRate: 0,
                compressionRate: 0, decompressionRate: 0
            )
        }

        var disks: [DiskSample] {
            func disk(_ bsdName: String, _ name: String, read: Double, write: Double, isInternal: Bool = true) -> DiskSample {
                DiskSample(bsdName: bsdName, model: isInternal ? "APPLE SSD" : "External SSD", isInternal: isInternal, isSolidState: true,
                           size: nil, name: name, imagePath: nil, readBytesPerSecond: read * OverviewFixture.megabyte,
                           writeBytesPerSecond: write * OverviewFixture.megabyte, readOperationsPerSecond: 0, writeOperationsPerSecond: 0,
                           totalRead: 0, totalWritten: 0, activeFraction: min((read + write) / 400, 1))
            }
            return switch kind {
            case .easy, .tight: [disk("disk0", "Macintosh HD", read: traces.diskRead[index], write: traces.diskWrite[index])]
            case .busy: [disk("disk0", "Macintosh HD", read: 96 + 20 * wobble, write: 486 + 60 * wobble),
                         disk("disk4", "Photography Archive 2019–2026", read: 68 + 9 * wobble, write: 0, isInternal: false)]
            case .bare: [disk("disk0", "Macintosh HD", read: 0, write: 0)]
            }
        }

        var link: NetworkInterfaceSample {
            let (received, sent): (Double, Double) = switch kind {
            case .easy, .tight: (traces.received[index], traces.sent[index])
            case .busy: (88.1 + 12 * wobble, 31.1 + 5 * wobble)
            case .bare: (0, 0)
            }
            let isWiFi = kind != .bare
            return NetworkInterfaceSample(
                name: "en0", displayName: isWiFi ? "Wi-Fi" : "Ethernet", kind: isWiFi ? .wifi : .ethernet, isUp: true,
                addresses: ["192.0.2.12"], linkSpeed: nil, receivedBytesPerSecond: received * OverviewFixture.megabyte,
                sentBytesPerSecond: sent * OverviewFixture.megabyte, totalReceived: 0, totalSent: 0
            )
        }

        var gpu: GPUSample {
            guard kind != .bare else {
                return GPUSample(registryID: 1, name: "Apple Paravirtual device", coreCount: nil, deviceUtilization: nil,
                                 rendererUtilization: nil, tilerUtilization: nil, memoryInUse: OverviewFixture.bytes(0.2), memoryAllocated: nil)
            }
            let busy = kind == .busy ? 0.84 + 0.05 * wobble : traces.gpu[index] / 100
            return GPUSample(registryID: 1, name: "Apple M5 Pro", coreCount: 20, deviceUtilization: busy, rendererUtilization: busy * 0.9,
                             tilerUtilization: busy * 0.3, memoryInUse: OverviewFixture.bytes(kind == .busy ? 11.8 : 1.4), memoryAllocated: nil)
        }

        var power: PowerSample {
            let watts: Double? = switch kind {
            case .easy, .tight: traces.watts[index]
            case .busy: 118.6 + 6 * wobble
            case .bare: nil
            }
            return PowerSample(systemWatts: watts, battery: nil, isLowPowerMode: false, thermalState: kind == .busy ? .fair : .nominal,
                               adapter: nil, systemWattsSource: watts == nil ? nil : .smcSystemTotal)
        }

        func process(_ app: App, path: String?) -> ProcessSample {
            // A steady app takes its part of the whole CPU's load; the rest vary as their traces do.
            let share = app.trace.flatMap { traces.apps[$0]?[index] } ?? app.share * load / Self.finalLoad(kind)
            let isBare = kind == .bare
            return ProcessSample(
                pid: app.pid, parentPID: 1, responsiblePID: app.pid, uid: app.isSystem ? 0 : 501, userName: app.isSystem ? "root" : "user",
                name: app.name, executablePath: path, state: .running, nice: 0, startTime: Date(timeIntervalSince1970: 1_800_000_000),
                isTranslated: false, isRestricted: app.isSystem, cpuPercent: share * Double(cores), cpuTime: 600,
                memory: OverviewFixture.bytes(app.memory), residentMemory: OverviewFixture.bytes(app.memory), threadCount: 12,
                diskReadRate: app.disk * 0.75 * OverviewFixture.megabyte, diskWriteRate: app.disk * 0.25 * OverviewFixture.megabyte,
                diskReadTotal: 0, diskWriteTotal: 0, powerWatts: isBare ? nil : app.watts, gpuFraction: isBare ? nil : app.gpu,
                gpuTime: isBare || app.gpu == nil ? nil : 1
            )
        }
    }
}
#endif
