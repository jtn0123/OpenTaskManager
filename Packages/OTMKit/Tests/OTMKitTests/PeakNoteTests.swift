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
    private static let pitch = 5.5
    private static let rows = 36
    private static let line = 16.0

    private func place(_ lit: [Int], peak: Int, widths: [Double] = [230, 75],
                       previous: PeakNotePlacement.Side? = nil) -> PeakNotePlacement? {
        PeakNotePlacement.place(peak: peak, on: .init(lit: lit, rows: Self.rows, pitch: Self.pitch), widths: widths,
                                lineHeight: Self.line, previous: previous)
    }

    /// A load of `base` dots with a spike of `height` and its shoulders.
    private func spike(at column: Int, height: Int, base: Int = 12, count: Int = 120) -> [Int] {
        (0..<count).map { max(height - abs($0 - column) * 2, base) }
    }

    @Test func standsBesideThePeakAsApproved() throws {
        let note = try #require(place(spike(at: 63, height: 29), peak: 63))
        #expect(note.wording == 0 && note.side == .right)
        #expect(abs(note.frame.minX - 70 * Self.pitch) < 1e-9)
        #expect(abs(note.frame.midY - 7.5 * Self.pitch) < 1e-9)
        #expect(note.line.count == 2)
        #expect(note.line.allSatisfy { abs($0.y - note.frame.midY) < 1e-9 })
        #expect(abs(try #require(note.line.first).x - 64.7 * Self.pitch) < 1e-9)
    }

    @Test func aPeakNearTheRightEdgeIsLabelledOnTheLeft() throws {
        let note = try #require(place(spike(at: 110, height: 29), peak: 110))
        #expect(note.side == .left && note.wording == 0)
        #expect(note.frame.maxX < 110 * Self.pitch)
    }

    @Test func aHighShoulderRaisesTheNote() throws {
        // As high as the peak's own row on both sides, so it can't go beside it.
        let lit = (0..<120).map { $0 == 60 ? 24 : 23 }
        let note = try #require(place(lit, peak: 60))
        #expect(note.line.count == 3, "up, then across")
        #expect(note.frame.maxY <= Double(Self.rows - 23) * Self.pitch)
    }

    @Test func theNameIsDroppedBeforeTheNote() throws {
        // Walls either side leave room only for the time.
        let lit = (0..<120).map { abs($0 - 60) > 25 ? 36 : $0 == 60 ? 30 : 8 }
        let note = try #require(place(lit, peak: 60))
        #expect(note.wording == 1)
    }

    @Test func noRoomNoNote() {
        #expect(place([Int](repeating: 36, count: 120), peak: 60) == nil)
        #expect(place(spike(at: 60, height: 29), peak: 60, widths: [700]) == nil)
        #expect(place([Int](repeating: 0, count: 120), peak: 60) == nil)
        #expect(place(spike(at: 60, height: 29), peak: 120) == nil)
        #expect(place(spike(at: 60, height: 29), peak: 60, widths: []) == nil)
    }

    @Test func theNoteStaysOnItsSideWhileItFits() throws {
        let lit = spike(at: 60, height: 29)
        #expect(try #require(place(lit, peak: 60)).side == .right)
        #expect(try #require(place(lit, peak: 60, previous: .left)).side == .left)
        // Out of room on the left, so it goes over.
        #expect(try #require(place(spike(at: 20, height: 29), peak: 20, previous: .left)).side == .right)
    }

    /// Whatever the history, the note and its line stand on dark dots and
    /// inside the lattice.
    @Test func neverCoversALitDotOrTheEdge() {
        var placed = 0
        for seed in 1...60 {
            for peak in stride(from: 0, to: 120, by: 7) {
                var lit = (0..<120).map { ($0 * seed * 31 + seed * 17) % 19 + ($0 / 20 * seed) % 9 + 1 }
                lit[peak] = 22 + seed % 15
                guard let note = place(lit, peak: peak) else { continue }
                placed += 1
                #expect(note.frame.minX >= 0 && note.frame.maxX <= 660 && note.frame.minY >= 0)
                for column in lit.indices {
                    let dots = CGRect(x: Double(column) * Self.pitch, y: Double(Self.rows - lit[column]) * Self.pitch,
                                      width: Self.pitch, height: Double(lit[column]) * Self.pitch)
                    #expect(!dots.insetBy(dx: 1e-6, dy: 1e-6).intersects(note.frame), "seed \(seed), peak \(peak), column \(column)")
                }
            }
        }
        #expect(placed > 100)
    }
}
