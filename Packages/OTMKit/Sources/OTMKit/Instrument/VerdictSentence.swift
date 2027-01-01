import Foundation

/// The two lines beside the verdict: who is using the most of what matters,
/// then the next figure worth knowing. Facts as read, never advice, and never
/// that an app caused anything.
public struct VerdictSentence: Sendable, Equatable {
    /// An app and what it uses, in the resource's own unit.
    public struct User: Sendable, Equatable {
        public var name: String
        public var value: Double

        public init(name: String, value: Double) {
            self.name = name
            self.value = value
        }
    }

    /// What the sentence is made from. Leave out what wasn't read.
    public struct Figures: Sendable, Equatable {
        public var cpuScale: CPUScale
        /// The CPU's leaders, the most first, in per-core percent
        /// (`UsageLeaders.cpu`), and the whole CPU's load.
        public var cpu: [User]
        public var cpuUsage: Double
        /// Whether apps' use has been read, so that nobody in `cpu` means idle.
        public var hasRates: Bool
        /// The largest footprint, in bytes.
        public var memory: User?
        /// The app using the most GPU time, a fraction, and the GPU's load.
        public var gpu: User?
        public var gpuUsage: Double?
        public var swapUsed: Double
        /// How much swap has grown (or shrunk) over `swapSpan` seconds.
        public var swapChange: Double?
        public var swapSpan: TimeInterval
        public var hottestCelsius: Double?

        public init(cpuScale: CPUScale, cpu: [User] = [], cpuUsage: Double = 0, hasRates: Bool = true, memory: User? = nil,
                    gpu: User? = nil, gpuUsage: Double? = nil, swapUsed: Double = 0, swapChange: Double? = nil, swapSpan: TimeInterval = 0,
                    hottestCelsius: Double? = nil) {
            self.cpuScale = cpuScale
            self.cpu = cpu
            self.cpuUsage = cpuUsage
            self.hasRates = hasRates
            self.memory = memory
            self.gpu = gpu
            self.gpuUsage = gpuUsage
            self.swapUsed = swapUsed
            self.swapChange = swapChange
            self.swapSpan = swapSpan
            self.hottestCelsius = hottestCelsius
        }
    }

    /// Whose icon goes beside the sentence.
    public enum Subject: Sendable, Equatable { case cpu, memory, gpu }

    public let headline: String
    public let detail: String?
    /// Nil when it names no app.
    public let subject: Subject?

    public init(_ verdict: InstrumentVerdict, figures: Figures) {
        switch (verdict.tone, verdict.finding?.resource) {
        case (.quiet, _) where verdict.words == "PAUSED":
            self.init("Readings are paused.", figures.cpu.first.map {
                "At the last one \($0.name) used the most: \(Self.cpuShare($0, figures.cpuScale))."
            }, figures.cpu.isEmpty ? nil : .cpu)
        case (.quiet, _):
            self.init("Taking a fresh reading.", nil, nil)
        case (_, .memory):
            self.init(figures.memory.map { "\($0.name) is using the most: \(Format.compactBytes($0.value))." }
                          ?? "macOS reports memory pressure.",
                      Self.swap(figures), figures.memory == nil ? nil : .memory)
        case (_, .gpu):
            self = Self.gpu(figures, load: figures.gpuUsage ?? verdict.finding?.fraction)
        case (_, .thermal):
            let state = "Thermal pressure is \(verdict.finding?.state ?? "high")"
            let hottest = figures.hottestCelsius.map { ", the hottest reading \(Format.fixed($0, 0)) °C" } ?? ""
            self.init(Self.cpuHeadline(figures), fact: "\(state)\(hottest).")
        case (_, .busyCore):
            self.init(Self.cpuHeadline(figures),
                      fact: "\(Self.busyCores(verdict.finding)), the whole CPU at \(Format.percent(figures.cpuUsage)).")
        case (_, .cpu):
            self.init(Self.cpuHeadline(figures) ?? "The CPU is at \(Format.percent(figures.cpuUsage)).", Self.others(figures),
                      figures.cpu.isEmpty ? nil : .cpu)
        case (_, nil):
            let nobody = figures.hasRates ? "Every app is idle." : "Reading what each app is using."
            self.init(Self.cpuHeadline(figures) ?? nobody, Self.others(figures), figures.cpu.isEmpty ? nil : .cpu)
        }
    }

    /// `fact` after who is using the most, or in its place when no app is to
    /// be named: "Every app is idle" beside a busy core would read as wrong.
    private init(_ headline: String?, fact: String) {
        self.init(headline ?? fact, headline == nil ? nil : fact, headline == nil ? nil : .cpu)
    }

    private init(_ headline: String, _ detail: String?, _ subject: Subject?) {
        self.headline = headline
        self.detail = detail
        self.subject = subject
    }

    /// "14%", "6.1%": a decimal only where it's a good part of the figure.
    public static func share(_ percent: Double) -> String {
        Format.fixed(percent, percent >= 9.95 ? 0 : 1) + "%"
    }

    /// An app's CPU on the scale the rest of the app shows it on: "14% of the
    /// CPU", or "252% of a core", as Activity Monitor counts.
    static func cpuShare(_ user: User, _ scale: CPUScale) -> String {
        share(scale.value(user.value)) + (scale.relativeToSystem ? " of the CPU" : " of a core")
    }

    /// "One core is at 98%", or "4 cores are at 95% or more".
    private static func busyCores(_ finding: SystemPressureReport.Finding?) -> String {
        if let cores = finding?.cores, cores > 1 {
            return "\(cores) cores are at \(Format.percent(SystemPressureReport.busyCore)) or more"
        }
        return "One core is at \(Format.percent(finding?.fraction ?? 1))"
    }

    private static func cpuHeadline(_ figures: Figures) -> String? {
        figures.cpu.first.map { "\($0.name) is using the most: \(cpuShare($0, figures.cpuScale))." }
    }

    /// "Then Android Emulator 6.1%, swift-frontend 3.4%."
    private static func others(_ figures: Figures) -> String? {
        guard !figures.cpu.isEmpty else { return nil }
        let rest = figures.cpu.dropFirst().map { "\($0.name) \(share(figures.cpuScale.value($0.value)))" }
        return rest.isEmpty ? "Every other app is idle." : "Then \(rest.joined(separator: ", "))."
    }

    private static func gpu(_ figures: Figures, load: Double?) -> VerdictSentence {
        let busy = load.map { "The GPU is at \(Format.percent($0))." }
        guard let user = figures.gpu else { return VerdictSentence(busy ?? "The GPU is busy.", nil, nil) }
        return VerdictSentence("\(user.name) is using the most: \(share(user.value * 100)) of the GPU's time.", busy, .gpu)
    }

    /// "Swap is at 6.2 GB, up 1.1 GB in the last 2 minutes."
    private static func swap(_ figures: Figures) -> String {
        guard figures.swapUsed > 0 else { return "No swap is in use." }
        let now = "Swap is at \(Format.compactBytes(figures.swapUsed))"
        guard let change = figures.swapChange, figures.swapSpan >= 10 else { return now + "." }
        // Under a hundredth of a gigabyte or so is the kernel tidying up.
        guard abs(change) >= 16_777_216 else { return "\(now), steady over the last \(span(figures.swapSpan))." }
        return "\(now), \(change > 0 ? "up" : "down") \(Format.compactBytes(abs(change))) in the last \(span(figures.swapSpan))."
    }

    /// "2 minutes", "1 minute", "45 seconds": in words, inside a sentence.
    static func span(_ seconds: TimeInterval) -> String {
        let whole = Int(seconds.rounded())
        guard whole >= 60 else { return "\(whole) seconds" }
        let minutes = Int((seconds / 60).rounded())
        return minutes == 1 ? "minute" : "\(minutes) minutes"
    }
}
