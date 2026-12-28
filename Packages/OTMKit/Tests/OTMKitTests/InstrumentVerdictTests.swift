import Testing
@testable import OTMKit

struct InstrumentVerdictTests {
    private func report(cpu: Double = 0.2, core: Double? = nil, memory: MemoryPressure = .normal, thermal: ThermalState = .nominal,
                        gpu: Double? = nil, interval: Double = 1) -> SystemPressureReport {
        SystemPressureReport(.init(interval: interval, cpu: cpu, busiestCore: core, memory: memory, thermal: thermal, gpu: gpu))
    }

    @Test func eachFindingHasItsWords() {
        #expect(InstrumentVerdict(report()).words == "RUNNING EASY")
        #expect(InstrumentVerdict(report(memory: .warning)).words == "MEMORY TIGHT")
        #expect(InstrumentVerdict(report(memory: .critical)).words == "MEMORY TIGHT")
        #expect(InstrumentVerdict(report(thermal: .serious)).words == "RUNNING HOT")
        #expect(InstrumentVerdict(report(cpu: 0.9)).words == "CPU BUSY")
        #expect(InstrumentVerdict(report(core: 0.98)).words == "ONE CORE BUSY")
        let several = SystemPressureReport(.init(interval: 1, cpu: 0.4, busiestCore: 1, busyCores: 5))
        #expect(InstrumentVerdict(several).words == "CORES BUSY")
        #expect(InstrumentVerdict(report(gpu: 0.95)).words == "GPU BUSY")
        #expect(InstrumentVerdict(report(thermal: .fair)).words == "RUNNING EASY", "fair is not a finding")
    }

    @Test func theReportsFirstFindingLeads() {
        let everything = report(cpu: 0.95, memory: .warning, thermal: .critical, gpu: 0.95)
        #expect(InstrumentVerdict(everything).finding == everything.findings.first)
        #expect(InstrumentVerdict(everything).words == "RUNNING HOT")
        #expect(InstrumentVerdict(report(cpu: 0.95, memory: .warning, gpu: 0.95)).words == "MEMORY TIGHT")
        #expect(InstrumentVerdict(report(cpu: 0.95, gpu: 0.95)).words == "CPU BUSY")
    }

    @Test func onlyAFindingIsOrange() {
        #expect(InstrumentVerdict(report()).tone == .lit)
        #expect(InstrumentVerdict(report(memory: .warning)).tone == .attention)
        #expect(InstrumentVerdict(nil).tone == .quiet)
        #expect(InstrumentVerdict(report(), isPaused: true).tone == .quiet)
    }

    @Test func noRateYetIsMeasuring() {
        #expect(InstrumentVerdict(nil).words == "MEASURING")
        #expect(InstrumentVerdict(report(interval: 0)).words == "MEASURING")
        // macOS names its pressure states without a baseline.
        #expect(InstrumentVerdict(report(memory: .warning, interval: 0)).words == "MEMORY TIGHT")
    }

    @Test func pausedSaysSoWhateverWasLastRead() {
        let paused = InstrumentVerdict(report(memory: .critical), isPaused: true)
        #expect(paused.words == "PAUSED" && paused.finding == nil)
        #expect(InstrumentVerdict(nil, isPaused: true).words == "PAUSED")
    }

    /// Type says them as a sentence would, and "Cpu" is not a word.
    @Test func typeSetsTheWordsInSentenceCase() {
        #expect(InstrumentVerdict(report()).title == "Running easy")
        #expect(InstrumentVerdict(nil).title == "Measuring")
        #expect(InstrumentVerdict(report(cpu: 0.95)).title == "CPU busy")
    }

    @Test func everyVerdictCanBeSpelledInDots() {
        let words = SystemPressureReport.Resource.allCases.map { InstrumentVerdict.words(for: $0) }
            + ["CORES BUSY", "RUNNING EASY", "MEASURING", "PAUSED"]
        for word in words {
            for letter in word where letter != " " {
                #expect(ReadoutGlyphs.titleDots(for: letter)?.count == 7)
            }
            #expect(word.count * 6 - 1 <= InstrumentVerdict.mostColumns)
        }
        #expect(InstrumentVerdict(report()).columns == 71)
        #expect(InstrumentVerdict.mostColumns == 77)
    }
}

struct SteadyVerdictTests {
    private func verdict(cpu: Double = 0.2, memory: MemoryPressure = .normal, paused: Bool = false) -> InstrumentVerdict {
        InstrumentVerdict(SystemPressureReport(.init(interval: 1, cpu: cpu, memory: memory)), isPaused: paused)
    }

    @Test func aBusySecondChangesNothing() {
        var steady = SteadyVerdict()
        #expect(steady.shown == nil)
        #expect(steady.update(verdict(), at: 0).words == "RUNNING EASY")
        #expect(steady.update(verdict(cpu: 0.95), at: 1).words == "RUNNING EASY")
        #expect(steady.update(verdict(), at: 2).words == "RUNNING EASY")
        // The count starts again.
        #expect(steady.update(verdict(cpu: 0.95), at: 3).words == "RUNNING EASY")
        #expect(steady.update(verdict(cpu: 0.95), at: 5).words == "RUNNING EASY")
        #expect(steady.update(verdict(cpu: 0.95), at: 6).words == "CPU BUSY")
    }

    @Test func aFindingEndsOnlyOnceItLasts() {
        var steady = SteadyVerdict()
        steady.update(verdict(memory: .warning), at: 0)
        #expect(steady.update(verdict(), at: 1).words == "MEMORY TIGHT")
        #expect(steady.update(verdict(memory: .warning), at: 2).words == "MEMORY TIGHT")
        #expect(steady.update(verdict(), at: 3).words == "MEMORY TIGHT")
        #expect(steady.update(verdict(), at: 6).words == "RUNNING EASY")
    }

    @Test func whatMacOSNamesShowsAtOnceAsDoesAPause() {
        var steady = SteadyVerdict()
        steady.update(verdict(), at: 0)
        #expect(steady.update(verdict(memory: .warning), at: 1).words == "MEMORY TIGHT")
        #expect(steady.update(verdict(paused: true), at: 1.2).words == "PAUSED")
        #expect(steady.update(verdict(), at: 1.4).words == "RUNNING EASY", "nothing was shown to hold on to")
    }

    @Test func theFirstVerdictAfterMeasuringShowsAtOnce() {
        var steady = SteadyVerdict()
        steady.update(InstrumentVerdict(nil), at: 0)
        #expect(steady.update(verdict(cpu: 0.95), at: 1).words == "CPU BUSY")
    }

    /// A load hovering between two findings has needed attention all along.
    @Test func findingsThatTakeTurnsStillLast() {
        var steady = SteadyVerdict()
        func core(_ cores: Int = 1) -> InstrumentVerdict {
            InstrumentVerdict(SystemPressureReport(.init(interval: 1, cpu: 0.6, busiestCore: 1, busyCores: cores)))
        }
        steady.update(verdict(), at: 0)
        #expect(steady.update(verdict(cpu: 0.9), at: 1).words == "RUNNING EASY")
        #expect(steady.update(core(), at: 2).words == "RUNNING EASY")
        #expect(steady.update(verdict(cpu: 0.9), at: 3).words == "RUNNING EASY")
        #expect(steady.update(core(), at: 4).words == "ONE CORE BUSY")
        // Once one shows, taking turns doesn't make the words flicker.
        for time in stride(from: 5.0, to: 15, by: 2) {
            #expect(steady.update(core(3), at: time).words == "ONE CORE BUSY")
            #expect(steady.update(core(), at: time + 1).words == "ONE CORE BUSY")
        }
        // Two others in turn, and never the one shown, replace it.
        #expect(steady.update(core(3), at: 15).words == "ONE CORE BUSY")
        #expect(steady.update(verdict(cpu: 0.9), at: 16).words == "ONE CORE BUSY")
        #expect(steady.update(core(3), at: 18).words == "CORES BUSY")
    }

    /// One easy second in a long busy spell doesn't end it, nor start a change of words over.
    @Test func eachChangeIsTimedOnItsOwn() {
        var steady = SteadyVerdict()
        steady.update(verdict(cpu: 0.9), at: 0)
        #expect(steady.update(verdict(), at: 1).words == "CPU BUSY")
        let gpu = InstrumentVerdict(SystemPressureReport(.init(interval: 1, cpu: 0.1, gpu: 0.95)))
        #expect(steady.update(gpu, at: 2).words == "CPU BUSY")
        #expect(steady.update(verdict(), at: 3).words == "CPU BUSY", "easy for a second at a time")
        #expect(steady.update(gpu, at: 4).words == "GPU BUSY", "the CPU hasn't been busy for three")
    }

    /// The figures in a finding move while its words stay.
    @Test func theSameWordsTakeTheLatestFinding() {
        var steady = SteadyVerdict()
        steady.update(verdict(cpu: 0.9), at: 0)
        #expect(steady.update(verdict(cpu: 0.95), at: 1).finding?.fraction == 0.95)
    }
}

struct VerdictSentenceTests {
    private static let gigabyte = 1_073_741_824.0
    private static let share = CPUScale(relativeToSystem: true, logicalCores: 18)
    /// The mockup's three, as per-core percent of 18 cores.
    private static let leaders = [VerdictSentence.User(name: "Xcode", value: 14 * 18), .init(name: "Android Emulator", value: 6.1 * 18),
                                  .init(name: "swift-frontend", value: 3.4 * 18)]

    private func sentence(_ reading: SystemPressureReport.Reading, _ figures: VerdictSentence.Figures, paused: Bool = false) -> VerdictSentence {
        VerdictSentence(InstrumentVerdict(SystemPressureReport(reading), isPaused: paused), figures: figures)
    }

    @Test func namesTheMostThenTheRest() {
        let easy = sentence(.init(interval: 1, cpu: 0.28), .init(cpuScale: Self.share, cpu: Self.leaders))
        #expect(easy.headline == "Xcode is using the most: 14% of the CPU.")
        #expect(easy.detail == "Then Android Emulator 6.1%, swift-frontend 3.4%.")
        #expect(easy.subject == .cpu)
    }

    @Test func sharesFollowThePickedScale() {
        let perCore = CPUScale(relativeToSystem: false, logicalCores: 18)
        let easy = sentence(.init(interval: 1, cpu: 0.28), .init(cpuScale: perCore, cpu: Self.leaders))
        #expect(easy.headline == "Xcode is using the most: 252% of a core.")
        #expect(easy.detail == "Then Android Emulator 110%, swift-frontend 61%.")
    }

    @Test func anIdleMacSaysSo() {
        let idle = sentence(.init(interval: 1, cpu: 0.01), .init(cpuScale: Self.share))
        #expect(idle.headline == "Every app is idle." && idle.detail == nil && idle.subject == nil)
        // Before apps' use has been read, nobody named doesn't mean idle.
        let unread = sentence(.init(interval: 1, cpu: 0.28), .init(cpuScale: Self.share, hasRates: false))
        #expect(unread.headline == "Reading what each app is using." && unread.detail == nil && unread.subject == nil)
        let one = sentence(.init(interval: 1, cpu: 0.1), .init(cpuScale: Self.share, cpu: Array(Self.leaders.prefix(1))))
        #expect(one.detail == "Every other app is idle.")
    }

    @Test func tightMemoryIsAboutMemory() {
        var figures = VerdictSentence.Figures(cpuScale: Self.share, cpu: Self.leaders,
                                              memory: .init(name: "Android Emulator", value: 21.4 * Self.gigabyte),
                                              swapUsed: 6.2 * Self.gigabyte, swapChange: 1.1 * Self.gigabyte, swapSpan: 120)
        let reading = SystemPressureReport.Reading(interval: 1, cpu: 0.28, memory: .warning)
        let tight = sentence(reading, figures)
        #expect(tight.headline == "Android Emulator is using the most: 21.4 GB.")
        #expect(tight.detail == "Swap is at 6.2 GB, up 1.1 GB in the last 2 minutes.")
        #expect(tight.subject == .memory)
        figures.swapChange = -0.5 * Self.gigabyte
        figures.swapSpan = 60
        #expect(sentence(reading, figures).detail == "Swap is at 6.2 GB, down 512 MB in the last minute.")
        figures.swapChange = 1_000
        figures.swapSpan = 40
        #expect(sentence(reading, figures).detail == "Swap is at 6.2 GB, steady over the last 40 seconds.")
        figures.swapChange = nil
        #expect(sentence(reading, figures).detail == "Swap is at 6.2 GB.")
        figures.swapUsed = 0
        figures.memory = nil
        let bare = sentence(reading, figures)
        #expect(bare.headline == "macOS reports memory pressure." && bare.detail == "No swap is in use." && bare.subject == nil)
    }

    @Test func aBusyCoreIsSetAgainstTheWhole() {
        let reading = SystemPressureReport.Reading(interval: 1, cpu: 0.12, busiestCore: 0.98)
        let busy = sentence(reading, .init(cpuScale: Self.share, cpu: Self.leaders, cpuUsage: 0.12))
        #expect(busy.headline == "Xcode is using the most: 14% of the CPU.")
        #expect(busy.detail == "One core is at 98%, the whole CPU at 12%.")
        // Nobody to name, but the page mustn't call every app idle beside a busy core.
        let nobody = sentence(reading, .init(cpuScale: Self.share, cpuUsage: 0.12))
        #expect(nobody.headline == "One core is at 98%, the whole CPU at 12%." && nobody.detail == nil && nobody.subject == nil)
    }

    @Test func severalBusyCoresAreCounted() {
        let reading = SystemPressureReport.Reading(interval: 1, cpu: 0.31, busiestCore: 1, busyCores: 4)
        let busy = sentence(reading, .init(cpuScale: Self.share, cpu: Self.leaders, cpuUsage: 0.31))
        #expect(busy.detail == "4 cores are at 95% or more, the whole CPU at 31%.")
    }

    @Test func aBusyCPUNobodyAccountsForGivesItsLoad() {
        let busy = sentence(.init(interval: 1, cpu: 0.93), .init(cpuScale: Self.share, cpuUsage: 0.93))
        #expect(busy.headline == "The CPU is at 93%." && busy.subject == nil)
    }

    @Test func aBusyGPUNamesWhoHasItsTime() {
        let reading = SystemPressureReport.Reading(interval: 1, cpu: 0.1, gpu: 0.97)
        let busy = sentence(reading, .init(cpuScale: Self.share, gpu: .init(name: "Blender", value: 0.62), gpuUsage: 0.97))
        #expect(busy.headline == "Blender is using the most: 62% of the GPU's time.")
        #expect(busy.detail == "The GPU is at 97%." && busy.subject == .gpu)
        let unread = sentence(reading, .init(cpuScale: Self.share))
        #expect(unread.headline == "The GPU is at 97%." && unread.detail == nil && unread.subject == nil)
    }

    @Test func heatGivesTheStateAndTheHottestReading() {
        let reading = SystemPressureReport.Reading(interval: 1, cpu: 0.5, thermal: .serious)
        let hot = sentence(reading, .init(cpuScale: Self.share, cpu: Self.leaders, hottestCelsius: 98.4))
        #expect(hot.headline == "Xcode is using the most: 14% of the CPU.")
        #expect(hot.detail == "Thermal pressure is serious, the hottest reading 98 °C.")
        let bare = sentence(reading, .init(cpuScale: Self.share))
        #expect(bare.headline == "Thermal pressure is serious." && bare.detail == nil)
    }

    @Test func pausedAndMeasuringClaimNothingAboutNow() {
        let paused = sentence(.init(interval: 1, cpu: 0.28), .init(cpuScale: Self.share, cpu: Self.leaders), paused: true)
        #expect(paused.headline == "Readings are paused.")
        #expect(paused.detail == "At the last one Xcode used the most: 14% of the CPU.")
        #expect(sentence(.init(interval: 1, cpu: 0), .init(cpuScale: Self.share), paused: true).detail == nil)
        let measuring = VerdictSentence(InstrumentVerdict(nil), figures: .init(cpuScale: Self.share, cpu: Self.leaders))
        #expect(measuring.headline == "Taking a fresh reading." && measuring.detail == nil && measuring.subject == nil)
    }

    @Test(arguments: [(14.2, "14%"), (9.96, "10%"), (9.94, "9.9%"), (6.1, "6.1%"), (0, "0.0%"), (100, "100%")])
    func sharesKeepADecimalOnlyWhenSmall(percent: Double, text: String) {
        #expect(VerdictSentence.share(percent) == text)
    }
}
