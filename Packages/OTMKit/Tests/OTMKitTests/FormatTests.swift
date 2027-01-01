@testable import OTMKit
import Testing

struct FormatTests {
    @Test func hexadecimalKeepsDeviceAndColorWidths() {
        #expect(Format.hexadecimal(0, width: 4) == "0000")
        #expect(Format.hexadecimal(0x0781, width: 4) == "0781")
        #expect(Format.hexadecimal(0x55FD, width: 4) == "55fd")
        #expect(Format.hexadecimal(0xAB, width: 2, uppercase: true) == "AB")
        #expect(Format.hexadecimal(0x12345, width: 4) == "12345")
        #expect(Format.hexadecimal(-1, width: 4) == "ffffffff")
        #expect(Format.hexadecimal(0x1_0000_0001, width: 4) == "0001")
    }

    @Test(arguments: [
        (UInt64(0), "0 B"),
        (UInt64(1023), "1023 B"),
        (UInt64(1024), "1.00 KB"),
        (UInt64(1536), "1.50 KB"),
        (UInt64(10 * 1024 * 1024), "10.0 MB"),
        (UInt64(512) * 1024 * 1024 * 1024, "512 GB"),
    ])
    func bytes(value: UInt64, expected: String) {
        #expect(Format.bytes(value) == expected)
    }

    @Test func bitsPerSecondUsesDecimalUnits() {
        #expect(Format.bitsPerSecond(0) == "0 bps")
        #expect(Format.bitsPerSecond(125) == "1.0 Kbps")
        #expect(Format.bitsPerSecond(1_250_000) == "10.0 Mbps")
        #expect(Format.bitsPerSecond(125_000_000) == "1.0 Gbps")
    }

    @Test func percent() {
        #expect(Format.percent(0.256) == "26%")
        #expect(Format.percent(0.256, digits: 1) == "25.6%")
        #expect(Format.percent(.nan) == "—")
    }

    @Test func watts() {
        #expect(Format.watts(0) == "0 W")
        #expect(Format.watts(0.25) == "250 mW")
        #expect(Format.watts(0.004) == "4 mW")
        #expect(Format.watts(0.0001) == "0 W")
        #expect(Format.watts(3.456) == "3.46 W")
        #expect(Format.watts(42.04) == "42.0 W")
    }

    @Test func frequency() {
        #expect(Format.frequency(megahertz: 338) == "338 MHz")
        #expect(Format.frequency(megahertz: 999.6) == "1.00 GHz")
        #expect(Format.frequency(megahertz: 4608) == "4.61 GHz")
        #expect(Format.frequency(megahertz: .nan) == "—")
    }

    @Test func duration() {
        #expect(Format.duration(5) == "5s")
        #expect(Format.duration(65) == "1m 05s")
        #expect(Format.duration(3 * 3600 + 7 * 60) == "3h 07m")
        #expect(Format.duration(2 * 86_400 + 5 * 3600) == "2d 5h")
    }

    @Test func cpuTime() {
        #expect(Format.cpuTime(0) == "00:00.00")
        #expect(Format.cpuTime(75.5) == "01:15.50")
        #expect(Format.cpuTime(3725.01) == "1:02:05.01")
    }

    @Test func trailsNameEachFolderBelowTheOneOpen() {
        #expect(Format.trail("/demo/Projects/webapp/build", under: "/demo") == "Projects › webapp › build")
        #expect(Format.trail("/demo/Projects/webapp/build", under: "/demo/Projects") == "webapp › build")
        #expect(Format.trail("Projects/webapp/build") == "Projects › webapp › build", "below the scanned folder")
        #expect(Format.trail("Projects/webapp", under: "Projects") == "webapp")
        #expect(Format.trail("/demo/Projects/", under: "/demo/") == "Projects", "trailing slashes don't count")
        #expect(Format.trail("/demo", under: "/demo") == "", "the folder itself")
        #expect(Format.trailNames("/demo/Projects/webapp/build", under: "/demo") == ["Projects", "webapp", "build"])
        #expect(Format.trailNames("/demo", under: "/demo").isEmpty)
    }

    @Test func trailsMatchWholeFolderNames() {
        // "Projects2" isn't inside "Projects", and a path outside keeps its whole trail.
        #expect(Format.trail("Projects2/app", under: "Projects") == "Projects2 › app")
        #expect(Format.trail("/other/file.bin", under: "/demo") == "other › file.bin")
        #expect(Format.trail("/demo", under: "/demo/Projects") == "demo")
    }

    @Test func pathPartsPutTheNameOverItsFolder() {
        let kext = PathParts("/System/Library/Extensions/apfs.kext")
        #expect(kext.name == "apfs.kext")
        #expect(kext.folder == "/System/Library/Extensions")
        #expect(PathParts("/Applications/Safari.app/") == PathParts("/Applications/Safari.app"), "trailing slashes don't count")
        #expect(PathParts("/Applications/Safari.app//").name == "Safari.app")
        #expect(PathParts("/bin").folder == "/", "a name at the root is in /")
        #expect(PathParts("Projects/webapp").folder == "Projects", "a relative path keeps its folder")
    }

    @Test(arguments: [("sleep", "sleep"), ("/", "/"), ("//", "/"), ("", "")])
    func pathPartsWithoutAFolder(path: String, name: String) {
        let parts = PathParts(path)
        #expect(parts.name == name)
        #expect(parts.folder == nil)
    }
}

struct HistoryTests {
    @Test func keepsInsertionOrderBeforeWrapping() {
        var history = History<Int>(capacity: 4)
        for value in 1...3 { history.append(value) }
        #expect(history.values == [1, 2, 3])
        #expect(history.last == 3)
    }

    @Test func dropsOldestAfterWrapping() {
        var history = History<Int>(capacity: 3)
        for value in 1...7 { history.append(value) }
        #expect(history.values == [5, 6, 7])
        #expect(history.count == 3)
        #expect(history.last == 7)
    }

    @Test func appendReturnsTheValueItDrops() {
        var history = History<Int>(capacity: 3)
        // Nothing is dropped while there's room.
        #expect((1...3).map { history.append($0) } == [nil, nil, nil])
        // Then the oldest goes, around the ring and around again.
        #expect((4...8).map { history.append($0) } == [1, 2, 3, 4, 5])
        #expect(history.values == [6, 7, 8])
        history.removeAll()
        #expect(history.append(9) == nil)
    }

    @Test func addsValuesAlignedOnTheNewest() {
        var wrapped = History<Int>(capacity: 3)
        for value in 1...5 { wrapped.append(value) }
        var short = History<Int>(capacity: 4)
        short.append(10)
        var sums = [Double](repeating: 0, count: 4)
        // Each history's newest lands in the last slot, whatever its length.
        wrapped.addValues(to: &sums) { Double($0) }
        short.addValues(to: &sums) { Double($0) * 2 }
        #expect(sums == [0, 3, 4, 25])
        // A history longer than the sums gives only its newest values.
        var two = [Double](repeating: 0, count: 2)
        wrapped.addValues(to: &two) { Double($0) }
        #expect(two == [4, 5])
        History<Int>(capacity: 2).addValues(to: &two) { Double($0) }
        #expect(two == [4, 5])
    }

    @Test func aSampleIsFoundByHowLongAgoItWas() {
        var history = History<Int>(capacity: 3)
        #expect(history.value(ago: 0) == nil)
        for value in 1...5 { history.append(value) }
        #expect((0...3).map { history.value(ago: $0) } == [5, 4, 3, nil])
        #expect(history.value(ago: -1) == nil)
    }

    @Test func thePeakIsOverTheNewestSamples() {
        var history = History<Double>(capacity: 5)
        #expect(history.peak(last: 3) == 0)
        for value in [0.9, 0.8, 0.2, 0.7, 0.1, .nan, 0.3] { history.append(value) }
        #expect(history.peak(last: 2) == 0.3)
        #expect(history.peak(last: 4) == 0.7)
        #expect(history.peak(last: 50) == 0.7, "0.9 and 0.8 have left the ring")
        #expect(history.peak(last: 0) == 0 && history.peak(last: -1) == 0)
    }

    @Test func runningSumFollowsTheWindow() {
        var sum = RunningSum()
        #expect(sum.value == 0)
        sum.add(1.5)
        sum.add(0)
        sum.add(2.5)
        #expect(sum.value == 4)
        sum.remove(1.5)
        sum.remove(0)
        #expect(sum.value == 2.5)
    }

    @Test func runningSumIsExactlyZeroOnceOnlyZerosRemain() {
        var sum = RunningSum()
        // 1 is lost beside 1e20, so plain arithmetic ends at -1.
        sum.add(1e20)
        sum.add(1)
        sum.remove(1e20)
        sum.remove(1)
        #expect(sum.value == 0)
        sum.add(0)
        #expect(sum.value == 0)
        // And it starts again from nothing.
        sum.add(0.25)
        #expect(sum.value == 0.25)
    }

    @Test func removeAllResets() {
        var history = History<Int>(capacity: 2)
        for value in 1...5 { history.append(value) }
        history.removeAll()
        #expect(history.isEmpty)
        history.append(9)
        #expect(history.values == [9])
    }

    @Test func timeSpansReadNaturally() {
        #expect(Format.timeSpan(0.5) == "0.5 s")
        #expect(Format.timeSpan(1) == "1 s")
        #expect(Format.timeSpan(30) == "30 s")
        #expect(Format.timeSpan(60) == "1 min")
        #expect(Format.timeSpan(150) == "2 min 30 s")
        #expect(Format.timeSpan(300) == "5 min")
        #expect(Format.timeSpan(1500) == "25 min")
        #expect(Format.timeSpan(3600) == "1 h")
        #expect(Format.timeSpan(5400) == "1 h 30 min")
        #expect(Format.timeSpan(-1) == "—")
    }

    @Test func roughDurationsRoundForAGlance() {
        #expect(Format.roughDuration(0) == "0 s")
        #expect(Format.roughDuration(45) == "45 s")
        // Just short of a minute rounds up to it rather than reading "60 s".
        #expect(Format.roughDuration(59.6) == "1 min")
        #expect(Format.roughDuration(17 * 60 + 20) == "17 min")
        #expect(Format.roughDuration(3_599) == "1 h")
        #expect(Format.roughDuration(5 * 3_600 + 40 * 60) == "5 h 40 min")
        #expect(Format.roughDuration(24 * 3_600 - 10) == "1 day")
        #expect(Format.roughDuration(27 * 3_600) == "1 day 3 h")
        #expect(Format.roughDuration(6 * 86_400) == "6 days")
        #expect(Format.roughDuration(-1) == "—")
        #expect(Format.roughDuration(.nan) == "—")
    }

    @Test func agoTakesOneWholeUnit() {
        #expect(Format.ago(0) == "just now")
        #expect(Format.ago(59.9) == "just now")
        #expect(Format.ago(60) == "1 min ago")
        // Rounded down: it was 59 minutes, not yet an hour.
        #expect(Format.ago(3_599) == "59 min ago")
        #expect(Format.ago(2 * 3_600 + 50 * 60) == "2 h ago")
        #expect(Format.ago(86_400) == "1 day ago")
        #expect(Format.ago(3 * 86_400 + 5) == "3 days ago")
        #expect(Format.ago(-30) == "just now")
        #expect(Format.ago(.nan) == "—")
    }

    @Test func compactBytesKeepThreeDigits() {
        let gigabyte = 1_073_741_824.0
        #expect(Format.compactBytes(26.9 * gigabyte) == "26.9 GB")
        #expect(Format.compactBytes(488 * 1_048_576) == "488 MB")
        #expect(Format.compactBytes(48 * gigabyte) == "48.0 GB")
        #expect(Format.compactBytes(48 * gigabyte, trimsWhole: true) == "48 GB")
        #expect(Format.compactBytes(1_024 * gigabyte, trimsWhole: true) == "1 TB")
        #expect(Format.compactBytes(1_000 * gigabyte) == "1.0 TB")
        #expect(Format.compactBytes(412.4 * gigabyte) == "412 GB")
        #expect(Format.compactBytes(5.25 * 1_048_576).hasSuffix(" MB"))
        #expect(Format.compactBytes(12.6 * 1_048_576) == "13 MB")
        #expect(Format.compactBytes(0) == "0 B")
        #expect(Format.compactBytes(-1) == "—" && Format.compactBytes(.nan) == "—")
    }

    @Test func aRateComesApartForAReadout() {
        #expect(Format.rateParts(25.6 * 1_048_576) == ("25.6", "MB/s"))
        #expect(Format.rateParts(0) == ("0.0", "KB/s"))
        #expect(Format.rateParts(312) == ("0.3", "KB/s"))
        #expect(Format.rateParts(1_010 * 1_024) == ("1.0", "MB/s"))
        #expect(Format.rateParts(640 * 1_048_576) == ("640", "MB/s"))
        #expect(Format.rateParts(.infinity) == ("—", ""))
    }

    @Test func sensorReadings() {
        #expect(Format.celsius(61.6) == "62 °C")
        #expect(Format.celsius(.nan) == "—")
        #expect(Format.rpm(1357.4).hasSuffix(" rpm"))
        #expect(Format.rpm(0) == "0 rpm")
    }

    @Test func rateFigureCountsInTheUnitBesideIt() {
        let kilobyte = 1024.0, megabyte = 1_048_576.0
        #expect(Format.rateFigure(2 * megabyte, toward: 2 * megabyte) == Format.rateParts(2 * megabyte).figure)
        #expect(Format.rateFigure(900 * kilobyte, toward: 2 * megabyte) == "0.9")
        #expect(Format.rateFigure(5 * megabyte, toward: 300 * kilobyte) == "999")
        #expect(Format.rateFigure(25.6 * megabyte, toward: 25.6 * megabyte, whole: true) == "26")
        #expect(Format.rateFigure(8 * megabyte, toward: 8 * megabyte, whole: true) == "8.0")
        #expect(Format.rateFigure(.nan, toward: 1) == "—")
    }

    @Test func rateSharesReadInTheWholesUnit() {
        let megabyte = 1_048_576.0
        #expect(Format.rateShare(3.9 * megabyte, of: 5.7 * megabyte) == (part: "3.9", whole: " of 5.7 MB/s"))
        #expect(Format.rateShare(0.2 * megabyte, of: 5 * megabyte) == (part: "0.2", whole: " of 5.0 MB/s"))
        #expect(Format.rateShare(2 * megabyte, of: megabyte) == (part: "2.0", whole: " MB/s"))
    }
}
