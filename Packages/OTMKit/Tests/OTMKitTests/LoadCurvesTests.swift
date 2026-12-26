import Testing
@testable import OTMKit

struct LoadCurvesTests {
    private func history(_ values: [Double], capacity: Int = 300) -> History<Double> {
        var history = History<Double>(capacity: capacity)
        for value in values { history.append(value) }
        return history
    }

    @Test func pointsFillFromTheRight() {
        var load = LoadCurves(points: 6)
        load.update(total: history([0.2, 0, 0.9]), leader: history([0.1, 0, 0.3])) { $0 }
        #expect(load.recorded == 3)
        #expect(load.whole == [0, 0, 0, 0.2, 0, 0.9])
        #expect(load.leader == [0, 0, 0, 0.1, 0, 0.3])
    }

    /// A sample's glide begins a step to the right, and the curve must still reach the left edge there.
    @Test func theCurveReachesAcrossTheWholeGlide() {
        let steps = LoadCurves().whole.count - 1
        #expect(steps == LoadCurves.samples + 1)
        #expect(LoadCurves(points: 0).whole.count == 1)
    }

    @Test func onlyTheNewestSamplesShow() {
        var load = LoadCurves(points: 3)
        load.update(total: history([0.9, 0.9, 0.9]), leader: history([0.5, 0.5, 0.5])) { $0 }
        // Wrapped round its ring, as a full history is, and nothing left from before.
        load.update(total: history([0.9, 0.9, 0.1, 0.2, 0.3], capacity: 4), leader: nil as History<Double>?) { $0 }
        #expect(load.recorded == 3)
        #expect(load.whole == [0.1, 0.2, 0.3])
        #expect(load.leader == [0, 0, 0])
        load.update(total: history([0.4]), leader: nil as History<Double>?) { $0 }
        #expect(load.recorded == 1 && load.whole == [0, 0, 0.4])
    }

    private struct ProcessShare { let percent: Double }

    /// An app launched a moment ago has a shorter history, which is still
    /// aligned on now.
    @Test func aNewLeaderLinesUpWithNow() {
        var app = History<ProcessShare>(capacity: 10)
        app.append(ProcessShare(percent: 720))
        var load = LoadCurves(points: 3)
        load.update(total: history([0.5, 0.5, 0.5]), leader: app) { $0.percent / 1800 }
        #expect(load.leader == [0, 0, 0.4])
    }

    @Test func theLeaderNeverPassesTheWhole() {
        var load = LoadCurves(points: 2)
        load.update(total: history([0.3, 1.2]), leader: history([0.6, 1.4])) { $0 }
        #expect(load.whole == [0.3, 1] && load.leader == [0.3, 1])
    }

    @Test func aFigureNotReadIsNothing() {
        var load = LoadCurves(points: 3)
        load.update(total: history([0.5, .nan, -1]), leader: history([.nan, 0.2, -0.5])) { $0 }
        #expect(load.whole == [0.5, 0, 0] && load.leader == [0, 0, 0])
    }
}

struct HistoryAxisTests {
    @Test(arguments: [(0.75, 0.5), (0.25, 0.1), (1, 0.5), (0.5, 0.25), (0.2, 0.1), (0.1, 0.05)])
    func theMiddleLabelIsARoundStep(top: Double, middle: Double) {
        #expect(abs(HistoryAxis.middle(top: top) - middle) < 1e-9)
    }

    @Test func timesFollowTheSamplingInterval() {
        let second = HistoryAxis.times(columns: 120, interval: 1)
        #expect(second.start == "2 min ago" && second.middle == "1 min")
        let slow = HistoryAxis.times(columns: 120, interval: 5)
        #expect(slow.start == "10 min ago" && slow.middle == "5 min")
        let fast = HistoryAxis.times(columns: 120, interval: 0.5)
        #expect(fast.start == "1 min ago" && fast.middle == "30 s")
    }
}

struct EndLabelsTests {
    private static let height = 198.0
    private static let line = 15.0

    private func labels(total: Double?, leader: Double?, top: Double = 0.75, height: Double = height,
                        previous: EndLabels? = nil) -> EndLabels {
        func level(_ share: Double) -> Double { height * (1 - share / top) }
        return EndLabels(height: height, line: Self.line, middleLevel: level(HistoryAxis.middle(top: top)),
                         totalLevel: total.map(level), leaderLevel: leader.map(level), previous: previous)
    }

    private func apart(_ labels: EndLabels) -> Bool {
        let places = [labels.top, labels.middle, labels.total, labels.leader, labels.bottom].compactMap { $0 }.sorted()
        return zip(places, places.dropFirst()).allSatisfy { $1 - $0 >= Self.line - 1e-6 }
    }

    @Test func labelsWithRoomStandAtTheirLevels() throws {
        let labels = labels(total: 0.28, leader: 0.14)
        #expect(abs(try #require(labels.total) - 198 * (1 - 0.28 / 0.75)) < 1e-9)
        #expect(abs(try #require(labels.leader) - 198 * (1 - 0.14 / 0.75)) < 1e-9)
        #expect(abs(try #require(labels.middle) - 66) < 1e-9)
        #expect(labels.top == 6 && labels.bottom == 192)
    }

    /// Every pair of loads on every scale, at the usual height and a small one.
    @Test(arguments: AutoScale.steps, [198.0, 126.0])
    func noTwoLabelsEverOverlap(top: Double, height: Double) throws {
        for all in stride(from: 0, through: 1, by: 0.02) {
            for share in stride(from: 0, through: all, by: 0.02) {
                let labels = labels(total: all * top, leader: share * top, top: top, height: height)
                #expect(apart(labels))
                let total = try #require(labels.total)
                let leader = try #require(labels.leader)
                #expect(total < leader, "the whole is never under its part")
                #expect(total >= 0 && leader <= height)
            }
        }
    }

    @Test func theMiddleLabelGivesWayFirstThenTheLeader() {
        let tight = labels(total: 0.5, leader: 0.45, height: 60)
        #expect(tight.middle == nil && tight.total != nil && tight.leader != nil)
        #expect(apart(tight))
        let tighter = labels(total: 0.5, leader: 0.45, height: 46)
        #expect(tighter.middle == nil && tighter.leader == nil && tighter.total != nil)
        let none = labels(total: 0.5, leader: 0.45, height: 30)
        #expect(none.total == nil && none.leader == nil)
    }

    /// Labels ease to a new level only between the same marks; past one they'd slide over it.
    @Test func labelsEaseOnlyWithinTheirGap() {
        let low = labels(total: 0.2, leader: 0.1)
        #expect(low.sharesGaps(with: labels(total: 0.3, leader: 0.15)))
        #expect(!low.sharesGaps(with: labels(total: 0.7, leader: 0.1)))
        #expect(!low.sharesGaps(with: labels(total: 0.2, leader: nil)))
    }

    @Test func aMissingFigureHasNoLabel() {
        let none = labels(total: nil, leader: nil)
        #expect(none.total == nil && none.leader == nil && none.middle != nil)
        let alone = labels(total: 0.28, leader: nil)
        #expect(alone.total != nil && alone.leader == nil)
    }

    /// A load wavering about 50% doesn't throw its label from one side of
    /// "50%" to the other with every sample.
    @Test func aLabelKeepsItsSideOfTheScale() throws {
        var last = labels(total: 0.52, leader: 0.1)
        #expect(try #require(last.total) < 66)
        for load in [0.49, 0.505, 0.48, 0.51] {
            last = labels(total: load, leader: 0.1, previous: last)
            #expect(try #require(last.total) < 66)
        }
        last = labels(total: 0.4, leader: 0.1, previous: last)
        #expect(try #require(last.total) > 66)
    }
}
