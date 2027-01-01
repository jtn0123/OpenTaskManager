import Foundation

/// The panel's shorter lines, and what VoiceOver reads for its regions.
public enum InstrumentWords {
    /// "User 21%, system 7%, load 2.41".
    public static func cpuParts(_ cpu: CPUSample) -> String {
        let parts = "User \(Format.percent(cpu.user)), system \(Format.percent(cpu.system))"
        return cpu.loadAverage.first.map { "\(parts), load \(Format.fixed($0, 2))" } ?? parts
    }

    /// What the hero's figure is a share of.
    public static func cpuScope(cores: Int) -> String {
        cores == 1 ? "Share of the one core" : "Share of all \(cores) cores"
    }

    /// Power's facts, the first beside its name and two beside its figure. A
    /// Mac with a battery has its charge among them: beside the thermal state
    /// where the two of them fit, and otherwise in place of the fans.
    public static func powerFacts(thermal: ThermalState?, hottest: String?, fans: String?, battery: BatterySample?,
                                  fits: (String) -> Bool) -> [String] {
        let state = thermal.map { "Thermal \($0.rawValue)" } ?? "", hottest = "Hottest \(hottest ?? "—")"
        guard let battery else { return [state, hottest, "Fans \(fans ?? "—")"] }
        let charge = battery.isPluggedIn && battery.percent >= 100 ? "Battery full"
            : "\(battery.isCharging ? "Charging" : battery.isPluggedIn ? "Plugged in" : "Battery") \(battery.percent)%"
        let both = "\(charge), \(state.lowercased())"
        guard let fans, thermal != nil, fits(both) else { return [state, hottest, charge] }
        return [both, hottest, "Fans \(fans)"]
    }

    /// "battery 82 percent, charging".
    public static func spokenBattery(_ battery: BatterySample) -> String {
        "battery \(battery.percent) percent, " + (battery.isCharging ? "charging" : battery.isPluggedIn ? "plugged in" : "on battery power")
    }

    /// An app's name after its share at the history's edge, where there's room
    /// for a word or two: whole, or its first words that fit, never cut inside
    /// one, and "top app" when none does.
    public static func endLabel(_ name: String, fits: (String) -> Bool) -> String {
        let words = name.split(separator: " ")
        for count in stride(from: words.count, to: 0, by: -1) {
            let part = words.prefix(count).joined(separator: " ")
            let label = count == words.count ? part : part.trimmingCharacters(in: .punctuationCharacters.union(.whitespaces))
            // A letter or two of a longer name ("A", "My") says nothing.
            if count < words.count, label.count < 3 { break }
            if fits(label) { return label }
        }
        return "top app"
    }

    /// The label over the memory meter: "Pressure normal", or how much is
    /// left once macOS says it's short.
    public static func memoryPressure(_ memory: MemorySample) -> String {
        let left = Format.compactBytes(Double(memory.physical > memory.used ? memory.physical - memory.used : 0))
        return switch memory.pressure {
        case .normal: "Pressure normal"
        case .warning: "Pressure high, \(left) left"
        case .critical: "Pressure critical, \(left) left"
        }
    }

    /// "CPU, 28 percent, Xcode using the most at 14 percent."
    public static func spokenCPU(usage: Double?, leader: VerdictSentence.User?, scale: CPUScale) -> String {
        guard let usage, usage.isFinite else { return "CPU, not read yet" }
        let whole = "CPU, \(spokenPercent(usage * 100))"
        guard let leader else { return whole + ", every app idle" }
        return "\(whole), \(leader.name) using the most at \(spokenPercent(scale.value(leader.value)))"
            + (scale.relativeToSystem ? "" : " of a core")
    }

    /// The history, which has no figures of its own to step through: its
    /// span, its usual load and its peak.
    public static func spokenHistory(shares: [Double], recorded: Int, interval: TimeInterval) -> String {
        let recent = shares.suffix(max(recorded, 0)).filter(\.isFinite)
        guard let peak = recent.max() else { return "Nothing recorded yet" }
        let average = recent.reduce(0, +) / Double(recent.count)
        return "Last \(Format.timeSpan(Double(recent.count) * interval)), average \(spokenPercent(average * 100)), "
            + "peak \(spokenPercent(peak * 100))"
    }

    /// A name cut in the middle to `limit` characters, keeping both ends:
    /// "Example Profe…Rendering)". A sentence goes on after it.
    public static func shortened(_ name: String, to limit: Int) -> String {
        guard name.count > limit, limit >= 3 else { return name }
        let kept = limit - 1, end = kept / 3
        func trimmed(_ part: Substring) -> String { part.trimmingCharacters(in: .whitespaces) }
        return trimmed(name.prefix(kept - end)) + "…" + trimmed(name.suffix(end))
    }

    /// How long the names in the verdict's two sentences may be.
    public struct SentenceNames: Sendable, Equatable {
        /// The app using the most, in the headline.
        public let headline: Int
        /// Each of the two after it.
        public let detail: Int

        public init(headline: Int, detail: Int) {
            self.headline = headline
            self.detail = detail
        }
    }

    /// Names that leave their sentences' figures whole in `width` points, the
    /// headline on `lines` lines of 17-point semibold and the detail on one of
    /// 13. Counted by the letters' usual width, which is close and costs no measuring.
    public static func sentenceNames(width: Double, lines: Int) -> SentenceNames {
        // " is using the most: 100% of the GPU's time.", and what a wrapped word leaves of the first line.
        let headline = Int(width / 9.2) * lines - 43 - (lines - 1) * 8
        // "Then  100%,  100%."
        let detail = (Int(width / 7.1) - 18) / 2
        return SentenceNames(headline: min(max(headline, 12), 44), detail: min(max(detail, 8), 22))
    }

    /// The Mac's facts at the sidebar's foot, a line each: "MacBook Pro",
    /// "Apple M5 Pro, 18 cores", "48 GB memory", "macOS 27.3".
    public static func macFacts(_ machine: RecordingMachine, cores: Int) -> [String] {
        // "MacBook Pro (16-inch, M5 Pro)": the size and chip have no room, and the next line has the chip.
        let name = machine.modelName?.prefix { $0 != "(" }.trimmingCharacters(in: .whitespaces) ?? ""
        return [
            name.isEmpty ? "This Mac" : name,
            "\(machine.chip), \(cores) \(cores == 1 ? "core" : "cores")",
            "\(Format.compactBytes(Double(machine.memory), trimsWhole: true)) memory",
            "macOS \(machine.macOSVersion)",
        ]
    }

    /// "Up 1d 19h", "Up 2h 05m", "Up 7 min": nothing under a minute, so it
    /// changes at most once in one.
    public static func uptime(_ seconds: TimeInterval) -> String {
        guard seconds.isFinite, seconds >= 0 else { return "Up —" }
        return seconds < 3600 ? "Up \(Int(seconds / 60)) min" : "Up \(Format.duration(seconds))"
    }

    private static func spokenPercent(_ percent: Double) -> String {
        Format.fixed(percent, 0) + " percent"
    }
}
