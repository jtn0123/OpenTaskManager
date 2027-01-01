import Testing
@testable import OTMKit

struct CoreMeterTests {
    @Test func aBarStandsAsHighAsItsLoad() {
        #expect(CoreMeter.height(0.5, of: 96) == 48 && CoreMeter.height(1, of: 96) == 96)
        #expect(CoreMeter.height(0, of: 96) == CoreMeter.least, "idle, but read")
        #expect(CoreMeter.height(-0.2, of: 96) == CoreMeter.least && CoreMeter.height(1.4, of: 96) == 96)
        #expect(CoreMeter.height(nil, of: 96) == nil && CoreMeter.height(.nan, of: 96) == nil)
    }

    @Test func thePeakShowsOnlyAboveTheLoad() throws {
        #expect(try #require(CoreMeter.peakHeight(0.75, over: 48, of: 96)) == 72)
        #expect(CoreMeter.peakHeight(1.2, over: 48, of: 96) == 96)
        #expect(CoreMeter.peakHeight(0.5, over: 48, of: 96) == nil && CoreMeter.peakHeight(0.52, over: 48, of: 96) == nil)
        #expect(CoreMeter.peakHeight(0, over: 2, of: 96) == nil && CoreMeter.peakHeight(.nan, over: 2, of: 96) == nil)
    }

    private func groups(_ tiers: [(level: Int, name: String)], _ tierForCPU: [Int], count: Int) -> [CoreMeterGroup] {
        CoreMeterGroup.groups(tiers: tiers, tierForCPU: tierForCPU, count: count)
    }

    /// The kernel numbers the slower cores first on some chips; the types
    /// still go fastest first and each keeps its cores' order.
    @Test func coresGroupByTypeInIndexOrder() {
        let mixed = groups([(0, "Super"), (1, "Performance")], [1, 1, 1, 0, 0, 1], count: 6)
        #expect(mixed.map(\.label) == ["2 super", "4 performance"])
        #expect(mixed.map(\.cpus) == [[3, 4], [0, 1, 2, 5]])
    }

    @Test func oneTypeOrNoneIsOneBracket() {
        #expect(groups([], [], count: 8) == [CoreMeterGroup(label: "8 cores", cpus: Array(0..<8))])
        #expect(groups([(0, "Performance")], [0, 0], count: 2).map(\.label) == ["2 cores"])
        #expect(groups([(0, "Super"), (1, "Efficiency")], [0, 0, 0], count: 3).map(\.label) == ["3 cores"])
        #expect(groups([], [], count: 1).map(\.label) == ["1 core"])
        #expect(groups([], [], count: 0).isEmpty)
    }

    @Test func aCoreOfNoKnownTypeIsStillShown() {
        let found = groups([(0, "Super"), (1, "Efficiency")], [0, 1], count: 4)
        #expect(found.flatMap(\.cpus).sorted() == [0, 1, 2, 3])
    }
}

struct CoreMeterLayoutTests {
    private static let number = 22.5

    @Test func eighteenCoresStandAsApproved() throws {
        let layout = CoreMeterLayout(counts: [6, 12], width: 495, numberWidth: Self.number)
        #expect(abs(layout.meterWidth - 18) <= 0.5)
        let first = try #require(layout.positions.first), second = try #require(layout.positions.last)
        #expect(first.first == 32)
        #expect(second[0] == 32 + 6 * 25 + 14)
        #expect(second[1] - second[0] == 25)
        #expect(layout.showsNumbers)
    }

    @Test(arguments: [[1], [8], [4, 4], [2, 6], [6, 12], [12, 4], [8, 24], [32], [2, 4, 4]], [264.0, 390, 495, 530, 690])
    func metersNeverOverlapOrRunOver(counts: [Int], width: Double) {
        for scale in [1.0, 2.0] {
            let layout = CoreMeterLayout(counts: counts, width: width, numberWidth: Self.number, scale: scale)
            #expect(layout.positions.map(\.count) == counts)
            let edges = layout.positions.flatMap { $0 }
            for (left, right) in zip(edges, edges.dropFirst()) { #expect(left + layout.meterWidth < right) }
            #expect((edges.last ?? 0) + layout.meterWidth <= width)
            #expect(layout.meterWidth >= 1)
            #expect(edges.allSatisfy { ($0 * scale).rounded() == $0 * scale })
            if layout.showsNumbers {
                #expect(zip(edges, edges.dropFirst()).allSatisfy { $1 - $0 >= Self.number + 2 })
            }
        }
    }

    @Test func numbersGoBeforeTheyCollide() {
        #expect(!CoreMeterLayout(counts: [8, 24], width: 495, numberWidth: Self.number).showsNumbers)
        #expect(!CoreMeterLayout(counts: [6, 12], width: 400, numberWidth: Self.number).showsNumbers)
        #expect(CoreMeterLayout(counts: [4, 4], width: 264, numberWidth: Self.number).showsNumbers)
    }

    @Test func fewCoresDoNotTurnIntoSlabs() {
        #expect(CoreMeterLayout(counts: [4], width: 690, numberWidth: Self.number).meterWidth <= 56)
        #expect(CoreMeterLayout(counts: [], width: 690, numberWidth: Self.number).positions.isEmpty)
    }

    @Test func labelsStandUnderTheirBracketsUnlessTheyMeet() {
        let wide = CoreMeterLayout(counts: [6, 12], width: 495, numberWidth: Self.number)
        let centres = wide.labelCentres(widths: [48, 90], width: 495)
        for (group, centre) in centres.enumerated() {
            let bracket = wide.bracket(group)
            #expect(abs(centre - (bracket.start + bracket.end) / 2) < 1e-9)
        }
        #expect(wide.bracket(9) == (0, 0))
        // Two super cores among 32: a bracket narrower than its label.
        let narrow = CoreMeterLayout(counts: [2, 28, 2], width: 390, numberWidth: Self.number)
        let widths = [60.0, 100, 80]
        let placed = narrow.labelCentres(widths: widths, width: 390)
        for index in 1..<3 {
            #expect(placed[index] - widths[index] / 2 >= placed[index - 1] + widths[index - 1] / 2 + 8 - 1e-9)
        }
        #expect(placed[2] + 40 <= 390 + 1e-9)
    }
}

struct MemoryBarTests {
    private static let gigabyte = 1_073_741_824.0

    private func bar(_ physical: Double = 48, app: Double = 16.7, wired: Double = 5.9, compressed: Double = 4.3,
                     width: Double = 495, scale: Double = 2) -> MemoryBar {
        MemoryBar(physical: physical * Self.gigabyte, app: app * Self.gigabyte, wired: wired * Self.gigabyte,
                  compressed: compressed * Self.gigabyte, width: width, scale: scale)
    }

    @Test func eachKindIsAsLongAsItsShare() throws {
        let easy = bar()
        let app = try #require(easy[.app]), wired = try #require(easy[.wired]), rest = try #require(easy[.remaining])
        #expect(app.start == 0 && abs(app.width + MemoryBar.gap - 495 * 16.7 / 48) <= 0.5)
        #expect(abs(wired.width + MemoryBar.gap - 495 * 5.9 / 48) <= 0.5)
        #expect(rest.start + rest.width == 495, "the bar is as long as the memory")
    }

    /// Whatever the figures, the kinds follow on with one gap between them, on whole pixels, inside the bar.
    @Test(arguments: [1.0, 2.0], [264.0, 495, 690])
    func stretchesFollowOn(scale: Double, width: Double) {
        for seed in 1...200 {
            let bar = bar(app: Double(seed * 7919 % 301) / 10, wired: Double(seed * 104_729 % 97) / 10,
                          compressed: Double(seed * 31 % 83) / 10, width: width, scale: scale)
            let shown = bar.stretches.compactMap { $0 }
            #expect(shown.first?.start == 0)
            #expect(shown.last.map { $0.start + $0.width } == width)
            for (left, right) in zip(shown, shown.dropFirst()) {
                #expect(abs(right.start - left.start - left.width - MemoryBar.gap) < 1e-9)
            }
            #expect(shown.allSatisfy { ($0.start * scale).rounded() == $0.start * scale && $0.width >= MemoryBar.least - 1 / scale })
        }
    }

    @Test func aSliverShowsAndNothingDoesNot() throws {
        let sliver = bar(app: 20, wired: 0.01, compressed: 0)
        #expect(try #require(sliver[.wired]).width >= MemoryBar.least - 0.5)
        #expect(sliver[.compressed] == nil)
        #expect(bar(app: 48, wired: 0, compressed: 0)[.remaining] == nil)
    }

    @Test func ticksStandAtTheirGigabytes() {
        let easy = bar()
        #expect(easy.ticks == [0, 12, 24, 36, 48])
        #expect(easy.ticks.map(easy.label(ofTick:)) == ["0", "12", "24", "36", "48 GB"])
        #expect(easy.position(ofTick: 0) == 0 && easy.position(ofTick: 12) == 495 / 4 && easy.position(ofTick: 48) == 495)
        #expect(bar(18).ticks == [0, 6, 12, 18] && bar(10).ticks == [0, 5, 10] && bar(7).ticks == [0, 7])
        #expect(bar(512).ticks == [0, 128, 256, 384, 512])
    }

    /// A page sized before it's laid out, and a Mac that reports nothing.
    @Test func oddFiguresAreSafe() throws {
        #expect(bar(width: 0).stretches.compactMap { $0 }.allSatisfy { $0.width > 0 && $0.width.isFinite })
        #expect(MemoryBar(physical: 0, app: 0, wired: 0, compressed: 0, width: 400).stretches.allSatisfy { $0 == nil })
        let over = try #require(bar(8, app: 7, wired: 1, compressed: 1)[.compressed])
        #expect(over.start + over.width == 495, "more than the whole, for a tick")
        #expect(bar(app: .nan, wired: -3)[.app] == nil && bar(app: .nan, wired: -3)[.wired] == nil)
    }
}

struct StorageGaugeTests {
    private func gauge(_ used: UInt64, of total: UInt64 = 1_000) -> StorageGauge {
        StorageGauge(used: used, total: total)
    }

    @Test func theBarIsLitAsFarAsItsFull() {
        #expect(gauge(588).share == 0.588)
        #expect(abs(gauge(588).lit(of: 500) - 294) < 1e-9)
    }

    @Test func aLittleUsedOrFreeStillShows() {
        #expect(gauge(1).lit(of: 495) == StorageGauge.least && gauge(0).lit(of: 495) == 0)
        #expect(gauge(999).lit(of: 495) == 495 - StorageGauge.least && gauge(1_000).lit(of: 495) == 495)
        #expect(gauge(5, of: 0).lit(of: 495) == 0 && !gauge(5, of: 0).isLow)
        #expect(gauge(2_000).lit(of: 495) == 495)
        #expect(gauge(500).lit(of: 0) == 0 && gauge(500).lit(of: 4) == 2)
    }

    @Test func orangeWaitsUntilSpaceIsLow() {
        #expect(!gauge(900).isLow && gauge(901).isLow)
    }

    @Test func theWordsAreInParts() {
        let gigabyte: UInt64 = 1_073_741_824
        let volume = VolumeInfo(name: "Macintosh HD", mountPoint: "/", fileSystem: "apfs", totalBytes: 1_024 * gigabyte,
                                availableBytes: 436 * gigabyte, freeBytes: nil, isInternal: true, isRemovable: false, isRoot: true,
                                physicalDisk: "disk0")
        let words = StorageGauge.Words(volume)
        #expect(words.text == "588 GB used, 436 GB free of 1 TB")
        #expect(words.free == "436 GB free")
        #expect(abs(StorageGauge(volume).share - 588.0 / 1_024) < 1e-9)
    }
}

struct TraceScaleTests {
    @Test func topsAreRoundAndPrinted() {
        #expect(TraceScale.share.top(peak: 0.39) == 0.5)
        #expect(TraceScale.share.caption(top: 0.5) == "Top 50%")
        #expect(TraceScale.watts.caption(top: TraceScale.watts.top(peak: 31.4)) == "Top 40 W")
        #expect(TraceScale.watts.caption(top: TraceScale.watts.top(peak: 0.3)) == "Top 5 W")
        #expect(TraceScale.watts.caption(top: 2.5) == "Top 2.5 W")
        #expect(TraceScale.bytes.caption(top: TraceScale.bytes.top(peak: 33 * 1_048_576)) == "Top 40 MB/s")
        #expect(TraceScale.bytes.caption(top: TraceScale.bytes.top(peak: 0)) == "Top 1 MB/s")
        #expect(TraceScale.bytes.caption(top: 2.5 * 1_048_576) == "Top 2.5 MB/s")
    }

    @Test(arguments: [TraceScale.share, .watts, .bytes])
    func aTraceNeverPassesItsTop(scale: TraceScale) {
        for peak in [0, 0.05, 0.3, 0.84, 1] {
            let peak = scale == .share ? peak : peak * 3e9
            #expect(scale.top(peak: peak) >= peak)
        }
        #expect(scale.top(peak: .nan) >= scale.least && scale.top(peak: -1) >= scale.least)
    }

    @Test func bothSeriesFitOneScale() {
        let megabyte = 1_048_576.0
        for first in [0, 0.2, 3, 25, 700] {
            for second in [0, 0.1, 8, 25, 900] {
                let scale = PairedTraceScale(.bytes, firstPeak: first * megabyte, secondPeak: second * megabyte)
                #expect(first * megabyte <= scale.top + 1e-6 && second * megabyte <= scale.bottom + 1e-6)
                #expect((0.3...0.7).contains(scale.base))
            }
        }
    }

    @Test func zeroMovesForWhicheverNeedsTheRoom() {
        let megabyte = 1_048_576.0
        let reads = PairedTraceScale(.bytes, firstPeak: 33 * megabyte, secondPeak: 8 * megabyte)
        #expect(reads.base == 0.68 && reads.top == 40 * megabyte)
        let writes = PairedTraceScale(.bytes, firstPeak: 1 * megabyte, secondPeak: 80 * megabyte)
        #expect(writes.base == 0.32)
        #expect(PairedTraceScale(.bytes, firstPeak: 0, secondPeak: 0).base == 0.68)
        #expect(PairedTraceScale(.bytes, firstPeak: .nan, secondPeak: .nan).top == megabyte)
    }
}
