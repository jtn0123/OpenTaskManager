import Testing
@testable import OTMKit

struct UsageLeadersTests {
    private typealias Leaders = UsageLeaders<String>

    private func leaders(count: Int = 3) -> Leaders { Leaders(count: count, floor: 1, step: 0.1) }

    private func usage(_ figures: KeyValuePairs<String, Double>) -> [(id: String, value: Double)] {
        figures.map { (id: $0.key, value: $0.value) }
    }

    @Test func theFirstSampleNamesTheMostInOrder() {
        var leaders = leaders()
        leaders.update(usage(["c": 3, "a": 14, "b": 6, "d": 2]), at: 0)
        #expect(leaders.entries.map(\.id) == ["a", "b", "c"])
        #expect(leaders.entries.map(\.value) == [14, 6, 3])
    }

    @Test func idleAppsAreNotNamed() {
        var leaders = leaders()
        leaders.update(usage(["a": 0.4, "b": 0, "c": .nan]), at: 0)
        #expect(leaders.entries.isEmpty)
        leaders.update(usage(["a": 5]), at: 1)
        #expect(leaders.entries.isEmpty, "one second isn't enough to go by")
        for time in 2...5 { leaders.update(usage(["a": 5]), at: Double(time)) }
        #expect(leaders.entries.map(\.id) == ["a"])
    }

    /// Two apps trading places every sample keep the names they had.
    @Test func aCloseRaceDoesNotFlicker() {
        var leaders = leaders()
        leaders.update(usage(["a": 10, "b": 9]), at: 0)
        var seen: Set<[String]> = []
        for time in 1...60 {
            let (first, second) = time.isMultiple(of: 2) ? (10.0, 9.0) : (9.0, 10.0)
            leaders.update(usage(["a": first, "b": second]), at: Double(time))
            seen.insert(leaders.entries.map(\.id))
        }
        #expect(seen == [["a", "b"]])
    }

    @Test func oneBusySampleTakesNobodysPlace() {
        var leaders = leaders()
        for time in 0..<10 { leaders.update(usage(["a": 10, "b": 1.5]), at: Double(time)) }
        leaders.update(usage(["a": 10, "b": 40]), at: 10)
        for time in 11..<20 {
            leaders.update(usage(["a": 10, "b": 1.5]), at: Double(time))
            #expect(leaders.entries.first?.id == "a")
        }
    }

    @Test func aLastingChangeIsTakenUpWithinSeconds() {
        var leaders = leaders()
        for time in 0..<10 { leaders.update(usage(["a": 10, "b": 5]), at: Double(time)) }
        var changed: Int?
        for time in 10..<30 {
            leaders.update(usage(["a": 5, "b": 20]), at: Double(time))
            if changed == nil, leaders.entries.first?.id == "b" { changed = time }
        }
        #expect(changed.map { (12...16).contains($0) } == true)
    }

    /// What's shown is always in order, so a smaller figure never leads a larger.
    @Test func figuresShownNeverContradictTheOrder() {
        var leaders = leaders()
        for time in 0..<300 {
            let figures = (0..<8).map { (id: "\($0)", value: Double(($0 * 37 + time * ($0 + 3)) % 23)) }
            leaders.update(figures, at: Double(time))
            #expect(leaders.entries.count <= 3)
            for (first, second) in zip(leaders.entries, leaders.entries.dropFirst()) {
                #expect(first.value >= second.value - 0.1 - 1e-9)
            }
        }
    }

    @Test func anAppThatQuitsGoesAtOnce() {
        var leaders = leaders()
        for time in 0..<5 { leaders.update(usage(["a": 10, "b": 5]), at: Double(time)) }
        leaders.update(usage(["b": 5]), at: 5)
        #expect(leaders.entries.map(\.id) == ["b"])
    }

    @Test func anAppThatGoesIdleIsLetGo() {
        var leaders = leaders()
        for time in 0..<5 { leaders.update(usage(["a": 10]), at: Double(time)) }
        for time in 5..<30 { leaders.update(usage(["a": 0]), at: Double(time)) }
        #expect(leaders.entries.isEmpty)
    }

    /// Averaging goes by time, so a faster update speed isn't jumpier.
    @Test func smoothingDoesNotDependOnTheUpdateSpeed() throws {
        func value(step: Double) throws -> Double {
            var leaders = leaders()
            leaders.update(usage(["a": 10]), at: 0)
            for time in stride(from: step, through: 4, by: step) { leaders.update(usage(["a": 20]), at: time) }
            return try #require(leaders.entries.first).value
        }
        #expect(abs(try value(step: 0.5) - value(step: 2)) < 1e-9)
        #expect(try value(step: 1) > 17 && value(step: 1) < 20)
    }

    @Test func theSameSampleCountsOnce() {
        var leaders = leaders()
        leaders.update(usage(["a": 10]), at: 1)
        leaders.update(usage(["a": 90]), at: 1)
        #expect(leaders.entries.map(\.value) == [10])
    }

    @Test func resettingStartsAgain() {
        var leaders = leaders(count: 1)
        leaders.update(usage(["a": 10, "b": 5]), at: 1)
        #expect(leaders.entries.map(\.id) == ["a"])
        leaders.reset()
        #expect(leaders.entries.isEmpty && leaders.count == 1)
        leaders.update(usage(["b": 5]), at: 1)
        #expect(leaders.entries.map(\.id) == ["b"], "the first sample after counts at once")
    }

    /// The figures shown are the latest, unless they'd contradict the order.
    @Test(arguments: [
        ([20.0, 5, 3], [20.0, 5, 3]), ([20, 3, 5], [20, 6, 4]), ([20, 5, 0], [20, 6, 4]),
        ([5, 8, 3], [10, 6, 4]), ([0, 0, 0], [10, 6, 4]), ([5.5, 3, 5], [10, 6, 4])
    ])
    func theLatestFiguresKeepTheOrder(now: [Double], shown: [Double]) {
        var leaders = leaders()
        leaders.update(usage(["a": 10, "b": 6, "c": 4]), at: 0)
        let latest = Dictionary(uniqueKeysWithValues: zip(["a", "b", "c"], now))
        #expect(leaders.latest { latest[$0] }.map(\.value) == shown)
        #expect(leaders.latest { _ in nil } == leaders.entries)
    }

    /// Two level apps in the lesser places never put the first on its average,
    /// which would then differ from the history's label beside it.
    @Test func levelLesserAppsLeaveTheFirstAsRead() {
        var leaders = leaders()
        leaders.update(usage(["a": 30, "b": 5.1, "c": 5.06]), at: 0)
        leaders.update(usage(["a": 30, "b": 5.1, "c": 5.25]), at: 1)
        #expect(leaders.entries.map(\.id) == ["a", "b", "c"])
        let averages = leaders.entries.map(\.value)
        #expect(averages[1] < averages[2], "level, so they keep their places")
        let latest = ["a": 9.0, "b": 0, "c": 5]
        #expect(leaders.latest { latest[$0] }.map(\.value) == [9, averages[1], averages[2]])
    }

    /// The least worth naming is the same load whichever scale is picked.
    @Test func cpuLeadersFollowTheScale() {
        let whole = UsageLeaders<String>.cpu(CPUScale(relativeToSystem: true, logicalCores: 18))
        let perCore = UsageLeaders<String>.cpu(CPUScale(relativeToSystem: false, logicalCores: 18))
        #expect(whole.floor == 9 && perCore.floor == 9)
        #expect(abs(whole.step - 1.8) < 1e-9 && perCore.step == 0.1)
    }
}
