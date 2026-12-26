import Testing
@testable import OTMKit

struct InstrumentPageLayoutTests {
    @Test func theApprovedWidthGivesTheApprovedGeometry() {
        let layout = InstrumentPageLayout(width: 1_052)
        #expect(!layout.isNarrow)
        #expect(layout.pitch == 5.5 && layout.figurePitch == 5.5 && layout.bannerPitch == 6)
        #expect(layout.historyStart == 302 && layout.historyEnd == 962 && layout.labelStart == 970)
        #expect((0..<4).map { layout.column($0, of: 4).start } == [16, 280, 544, 808])
        #expect((0..<4).allSatisfy { layout.column($0, of: 4).width == 231 })
        #expect(layout.column(0, of: 2) == (16, 495) && layout.column(1, of: 2) == (544, 495))
        #expect(layout.divider(before: 1, of: 2) == 527 && layout.divider(before: 1, of: 4) == 263)
        #expect(!layout.isNarrow && layout.resourceColumns == 4)
    }

    /// Every width a window can have, on both kinds of display.
    @Test(arguments: [1.0, 2.0])
    func everythingFitsAtEveryWidth(scale: Double) {
        for width in stride(from: 540.0, through: 2_600, by: 0.5) {
            let layout = InstrumentPageLayout(width: width, scale: scale)
            #expect((layout.pitch * scale).rounded() == layout.pitch * scale, "dots sit on whole pixels")
            #expect(layout.pitch <= 7.5 && layout.pitch >= 3)
            #expect(layout.labelWidth >= 64)
            #expect(layout.labelStart + layout.labelWidth <= width - 13 + 1e-9)
            let columns = layout.resourceColumns
            let last = layout.column(columns - 1, of: columns)
            #expect(last.start + last.width <= width - 13 + 1 / scale)
            #expect((layout.bannerPitch * scale).rounded() == layout.bannerPitch * scale)
            let room = layout.isNarrow ? layout.contentWidth : layout.column(0, of: 2).width
            #expect(Double(InstrumentVerdict.mostColumns) * layout.bannerPitch <= room + 1 / scale)
        }
    }

    @Test func theWidestWindowStopsGrowingItsDots() {
        #expect(InstrumentPageLayout(width: 2_000).pitch == 7.5)
        #expect(InstrumentPageLayout(width: 2_000, scale: 1).pitch == 7)
    }

    @Test func aNarrowPageStacksAndKeepsEveryColumn() {
        #expect(!InstrumentPageLayout(width: 900).isNarrow && InstrumentPageLayout(width: 899.5).isNarrow)
        let narrow = InstrumentPageLayout(width: 636)
        #expect(narrow.pitch == 4 && narrow.figurePitch == 4)
        #expect(narrow.historyStart == 16 && narrow.historyEnd == 496)
        #expect(narrow.isNarrow && narrow.resourceColumns == 2 && narrow.bannerPitch == 6)
        // The smallest window with the widest sidebar: finer dots, not fewer.
        #expect(InstrumentPageLayout(width: 556).pitch == 3.5)
        #expect(InstrumentPageLayout(width: 880).figurePitch == 4)
    }

    @Test func spareHeightGoesToMoreRowsThenToGlass() {
        let layout = InstrumentPageLayout(width: 1_052)
        #expect(layout.latticeRows(spare: 0) == 36 && layout.latticeRows(spare: -50) == 36 && layout.latticeRows(spare: .nan) == 36)
        #expect(layout.latticeRows(spare: 5.4) == 36 && layout.latticeRows(spare: 11) == 38)
        #expect(layout.latticeRows(spare: 5_000) == 52)
    }

    /// Rows go only where that saves scrolling, and never past where the history stops reading as one.
    @Test func aPageALittleTooTallGivesUpRows() {
        let layout = InstrumentPageLayout(width: 1_052)
        #expect(layout.latticeRows(spare: -1) == 35)
        #expect(layout.latticeRows(spare: -28) == 30)
        #expect(layout.latticeRows(spare: -44) == InstrumentPageLayout.leastRows)
        #expect(layout.latticeRows(spare: -44.5) == 36 && layout.latticeRows(spare: -5_000) == 36)
        #expect(Double(InstrumentPageLayout.leastRows - HeroGlyphs.rows) * layout.pitch + 16 >= 12 + 48,
                "the figure still clears the two lines over it")
    }

    /// A view measured before it has a size.
    @Test func noWidthIsSafe() {
        let layout = InstrumentPageLayout(width: 0)
        #expect(layout.pitch > 0 && layout.bannerPitch > 0 && layout.contentWidth == 0 && layout.labelWidth == 0)
        #expect(layout.column(3, of: 4).width == 0)
    }
}

struct InstrumentWordsTests {
    private let cpu = CPUSample(usage: 0.28, user: 0.21, system: 0.07, coreUsage: [], loadAverage: [2.41, 2, 1.8])

    @Test func theCPUsParts() {
        #expect(InstrumentWords.cpuParts(cpu) == "User 21%, system 7%, load 2.41")
        let bare = CPUSample(usage: 0, user: 0.21, system: 0.07, coreUsage: [], loadAverage: [])
        #expect(InstrumentWords.cpuParts(bare) == "User 21%, system 7%")
        #expect(InstrumentWords.cpuScope(cores: 18) == "Share of all 18 cores")
        #expect(InstrumentWords.cpuScope(cores: 1) == "Share of the one core")
    }

    private func memory(_ pressure: MemoryPressure, used: Double = 44.1) -> MemorySample {
        let gigabyte = 1_073_741_824.0
        return MemorySample(physical: UInt64(48 * gigabyte), used: UInt64(used * gigabyte), app: 0, wired: 0, compressed: 0, cached: 0,
                            free: 0, swapUsed: 0, swapTotal: 0, pressure: pressure, availablePercent: nil, pageIns: 0, pageOuts: 0,
                            swapIns: 0, swapOuts: 0, pageInRate: 0, pageOutRate: 0, swapInRate: 0, swapOutRate: 0,
                            compressionRate: 0, decompressionRate: 0)
    }

    @Test func memoryPressureSaysWhatIsLeftOnlyWhenTight() {
        #expect(InstrumentWords.memoryPressure(memory(.normal)) == "Pressure normal")
        #expect(InstrumentWords.memoryPressure(memory(.warning)) == "Pressure high, 3.9 GB left")
        #expect(InstrumentWords.memoryPressure(memory(.critical)) == "Pressure critical, 3.9 GB left")
        #expect(InstrumentWords.memoryPressure(memory(.critical, used: 50)) == "Pressure critical, 0 B left")
    }

    private func battery(_ percent: Int, charging: Bool = false, pluggedIn: Bool = false) -> BatterySample {
        BatterySample(percent: percent, isCharging: charging, isPluggedIn: pluggedIn || charging, isFullyCharged: false, cycleCount: nil,
                      health: nil, temperatureCelsius: nil, minutesRemaining: nil, voltage: nil, amperage: nil)
    }

    @Test func powersFactsGiveTheBatteryAPlace() {
        func facts(_ battery: BatterySample?, thermal: ThermalState? = .nominal, fans: String? = "1,620 rpm", room: Int) -> [String] {
            InstrumentWords.powerFacts(thermal: thermal, hottest: "54.2 °C", fans: fans, battery: battery) { $0.count <= room }
        }
        #expect(facts(nil, room: 0) == ["Thermal nominal", "Hottest 54.2 °C", "Fans 1,620 rpm"])
        #expect(facts(nil, thermal: nil, fans: nil, room: 0) == ["", "Hottest 54.2 °C", "Fans —"])
        #expect(facts(battery(82), room: 40) == ["Battery 82%, thermal nominal", "Hottest 54.2 °C", "Fans 1,620 rpm"])
        #expect(facts(battery(82, charging: true), room: 10) == ["Thermal nominal", "Hottest 54.2 °C", "Charging 82%"])
        // A laptop without fans has the line free.
        #expect(facts(battery(80, pluggedIn: true), fans: nil, room: 40) == ["Thermal nominal", "Hottest 54.2 °C", "Plugged in 80%"])
        #expect(facts(battery(100, pluggedIn: true), room: 10)[2] == "Battery full")
        #expect(facts(battery(82), thermal: nil, room: 40) == ["", "Hottest 54.2 °C", "Battery 82%"])
        #expect(InstrumentWords.spokenBattery(battery(82)) == "battery 82 percent, on battery power")
        #expect(InstrumentWords.spokenBattery(battery(82, charging: true)) == "battery 82 percent, charging")
        #expect(InstrumentWords.spokenBattery(battery(100, pluggedIn: true)) == "battery 100 percent, plugged in")
    }

    /// A name at the history's edge is never cut inside a word.
    @Test(arguments: [("Xcode", "Xcode"), ("Safari Web Content", "Safari"), ("swift-frontend", "top app"), ("Example Professional", "Example"),
                      ("Studio (Beta)", "Studio"), ("My Longer Name", "top app"), ("Go", "Go"), ("", "top app")])
    func aNameThatDoesNotFitTakesAWholeShorterForm(name: String, label: String) {
        #expect(InstrumentWords.endLabel(name) { !$0.isEmpty && $0.count <= 7 } == label)
    }

    @Test func theCPUIsSpokenInOneBreath() {
        let scale = CPUScale(relativeToSystem: true, logicalCores: 18)
        let xcode = VerdictSentence.User(name: "Xcode", value: 252)
        #expect(InstrumentWords.spokenCPU(usage: 0.28, leader: xcode, scale: scale)
            == "CPU, 28 percent, Xcode using the most at 14 percent")
        #expect(InstrumentWords.spokenCPU(usage: 0.28, leader: xcode, scale: CPUScale(relativeToSystem: false, logicalCores: 18))
            == "CPU, 28 percent, Xcode using the most at 252 percent of a core")
        #expect(InstrumentWords.spokenCPU(usage: 0.01, leader: nil, scale: scale) == "CPU, 1 percent, every app idle")
        #expect(InstrumentWords.spokenCPU(usage: nil, leader: nil, scale: scale) == "CPU, not read yet")
    }

    @Test func theHistoryIsSpokenAsASummary() {
        let shares = [0, 0, 0.2, 0.6, 0.1]
        #expect(InstrumentWords.spokenHistory(shares: shares, recorded: 3, interval: 1) == "Last 3 s, average 30 percent, peak 60 percent")
        #expect(InstrumentWords.spokenHistory(shares: shares, recorded: 0, interval: 1) == "Nothing recorded yet")
    }
}
