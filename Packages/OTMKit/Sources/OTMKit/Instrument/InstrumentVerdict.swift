import Foundation

/// The Overview's first line: how the Mac is doing, in two or three words,
/// set in type (`title`) or spelled in capitals of dots (`words`). It repeats what `SystemPressureReport` observed and
/// judges nothing itself, so it agrees with the sheet a click opens.
public struct InstrumentVerdict: Sendable, Equatable {
    public enum Tone: Sendable, Equatable {
        /// All's well, in the panel's light.
        case lit
        /// Something is tight, in the attention ink.
        case attention
        /// No verdict at the moment, dimmed.
        case quiet
    }

    /// Capitals and spaces only, which `ReadoutGlyphs.titleDots` can spell.
    public let words: String
    public let tone: Tone
    /// What's tight, which the sentence beside it is about.
    public let finding: SystemPressureReport.Finding?

    /// Paused readings are old whatever they say, and a finding stands even
    /// while the rates are still being measured: macOS names those states.
    public init(_ report: SystemPressureReport?, isPaused: Bool = false) {
        if isPaused {
            self.init(words: "PAUSED", tone: .quiet, finding: nil)
        } else if let finding = report?.findings.first {
            self.init(words: Self.words(for: finding.resource, cores: finding.cores ?? 1), tone: .attention, finding: finding)
        } else if report?.isMeasuring != false {
            self.init(words: "MEASURING", tone: .quiet, finding: nil)
        } else {
            self.init(words: "RUNNING EASY", tone: .lit, finding: nil)
        }
    }

    private init(words: String, tone: Tone, finding: SystemPressureReport.Finding?) {
        self.words = words
        self.tone = tone
        self.finding = finding
    }

    static func words(for resource: SystemPressureReport.Resource, cores: Int = 1) -> String {
        switch resource {
        case .thermal: "RUNNING HOT"
        case .memory: "MEMORY TIGHT"
        case .cpu: "CPU BUSY"
        case .busyCore: cores > 1 ? "CORES BUSY" : "ONE CORE BUSY"
        case .gpu: "GPU BUSY"
        }
    }

    /// The words as type sets them: "Running easy", "One core busy", "CPU busy".
    public var title: String {
        let parts = words.split(separator: " ").map { ["CPU", "GPU"].contains($0) ? String($0) : $0.lowercased() }
        let line = parts.joined(separator: " ")
        return line.prefix(1).uppercased() + line.dropFirst()
    }

    /// Dots across `words` in five-dot letters a dot apart: what the
    /// banner's pitch is fitted to, and the room `title` is kept within.
    public var columns: Int { Self.columns(words) }
    /// The longest verdict's, which the banner always leaves room for.
    public static let mostColumns = SystemPressureReport.Resource.allCases.map { columns(words(for: $0)) }.max() ?? 0

    /// Dots `words` run to: five a letter, and a gap between.
    public static func columns(_ words: String) -> Int { max(words.count * 6 - 1, 0) }
}

/// The verdict as it's shown: one busy second doesn't turn the page's largest
/// words red and back. A busy CPU, core or GPU has to last, as does its
/// end; memory and thermal pressure, which macOS already settles, show at once.
///
/// What has to last is the change of tone, not one set of words: a load that
/// hovers between "CPU BUSY" and "ONE CORE BUSY" has been a finding all along.
public struct SteadyVerdict: Sendable, Equatable {
    public static let hold: TimeInterval = 3

    public private(set) var shown: InstrumentVerdict?
    /// Since when every sample has disagreed with what's shown: on whether
    /// there's a finding at all, and on its words.
    private var toneSince: TimeInterval?
    private var wordsSince: TimeInterval?

    public init() {}

    /// The verdict to show after a sample at `time` in seconds on a steady clock.
    @discardableResult
    public mutating func update(_ verdict: InstrumentVerdict, at time: TimeInterval) -> InstrumentVerdict {
        guard let shown, shown.words != verdict.words, shown.tone != .quiet, verdict.tone != .quiet, !Self.isNamedState(verdict) else {
            return show(verdict)
        }
        let isSameTone = shown.tone == verdict.tone
        wordsSince = wordsSince ?? time
        toneSince = isSameTone ? nil : toneSince ?? time
        guard let since = isSameTone ? wordsSince : toneSince, time - since >= Self.hold else { return shown }
        return show(verdict)
    }

    private mutating func show(_ verdict: InstrumentVerdict) -> InstrumentVerdict {
        (toneSince, wordsSince) = (nil, nil)
        shown = verdict
        return verdict
    }

    private static func isNamedState(_ verdict: InstrumentVerdict) -> Bool {
        verdict.finding?.resource == .thermal || verdict.finding?.resource == .memory
    }
}
