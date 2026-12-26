import Testing
@testable import OTMKit

struct CoreMeterTests {
    @Test func segmentsLightAsApproved() {
        #expect([0.71, 0.64, 0.58, 0.41, 0.33, 0.22, 0.04].map { CoreMeter.lit($0, segments: 14) } == [10, 9, 8, 6, 5, 3, 1])
        #expect(CoreMeter.lit(0, segments: 14) == 1, "idle, but read")
        #expect(CoreMeter.lit(nil, segments: 14) == 0 && CoreMeter.lit(.nan, segments: 14) == 0)
        #expect(CoreMeter.lit(1.4, segments: 14) == 14)
    }

    @Test func thePeakShowsOnlyAboveTheLoad() {
        #expect(CoreMeter.peakSegment(0.98, lit: 10, segments: 14) == 13)
        #expect(CoreMeter.peakSegment(0.72, lit: 5, segments: 14) == 9)
        #expect(CoreMeter.peakSegment(0.71, lit: 10, segments: 14) == nil)
        #expect(CoreMeter.peakSegment(0, lit: 1, segments: 14) == nil)
    }

    @Test func aTallerMeterHasMoreSegments() {
        #expect(CoreMeter.segments(height: 96) == CoreMeter.standardSegments)
        #expect(CoreMeter.segments(height: 124) == 18)
        #expect(CoreMeter.segments(height: 0) == 8 && CoreMeter.segments(height: 1_000) == 24)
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

struct MemoryCellsTests {
    private static let gigabyte = 1_073_741_824.0

    private func cells(_ physical: Double = 48, app: Double = 16.7, wired: Double = 5.9, compressed: Double = 4.3,
                       width: Double = 495) -> MemoryCells {
        MemoryCells(physical: physical * Self.gigabyte, app: app * Self.gigabyte, wired: wired * Self.gigabyte,
                    compressed: compressed * Self.gigabyte, width: width)
    }

    @Test func aCellIsAGigabyteAsApproved() {
        let easy = cells()
        #expect(easy.shares == [17, 6, 4, 21])
        #expect(easy.count == 48 && easy.gigabytesPerCell == 1 && easy.unitCaption == nil)
        #expect(abs(easy.position(of: 1) - 10.35) <= 0.5 && abs(easy.cellWidth - 7.9) <= 0.5)
        #expect(abs(easy.position(of: 47) + easy.cellWidth - 495) <= 1)
        let tight = cells(app: 31.2, wired: 6.1, compressed: 6.8)
        #expect(tight.shares == [31, 6, 7, 4])
        #expect((tight.kind(of: 0), tight.kind(of: 31), tight.kind(of: 37), tight.kind(of: 44)) == (.app, .wired, .compressed, .remaining))
    }

    @Test func fewWideCellsStandClose() {
        let small = cells(8, app: 3, wired: 1.5, compressed: 1)
        #expect(small.count == 8)
        #expect(abs(small.position(of: 1) - small.cellWidth - 4) <= 0.75)
        #expect(abs(small.position(of: 7) + small.cellWidth - 495) <= 1)
    }

    @Test func partsAlwaysAddUp() {
        for seed in 1...400 {
            let parts = [Double(seed * 7919 % 101), Double(seed * 104_729 % 37), Double(seed * 31 % 11), Double(seed % 13)]
            for count in [4, 12, 48, 100] {
                let shares = CellShares.allocate(parts, cells: count)
                #expect(shares.reduce(0, +) == (parts.reduce(0, +) > 0 ? count : 0))
                #expect(zip(parts, shares).allSatisfy { $0 > 0 ? $1 >= 1 : $1 == 0 })
            }
        }
    }

    @Test func aSliverGetsACellFromTheLargest() {
        #expect(CellShares.allocate([99.9, 0.05, 0.05], cells: 10) == [8, 1, 1])
        #expect(CellShares.allocate([1, 0, 0], cells: 3) == [3, 0, 0])
        #expect(CellShares.allocate([1, 1, 1], cells: 2) == [1, 1, 0], "too few cells for everyone")
        #expect(CellShares.allocate([.nan, -5, 1], cells: 4) == [0, 0, 4])
        #expect(CellShares.allocate([0, 0], cells: 4) == [0, 0] && CellShares.allocate([1], cells: 0) == [0])
    }

    @Test(arguments: [(8.0, 1), (16, 1), (48, 1), (64, 1), (96, 2), (128, 2), (192, 4), (512, 8)])
    func largeMemoryTakesMoreToACell(gigabytes: Double, each: Int) {
        let cells = cells(gigabytes, app: gigabytes / 3, wired: gigabytes / 8, compressed: gigabytes / 16)
        #expect(cells.gigabytesPerCell == each)
        #expect(cells.count == Int(gigabytes) / each)
        #expect(cells.unitCaption == (each == 1 ? nil : "Each cell is \(each) GB"))
        #expect(cells.ticks == [0, 1, 2, 3, 4].map { Int(gigabytes) / 4 * $0 })
    }

    @Test func ticksStandWhereTheirCellsStart() {
        let easy = cells()
        #expect(easy.ticks == [0, 12, 24, 36, 48])
        #expect(easy.ticks.map(easy.label(ofTick:)) == ["0", "12", "24", "36", "48 GB"])
        #expect(easy.position(ofTick: 0) == 0)
        #expect(abs(easy.position(ofTick: 12) - 123) <= 0.75)
        #expect(easy.position(ofTick: 48) == easy.position(of: 47) + easy.cellWidth)
        #expect(cells(18).ticks == [0, 6, 12, 18])
        #expect(cells(10).ticks == [0, 5, 10])
        #expect(cells(7).ticks == [0, 7])
    }

    /// A page sized before it's laid out, and a Mac that reports nothing.
    @Test func oddFiguresAreSafe() {
        #expect(cells(width: 0).count >= 1)
        let none = MemoryCells(physical: 0, app: 0, wired: 0, compressed: 0, width: 400)
        #expect(none.count == 0 && none.kind(of: 0) == .remaining)
        #expect(cells(8, app: 7, wired: 1, compressed: 1).shares.reduce(0, +) == 8, "more than the whole, for a tick")
    }
}

struct StorageGaugeTests {
    private func gauge(_ used: UInt64, of total: UInt64 = 1_000, width: Double = 495) -> StorageGauge {
        StorageGauge(used: used, total: total, width: width)
    }

    @Test func aCellIsAHundredth() {
        #expect(gauge(588).used == 59 && gauge(588).cells == 100)
        #expect(gauge(588, width: 330).cells == 50 && gauge(588, width: 330).used == 29)
    }

    @Test func aLittleUsedOrFreeStillShows() {
        #expect(gauge(1).used == 1 && gauge(0).used == 0)
        #expect(gauge(999).used == 99 && gauge(1_000).used == 100)
        #expect(gauge(5, of: 0).used == 0 && !gauge(5, of: 0).isLow)
        #expect(gauge(2_000).used == 100)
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
        #expect(StorageGauge(volume, width: 495).used == 57)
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
