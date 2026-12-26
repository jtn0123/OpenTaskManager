import Foundation

public enum DataSourceStatus: String, Sendable, Codable, Equatable {
    case healthy, degraded, unavailable, paused, disabled
}

public struct DataSourceEntry: Sendable, Codable, Equatable, Identifiable {
    public let id: String
    public let name: String
    public let status: DataSourceStatus
    public let detail: String

    public init(id: String, name: String, status: DataSourceStatus, detail: String) {
        self.id = id
        self.name = name
        self.status = status
        self.detail = detail
    }
}

public struct DataSourceHealthInput: Sendable {
    public let hasSnapshot: Bool
    public let isPaused: Bool
    public let hasGPUUtilization: Bool
    public let hasGPUDevice: Bool
    public let measuresProcessEnergy: Bool?
    public let sensorCount: Int
    public let recorderAvailable: Bool
    public let recorderFailure: String?
    public let recorderLastWrite: Date?
    public let companionEnabled: Bool
    public let companionRunning: Bool
    public let companionPort: Int?
    public let companionError: String?

    public init(
        hasSnapshot: Bool, isPaused: Bool, hasGPUUtilization: Bool, hasGPUDevice: Bool,
        measuresProcessEnergy: Bool?, sensorCount: Int, recorderAvailable: Bool,
        recorderFailure: String?, recorderLastWrite: Date?, companionEnabled: Bool,
        companionRunning: Bool, companionPort: Int?, companionError: String?
    ) {
        self.hasSnapshot = hasSnapshot
        self.isPaused = isPaused
        self.hasGPUUtilization = hasGPUUtilization
        self.hasGPUDevice = hasGPUDevice
        self.measuresProcessEnergy = measuresProcessEnergy
        self.sensorCount = sensorCount
        self.recorderAvailable = recorderAvailable
        self.recorderFailure = recorderFailure
        self.recorderLastWrite = recorderLastWrite
        self.companionEnabled = companionEnabled
        self.companionRunning = companionRunning
        self.companionPort = companionPort
        self.companionError = companionError
    }
}

public enum DataSourceHealth {
    /// Produces a centralized health report across every Mac monitoring subsystem.
    public static func evaluate(_ input: DataSourceHealthInput) -> [DataSourceEntry] {
        [
            samplerEntry(input),
            gpuEntry(input),
            energyEntry(input),
            sensorsEntry(input),
            recorderEntry(input),
            companionEntry(input),
        ]
    }

    private static func samplerEntry(_ input: DataSourceHealthInput) -> DataSourceEntry {
        if input.isPaused {
            return DataSourceEntry(id: "sampler", name: "System & Process Sampler", status: .paused, detail: "Live sampling is paused.")
        }
        if input.hasSnapshot {
            return DataSourceEntry(id: "sampler", name: "System & Process Sampler", status: .healthy,
                                   detail: "Sampling CPU, memory, disk, network, and processes.")
        }
        return DataSourceEntry(id: "sampler", name: "System & Process Sampler", status: .degraded,
                               detail: "Waiting for first system sample.")
    }

    private static func gpuEntry(_ input: DataSourceHealthInput) -> DataSourceEntry {
        if input.hasGPUUtilization {
            return DataSourceEntry(id: "gpu", name: "GPU Telemetry", status: .healthy, detail: "Reporting live GPU utilization via IOKit.")
        }
        if input.hasGPUDevice {
            return DataSourceEntry(id: "gpu", name: "GPU Telemetry", status: .unavailable,
                                   detail: "GPU detected, but the driver does not report utilization (common in VMs).")
        }
        return DataSourceEntry(id: "gpu", name: "GPU Telemetry", status: .unavailable, detail: "No GPU utilization source reported.")
    }

    private static func energyEntry(_ input: DataSourceHealthInput) -> DataSourceEntry {
        switch input.measuresProcessEnergy {
        case true:
            DataSourceEntry(id: "energy", name: "Per-Process Energy", status: .healthy,
                            detail: "Reporting per-process power via rusage energy counters.")
        case false:
            DataSourceEntry(id: "energy", name: "Per-Process Energy", status: .unavailable,
                            detail: "This Mac or VM does not expose per-process energy counters.")
        case nil:
            DataSourceEntry(id: "energy", name: "Per-Process Energy", status: .degraded,
                            detail: "Measuring initial energy baseline.")
        }
    }

    private static func sensorsEntry(_ input: DataSourceHealthInput) -> DataSourceEntry {
        if input.sensorCount > 0 {
            return DataSourceEntry(id: "sensors", name: "Hardware Sensors (SMC / HID)", status: .healthy,
                                   detail: "\(input.sensorCount) active temperature, fan, power, or clock channels.")
        }
        return DataSourceEntry(id: "sensors", name: "Hardware Sensors (SMC / HID)", status: .unavailable,
                               detail: "No SMC/HID sensor channels reported on this hardware.")
    }

    private static func recorderEntry(_ input: DataSourceHealthInput) -> DataSourceEntry {
        if !input.recorderAvailable {
            return DataSourceEntry(id: "recorder", name: "Flight Recorder (SQLite)", status: .unavailable,
                                   detail: "Could not open history database in Application Support.")
        }
        if let failure = input.recorderFailure {
            return DataSourceEntry(id: "recorder", name: "Flight Recorder (SQLite)", status: .degraded,
                                   detail: "Write error: \(failure)")
        }
        let note = input.recorderLastWrite != nil ? "Writing history records cleanly." : "Database open; awaiting next 10 s record."
        return DataSourceEntry(id: "recorder", name: "Flight Recorder (SQLite)", status: .healthy, detail: note)
    }

    private static func companionEntry(_ input: DataSourceHealthInput) -> DataSourceEntry {
        if !input.companionEnabled {
            return DataSourceEntry(id: "companion", name: "Phone Companion Server", status: .disabled,
                                   detail: "Off. Enable in Settings → Phone to pair Android.")
        }
        if let err = input.companionError {
            return DataSourceEntry(id: "companion", name: "Phone Companion Server", status: .degraded, detail: err)
        }
        if input.companionRunning, let port = input.companionPort {
            return DataSourceEntry(id: "companion", name: "Phone Companion Server", status: .healthy,
                                   detail: "Listening on HTTPS port \(port).")
        }
        return DataSourceEntry(id: "companion", name: "Phone Companion Server", status: .degraded,
                               detail: "Starting companion HTTPS listener…")
    }
}
