import Foundation

/// A stretch of the flight recorder the user marked, with an optional note:
/// what a recording file holds.
public struct RecordingSession: Sendable, Hashable, Identifiable {
    /// The session's row in the recorder; 0 for one read from a file.
    public let id: Int64
    /// Where the session begins: the start of its first record's stretch.
    public let start: Date
    /// Where it ends: the end of its last record's stretch.
    public let end: Date
    public let note: String

    /// The ends are put in order and the note trimmed.
    public init(id: Int64 = 0, start: Date, end: Date, note: String = "") {
        self.id = id
        self.start = min(start, end)
        self.end = max(start, end)
        self.note = note.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    public var duration: TimeInterval { end.timeIntervalSince(start) }

    /// Whether the record ending at `time` falls in the session. A record
    /// covers the stretch up to its time, so one ending at `start` doesn't.
    public func contains(_ time: Date) -> Bool {
        time > start && time <= end
    }
}

/// The Mac a recording was made on, so a file opened elsewhere says whose
/// figures they are. Nothing that singles out the machine itself (serial
/// number, hardware UUID, computer name) goes in.
public struct RecordingMachine: Sendable, Equatable {
    /// `hw.model`, such as "Mac17,8".
    public let modelIdentifier: String
    /// "MacBook Pro (16-inch, M5 Pro)"; nil on Macs without one (Intel).
    public let modelName: String?
    /// "Apple M5 Pro".
    public let chip: String
    /// Physical memory in bytes.
    public let memory: UInt64
    /// "27.2".
    public let macOSVersion: String
    /// "26B5101f".
    public let macOSBuild: String?

    public init(modelIdentifier: String, modelName: String?, chip: String, memory: UInt64, macOSVersion: String, macOSBuild: String?) {
        self.modelIdentifier = modelIdentifier
        self.modelName = modelName
        self.chip = chip
        self.memory = memory
        self.macOSVersion = macOSVersion
        self.macOSBuild = macOSBuild
    }

    public var displayName: String { modelName ?? modelIdentifier }

    /// "MacBook Pro (16-inch, M5 Pro) · Apple M5 Pro · 32 GB · macOS 27.2".
    public var summary: String {
        [displayName, chip, SystemFacts.memorySize(memory), "macOS \(macOSVersion)"].joined(separator: " · ")
    }
}

/// The figures a Mac may not report: no GPU statistics in a VM, no power
/// or temperature sensors on some models.
public enum RecordingFigure: String, Sendable, CaseIterable, Codable {
    case gpu
    case systemWatts
    case cpuWatts
    case gpuWatts
    case chipCelsius

    var keyPath: KeyPath<HistoryValues, Double?> {
        switch self {
        case .gpu: \.gpu
        case .systemWatts: \.systemWatts
        case .cpuWatts: \.cpuWatts
        case .gpuWatts: \.gpuWatts
        case .chipCelsius: \.chipCelsius
        }
    }
}

public enum RecordingFileError: Error, Equatable, LocalizedError {
    /// The file isn't JSON, or its contents are damaged or missing.
    case corrupt(String)
    /// The file is JSON but not an OpenTaskManager recording.
    case notARecording
    /// A format version this build can't read: made by a newer app.
    case unsupportedVersion(Int)
    /// The file exceeds safe import byte or item count bounds.
    case tooLarge(String)

    public var errorDescription: String? {
        switch self {
        case .corrupt(let detail): "The recording is damaged and can't be read (\(detail))."
        case .notARecording: "This file isn't an OpenTaskManager recording."
        case .unsupportedVersion(let version):
            "This recording is in format version \(version), and this copy of OpenTaskManager reads up to version "
                + "\(RecordingFile.version). Open it with a newer OpenTaskManager."
        case .tooLarge(let detail): "This recording is too large to open safely (\(detail))."
        }
    }
}

/// A self-contained recording: the flight recorder's records for one
/// session, with what another Mac needs to read them (which Mac made them,
/// how long each record covers, the units, which figures it reported).
///
/// Saved as versioned JSON with the `otmrecording` extension. Every time is
/// in seconds since 1970 UTC; a figure the Mac didn't report is `null` in a
/// record, never zero, and `reported` says which ones it reported at all.
///
/// `events` came later, within version 1: an optional key that a file
/// written before it simply lacks (it has no events), and that a build from
/// before it ignores, as JSON readers ignore keys they don't know. An event
/// of a kind this build doesn't know is left out.
///
/// The hardware series came the same way: an optional top-level `hardware`
/// block, versioned on its own (`hardwareVersion`), that names each series
/// once (ID, kind, unit, label, source), and in each record a `hardware`
/// object of figures by series ID, `null` where the Mac didn't read one, and
/// `coreLoad`, each logical CPU's load. A build from before them reads the
/// rest of the file as it always did; this one skips a block of a newer
/// version, and a series of a kind or unit it doesn't know, rather than
/// misread them.
///
/// A spike capture (`SpikeCapture`) is a recording too, of one-second
/// records, with an optional top-level `incident` block, versioned on its own
/// (`incidentVersion`): what crossed, when and by how much, and the
/// processes that used the most during it. A build from before it opens the
/// capture as any other recording; this one skips a block of a newer version,
/// or whose first trigger is of a kind it doesn't know.
public struct RecordingFile: Sendable, Equatable {
    /// Marks the JSON as a recording, whatever the file's name.
    public static let format = "io.github.jtn0123.OpenTaskManager.recording"
    public static let fileExtension = "otmrecording"
    /// The version this build writes, and the newest it reads.
    public static let version = 1
    /// The version of the `hardware` block this build writes, and the newest it reads.
    public static let hardwareVersion = 1
    /// The version of the `incident` block this build writes, and the newest it reads.
    public static let incidentVersion = 1

    public var session: RecordingSession
    public var machine: RecordingMachine
    /// The app that wrote the file: "OpenTaskManager 0.1.0".
    public var generator: String
    public var exported: Date
    /// Seconds each record covers.
    public var recordSeconds: TimeInterval
    /// Whether the Mac reported each figure it may not, at least once in the session.
    public var reported: [RecordingFigure: Bool]
    /// Oldest first.
    public var records: [HistoryRecord]
    /// What happened during the session, oldest first; none in a file from
    /// before events were kept.
    public var events: [HistoryEvent]
    /// What a spike capture is about; nil for any other recording.
    public var incident: SpikeIncident?
    /// The hardware series any record holds, in chart order; none in a file
    /// from before they were kept.
    public var hardwareSeries: [HistoryHardwareSeries] {
        Set(records.flatMap(\.hardwareSeries)).sorted()
    }

    public init(session: RecordingSession, machine: RecordingMachine, generator: String, exported: Date,
                recordSeconds: TimeInterval = FlightRecorder.span, records: [HistoryRecord], events: [HistoryEvent] = [],
                incident: SpikeIncident? = nil) {
        self.session = session
        self.machine = machine
        self.generator = generator
        self.exported = exported
        self.recordSeconds = recordSeconds
        self.records = records.sorted { $0.time < $1.time }
        self.events = events.sorted { $0.time < $1.time }
        self.incident = incident
        reported = Dictionary(uniqueKeysWithValues: RecordingFigure.allCases.map { figure in
            (figure, records.contains { $0.values[keyPath: figure.keyPath] != nil })
        })
    }

    /// What each field of a record measures, written into the file for anyone reading it without this app.
    static let units: [String: String] = [
        "time": "seconds since 1970-01-01 00:00 UTC, at the end of the stretch the record covers",
        "cpu": "share of the whole CPU, 0 to 1, averaged over the stretch",
        "cpuPeak": "share of the whole CPU, 0 to 1, at the busiest update in the stretch",
        "memory": "share of physical memory in use, 0 to 1",
        "memoryPressure": "memory pressure, 0 to 1",
        "swapUsed": "bytes",
        "gpu": "busiest GPU's utilization, 0 to 1",
        "systemWatts": "watts", "cpuWatts": "watts", "gpuWatts": "watts",
        "diskRead": "bytes per second", "diskWrite": "bytes per second",
        "networkIn": "bytes per second", "networkOut": "bytes per second",
        "chipCelsius": "degrees Celsius, the hottest die sensor",
        "topCPU": "the busiest apps by CPU, in percent of one core (100 = one core)",
        "topMemory": "the apps using the most memory, in bytes",
        "hardware": "hardware figures by the ID of a series in the top-level hardware block, in that series' unit "
            + "(fraction 0 to 1, megahertz, rpm, celsius or watts), averaged over the updates in the stretch that read "
            + "it; null when none did",
        "coreLoad": "each logical CPU's load, 0 to 1, by CPU number, averaged over the stretch; null for a CPU with no reading",
        "events": "what happened during the session (kind appLaunched, appQuit, processStarted, processExited, "
            + "networkChanged, sleep, wake or spike), each at a time in seconds since 1970-01-01 00:00 UTC; approximate "
            + "when found by comparing one update's process list with the next",
        "incident": "for a spike capture, what started it: triggers (kind cpu, memory, thermal, disk or network, the first "
            + "having started the capture; figure and threshold in the kind's unit: cpu a share of the whole CPU 0 to 1, "
            + "memory the pressure 0 to 1, thermal 2 serious or 3 critical, disk and network bytes per second, with "
            + "baseline the usual rate before the burst), the first trigger's start and end with its figure averaged "
            + "over them and at its peak, and the processes that used the most of its resource (by pid and start time "
            + "in seconds since 1970; cpu in percent of one core, memory in bytes, disk in bytes per second; share of "
            + "the whole, 0 to 1)",
    ]

    // MARK: - Encoding

    /// The file's bytes: compact JSON with sorted keys.
    public func encoded() throws -> Data {
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.sortedKeys, .withoutEscapingSlashes]
        return try encoder.encode(Wire(self))
    }

    /// Resource bounds enforced when importing external `.otmrecording` files.
    public struct Limits: Sendable, Equatable {
        public let maxFileBytes: Int
        public let maxRecords: Int
        public let maxEvents: Int
        public let maxHardwareSeries: Int

        /// The record count is the real guard. The byte limit must leave room
        /// for the longest file the app itself exports: the recorder's whole week.
        public static let `default` = Limits(
            maxFileBytes: 256 * 1_024 * 1_024,
            maxRecords: 100_000,
            maxEvents: 50_000,
            maxHardwareSeries: 256
        )

        public init(maxFileBytes: Int, maxRecords: Int, maxEvents: Int, maxHardwareSeries: Int) {
            self.maxFileBytes = maxFileBytes
            self.maxRecords = maxRecords
            self.maxEvents = maxEvents
            self.maxHardwareSeries = maxHardwareSeries
        }
    }

    /// Reads a recording file from disk without loading an unbounded payload into memory.
    public static func read(from url: URL, limits: Limits = .default) throws -> RecordingFile {
        let values = try url.resourceValues(forKeys: [.fileSizeKey])
        if let size = values.fileSize, size > limits.maxFileBytes {
            throw RecordingFileError.tooLarge("exceeds \(Format.bytes(UInt64(limits.maxFileBytes))) limit")
        }
        let handle = try FileHandle(forReadingFrom: url)
        defer { try? handle.close() }
        let data = try handle.read(upToCount: limits.maxFileBytes + 1) ?? Data()
        if data.count > limits.maxFileBytes {
            throw RecordingFileError.tooLarge("exceeds \(Format.bytes(UInt64(limits.maxFileBytes))) limit")
        }
        return try decode(data, limits: limits)
    }

    /// Reads a recording, checking that it is one, fits resource limits, and that
    /// this build understands its version before reading the rest.
    public static func decode(_ data: Data, limits: Limits = .default) throws(RecordingFileError) -> RecordingFile {
        if data.count > limits.maxFileBytes {
            throw .tooLarge("exceeds \(Format.bytes(UInt64(limits.maxFileBytes))) limit")
        }
        let decoder = JSONDecoder()
        let header: Header
        do {
            header = try decoder.decode(Header.self, from: data)
        } catch DecodingError.dataCorrupted {
            throw .corrupt("it isn't valid JSON")
        } catch {
            throw .notARecording
        }
        guard header.format == format else { throw .notARecording }
        guard let version = header.version, (1...Self.version).contains(version) else {
            throw .unsupportedVersion(header.version ?? 0)
        }
        let wire: Wire
        do {
            wire = try decoder.decode(Wire.self, from: data)
        } catch {
            throw .corrupt(describe(error))
        }
        guard wire.records.count <= limits.maxRecords else {
            throw .tooLarge("\(wire.records.count) records exceed the \(limits.maxRecords)-record limit")
        }
        if let eventCount = wire.events?.count, eventCount > limits.maxEvents {
            throw .tooLarge("\(eventCount) events exceed the \(limits.maxEvents)-event limit")
        }
        if let seriesCount = wire.hardware?.series.count, seriesCount > limits.maxHardwareSeries {
            throw .tooLarge("\(seriesCount) hardware series exceed the \(limits.maxHardwareSeries)-series limit")
        }
        guard wire.sampling.recordSeconds > 0, wire.session.start <= wire.session.end else {
            throw .corrupt("its session or sampling interval doesn't make sense")
        }
        var file = RecordingFile(
            session: RecordingSession(start: Date(timeIntervalSince1970: wire.session.start),
                                      end: Date(timeIntervalSince1970: wire.session.end), note: wire.session.note),
            machine: wire.machine.machine,
            generator: wire.generator,
            exported: Date(timeIntervalSince1970: wire.exported),
            recordSeconds: wire.sampling.recordSeconds,
            records: wire.records.map { $0.record(series: wire.hardware?.readable ?? [:]) },
            events: (wire.events ?? []).compactMap(\.event),
            incident: wire.incident?.incident
        )
        // The file's own flags win: they say what the Mac reported, which a
        // reader shouldn't second-guess from the records.
        for figure in RecordingFigure.allCases {
            if let flag = wire.reported[figure.rawValue] { file.reported[figure] = flag }
        }
        return file
    }

    /// A recording's session and incident without its records, for listing
    /// spike captures: `decode`'s checks, but no record is turned into values.
    public static func summary(_ data: Data) throws(RecordingFileError) -> (session: RecordingSession, incident: SpikeIncident?) {
        let summary: Summary
        do {
            summary = try JSONDecoder().decode(Summary.self, from: data)
        } catch DecodingError.dataCorrupted {
            throw .corrupt("it isn't valid JSON")
        } catch {
            throw .notARecording
        }
        guard summary.format == format else { throw .notARecording }
        guard let version = summary.version, (1...Self.version).contains(version) else {
            throw .unsupportedVersion(summary.version ?? 0)
        }
        guard let session = summary.session, session.start <= session.end else {
            throw .corrupt("its session is missing or doesn't make sense")
        }
        return (RecordingSession(start: Date(timeIntervalSince1970: session.start), end: Date(timeIntervalSince1970: session.end),
                                 note: session.note), summary.incident?.incident)
    }

    /// Where a decoding error happened, in a few words.
    private static func describe(_ error: Error) -> String {
        func path(_ context: DecodingError.Context) -> String {
            let keys = context.codingPath.map { $0.intValue.map { "#\($0)" } ?? $0.stringValue }
            return keys.isEmpty ? "the top level" : keys.joined(separator: ".")
        }
        switch error as? DecodingError {
        case .keyNotFound(let key, let context): return "\(key.stringValue) is missing from \(path(context))"
        case .valueNotFound(_, let context): return "\(path(context)) is empty"
        case .typeMismatch(_, let context): return "\(path(context)) has the wrong kind of value"
        case .dataCorrupted(let context): return "\(path(context)) is unreadable"
        default: return error.localizedDescription
        }
    }
}

// MARK: - Wire format

/// Version 1 of the file, kept apart from the app's types so changing those
/// never changes the format by accident.
private struct Header: Decodable {
    let format: String?
    let version: Int?
}

/// The parts of a file a list of spike captures shows.
private struct Summary: Decodable {
    let format: String?
    let version: Int?
    let session: Wire.Session?
    let incident: WireIncident?
}

private struct Wire: Codable {
    struct Session: Codable {
        let start: Double
        let end: Double
        let note: String
    }

    struct Machine: Codable {
        let modelIdentifier: String
        let modelName: String?
        let chip: String
        let memoryBytes: UInt64
        let macOSVersion: String
        let macOSBuild: String?

        var machine: RecordingMachine {
            RecordingMachine(modelIdentifier: modelIdentifier, modelName: modelName, chip: chip, memory: memoryBytes,
                             macOSVersion: macOSVersion, macOSBuild: macOSBuild)
        }
    }

    struct Sampling: Codable {
        let recordSeconds: Double
    }

    let format: String
    let version: Int
    let generator: String
    let exported: Double
    let session: Session
    let machine: Machine
    let sampling: Sampling
    let units: [String: String]?
    let reported: [String: Bool]
    let records: [WireRecord]
    /// Missing from files written before events were kept.
    let events: [WireEvent]?
    /// Missing from files without hardware series.
    let hardware: WireHardware?
    /// Missing from all but spike captures.
    let incident: WireIncident?

    init(_ file: RecordingFile) {
        format = RecordingFile.format
        version = RecordingFile.version
        generator = file.generator
        exported = file.exported.timeIntervalSince1970
        session = Session(start: file.session.start.timeIntervalSince1970, end: file.session.end.timeIntervalSince1970,
                          note: file.session.note)
        let machine = file.machine
        self.machine = Machine(modelIdentifier: machine.modelIdentifier, modelName: machine.modelName, chip: machine.chip,
                               memoryBytes: machine.memory, macOSVersion: machine.macOSVersion, macOSBuild: machine.macOSBuild)
        sampling = Sampling(recordSeconds: file.recordSeconds)
        units = RecordingFile.units
        reported = Dictionary(uniqueKeysWithValues: file.reported.map { ($0.key.rawValue, $0.value) })
        let series = file.hardwareSeries
        let ids = series.map(\.id)
        records = file.records.map { WireRecord($0, hardware: series.isEmpty ? nil : ids) }
        events = file.events.map(WireEvent.init)
        hardware = series.isEmpty ? nil : WireHardware(version: RecordingFile.hardwareVersion, series: series.map(WireSeries.init))
        incident = file.incident.map(WireIncident.init)
    }
}

/// The `incident` block of a spike capture.
private struct WireIncident: Codable {
    let version: Int
    let start: Double
    let end: Double
    let ongoing: Bool
    let average: Double
    let peak: Double
    let level: String?
    let triggers: [WireTrigger]
    let contributors: [WireContributor]

    init(_ incident: SpikeIncident) {
        version = RecordingFile.incidentVersion
        start = incident.start.timeIntervalSince1970
        end = incident.end.timeIntervalSince1970
        ongoing = incident.ongoing
        average = finiteFigure(incident.average)
        peak = finiteFigure(incident.peak)
        level = incident.level
        triggers = incident.triggers.map(WireTrigger.init)
        contributors = incident.contributors.map(WireContributor.init)
    }

    /// Nil for a block of a newer version, or whose first trigger this
    /// build can't read; a later trigger or a contributor it can't is left out.
    var incident: SpikeIncident? {
        guard version >= 1, version <= RecordingFile.incidentVersion, start.isFinite, end.isFinite,
              let primary = triggers.first?.trigger else { return nil }
        return SpikeIncident(triggers: [primary] + triggers.dropFirst().compactMap(\.trigger),
                             start: Date(timeIntervalSince1970: start), end: Date(timeIntervalSince1970: end), ongoing: ongoing,
                             average: average, peak: peak, level: level, contributors: contributors.compactMap(\.contributor))
    }
}

private struct WireTrigger: Codable {
    /// A `SpikeKind`: cpu, memory, thermal, disk or network.
    let kind: String
    let time: Double
    let since: Double
    let figure: Double
    let threshold: Double
    let level: String?
    let baseline: Double?

    init(_ trigger: SpikeTrigger) {
        kind = trigger.kind.rawValue
        time = trigger.time.timeIntervalSince1970
        since = trigger.since.timeIntervalSince1970
        figure = finiteFigure(trigger.figure)
        threshold = finiteFigure(trigger.threshold)
        level = trigger.level
        baseline = trigger.baseline.map(finiteFigure)
    }

    var trigger: SpikeTrigger? {
        guard let kind = SpikeKind(rawValue: kind), time.isFinite, since.isFinite else { return nil }
        return SpikeTrigger(kind: kind, time: Date(timeIntervalSince1970: time), since: Date(timeIntervalSince1970: since),
                            figure: figure, threshold: threshold, level: level, baseline: baseline)
    }
}

private struct WireContributor: Codable {
    let name: String
    let pid: Int32
    /// Seconds since 1970; missing where it couldn't be read.
    let startTime: Double?
    /// A `SpikeContributor.Measure`: cpu, memory or disk.
    let measure: String
    let average: Double
    let peak: Double
    let share: Double?

    init(_ contributor: SpikeContributor) {
        name = contributor.name
        pid = contributor.identity.pid
        startTime = contributor.identity.startTime?.timeIntervalSince1970
        measure = contributor.measure.rawValue
        average = finiteFigure(contributor.average)
        peak = finiteFigure(contributor.peak)
        share = contributor.share.map(finiteFigure)
    }

    var contributor: SpikeContributor? {
        guard let measure = SpikeContributor.Measure(rawValue: measure) else { return nil }
        let started = startTime.flatMap { $0.isFinite ? Date(timeIntervalSince1970: $0) : nil }
        return SpikeContributor(name: name, identity: ProcessIdentity(pid: pid, startTime: started), measure: measure,
                                average: average, peak: peak, share: share)
    }
}

/// JSON has no NaN or infinity: such a figure is written as 0.
private func finiteFigure(_ value: Double) -> Double {
    value.isFinite ? value : 0
}

/// The `hardware` block: the series the records' figures belong to.
private struct WireHardware: Codable {
    let version: Int
    let series: [WireSeries]

    /// The series by ID that this build can read: none from a newer
    /// version of the block, and none of a kind or unit it doesn't know.
    var readable: [String: HistoryHardwareSeries] {
        guard version >= 1, version <= RecordingFile.hardwareVersion else { return [:] }
        return Dictionary(series.compactMap(\.series).map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
    }
}

private struct WireSeries: Codable {
    let id: String
    /// A `HistoryHardwareSeries.Kind`: load, clock, temperature, fan or power.
    let kind: String
    /// A `SensorUnit`: fraction, megahertz, rpm, celsius or watts.
    let unit: String
    let label: String
    let source: String
    let rank: Int

    init(_ series: HistoryHardwareSeries) {
        id = series.id
        kind = series.kind.rawValue
        unit = series.unit.rawValue
        label = series.label
        source = series.source
        rank = series.rank
    }

    var series: HistoryHardwareSeries? {
        guard let kind = HistoryHardwareSeries.Kind(rawValue: kind), let unit = SensorUnit(rawValue: unit) else { return nil }
        return HistoryHardwareSeries(id: id, kind: kind, unit: unit, label: label, source: source, rank: rank)
    }
}

private struct WireEvent: Codable {
    let time: Double
    /// A `HistoryEvent.Kind`; one this build doesn't know is skipped.
    let kind: String
    let name: String
    let detail: String
    let count: Int
    let approximate: Bool

    init(_ event: HistoryEvent) {
        time = event.time.timeIntervalSince1970
        kind = event.kind.rawValue
        name = event.name
        detail = event.detail
        count = event.count
        approximate = event.isApproximate
    }

    var event: HistoryEvent? {
        guard time.isFinite, let kind = HistoryEvent.Kind(rawValue: kind) else { return nil }
        return HistoryEvent(time: Date(timeIntervalSince1970: time), kind: kind, name: name, detail: detail, count: count,
                            isApproximate: approximate)
    }
}

private struct WireApp: Codable {
    let name: String
    let value: Double
}

private struct WireRecord: Codable {
    enum CodingKeys: String, CodingKey {
        case time, cpu, cpuPeak, memory, memoryPressure, swapUsed, gpu, systemWatts, cpuWatts, gpuWatts
        case diskRead, diskWrite, networkIn, networkOut, chipCelsius, topCPU, topMemory, hardware, coreLoad
    }

    let time: Double
    let cpu: Double
    let cpuPeak: Double
    let memory: Double
    let memoryPressure: Double
    let swapUsed: Double
    let gpu: Double?
    let systemWatts: Double?
    let cpuWatts: Double?
    let gpuWatts: Double?
    let diskRead: Double
    let diskWrite: Double
    let networkIn: Double
    let networkOut: Double
    let chipCelsius: Double?
    let topCPU: [WireApp]
    let topMemory: [WireApp]
    /// Figures by series ID, null where the Mac didn't read one; missing
    /// from a file without hardware series.
    let hardware: [String: Double?]?
    let coreLoad: [Double?]?

    /// `hardware` lists the file's series IDs, each written (null where it
    /// wasn't read) for every record with a hardware figure, or is nil for a
    /// file without hardware series. A record without any, from before they
    /// were recorded, leaves both keys out, as in the database.
    init(_ record: HistoryRecord, hardware ids: [String]?) {
        // JSON has no NaN or infinity: a figure that isn't a number reads as not reported.
        func finite(_ value: Double?) -> Double? { value.flatMap { $0.isFinite ? $0 : nil } }
        let values = record.values
        time = record.time.timeIntervalSince1970
        cpu = finite(values.cpu) ?? 0
        cpuPeak = finite(values.cpuPeak) ?? 0
        memory = finite(values.memory) ?? 0
        memoryPressure = finite(values.memoryPressure) ?? 0
        swapUsed = finite(values.swapUsed) ?? 0
        gpu = finite(values.gpu)
        systemWatts = finite(values.systemWatts)
        cpuWatts = finite(values.cpuWatts)
        gpuWatts = finite(values.gpuWatts)
        diskRead = finite(values.diskRead) ?? 0
        diskWrite = finite(values.diskWrite) ?? 0
        networkIn = finite(values.networkIn) ?? 0
        networkOut = finite(values.networkOut) ?? 0
        chipCelsius = finite(values.chipCelsius)
        topCPU = record.topCPU.map { WireApp(name: $0.name, value: finite($0.value) ?? 0) }
        topMemory = record.topMemory.map { WireApp(name: $0.name, value: finite($0.value) ?? 0) }
        let figures = ids.map { ids in Dictionary(uniqueKeysWithValues: ids.map { ($0, finite(values.hardware[$0])) }) }
        let loads = ids == nil || values.coreLoads.isEmpty ? nil : values.coreLoads.map(finite)
        let read = figures?.values.contains { $0 != nil } == true || loads?.contains { $0 != nil } == true
        hardware = read ? figures : nil
        coreLoad = read ? loads : nil
    }

    /// Written by hand so a figure the Mac didn't report is an explicit
    /// `null`, not a missing key a reader might take for zero.
    func encode(to encoder: Encoder) throws {
        var container = encoder.container(keyedBy: CodingKeys.self)
        try container.encode(time, forKey: .time)
        try container.encode(cpu, forKey: .cpu)
        try container.encode(cpuPeak, forKey: .cpuPeak)
        try container.encode(memory, forKey: .memory)
        try container.encode(memoryPressure, forKey: .memoryPressure)
        try container.encode(swapUsed, forKey: .swapUsed)
        try container.encode(gpu, forKey: .gpu)
        try container.encode(systemWatts, forKey: .systemWatts)
        try container.encode(cpuWatts, forKey: .cpuWatts)
        try container.encode(gpuWatts, forKey: .gpuWatts)
        try container.encode(diskRead, forKey: .diskRead)
        try container.encode(diskWrite, forKey: .diskWrite)
        try container.encode(networkIn, forKey: .networkIn)
        try container.encode(networkOut, forKey: .networkOut)
        try container.encode(chipCelsius, forKey: .chipCelsius)
        try container.encode(topCPU, forKey: .topCPU)
        try container.encode(topMemory, forKey: .topMemory)
        try container.encodeIfPresent(hardware, forKey: .hardware)
        try container.encodeIfPresent(coreLoad, forKey: .coreLoad)
    }

    /// The record, its hardware figures named from `series` (the file's
    /// readable series by ID); a figure of any other series is left out.
    func record(series: [String: HistoryHardwareSeries]) -> HistoryRecord {
        var values = HistoryValues()
        values.cpu = cpu
        values.cpuPeak = cpuPeak
        values.memory = memory
        values.memoryPressure = memoryPressure
        values.swapUsed = swapUsed
        values.gpu = gpu
        values.systemWatts = systemWatts
        values.cpuWatts = cpuWatts
        values.gpuWatts = gpuWatts
        values.diskRead = diskRead
        values.diskWrite = diskWrite
        values.networkIn = networkIn
        values.networkOut = networkOut
        values.chipCelsius = chipCelsius
        var held: [HistoryHardwareSeries] = []
        for (id, value) in hardware ?? [:] {
            guard let value, value.isFinite, let named = series[id] else { continue }
            values.hardware[id] = value
            held.append(named)
        }
        if !series.isEmpty { values.coreLoads = coreLoad ?? [] }
        return HistoryRecord(time: Date(timeIntervalSince1970: time), values: values,
                             topCPU: topCPU.map { HistoryApp(name: $0.name, value: $0.value) },
                             topMemory: topMemory.map { HistoryApp(name: $0.name, value: $0.value) },
                             hardwareSeries: held.sorted())
    }
}
