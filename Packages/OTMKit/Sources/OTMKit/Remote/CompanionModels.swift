import Foundation

// MARK: - API Version & Health

public enum CompanionAPI {
    public static let version = 1
    public static let defaultPort = 8847
    public static let maxRequestHeaderBytes = 16 * 1_024
    public static let maxRequestBodyBytes = 256 * 1_024
}

public enum CompanionHealthLevel: String, Sendable, Codable, Equatable {
    case ok, warning, problem
}

public struct CompanionFinding: Sendable, Codable, Equatable, Identifiable {
    public var id: String { resource }
    public let resource: String
    public let title: String
    public let detail: String
    public let severity: CompanionHealthLevel

    public init(resource: String, title: String, detail: String, severity: CompanionHealthLevel) {
        self.resource = resource
        self.title = title
        self.detail = detail
        self.severity = severity
    }
}

public struct CompanionHealth: Sendable, Codable, Equatable {
    public let level: CompanionHealthLevel
    public let headline: String
    public let findings: [CompanionFinding]

    public init(level: CompanionHealthLevel, headline: String, findings: [CompanionFinding]) {
        self.level = level
        self.headline = headline
        self.findings = findings
    }

    /// Derives a concise glanceable summary from the existing `SystemPressureReport`.
    public static func evaluate(snapshot: SystemSnapshot, isPaused: Bool) -> CompanionHealth {
        if isPaused {
            return CompanionHealth(level: .ok, headline: "Monitoring paused on Mac", findings: [])
        }
        let report = SystemPressureReport(snapshot)
        var findings: [CompanionFinding] = []
        var level: CompanionHealthLevel = .ok

        for finding in report.findings {
            let built = describe(finding)
            findings.append(built)
            if built.severity == .problem {
                level = .problem
            } else if built.severity == .warning && level == .ok {
                level = .warning
            }
        }

        let headline: String
        if let first = findings.first {
            headline = findings.count == 1 ? first.title : "\(first.title) · +\(findings.count - 1) more"
        } else {
            let cpuPct = clampedPercent(snapshot.cpu.usage * 100)
            let memPct = clampedPercent(snapshot.memory.usedFraction * 100)
            headline = "Healthy · CPU \(cpuPct)% · Mem \(memPct)%"
        }
        return CompanionHealth(level: level, headline: headline, findings: findings)
    }

    private static func clampedPercent(_ value: Double) -> Int {
        guard value.isFinite else { return 0 }
        return Int(min(max(value, 0), 100).rounded())
    }

    private static func describe(_ finding: SystemPressureReport.Finding) -> CompanionFinding {
        switch finding.resource {
        case .thermal:
            let state = finding.state ?? "elevated"
            let severity: CompanionHealthLevel = state == ThermalState.critical.rawValue ? .problem : .warning
            return CompanionFinding(
                resource: "thermal",
                title: "Thermal pressure: \(state)",
                detail: "macOS reports \(state) thermal pressure.",
                severity: severity
            )
        case .memory:
            let state = finding.state ?? "warning"
            let severity: CompanionHealthLevel = state == MemoryPressure.critical.rawValue ? .problem : .warning
            return CompanionFinding(
                resource: "memory",
                title: "Memory pressure: \(state)",
                detail: "macOS reports \(state) memory pressure.",
                severity: severity
            )
        case .cpu:
            let pct = clampedPercent((finding.fraction ?? 0) * 100)
            let severity: CompanionHealthLevel = pct >= 95 ? .problem : .warning
            return CompanionFinding(
                resource: "cpu",
                title: "High CPU load (\(pct)%)",
                detail: "Whole-CPU utilization is \(pct)%.",
                severity: severity
            )
        case .busyCore:
            let pct = clampedPercent((finding.fraction ?? 0) * 100)
            if let cores = finding.cores, cores > 1 {
                return CompanionFinding(
                    resource: "busyCore",
                    title: "\(cores) cores saturated (\(pct)%)",
                    detail: "\(cores) CPU cores are running at \(clampedPercent(SystemPressureReport.busyCore * 100))% or more.",
                    severity: .warning
                )
            }
            return CompanionFinding(
                resource: "busyCore",
                title: "Single core saturated (\(pct)%)",
                detail: "One CPU core is running at \(pct)%.",
                severity: .warning
            )
        case .gpu:
            let pct = clampedPercent((finding.fraction ?? 0) * 100)
            return CompanionFinding(
                resource: "gpu",
                title: "High GPU load (\(pct)%)",
                detail: "GPU utilization is \(pct)%.",
                severity: .warning
            )
        }
    }
}

// MARK: - Ping & Overview

public struct CompanionPing: Sendable, Codable, Equatable {
    public let apiVersion: Int
    public let appVersion: String
    public let hostName: String
    public let modelName: String
    public let chipName: String
    public let osVersion: String
    public let controlsAllowed: Bool
    public let isPaused: Bool

    public init(apiVersion: Int = CompanionAPI.version, appVersion: String, hostName: String,
                modelName: String, chipName: String, osVersion: String,
                controlsAllowed: Bool, isPaused: Bool) {
        self.apiVersion = apiVersion
        self.appVersion = appVersion
        self.hostName = hostName
        self.modelName = modelName
        self.chipName = chipName
        self.osVersion = osVersion
        self.controlsAllowed = controlsAllowed
        self.isPaused = isPaused
    }
}

public struct CompanionCPUTier: Sendable, Codable, Equatable {
    public let level: Int
    public let name: String
    public let logicalCPUs: Int
    public let physicalCPUs: Int

    public init(level: Int, name: String, logicalCPUs: Int, physicalCPUs: Int) {
        self.level = level
        self.name = name
        self.logicalCPUs = logicalCPUs
        self.physicalCPUs = physicalCPUs
    }
}

public struct CompanionCPU: Sendable, Codable, Equatable {
    public let usage: Double
    public let user: Double
    public let system: Double
    public let coreUsage: [Double]
    public let loadAverage: [Double]
    public let physicalCores: Int
    public let logicalCores: Int
    public let tiers: [CompanionCPUTier]
    /// Each logical CPU's `CompanionCPUTier.level`, in `coreUsage`'s order.
    public let tierForCPU: [Int]

    public init(usage: Double, user: Double, system: Double, coreUsage: [Double], loadAverage: [Double],
                physicalCores: Int, logicalCores: Int, tiers: [CompanionCPUTier], tierForCPU: [Int]) {
        self.usage = usage
        self.user = user
        self.system = system
        self.coreUsage = coreUsage
        self.loadAverage = loadAverage
        self.physicalCores = physicalCores
        self.logicalCores = logicalCores
        self.tiers = tiers
        self.tierForCPU = tierForCPU
    }
}

public struct CompanionMemory: Sendable, Codable, Equatable {
    public let physicalBytes: UInt64
    public let usedBytes: UInt64
    public let appBytes: UInt64
    public let wiredBytes: UInt64
    public let compressedBytes: UInt64
    public let cachedBytes: UInt64
    public let freeBytes: UInt64
    public let swapUsedBytes: UInt64
    public let swapTotalBytes: UInt64
    public let usedFraction: Double
    public let pressure: String
    public let availablePercent: Int?

    public init(from sample: MemorySample) {
        physicalBytes = sample.physical
        usedBytes = sample.used
        appBytes = sample.app
        wiredBytes = sample.wired
        compressedBytes = sample.compressed
        cachedBytes = sample.cached
        freeBytes = sample.free
        swapUsedBytes = sample.swapUsed
        swapTotalBytes = sample.swapTotal
        usedFraction = sample.usedFraction
        pressure = sample.pressure.rawValue
        availablePercent = sample.availablePercent
    }
}

public struct CompanionGPU: Sendable, Codable, Equatable, Identifiable {
    public let id: String
    public let name: String
    public let coreCount: Int?
    public let utilization: Double?
    public let memoryInUseBytes: UInt64?
    public let memoryAllocatedBytes: UInt64?
    public let frequencyMHz: Double?

    public init(from sample: GPUSample) {
        id = sample.id
        name = sample.name
        coreCount = sample.coreCount
        utilization = sample.deviceUtilization
        memoryInUseBytes = sample.memoryInUse
        memoryAllocatedBytes = sample.memoryAllocated
        frequencyMHz = sample.frequencyMHz
    }
}

public struct CompanionDisk: Sendable, Codable, Equatable, Identifiable {
    public var id: String { bsdName }
    public let bsdName: String
    public let name: String
    public let model: String?
    public let readBytesPerSec: Double
    public let writeBytesPerSec: Double
    public let activeFraction: Double
    public let isInternal: Bool?
    public let isSolidState: Bool?

    public init(from sample: DiskSample) {
        bsdName = sample.bsdName
        name = sample.name ?? sample.model ?? sample.bsdName
        model = sample.model
        readBytesPerSec = sample.readBytesPerSecond
        writeBytesPerSec = sample.writeBytesPerSecond
        activeFraction = sample.activeFraction
        isInternal = sample.isInternal
        isSolidState = sample.isSolidState
    }
}

public struct CompanionVolume: Sendable, Codable, Equatable, Identifiable {
    public var id: String { mountPoint }
    public let name: String
    public let mountPoint: String
    public let totalBytes: UInt64
    public let availableBytes: UInt64
    public let usedBytes: UInt64
    public let isInternal: Bool
    public let isRoot: Bool

    public init(from volume: VolumeInfo) {
        name = volume.name
        mountPoint = volume.mountPoint
        totalBytes = volume.totalBytes
        availableBytes = volume.availableBytes
        usedBytes = volume.usedBytes
        isInternal = volume.isInternal
        isRoot = volume.isRoot
    }
}

public struct CompanionNetwork: Sendable, Codable, Equatable, Identifiable {
    public var id: String { name }
    public let name: String
    public let displayName: String
    public let kind: String
    public let isUp: Bool
    public let addresses: [String]
    public let receivedBytesPerSec: Double
    public let sentBytesPerSec: Double
    public let isPrimary: Bool

    public init(from sample: NetworkInterfaceSample) {
        name = sample.name
        displayName = sample.displayName
        kind = sample.kind.rawValue
        isUp = sample.isUp
        addresses = sample.addresses
        receivedBytesPerSec = sample.receivedBytesPerSecond
        sentBytesPerSec = sample.sentBytesPerSecond
        isPrimary = sample.isPrimary
    }
}

public struct CompanionBattery: Sendable, Codable, Equatable {
    public let percent: Int
    public let isCharging: Bool
    public let isPluggedIn: Bool
    public let isFullyCharged: Bool
    public let cycleCount: Int?
    public let healthFraction: Double?
    public let temperatureCelsius: Double?
    public let minutesRemaining: Int?
    public let watts: Double?

    public init(from battery: BatterySample) {
        percent = battery.percent
        isCharging = battery.isCharging
        isPluggedIn = battery.isPluggedIn
        isFullyCharged = battery.isFullyCharged
        cycleCount = battery.cycleCount
        healthFraction = battery.health
        temperatureCelsius = battery.temperatureCelsius
        minutesRemaining = battery.minutesRemaining
        watts = battery.watts
    }
}

public struct CompanionPower: Sendable, Codable, Equatable {
    public let systemWatts: Double?
    public let peakWatts: Double?
    public let thermalState: String
    public let isLowPowerMode: Bool
    public let cpuWatts: Double?
    public let gpuWatts: Double?
    public let aneWatts: Double?
    public let dramWatts: Double?
    public let battery: CompanionBattery?

    public init(from power: PowerSample, peakWatts: Double?) {
        systemWatts = power.systemWatts
        self.peakWatts = peakWatts
        thermalState = power.thermalState.rawValue
        isLowPowerMode = power.isLowPowerMode
        cpuWatts = power.components?.watts(.cpu)
        gpuWatts = power.components?.watts(.gpu)
        aneWatts = power.components?.watts(.ane)
        dramWatts = power.components?.watts(.dram)
        battery = power.battery.map(CompanionBattery.init)
    }
}

public struct CompanionHistorySeries: Sendable, Codable, Equatable {
    public let sampleIntervalSeconds: Double
    public let cpu: [Double]
    public let memory: [Double]
    public let gpu: [Double]
    public let power: [Double]
    public let diskRead: [Double]
    public let diskWrite: [Double]
    public let networkIn: [Double]
    public let networkOut: [Double]

    public init(sampleIntervalSeconds: Double, cpu: [Double], memory: [Double], gpu: [Double],
                power: [Double], diskRead: [Double], diskWrite: [Double],
                networkIn: [Double], networkOut: [Double]) {
        self.sampleIntervalSeconds = sampleIntervalSeconds
        self.cpu = cpu
        self.memory = memory
        self.gpu = gpu
        self.power = power
        self.diskRead = diskRead
        self.diskWrite = diskWrite
        self.networkIn = networkIn
        self.networkOut = networkOut
    }
}

public struct CompanionTaskStatus: Sendable, Codable, Equatable {
    public let cpuBenchmarkRunning: Bool
    public let gpuBenchmarkRunning: Bool
    public let diskSpeedRunning: Bool
    public let networkQualityRunning: Bool
    public let activeDescription: String?

    public init(cpuBenchmarkRunning: Bool, gpuBenchmarkRunning: Bool,
                diskSpeedRunning: Bool, networkQualityRunning: Bool,
                activeDescription: String?) {
        self.cpuBenchmarkRunning = cpuBenchmarkRunning
        self.gpuBenchmarkRunning = gpuBenchmarkRunning
        self.diskSpeedRunning = diskSpeedRunning
        self.networkQualityRunning = networkQualityRunning
        self.activeDescription = activeDescription
    }
}

public struct CompanionProcess: Sendable, Codable, Equatable, Identifiable {
    public var id: Int32 { pid }
    public let pid: Int32
    public let parentPid: Int32
    public let startTimeMs: Int64?
    public let name: String
    public let displayName: String
    public let userName: String
    public let state: String
    public let cpuPercent: Double
    public let memoryBytes: UInt64
    public let diskReadBytesPerSec: Double
    public let diskWriteBytesPerSec: Double
    public let powerWatts: Double?
    public let gpuFraction: Double?
    public let threadCount: Int
    public let isApp: Bool
    public let isSystem: Bool
    public let isRestricted: Bool
    public let executablePath: String?

    public init(from process: ProcessSample, displayName: String, isApp: Bool) {
        pid = process.pid
        parentPid = process.parentPID
        startTimeMs = process.startTime.map { Int64(($0.timeIntervalSince1970 * 1000).rounded()) }
        name = process.name
        self.displayName = displayName
        userName = process.userName
        state = process.state.rawValue
        cpuPercent = process.cpuPercent
        memoryBytes = process.memory
        diskReadBytesPerSec = process.diskReadRate
        diskWriteBytesPerSec = process.diskWriteRate
        powerWatts = process.powerWatts
        gpuFraction = process.gpuFraction
        threadCount = process.threadCount
        self.isApp = isApp
        isSystem = process.isSystemProcess
        isRestricted = process.isRestricted
        executablePath = process.executablePath
    }
}

public struct CompanionOverview: Sendable, Codable, Equatable {
    public let apiVersion: Int
    public let timestampMs: Int64
    /// How old the readings were when sent, by this Mac's clock, so a phone
    /// whose clock is off can still tell.
    public let sampleAgeSeconds: Double
    public let uptimeSeconds: Double
    public let intervalSeconds: Double
    public let isPaused: Bool
    public let controlsAllowed: Bool
    public let hostName: String
    public let modelName: String
    public let chipName: String
    public let osVersion: String
    public let health: CompanionHealth
    public let cpu: CompanionCPU
    public let memory: CompanionMemory
    public let gpus: [CompanionGPU]
    public let disks: [CompanionDisk]
    public let volumes: [CompanionVolume]
    public let network: [CompanionNetwork]
    public let power: CompanionPower
    public let topProcesses: [CompanionProcess]
    public let processCount: Int
    public let threadCount: Int
    public let history: CompanionHistorySeries
    public let activeTasks: CompanionTaskStatus

    public init(
        apiVersion: Int = CompanionAPI.version, timestampMs: Int64, sampleAgeSeconds: Double, uptimeSeconds: Double,
        intervalSeconds: Double, isPaused: Bool, controlsAllowed: Bool, hostName: String,
        modelName: String, chipName: String, osVersion: String, health: CompanionHealth,
        cpu: CompanionCPU, memory: CompanionMemory, gpus: [CompanionGPU], disks: [CompanionDisk],
        volumes: [CompanionVolume], network: [CompanionNetwork], power: CompanionPower,
        topProcesses: [CompanionProcess], processCount: Int, threadCount: Int,
        history: CompanionHistorySeries, activeTasks: CompanionTaskStatus
    ) {
        self.apiVersion = apiVersion
        self.timestampMs = timestampMs
        self.sampleAgeSeconds = sampleAgeSeconds
        self.uptimeSeconds = uptimeSeconds
        self.intervalSeconds = intervalSeconds
        self.isPaused = isPaused
        self.controlsAllowed = controlsAllowed
        self.hostName = hostName
        self.modelName = modelName
        self.chipName = chipName
        self.osVersion = osVersion
        self.health = health
        self.cpu = cpu
        self.memory = memory
        self.gpus = gpus
        self.disks = disks
        self.volumes = volumes
        self.network = network
        self.power = power
        self.topProcesses = topProcesses
        self.processCount = processCount
        self.threadCount = threadCount
        self.history = history
        self.activeTasks = activeTasks
    }
}

// MARK: - Processes, Sensors, System & Benchmarks

public struct CompanionProcessList: Sendable, Codable, Equatable {
    public let timestampMs: Int64
    public let totalCount: Int
    /// How many processes matched the search and filter, before the limit.
    public let matchCount: Int
    public let logicalCores: Int
    public let controlsAllowed: Bool
    public let processes: [CompanionProcess]

    public init(timestampMs: Int64, totalCount: Int, matchCount: Int, logicalCores: Int,
                controlsAllowed: Bool, processes: [CompanionProcess]) {
        self.timestampMs = timestampMs
        self.totalCount = totalCount
        self.matchCount = matchCount
        self.logicalCores = logicalCores
        self.controlsAllowed = controlsAllowed
        self.processes = processes
    }
}

public struct CompanionSensorReading: Sendable, Codable, Equatable, Identifiable {
    public let id: String
    public let group: String
    public let label: String
    public let unit: String
    public let value: Double?
    public let minValue: Double?
    public let maxValue: Double?
    public let note: String?
    public let source: String

    public init(id: String, group: String, label: String, unit: String, value: Double?,
                minValue: Double?, maxValue: Double?, note: String?, source: String) {
        self.id = id
        self.group = group
        self.label = label
        self.unit = unit
        self.value = value
        self.minValue = minValue
        self.maxValue = maxValue
        self.note = note
        self.source = source
    }
}

public struct CompanionSensorList: Sendable, Codable, Equatable {
    public let timestampMs: Int64
    public let thermalState: String
    public let readings: [CompanionSensorReading]

    public init(timestampMs: Int64, thermalState: String, readings: [CompanionSensorReading]) {
        self.timestampMs = timestampMs
        self.thermalState = thermalState
        self.readings = readings
    }
}

public struct CompanionSystemSummary: Sendable, Codable, Equatable {
    public let hostName: String
    public let modelName: String
    public let modelIdentifier: String
    public let chipName: String
    public let architecture: String
    public let physicalCores: Int
    public let logicalCores: Int
    public let memoryBytes: UInt64
    public let osName: String
    public let osVersion: String
    public let osBuild: String
    public let uptimeSeconds: Double
    public let gpuNames: [String]
    public let volumes: [CompanionVolume]
    public let networkInterfaces: [CompanionNetwork]
    public let battery: CompanionBattery?

    public init(hostName: String, modelName: String, modelIdentifier: String, chipName: String,
                architecture: String, physicalCores: Int, logicalCores: Int, memoryBytes: UInt64,
                osName: String, osVersion: String, osBuild: String, uptimeSeconds: Double,
                gpuNames: [String], volumes: [CompanionVolume], networkInterfaces: [CompanionNetwork],
                battery: CompanionBattery?) {
        self.hostName = hostName
        self.modelName = modelName
        self.modelIdentifier = modelIdentifier
        self.chipName = chipName
        self.architecture = architecture
        self.physicalCores = physicalCores
        self.logicalCores = logicalCores
        self.memoryBytes = memoryBytes
        self.osName = osName
        self.osVersion = osVersion
        self.osBuild = osBuild
        self.uptimeSeconds = uptimeSeconds
        self.gpuNames = gpuNames
        self.volumes = volumes
        self.networkInterfaces = networkInterfaces
        self.battery = battery
    }
}

public struct CompanionBenchmarkResult: Sendable, Codable, Equatable {
    public let kind: String
    public let timestampMs: Int64
    public let headline: String
    public let detail: String

    public init(kind: String, timestampMs: Int64, headline: String, detail: String) {
        self.kind = kind
        self.timestampMs = timestampMs
        self.headline = headline
        self.detail = detail
    }
}

public struct CompanionBenchmarkSummary: Sendable, Codable, Equatable {
    public let controlsAllowed: Bool
    public let activeTasks: CompanionTaskStatus
    public let results: [CompanionBenchmarkResult]
    public let failures: [String: String]
    /// When each of `failures` happened, so a later result can replace it.
    public let failureTimestampsMs: [String: Int64]

    public init(controlsAllowed: Bool, activeTasks: CompanionTaskStatus, results: [CompanionBenchmarkResult],
                failures: [String: String], failureTimestampsMs: [String: Int64]) {
        self.controlsAllowed = controlsAllowed
        self.activeTasks = activeTasks
        self.results = results
        self.failures = failures
        self.failureTimestampsMs = failureTimestampsMs
    }
}

// MARK: - Actions

public struct CompanionProcessActionRequest: Sendable, Codable, Equatable {
    public let pid: Int32
    public let startTimeMs: Int64?
    /// "quit", "terminate", or "forceQuit".
    public let action: String

    public init(pid: Int32, startTimeMs: Int64? = nil, action: String) {
        self.pid = pid
        self.startTimeMs = startTimeMs
        self.action = action
    }
}

public struct CompanionSampleProcessRequest: Sendable, Codable, Equatable {
    public let pid: Int32
    public let startTimeMs: Int64?
    public let durationSeconds: Int?

    public init(pid: Int32, startTimeMs: Int64? = nil, durationSeconds: Int? = nil) {
        self.pid = pid
        self.startTimeMs = startTimeMs
        self.durationSeconds = durationSeconds
    }
}

public struct CompanionSampleProcessResponse: Sendable, Codable, Equatable {
    public let pid: Int32
    public let processName: String
    public let output: String

    public init(pid: Int32, processName: String, output: String) {
        self.pid = pid
        self.processName = processName
        self.output = output
    }
}

public struct CompanionBenchmarkRequest: Sendable, Codable, Equatable {
    /// "cpu", "gpu", "disk", or "network".
    public let kind: String
    /// "start" or "cancel".
    public let action: String

    public init(kind: String, action: String) {
        self.kind = kind
        self.action = action
    }
}

public struct CompanionActionResponse: Sendable, Codable, Equatable {
    public let ok: Bool
    public let message: String

    public init(ok: Bool, message: String) {
        self.ok = ok
        self.message = message
    }
}

public struct CompanionPauseRequest: Sendable, Codable, Equatable {
    public let paused: Bool

    public init(paused: Bool) {
        self.paused = paused
    }
}

public struct CompanionHistoryPoint: Sendable, Codable, Equatable {
    public let timestampMs: Int64
    public let cpu: Double?
    public let cpuPeak: Double?
    public let memory: Double?
    public let gpu: Double?
    public let systemWatts: Double?
    public let chipCelsius: Double?

    public init(timestampMs: Int64, cpu: Double?, cpuPeak: Double?, memory: Double?,
                gpu: Double?, systemWatts: Double?, chipCelsius: Double?) {
        self.timestampMs = timestampMs
        self.cpu = cpu
        self.cpuPeak = cpuPeak
        self.memory = memory
        self.gpu = gpu
        self.systemWatts = systemWatts
        self.chipCelsius = chipCelsius
    }
}

public struct CompanionHistoryEvent: Sendable, Codable, Equatable {
    public let timestampMs: Int64
    public let kind: String
    public let name: String
    public let detail: String

    public init(timestampMs: Int64, kind: String, name: String, detail: String) {
        self.timestampMs = timestampMs
        self.kind = kind
        self.name = name
        self.detail = detail
    }
}

public struct CompanionFlightHistory: Sendable, Codable, Equatable {
    public let range: String
    public let available: Bool
    public let recorderFailure: String?
    public let recordedSeconds: Double
    public let bucketSeconds: Double
    public let points: [CompanionHistoryPoint]
    public let events: [CompanionHistoryEvent]

    public init(range: String, available: Bool, recorderFailure: String?,
                recordedSeconds: Double, bucketSeconds: Double,
                points: [CompanionHistoryPoint], events: [CompanionHistoryEvent]) {
        self.range = range
        self.available = available
        self.recorderFailure = recorderFailure
        self.recordedSeconds = recordedSeconds
        self.bucketSeconds = bucketSeconds
        self.points = points
        self.events = events
    }
}

public struct CompanionDataSourceHealth: Sendable, Codable, Equatable {
    public let sources: [DataSourceEntry]
    public let recorderFailure: String?

    public init(sources: [DataSourceEntry], recorderFailure: String?) {
        self.sources = sources
        self.recorderFailure = recorderFailure
    }
}
