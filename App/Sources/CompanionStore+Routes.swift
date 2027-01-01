import AppKit
import Foundation
import OTMKit

extension CompanionStore {
    func route(_ request: CompanionHTTPRequest) async -> CompanionHTTPResponse {
        switch (request.method, request.path) {
        case ("GET", "/api/v1/ping"), ("GET", "/"):
            return handlePing()
        case ("GET", "/api/v1/overview"):
            return await handleOverview()
        case ("GET", "/api/v1/processes"):
            return await handleProcesses(query: request.query)
        case ("GET", "/api/v1/sensors"):
            return await handleSensors()
        case ("GET", "/api/v1/system"):
            return await handleSystem()
        case ("GET", "/api/v1/benchmarks"):
            return await handleBenchmarks()
        case ("GET", "/api/v1/history"):
            return await handleHistory(query: request.query)
        case ("GET", "/api/v1/health"):
            return handleDataSourceHealth()
        case ("POST", "/api/v1/monitor/pause"):
            return handlePauseAction(body: request.body)
        case ("POST", "/api/v1/processes/action"):
            return handleProcessAction(body: request.body)
        case ("POST", "/api/v1/processes/sample"):
            return await handleSampleProcess(body: request.body)
        case ("POST", "/api/v1/benchmarks"):
            return await handleBenchmarkAction(body: request.body)
        default:
            return .errorResponse(status: 404, message: "Unknown endpoint \(request.method) \(request.path).")
        }
    }

    private func handlePing() -> CompanionHTTPResponse {
        let info = hostInfo()
        let ping = CompanionPing(
            appVersion: Self.appVersionString(),
            hostName: info.hostName,
            modelName: info.modelName,
            chipName: model?.topology.brand ?? "Mac",
            osVersion: info.osVersion,
            controlsAllowed: allowControls,
            isPaused: model?.isPaused ?? false
        )
        return .json(ping)
    }

    private func handleOverview() async -> CompanionHTTPResponse {
        guard let model else {
            return .errorResponse(status: 500, message: "Monitor unavailable.")
        }
        guard let snapshot = await currentSnapshot(of: model) else {
            return .errorResponse(status: 503, message: "Waiting for first sample.")
        }

        let info = hostInfo()
        let health = CompanionHealth.evaluate(snapshot: snapshot, isPaused: model.isPaused)
        let tiers = model.topology.tiers.map {
            CompanionCPUTier(level: $0.level, name: $0.name, logicalCPUs: $0.logicalCPUs, physicalCPUs: $0.physicalCPUs)
        }
        let cpu = CompanionCPU(
            usage: snapshot.cpu.usage,
            user: snapshot.cpu.user,
            system: snapshot.cpu.system,
            coreUsage: snapshot.cpu.coreUsage,
            loadAverage: snapshot.cpu.loadAverage,
            physicalCores: model.topology.physicalCores,
            logicalCores: model.topology.logicalCores,
            tiers: tiers,
            tierForCPU: model.topology.tierForCPU
        )
        let topProcesses = snapshot.processes
            .sorted { $0.cpuPercent > $1.cpuPercent }
            .prefix(8)
            .map { makeCompanionProcess($0, model: model) }
        let overview = CompanionOverview(
            timestampMs: Int64((snapshot.timestamp.timeIntervalSince1970 * 1000).rounded()),
            sampleAgeSeconds: CompanionFreshness.age(of: snapshot.timestamp),
            uptimeSeconds: snapshot.uptime,
            intervalSeconds: snapshot.interval,
            isPaused: model.isPaused,
            controlsAllowed: allowControls,
            hostName: info.hostName,
            modelName: info.modelName,
            chipName: model.topology.brand,
            osVersion: info.osVersion,
            health: health,
            cpu: cpu,
            memory: CompanionMemory(from: snapshot.memory),
            gpus: snapshot.gpus.map(CompanionGPU.init),
            disks: snapshot.disks.filter { !$0.isDiskImage }.map(CompanionDisk.init),
            volumes: snapshot.volumes.map(CompanionVolume.init),
            network: snapshot.network.filter { $0.isUp && $0.kind != .loopback }.map(CompanionNetwork.init),
            power: CompanionPower(from: snapshot.power, peakWatts: model.peakSystemWatts > 0 ? model.peakSystemWatts : nil),
            topProcesses: topProcesses,
            processCount: snapshot.processes.count,
            threadCount: snapshot.threadCount,
            history: makeHistorySeries(model: model, snapshot: snapshot),
            activeTasks: currentTaskStatus()
        )
        return .json(overview)
    }

    private func handleProcesses(query: [String: String]) async -> CompanionHTTPResponse {
        guard let model, let snapshot = await currentSnapshot(of: model) else {
            return .errorResponse(status: 503, message: "No process snapshot available yet.")
        }
        let search = (query["q"] ?? "").trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        let includeSystem = query["includeSystem"] != "false"
        let sort = query["sort"] ?? "cpu"
        let limit = min(max(Int(query["limit"] ?? "120") ?? 120, 10), 400)

        var filtered = snapshot.processes
        if !includeSystem {
            filtered = filtered.filter { !$0.isSystemProcess }
        }
        if !search.isEmpty {
            filtered = filtered.filter { process in
                let display = model.displayName(for: process).lowercased()
                return display.contains(search)
                    || process.name.lowercased().contains(search)
                    || String(process.pid).contains(search)
                    || process.userName.lowercased().contains(search)
            }
        }

        filtered.sort { left, right in
            switch sort {
            case "memory":
                return left.memory == right.memory ? left.pid < right.pid : left.memory > right.memory
            case "disk":
                let lhs = left.diskReadRate + left.diskWriteRate
                let rhs = right.diskReadRate + right.diskWriteRate
                return lhs == rhs ? left.pid < right.pid : lhs > rhs
            case "power":
                let lhs = left.powerWatts ?? -1
                let rhs = right.powerWatts ?? -1
                return lhs == rhs ? left.pid < right.pid : lhs > rhs
            case "name":
                return left.name.localizedCaseInsensitiveCompare(right.name) == .orderedAscending
            default:
                return left.cpuPercent == right.cpuPercent ? left.pid < right.pid : left.cpuPercent > right.cpuPercent
            }
        }

        let mapped = filtered.prefix(limit).map { makeCompanionProcess($0, model: model) }
        let payload = CompanionProcessList(
            timestampMs: Int64((snapshot.timestamp.timeIntervalSince1970 * 1000).rounded()),
            totalCount: snapshot.processes.count,
            matchCount: filtered.count,
            logicalCores: model.topology.logicalCores,
            controlsAllowed: allowControls,
            processes: mapped
        )
        return .json(payload)
    }

    private func handleSensors() async -> CompanionHTTPResponse {
        guard let model, let snapshot = await currentSnapshot(of: model) else {
            return .errorResponse(status: 503, message: "No sensor snapshot available yet.")
        }
        let rows = SensorTable.readings(sensors: model.sensors, power: snapshot.power, gpus: snapshot.gpus)
        let mapped = rows.map { row in
            let range = model.sensorExtremes[row.id]
            return CompanionSensorReading(
                id: row.id,
                group: row.group.rawValue,
                label: row.label,
                unit: row.unit.rawValue,
                value: row.value,
                minValue: range?.lowest,
                maxValue: range?.highest,
                note: row.note,
                source: row.source.rawValue
            )
        }
        let payload = CompanionSensorList(
            timestampMs: Int64((snapshot.timestamp.timeIntervalSince1970 * 1000).rounded()),
            thermalState: snapshot.power.thermalState.rawValue,
            readings: mapped
        )
        return .json(payload)
    }

    private func handleSystem() async -> CompanionHTTPResponse {
        guard let model else {
            return .errorResponse(status: 500, message: "Monitor unavailable.")
        }
        let topology = model.topology
        let info: SystemInfo
        if let cachedSystemInfo {
            info = cachedSystemInfo
        } else {
            let loaded = await Task.detached(priority: .utility) { SystemInfoReader.read(topology: topology) }.value
            cachedSystemInfo = loaded
            info = loaded
        }
        let snapshot = model.snapshot
        let payload = CompanionSystemSummary(
            hostName: info.software.computerName ?? info.software.localHostName ?? HostName.network(),
            modelName: info.hardware.marketingName ?? info.hardware.modelIdentifier,
            modelIdentifier: info.hardware.modelIdentifier,
            chipName: info.hardware.chip,
            architecture: topology.architecture,
            physicalCores: topology.physicalCores,
            logicalCores: topology.logicalCores,
            memoryBytes: info.hardware.physicalMemory,
            osName: "macOS",
            osVersion: info.software.productVersion,
            osBuild: info.software.build ?? "",
            uptimeSeconds: snapshot?.uptime ?? ProcessInfo.processInfo.systemUptime,
            gpuNames: info.gpus.map(\.name),
            volumes: (snapshot?.volumes ?? info.volumes).map(CompanionVolume.init),
            networkInterfaces: (snapshot?.network ?? []).filter { $0.isUp && $0.kind != .loopback }.map(CompanionNetwork.init),
            battery: snapshot?.power.battery.map(CompanionBattery.init)
        )
        return .json(payload)
    }

    private func handleHistory(query: [String: String]) async -> CompanionHTTPResponse {
        guard let model else {
            return .errorResponse(status: 500, message: "Monitor unavailable.")
        }
        let rangeKey = query["range"] ?? "1h"
        let spanSeconds: TimeInterval = switch rangeKey {
        case "6h": 6 * 3600
        case "24h": 24 * 3600
        case "7d": 7 * 24 * 3600
        default: 3600
        }
        guard let recorder = model.recorder else {
            return .json(CompanionFlightHistory(
                range: rangeKey, available: false, recorderFailure: model.recorderHealth.lastFailure,
                recordedSeconds: 0, bucketSeconds: FlightRecorder.span, points: [], events: []
            ))
        }
        let end = Date()
        let start = end.addingTimeInterval(-spanSeconds)
        let bucket = FlightRecorder.bucket(for: spanSeconds, points: 120)
        do {
            let loadedPoints = try await recorder.points(from: start, to: end, bucket: bucket)
            let seconds = try await recorder.recordedSeconds(from: start, to: end)
            let loadedEvents = try await recorder.recentEvents(from: start, to: end, limit: 40)
            let mappedPoints = loadedPoints.map { point in
                CompanionHistoryPoint(
                    timestampMs: Int64((point.time.timeIntervalSince1970 * 1000).rounded()),
                    cpu: point.values.cpu,
                    cpuPeak: point.values.cpuPeak,
                    memory: point.values.memory,
                    gpu: point.values.gpu,
                    systemWatts: point.values.systemWatts,
                    chipCelsius: point.values.chipCelsius
                )
            }
            return .json(CompanionFlightHistory(
                range: rangeKey,
                available: true,
                recorderFailure: model.recorderHealth.lastFailure,
                recordedSeconds: seconds,
                bucketSeconds: bucket,
                points: mappedPoints,
                events: loadedEvents.map(CompanionHistoryEvent.init)
            ))
        } catch {
            return .errorResponse(status: 500, message: "History query failed: \(error.localizedDescription)")
        }
    }

    private func handleDataSourceHealth() -> CompanionHTTPResponse {
        guard let model else {
            return .errorResponse(status: 500, message: "Monitor unavailable.")
        }
        return .json(CompanionDataSourceHealth(
            sources: model.dataSourceHealthEntries(),
            recorderFailure: model.recorderHealth.lastFailure
        ))
    }

    private func handlePauseAction(body: Data) -> CompanionHTTPResponse {
        guard allowControls else {
            return .errorResponse(status: 403, message: "Remote actions are disabled in OpenTaskManager Settings on your Mac.")
        }
        guard let model else {
            return .errorResponse(status: 500, message: "Monitor unavailable.")
        }
        guard let req = try? JSONDecoder().decode(CompanionPauseRequest.self, from: body) else {
            return .errorResponse(status: 400, message: "Invalid pause request.")
        }
        model.isPaused = req.paused
        return .json(CompanionActionResponse(
            ok: true,
            message: req.paused ? "Paused Mac monitoring." : "Resumed Mac monitoring."
        ))
    }

    // MARK: - Remote Actions

    private func handleProcessAction(body: Data) -> CompanionHTTPResponse {
        guard allowControls else {
            return .errorResponse(status: 403, message: "Remote actions are disabled in OpenTaskManager Settings on your Mac.")
        }
        guard let model else {
            return .errorResponse(status: 500, message: "Monitor unavailable.")
        }
        guard let req = try? JSONDecoder().decode(CompanionProcessActionRequest.self, from: body) else {
            return .errorResponse(status: 400, message: "Invalid process action request.")
        }
        guard req.pid > 1, req.pid != getpid() else {
            return .errorResponse(status: 403, message: "Refusing to signal PID \(req.pid).")
        }
        let check = CompanionProcessCheck(live: ProcessDetailReader.identity(of: req.pid), startTimeMs: req.startTimeMs)
        guard case let .same(liveIdentity) = check else {
            return .errorResponse(status: 409, message: check.refusal(pid: req.pid))
        }

        switch req.action {
        case "quit":
            if let app = model.regularApps[req.pid] {
                let accepted = app.terminate()
                model.refreshSoon()
                return .json(CompanionActionResponse(
                    ok: accepted,
                    message: accepted ? "Sent polite quit to \(app.localizedName ?? "PID \(req.pid)")." : "App declined quit request."
                ))
            }
            return sendDirectSignal(.terminate, identity: liveIdentity, model: model)
        case "terminate":
            return sendDirectSignal(.terminate, identity: liveIdentity, model: model)
        case "forceQuit":
            return sendDirectSignal(.kill, identity: liveIdentity, model: model)
        default:
            return .errorResponse(status: 400, message: "Unsupported action '\(req.action)'.")
        }
    }

    private func sendDirectSignal(_ signal: ProcessSignal, identity: ProcessIdentity, model: AppModel) -> CompanionHTTPResponse {
        guard ProcessDetailReader.identity(of: identity.pid) == identity else {
            return .errorResponse(status: 409, message: "Process \(identity.pid) exited before signal delivery.")
        }
        do {
            try ProcessControl.send(signal, to: identity.pid)
            model.refreshSoon()
            return .json(CompanionActionResponse(ok: true, message: "Sent \(signal.name) to PID \(identity.pid)."))
        } catch .permissionDenied {
            return .errorResponse(status: 403, message: "Permission denied: root or system processes must be controlled on the Mac.")
        } catch {
            return .errorResponse(status: 409, message: error.localizedDescription)
        }
    }

    private func handleSampleProcess(body: Data) async -> CompanionHTTPResponse {
        guard allowControls else {
            return .errorResponse(status: 403, message: "Remote actions are disabled in OpenTaskManager Settings on your Mac.")
        }
        guard let req = try? JSONDecoder().decode(CompanionSampleProcessRequest.self, from: body) else {
            return .errorResponse(status: 400, message: "Invalid sample request.")
        }
        guard req.pid > 1, req.pid != getpid() else {
            return .errorResponse(status: 403, message: "Refusing to sample PID \(req.pid).")
        }
        let check = CompanionProcessCheck(live: ProcessDetailReader.identity(of: req.pid), startTimeMs: req.startTimeMs)
        guard case .same = check else {
            return .errorResponse(status: 409, message: check.refusal(pid: req.pid))
        }
        let duration = min(max(req.durationSeconds ?? 2, 1), 5)
        let processName = model?.process(req.pid)?.name ?? "PID \(req.pid)"
        let pid = req.pid

        let output = await Task.detached(priority: .userInitiated) {
            CompanionProcessSampler.capture(pid: pid, durationSeconds: duration)
        }.value

        switch output {
        case let .success(text):
            return .json(CompanionSampleProcessResponse(pid: pid, processName: processName, output: text))
        case let .failure(error):
            return .errorResponse(status: 500, message: error.message)
        }
    }

    // MARK: - Helpers

    /// The snapshot to answer from. With no window or phone watching, the last
    /// one published can be hours old, so this takes the sampling lease and
    /// waits a moment for the sample that starts. A paused Mac's stays as it is.
    private func currentSnapshot(of model: AppModel) async -> SystemSnapshot? {
        guard !AppModel.usesOverviewFixture else { return model.snapshot }
        func isWaiting() -> Bool {
            guard let snapshot = model.snapshot else { return true }
            let age = CompanionFreshness.age(of: snapshot.timestamp)
            return !model.isPaused && CompanionFreshness.isStale(age: age, interval: model.samplingInterval)
        }
        noteClientActivity()
        // Paused since launch: nothing else will take the first sample.
        if model.snapshot == nil, model.isPaused { model.refreshNow() }
        let deadline = ContinuousClock.now + .seconds(CompanionFreshness.maximumWait)
        while isWaiting(), ContinuousClock.now < deadline, !Task.isCancelled {
            try? await Task.sleep(for: .milliseconds(50))
        }
        return model.snapshot
    }

    private func makeCompanionProcess(_ process: ProcessSample, model: AppModel) -> CompanionProcess {
        CompanionProcess(
            from: process,
            displayName: model.displayName(for: process),
            isApp: model.regularApps[process.pid] != nil
        )
    }

    private func makeHistorySeries(model: AppModel, snapshot: SystemSnapshot) -> CompanionHistorySeries {
        let span = 120
        let gpuID = snapshot.gpus.first?.id
        let diskID = snapshot.disks.first(where: { !$0.isDiskImage })?.id
        let netID = snapshot.network.first(where: \.isPrimary)?.id ?? snapshot.network.first(where: { $0.isUp && $0.kind != .loopback })?.id
        return CompanionHistorySeries(
            sampleIntervalSeconds: model.samplingInterval,
            cpu: Array(model.cpuHistory.values.suffix(span)),
            memory: Array(model.memoryHistory.values.suffix(span)),
            gpu: gpuID.map { Array((model.gpuHistory[$0]?.values ?? []).suffix(span)) } ?? [],
            power: Array(model.powerHistory.values.suffix(span)),
            diskRead: diskID.map { Array((model.diskReadHistory[$0]?.values ?? []).suffix(span)) } ?? [],
            diskWrite: diskID.map { Array((model.diskWriteHistory[$0]?.values ?? []).suffix(span)) } ?? [],
            networkIn: netID.map { Array((model.networkInHistory[$0]?.values ?? []).suffix(span)) } ?? [],
            networkOut: netID.map { Array((model.networkOutHistory[$0]?.values ?? []).suffix(span)) } ?? []
        )
    }

    private func hostInfo() -> HostInfo {
        if let info = cachedSystemInfo {
            let host = info.software.computerName ?? info.software.localHostName ?? HostName.network()
            let modelName = info.hardware.marketingName ?? info.hardware.modelIdentifier
            return HostInfo(hostName: host, modelName: modelName, osVersion: info.software.productVersion)
        }
        let version = ProcessInfo.processInfo.operatingSystemVersion
        let osString = "\(version.majorVersion).\(version.minorVersion).\(version.patchVersion)"
        return HostInfo(
            hostName: HostName.computer(),
            modelName: model?.topology.brand ?? "Mac",
            osVersion: osString
        )
    }

    private static func appVersionString() -> String {
        Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "0.1.0"
    }
}
