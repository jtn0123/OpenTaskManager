import Foundation
import OTMKit
import Testing

struct PanelWordingTests {
    @Test func aPartOfARateIsInTheWholesUnit() {
        let megabyte = 1_048_576.0
        #expect(Format.rateShare(3.9 * megabyte, of: 5.7 * megabyte) == ("3.9", " of 5.7 MB/s"))
        #expect(Format.rateShare(0, of: 120 * megabyte) == ("0", " of 120 MB/s"))
        #expect(Format.rateShare(512, of: 2048) == ("0.5", " of 2.0 KB/s"))
    }

    @Test func aPartTooSmallForTheWholesUnitKeepsItsOwn() {
        let megabyte = 1_048_576.0
        #expect(Format.rateShare(0.25 * megabyte, of: 133 * megabyte) == ("256", " KB/s"))
        #expect(Format.rateShare(0.6 * megabyte, of: 133 * megabyte) == ("1", " of 133 MB/s"))
        #expect(Format.rateShare(0.03 * megabyte, of: 5 * megabyte) == ("30.7", " KB/s"))
    }

    @Test func aPartReadAtAnotherMomentNeverExceedsItsWhole() {
        #expect(Format.rateShare(2 * 1_048_576, of: 1_048_576) == ("2.0", " MB/s"))
        #expect(Format.rateShare(2048, of: .nan) == ("2.0", " KB/s"))
        #expect(Format.rateShare(.nan, of: 1) == ("—", ""))
    }

    @Test func aLongNameKeepsBothEnds() {
        #expect(InstrumentWords.shortened("Xcode", to: 20) == "Xcode")
        let name = InstrumentWords.shortened("Example Professional Video Editor 2027 (Background Rendering)", to: 24)
        #expect(name == "Example Professi…dering)")
        #expect(name.count <= 24)
        #expect(InstrumentWords.shortened("Integrated Development", to: 17) == "Integrated…pment")
    }

    /// Widths beside the verdict in a 1240-point window, at the narrowest two
    /// columns, and under it in the narrowest window with the sidebar shown.
    @Test(arguments: [(446.0, 2), (372, 2), (560, 1)])
    func aSentencesNamesLeaveRoomForItsFigures(width: Double, lines: Int) {
        let names = InstrumentWords.sentenceNames(width: width, lines: lines)
        let long = "Example Professional Video Editor 2027 (Background Rendering)"
        let gpu = InstrumentWords.shortened(long, to: names.headline) + " is using the most: 100% of the GPU's time."
        #expect(Double(gpu.count) * 9.2 <= width * Double(lines))
        let name = InstrumentWords.shortened(long, to: names.detail)
        #expect(Double("Then \(name) 100%, \(name) 100%.".count) * 7.1 <= width)
        #expect(names.headline >= 15 && names.detail >= 16)
    }

    @Test func sentenceNamesStayReadableAndNeverRunOn() {
        #expect(InstrumentWords.sentenceNames(width: 0, lines: 1) == .init(headline: 12, detail: 8))
        #expect(InstrumentWords.sentenceNames(width: 2000, lines: 2) == .init(headline: 44, detail: 22))
    }

    @Test func theMacsFactsAreFourShortLines() {
        let machine = RecordingMachine(modelIdentifier: "Mac17,8", modelName: "MacBook Pro (16-inch, M5 Pro)", chip: "Apple M5 Pro",
                                       memory: 48 << 30, macOSVersion: "27.3", macOSBuild: nil)
        #expect(InstrumentWords.macFacts(machine, cores: 18) == ["MacBook Pro", "Apple M5 Pro, 18 cores", "48 GB memory", "macOS 27.3"])
        let unnamed = RecordingMachine(modelIdentifier: "VirtualMac2,1", modelName: nil, chip: "Apple processor", memory: 8 << 30,
                                       macOSVersion: "14.0", macOSBuild: nil)
        #expect(InstrumentWords.macFacts(unnamed, cores: 1).prefix(2) == ["This Mac", "Apple processor, 1 core"])
    }

    @Test(arguments: [(59.0, "Up 0 min"), (61, "Up 1 min"), (119, "Up 1 min"), (3600, "Up 1h 00m"), (154_800, "Up 1d 19h"), (-1, "Up —")])
    func uptimeNeverShowsSeconds(seconds: Double, text: String) {
        #expect(InstrumentWords.uptime(seconds) == text)
    }
}
