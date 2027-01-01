import CoreGraphics
import Testing
@testable import OTMKit

struct LoadPeakTests {
    /// A steady 25% with a spike to 61% `ago` samples back.
    private func shares(count: Int = 120, base: Double = 0.25, peak: Double = 0.61, ago: Int = 56) -> [Double] {
        (0..<count).map { $0 == count - 1 - ago ? peak : base }
    }

    @Test func findsTheSpike() {
        #expect(LoadPeak.find(in: shares(), recorded: 120, top: 0.75) == LoadPeak(share: 0.61, ago: 56))
    }

    @Test func anOrdinaryRiseIsNoPeak() {
        #expect(LoadPeak.find(in: shares(peak: 0.25), recorded: 120, top: 0.75) == nil)
        #expect(LoadPeak.find(in: shares(peak: 0.36), recorded: 120, top: 0.75) == nil, "under half as high again")
        #expect(LoadPeak.find(in: shares(base: 0.01, peak: 0.05), recorded: 120, top: 0.1) == nil, "a flicker on an idle Mac")
        #expect(LoadPeak.find(in: shares(base: 0.6, peak: 0.9), recorded: 120, top: 1) != nil)
        #expect(LoadPeak.find(in: shares(base: 0.7, peak: 0.95), recorded: 120, top: 1) == nil)
    }

    /// While it's happening, the live figure says it.
    @Test func aPeakHasToHavePassed() {
        #expect(LoadPeak.find(in: shares(ago: 0), recorded: 120, top: 0.75) == nil)
        #expect(LoadPeak.find(in: shares(ago: 2), recorded: 120, top: 0.75) == nil)
        #expect(LoadPeak.find(in: shares(ago: 3), recorded: 120, top: 0.75) != nil)
    }

    @Test func theNewestOfTwoEqualPeaksIsNamed() {
        var both = shares(ago: 80)
        both[120 - 1 - 20] = 0.61
        #expect(LoadPeak.find(in: both, recorded: 120, top: 0.75)?.ago == 20)
    }

    @Test func onlyRecordedSamplesCount() {
        // The unrecorded stretch is zeros, which would drag the median down.
        let short = [Double](repeating: 0, count: 100) + [Double](repeating: 0.5, count: 20)
        #expect(LoadPeak.find(in: short, recorded: 20, top: 0.75) == nil)
        #expect(LoadPeak.find(in: shares(ago: 5), recorded: 11, top: 0.75) == nil, "too few to know what's usual")
        #expect(LoadPeak.find(in: [], recorded: 0, top: 0.75) == nil)
        #expect(LoadPeak.find(in: shares(count: 20, ago: 5), recorded: 40, top: 0.75)?.ago == 5)
    }

    @Test func theSpikeIsPutToAName() {
        let half = LoadLeader(name: "swift-frontend", share: 0.305)
        #expect(half.attribution(ofTotal: 0.61) == "mostly swift-frontend")
        #expect(LoadLeader(name: "Xcode", share: 0.3).attribution(ofTotal: 0.61) == "led by Xcode")
        #expect(LoadLeader(name: "", share: 0.3).attribution(ofTotal: 0.61) == nil)
        #expect(LoadLeader(name: "Xcode", share: 0).attribution(ofTotal: 0.61) == nil)
        #expect(LoadLeader(name: "Xcode", share: .nan).attribution(ofTotal: 0.61) == nil)
        #expect(LoadLeader(name: "Xcode", share: 0.3).attribution(ofTotal: 0) == nil)
    }

    @Test func theNoteSaysWhenAndWho() {
        let peak = LoadPeak(share: 0.61, ago: 56)
        let named = peak.wordings(interval: 1, leader: LoadLeader(name: "swift-frontend", share: 0.5))
        #expect(named.map(\.text) == ["61%, 56 s ago, mostly swift-frontend", "61%, 56 s ago"])
        #expect(named.first?.figure == "61%")
        #expect(peak.wordings(interval: 1, leader: nil).map(\.text) == ["61%, 56 s ago"])
        #expect(peak.wordings(interval: 0.5, leader: nil).map(\.text) == ["61%, 28 s ago"])
        #expect(peak.wordings(interval: 5, leader: nil).map(\.text) == ["61%, \(Format.timeSpan(280)) ago"])
    }
}

struct PeakNotePlacementTests {
    private static let step = 5.5
    private static let height = 198.0
    private static let line = 16.0

    private func place(_ heights: [Double], peak: Int, widths: [Double] = [230, 75],
                       previous: PeakNotePlacement.Side? = nil) -> PeakNotePlacement? {
        PeakNotePlacement.place(peak: peak, on: .init(heights: heights, height: Self.height, step: Self.step), widths: widths,
                                lineHeight: Self.line, previous: previous)
    }

    /// A load standing at `base` with a spike of `height` and its shoulders.
    private func spike(at index: Int, height: Double = 160, base: Double = 66) -> [Double] {
        (0...120).map { max(height - Double(abs($0 - index)) * 11, base) }
    }

    @Test func standsBesideThePeak() throws {
        let note = try #require(place(spike(at: 63), peak: 63))
        #expect(note.wording == 0 && note.side == .right)
        #expect(note.peak == CGPoint(x: 63 * Self.step, y: 38), "on the curve")
        #expect(abs(note.frame.minX - 69 * Self.step) < 1e-9 && abs(note.frame.midY - 38) < 1e-9)
        #expect(note.line.count == 2 && note.line.allSatisfy { abs($0.y - 38) < 1e-9 })
        let xs = note.line.map(\.x)
        #expect(xs[0] > note.peak.x && xs[0] < xs[1] && xs[1] < note.frame.minX)
    }

    @Test func aPeakNearTheRightEdgeIsLabelledOnTheLeft() throws {
        let note = try #require(place(spike(at: 110), peak: 110))
        #expect(note.side == .left && note.wording == 0)
        #expect(note.frame.maxX < note.peak.x)
    }

    @Test func aHighShoulderRaisesTheNote() throws {
        // All but as high as the peak on both sides, so it can't go beside it.
        let heights = (0...120).map { $0 == 60 ? 132.0 : 128 }
        let note = try #require(place(heights, peak: 60))
        #expect(note.line.count == 3, "up, then across")
        #expect(note.frame.maxY + PeakNotePlacement.clearance <= Self.height - 128 + 1e-9)
    }

    @Test func theNameIsDroppedBeforeTheNote() throws {
        // Walls either side leave room only for the time.
        let heights = (0...120).map { abs($0 - 60) > 25 ? Self.height : $0 == 60 ? 165 : 44 }
        #expect(try #require(place(heights, peak: 60)).wording == 1)
    }

    @Test func noRoomNoNote() {
        #expect(place([Double](repeating: Self.height, count: 121), peak: 60) == nil)
        #expect(place(spike(at: 60), peak: 60, widths: [700]) == nil)
        #expect(place([Double](repeating: 0, count: 121), peak: 60) == nil)
        #expect(place(spike(at: 60), peak: 121) == nil)
        #expect(place(spike(at: 60), peak: 60, widths: []) == nil)
    }

    @Test func theNoteStaysOnItsSideWhileItFits() throws {
        let heights = spike(at: 60)
        #expect(try #require(place(heights, peak: 60)).side == .right)
        #expect(try #require(place(heights, peak: 60, previous: .left)).side == .left)
        // Out of room on the left, so it goes over.
        #expect(try #require(place(spike(at: 20), peak: 20, previous: .left)).side == .right)
    }

    /// Whatever the history, the note stands inside it and clear of the curve, between samples too:
    /// the highest of the samples either side is as high as the curve gets there. It starts its glide a
    /// sample's width further right, and has to be whole there too.
    @Test func neverCoversTheCurveOrTheEdge() {
        var placed = 0
        for seed in 1...60 {
            for peak in stride(from: 0, to: 121, by: 7) {
                var heights = (0...120).map { Double(($0 * seed * 31 + seed * 17) % 100 + ($0 / 20 * seed) % 50 + 1) }
                heights[peak] = Double(121 + seed % 75)
                guard let note = place(heights, peak: peak) else { continue }
                placed += 1
                #expect(note.frame.minX >= 0 && note.frame.maxX <= 660 - Self.step && note.frame.minY >= 0)
                for index in 0..<120 {
                    let top = Self.height - max(heights[index], heights[index + 1])
                    let under = CGRect(x: Double(index) * Self.step, y: top, width: Self.step, height: Self.height - top)
                    #expect(!under.insetBy(dx: 1e-6, dy: 1e-6).intersects(note.frame), "seed \(seed), peak \(peak), sample \(index)")
                }
            }
        }
        #expect(placed > 100)
    }
}
