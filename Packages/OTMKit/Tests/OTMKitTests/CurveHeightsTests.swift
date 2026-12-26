import Testing
@testable import OTMKit

struct CurveHeightsTests {
    private func heights(_ values: [Double], last: Int = 10, zero: Double = 0, unit: Double = 100, reach: ClosedRange<Double> = 1...99) -> [Double] {
        CurveHeights.heights(values, last: last, zero: zero, unit: unit, reach: reach)
    }

    @Test func valuesStandAtTheirHeights() {
        #expect(heights([0.25, 0.5]) == [25, 50])
        #expect(heights([0.25, 0.5], zero: 10) == [35, 60])
        #expect(heights([0, 1, 2, -1]) == [1, 99, 99, 1], "kept clear of the foot and the top")
    }

    @Test func aNegativeUnitHangsThemUnderZero() {
        #expect(heights([0, 0.25, 2], zero: 20, unit: -40, reach: 1...18) == [19, 10, 2])
    }

    @Test func aFigureNotReadStandsAtTheFoot() {
        #expect(heights([.nan, .infinity, 0.5]) == [1, 1, 50])
        #expect(heights([.nan], zero: 20, unit: -40, reach: 1...18) == [19])
    }

    @Test func onlyTheNewestAreTaken() {
        #expect(heights([0.1, 0.25, 0.5], last: 2) == [25, 50])
        #expect(heights([0.25, 0.5], last: 122) == [25, 50], "a short history isn't filled out")
        #expect(heights([0.5], last: 0).isEmpty && heights([0.5], last: -1).isEmpty && heights([]).isEmpty)
    }

    @Test func smoothingTakesTheTeethOut() {
        #expect(CurveHeights.smoothed([0, 1, 0, 1, 0, 1], last: 4) == [0.5, 0.5, 0.5, 0.5])
        #expect(CurveHeights.smoothed([0.25, 0.25, 0.25], last: 3) == [0.25, 0.25, 0.25], "a steady load stays where it is")
        #expect(CurveHeights.smoothed([0, 0, 1, 0, 0, 0], last: 6) == [0, 0, 0.25, 0.5, 0.25, 0])
    }

    /// The first samples have none before them, and one not read counts as nothing.
    @Test func smoothingCopesWithTheEnds() {
        #expect(CurveHeights.smoothed([0.5], last: 5) == [0.5])
        #expect(CurveHeights.smoothed([0, 1], last: 5) == [0, 0.25])
        #expect(CurveHeights.smoothed([.nan, 1, 1], last: 1) == [0.75])
        #expect(CurveHeights.smoothed([], last: 5).isEmpty && CurveHeights.smoothed([1], last: 0).isEmpty)
    }

    /// The glide shows a drawn curve moved along, so a new sample must leave every other point as it was.
    @Test func aNewSampleChangesNoOtherPoint() {
        let values = (0..<40).map { Double(($0 * 37) % 11) }
        for count in 13...40 {
            let old = CurveHeights.smoothed(Array(values.prefix(count - 1)), last: 10)
            let new = CurveHeights.smoothed(Array(values.prefix(count)), last: 10)
            #expect(Array(old.dropFirst()) == Array(new.dropLast()))
        }
    }
}
