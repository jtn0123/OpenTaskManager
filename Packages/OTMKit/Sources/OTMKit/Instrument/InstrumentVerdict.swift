import Foundation

/// The Overview's first line: how the Mac is doing, in two or three words
/// spelled in dots. It repeats what `SystemPressureReport` observed and
/// judges nothing itself, so it agrees with the sheet a click opens.
public struct InstrumentVerdict: Sendable, Equatable {
    public enum Tone: Sendable, Equatable {
        /// All's well, in the panel's light.
        case lit
        /// Something is tight, in orange.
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
            self.init(words: Self.words(for: finding.resource), tone: .attention, finding: finding)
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

    static func words(for resource: SystemPressureReport.Resource) -> String {
        switch resource {
        case .thermal: "RUNNING HOT"
        case .memory: "MEMORY TIGHT"
        case .cpu: "CPU BUSY"
        case .busyCore: "ONE CORE BUSY"
        case .gpu: "GPU BUSY"
        }
    }

    /// Dots across `words` in five-dot letters a dot apart: what the
    /// banner's pitch is fitted to.
    public var columns: Int { Self.columns(words) }
    /// The longest verdict's, which the banner always leaves room for.
    public static let mostColumns = SystemPressureReport.Resource.allCases.map { columns(words(for: $0)) }.max() ?? 0

    /// Dots `words` run to: five a letter, and a gap between.
    public static func columns(_ words: String) -> Int { max(words.count * 6 - 1, 0) }
}

/// The verdict as it's shown: one busy second doesn't turn the page's largest
/// words orange and back. A busy CPU, core or GPU has to last, as does its
/// end; memory and thermal pressure, which macOS already settles, show at once.
public struct SteadyVerdict: Sendable, Equatable {
    public static let hold: TimeInterval = 3

    public private(set) var shown: InstrumentVerdict?
    private var next: (words: String, since: TimeInterval)?

    public init() {}

    /// The verdict to show after a sample at `time` in seconds on a steady clock.
    @discardableResult
    public mutating func update(_ verdict: InstrumentVerdict, at time: TimeInterval) -> InstrumentVerdict {
        guard let shown, shown.words != verdict.words, shown.tone != .quiet, verdict.tone != .quiet, !Self.isNamedState(verdict) else {
            next = nil
            shown = verdict
            return verdict
        }
        let since = next?.words == verdict.words ? next?.since ?? time : time
        next = (verdict.words, since)
        guard time - since >= Self.hold else { return shown }
        next = nil
        self.shown = verdict
        return verdict
    }

    private static func isNamedState(_ verdict: InstrumentVerdict) -> Bool {
        verdict.finding?.resource == .thermal || verdict.finding?.resource == .memory
    }

    public static func == (left: SteadyVerdict, right: SteadyVerdict) -> Bool {
        left.shown == right.shown && left.next?.words == right.next?.words && left.next?.since == right.next?.since
    }
}
