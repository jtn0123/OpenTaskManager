import Foundation
import OTMKit

/// The phone's view of the speed tests, and starting and cancelling them.
extension CompanionStore {
    /// The disk the phone's speed test runs on: the home volume's.
    private var benchmarkDisk: String {
        DiskSpeedStore.shared.homeDisk ?? model?.snapshot?.disks.first { !$0.isDiskImage }?.bsdName ?? "disk0"
    }

    private var benchmarkInterface: String {
        model?.snapshot?.network.first(where: \.isPrimary)?.name ?? "en0"
    }

    func handleBenchmarks() async -> CompanionHTTPResponse {
        await DiskSpeedStore.shared.load()
        await NetworkQualityStore.shared.load()
        var results: [CompanionBenchmarkResult] = []
        if let cpu = CPUBenchmarkStore.shared.history.first {
            results.append(summarize(BenchmarkRun(cpu)))
        }
        if let gpu = GPUBenchmarkStore.shared.history.first {
            results.append(summarize(BenchmarkRun(gpu)))
        }
        if let disk = DiskSpeedStore.shared.history.first {
            results.append(summarize(BenchmarkRun(disk)))
        }
        if let net = NetworkQualityStore.shared.history.first {
            results.append(summarize(BenchmarkRun(net)))
        }
        var failures: [String: String] = [:]
        var failureTimes: [String: Int64] = [:]
        func add(_ kind: String, _ failure: String?, at time: Date?) {
            guard let failure, let time else { return }
            failures[kind] = failure
            failureTimes[kind] = Int64((time.timeIntervalSince1970 * 1000).rounded())
        }
        // Only the disk and link the phone's own tests use: another one's
        // failure would read as if the phone's test had failed.
        let (disk, link) = (benchmarkDisk, benchmarkInterface)
        add("cpu", CPUBenchmarkStore.shared.failure, at: CPUBenchmarkStore.shared.failedAt)
        add("gpu", GPUBenchmarkStore.shared.failure, at: GPUBenchmarkStore.shared.failedAt)
        add("disk", DiskSpeedStore.shared.failures[disk], at: DiskSpeedStore.shared.failedAt[disk])
        add("network", NetworkQualityStore.shared.failures[link], at: NetworkQualityStore.shared.failedAt[link])
        return .json(CompanionBenchmarkSummary(
            controlsAllowed: allowControls,
            activeTasks: currentTaskStatus(),
            results: results,
            failures: failures,
            failureTimestampsMs: failureTimes
        ))
    }

    func handleBenchmarkAction(body: Data) async -> CompanionHTTPResponse {
        guard allowControls else {
            return .errorResponse(status: 403, message: "Remote actions are disabled in OpenTaskManager Settings on your Mac.")
        }
        guard let req = try? JSONDecoder().decode(CompanionBenchmarkRequest.self, from: body) else {
            return .errorResponse(status: 400, message: "Invalid benchmark request.")
        }
        switch (req.kind, req.action) {
        case ("cpu", "start"):
            CPUBenchmarkStore.shared.start()
            return .json(CompanionActionResponse(ok: true, message: "Started CPU benchmark."), status: 202)
        case ("cpu", "cancel"):
            CPUBenchmarkStore.shared.cancel()
            return .json(CompanionActionResponse(ok: true, message: "Cancelled CPU benchmark."))
        case ("gpu", "start"):
            guard GPUBenchmarkStore.shared.device != nil else {
                return .errorResponse(status: 409, message: "No Metal GPU available for benchmark.")
            }
            GPUBenchmarkStore.shared.start()
            return .json(CompanionActionResponse(ok: true, message: "Started GPU benchmark."), status: 202)
        case ("gpu", "cancel"):
            GPUBenchmarkStore.shared.cancel()
            return .json(CompanionActionResponse(ok: true, message: "Cancelled GPU benchmark."))
        case ("disk", "start"):
            await DiskSpeedStore.shared.load()
            let disk = benchmarkDisk
            let target = DiskSpeedTarget(kind: .home, title: "Home volume", path: DiskSpeedTest.defaultFolder)
            DiskSpeedStore.shared.start(disk: disk, target: target)
            return .json(CompanionActionResponse(ok: true, message: "Started disk speed test on \(disk)."), status: 202)
        case ("disk", "cancel"):
            DiskSpeedStore.shared.cancel()
            return .json(CompanionActionResponse(ok: true, message: "Cancelled disk speed test."))
        case ("network", "start"):
            await NetworkQualityStore.shared.load()
            let iface = benchmarkInterface
            NetworkQualityStore.shared.start(interface: iface)
            return .json(CompanionActionResponse(ok: true, message: "Started network quality test on \(iface)."), status: 202)
        case ("network", "cancel"):
            NetworkQualityStore.shared.cancel()
            return .json(CompanionActionResponse(ok: true, message: "Cancelled network quality test."))
        default:
            return .errorResponse(status: 400, message: "Unsupported benchmark action '\(req.kind)/\(req.action)'.")
        }
    }

    func currentTaskStatus() -> CompanionTaskStatus {
        let cpu = CPUBenchmarkStore.shared.running != nil
        let gpu = GPUBenchmarkStore.shared.running != nil
        let disk = DiskSpeedStore.shared.running != nil
        let net = NetworkQualityStore.shared.running != nil
        var active: [String] = []
        if cpu { active.append("CPU benchmark") }
        if gpu { active.append("GPU benchmark") }
        if disk { active.append("Disk speed test") }
        if net { active.append("Network quality test") }
        return CompanionTaskStatus(
            cpuBenchmarkRunning: cpu,
            gpuBenchmarkRunning: gpu,
            diskSpeedRunning: disk,
            networkQualityRunning: net,
            activeDescription: active.isEmpty ? nil : active.joined(separator: " · ")
        )
    }

    private func summarize(_ run: BenchmarkRun) -> CompanionBenchmarkResult {
        let figures = run.headline.map { "\($0.name): \($0.unit.format($0.value))" }.joined(separator: " · ")
        return CompanionBenchmarkResult(
            kind: run.kind.rawValue,
            timestampMs: Int64((run.date.timeIntervalSince1970 * 1000).rounded()),
            headline: run.kind.title,
            detail: figures.isEmpty ? run.contextSummary : figures
        )
    }
}
