import CoreGraphics
import Testing
@testable import OTMKit

struct LatticeColumnsTests {
    private func history(_ values: [Double], capacity: Int = 300) -> History<Double> {
        var history = History<Double>(capacity: capacity)
        for value in values { history.append(value) }
        return history
    }

    @Test func aShareLightsItsRows() {
        #expect(LatticeColumns.litRows(share: 0.28, top: 0.75, rows: 36) == 13)
        #expect(LatticeColumns.litRows(share: 0.75, top: 0.75, rows: 36) == 36)
        #expect(LatticeColumns.litRows(share: 0.9, top: 0.75, rows: 36) == 36)
        #expect(LatticeColumns.litRows(share: 0, top: 0.75, rows: 36) == 1, "a sample of nothing was still a sample")
        #expect(LatticeColumns.litRows(share: -1, top: 1, rows: 36) == 1)
        #expect(LatticeColumns.litRows(share: .nan, top: 1, rows: 36) == nil)
        #expect(LatticeColumns.litRows(share: 0.5, top: 0, rows: 36) == nil)
    }

    @Test func columnsFillFromTheRight() {
        var lattice = LatticeColumns(columns: 6, rows: 10)
        let changed = lattice.update(total: history([0.2, 0, 0.9]), leader: history([0.1, 0, 0.3]), top: 1, pitch: 1) { $0 }
        #expect(changed)
        #expect(lattice.recorded == 3)
        #expect(lattice.total == [0, 0, 0, 2, 1, 9])
        #expect(lattice.leader == [0, 0, 0, 1, 0, 3], "an idle leader has no dots of its own")
        #expect(lattice.shares == [0, 0, 0, 0.2, 0, 0.9])
    }

    @Test func onlyTheNewestSamplesShow() {
        var lattice = LatticeColumns(columns: 3, rows: 10)
        // Wrapped round its ring, as a full history is.
        lattice.update(total: history([0.9, 0.9, 0.1, 0.2, 0.3], capacity: 4), leader: nil as History<Double>?, top: 1, pitch: 1) { $0 }
        #expect(lattice.recorded == 3)
        #expect(lattice.total == [1, 2, 3])
        #expect(lattice.leader == [0, 0, 0])
        #expect(lattice.leaderRects.isEmpty)
    }

    /// An app launched a moment ago has a shorter history, which is still
    /// aligned on now.
    @Test func aNewLeaderLinesUpWithNow() {
        var app = History<ProcessShare>(capacity: 10)
        app.append(ProcessShare(percent: 720))
        var lattice = LatticeColumns(columns: 3, rows: 10)
        lattice.update(total: history([0.5, 0.5, 0.5]), leader: app, top: 1, pitch: 1) { $0.percent / 1800 }
        #expect(lattice.leader == [0, 0, 4])
    }

    private struct ProcessShare { let percent: Double }

    @Test func theLeaderNeverPassesTheWhole() {
        var lattice = LatticeColumns(columns: 1, rows: 10)
        lattice.update(total: history([0.3]), leader: history([0.6]), top: 1, pitch: 1) { $0 }
        #expect(lattice.leader == [3] && lattice.total == [3])
        #expect(lattice.restRects.isEmpty)
    }

    @Test func aFigureNotReadIsLeftDark() {
        var lattice = LatticeColumns(columns: 3, rows: 10)
        lattice.update(total: history([0.5, .nan, 0.5]), leader: history([0.2, 0.2, .nan]), top: 1, pitch: 1) { $0 }
        #expect(lattice.total == [5, 0, 5])
        #expect(lattice.leader == [2, 0, 0])
    }

    @Test func aSampleThatLightsTheSameDotsChangesNothing() {
        var lattice = LatticeColumns(columns: 3, rows: 10)
        lattice.update(total: history([0.5, 0.5, 0.5]), leader: history([0.2, 0.2, 0.2]), top: 1, pitch: 2) { $0 }
        #expect(!lattice.update(total: history([0.5, 0.5, 0.51]), leader: history([0.2, 0.2, 0.2]), top: 1, pitch: 2) { $0 })
        #expect(lattice.update(total: history([0.5, 0.5, 0.51]), leader: history([0.2, 0.2, 0.2]), top: 0.75, pitch: 2) { $0 })
    }

    @Test func equalNeighboursShareARectangle() {
        var lattice = LatticeColumns(columns: 5, rows: 10)
        lattice.update(total: history([0.5, 0.5, 0.8, 0.8]), leader: history([0.2, 0.2, 0.2, 0.3]), top: 1, pitch: 2) { $0 }
        #expect(lattice.leaderRects == [CGRect(x: 2, y: 0, width: 4, height: 4), CGRect(x: 6, y: 0, width: 2, height: 4),
                                        CGRect(x: 8, y: 0, width: 2, height: 6)])
        #expect(lattice.restRects == [CGRect(x: 2, y: 4, width: 4, height: 6), CGRect(x: 6, y: 4, width: 2, height: 12),
                                      CGRect(x: 8, y: 6, width: 2, height: 10)])
        lattice.rebuildRects(pitch: 1)
        #expect(lattice.leaderRects.first == CGRect(x: 1, y: 0, width: 2, height: 2))
    }

    /// Whatever the figures, each column's rectangles cover exactly its dots.
    @Test func rectanglesCoverTheLitDotsAndNoOthers() {
        let whole = (0..<90).map { Double($0 * 37 % 101) / 100 }
        let app = (0..<70).map { Double($0 * 17 % 61) / 100 }
        var lattice = LatticeColumns()
        lattice.update(total: history(whole), leader: history(app), top: 0.75, pitch: 5.5) { $0 }
        for column in 0..<lattice.columns {
            for row in 0..<lattice.rows {
                let centre = CGPoint(x: (Double(column) + 0.5) * 5.5, y: (Double(row) + 0.5) * 5.5)
                #expect(lattice.leaderRects.contains { $0.contains(centre) } == (row < lattice.leader[column]))
                #expect(lattice.restRects.contains { $0.contains(centre) }
                    == (row >= lattice.leader[column] && row < lattice.total[column]))
            }
        }
    }

    @Test func moreRowsRedrawTheSameLoad() {
        var lattice = LatticeColumns(columns: 1, rows: 10)
        lattice.update(total: history([0.5]), leader: nil as History<Double>?, top: 1, pitch: 1) { $0 }
        lattice.update(total: history([0.5]), leader: nil as History<Double>?, top: 1, rows: 40, pitch: 1) { $0 }
        #expect(lattice.rows == 40 && lattice.total == [20])
    }
}

struct LatticeAxisTests {
    @Test(arguments: [(0.75, 0.5), (0.25, 0.1), (1, 0.5), (0.5, 0.25), (0.2, 0.1), (0.1, 0.05)])
    func theMiddleLabelIsARoundStep(top: Double, middle: Double) {
        #expect(abs(LatticeAxis.middle(top: top) - middle) < 1e-9)
    }

    @Test func timesFollowTheSamplingInterval() {
        let second = LatticeAxis.times(columns: 120, interval: 1)
        #expect(second.start == "2 min ago" && second.middle == "1 min")
        let slow = LatticeAxis.times(columns: 120, interval: 5)
        #expect(slow.start == "10 min ago" && slow.middle == "5 min")
        let fast = LatticeAxis.times(columns: 120, interval: 0.5)
        #expect(fast.start == "1 min ago" && fast.middle == "30 s")
    }
}

struct EndLabelsTests {
    private static let height = 198.0
    private static let line = 15.0

    private func labels(total: Double?, leader: Double?, top: Double = 0.75, height: Double = height,
                        previous: EndLabels? = nil) -> EndLabels {
        func level(_ share: Double) -> Double { height * (1 - share / top) }
        return EndLabels(height: height, line: Self.line, middleLevel: level(LatticeAxis.middle(top: top)),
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
