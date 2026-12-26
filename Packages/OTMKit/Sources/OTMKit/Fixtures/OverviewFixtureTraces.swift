#if DEBUG
import Foundation

/// Two minutes of made-up load, the same on every run, for `OverviewFixture`:
/// seeded wander round joined-up levels, easing onto the figures the page
/// reads now. The CPU's total is built from its apps', so they agree.
struct OverviewFixtureTraces {
    static let samples = 120
    /// Where the CPU peaks, 56 seconds before now.
    static let peak = 63

    /// Shares of the whole CPU, in percent.
    let apps: [String: [Double]]
    let cpu: [Double]
    let gpu: [Double]
    let watts: [Double]
    /// Megabytes a second.
    let diskRead: [Double]
    let diskWrite: [Double]
    let received: [Double]
    let sent: [Double]

    init() {
        var apps = Self.apps
        let other = Shape(seed: 61, knots: [(0, 1), (119, 0.8)], noise: 0.3, end: 0.8, floor: 0.4).values
        // The compiler makes the spike: whatever it takes to bring the total to 61%, and clear of the samples beside it.
        var compiler = apps["swift-frontend"] ?? []
        // Always in one order: sums of the same figures in another differ in their last digits.
        let names = apps.keys.sorted()
        let rest = names.filter { $0 != "swift-frontend" }.reduce(0) { $0 + (apps[$1]?[Self.peak] ?? 0) }
        compiler[Self.peak] = 61 - rest - other[Self.peak]
        for (offset, clear) in [(-2, 5.0), (-1, 2.4), (1, 2.4), (2, 5)] {
            let index = Self.peak + offset
            compiler[index] = min(compiler[index], compiler[Self.peak] - clear)
        }
        apps["swift-frontend"] = compiler
        apps["Everything else"] = other
        self.apps = apps
        let histories = names.compactMap { apps[$0] } + [other]
        let cpu = (0..<Self.samples).map { index in histories.reduce(0) { $0 + $1[index] } }
        let gpu = Shape(seed: 71, knots: [(0, 14), (16, 15), (21, 38), (30, 34), (36, 18), (88, 15), (95, 27), (104, 24), (119, 21)],
                        noise: 6, end: 22, floor: 5).values
        self.cpu = cpu
        self.gpu = gpu
        var random = SeededRandom(79)
        let watts = cpu.indices.map { 7.6 + cpu[$0] * 0.3 + gpu[$0] * 0.2 + random.next() * 2.6 }
        let shift = 21.4 - (watts.last ?? 0)
        self.watts = watts.map { $0 + shift }
        diskRead = Shape(seed: 83, knots: [(0, 4), (18, 5), (22, 22), (28, 6), (48, 5), (53, 30), (62, 31), (70, 17), (80, 12), (96, 17), (119, 25)],
                         noise: 7, end: 25.6, floor: 0.6).values
        diskWrite = Shape(seed: 89, knots: [(0, 2), (50, 2), (58, 14), (68, 17), (76, 6), (119, 7)], noise: 4, end: 8, floor: 0.4).values
        received = Shape(seed: 97, knots: [(0, 0.7), (90, 0.8), (94, 6.2), (104, 5.6), (110, 3.6), (119, 4.4)],
                         noise: 1.1, end: 4.6, floor: 0.1).values
        sent = Shape(seed: 101, knots: [(0, 0.5), (92, 0.5), (96, 1.5), (119, 1.1)], noise: 0.4, end: 1.1, floor: 0.1).values
    }

    private static var apps: [String: [Double]] {
        [
            "Xcode": Shape(seed: 11, knots: [(0, 9), (12, 8), (20, 12), (34, 9.5), (46, 10.5), (53, 15), (64, 18.5), (74, 14.5), (84, 11),
                                             (96, 14), (106, 11.5), (119, 13.5)], noise: 3.6, end: 14.2, floor: 5).values,
            "Android Emulator": Shape(seed: 23, knots: [(0, 5.8), (15, 6), (20, 13), (27, 12), (34, 6), (119, 6)],
                                      noise: 1.6, end: 6.1, floor: 3).values,
            "swift-frontend": Shape(seed: 31, knots: [(0, 0), (51, 0), (52, 4), (56, 9), (59, 24), (62, 31), (64, 31), (67, 20), (70, 6),
                                                      (76, 4), (119, 3.4)], noise: 1.3, end: 3.4, floor: 0).values,
            "WindowServer": Shape(seed: 41, knots: [(0, 1.6), (119, 1.6)], noise: 0.7, end: 1.6, floor: 0.7).values,
            "Safari": Shape(seed: 43, knots: [(0, 0.9), (92, 0.9), (95, 8), (102, 6.8), (107, 1.1), (119, 1.1)],
                            noise: 0.5, end: 1.1, floor: 0.6).values,
            "OpenTaskManager": Shape(seed: 47, knots: [(0, 0.4), (119, 0.4)], noise: 0.08, end: 0.4, floor: 0.3).values,
            "Spotlight": Shape(seed: 53, knots: [(0, 0.2), (35, 0.2), (39, 8), (44, 6), (49, 0.3), (119, 0.3)],
                               noise: 0.2, end: 0.3, floor: 0.1).values,
            "mds_stores": Shape(seed: 59, knots: [(0, 0.1), (37, 0.1), (41, 9), (46, 8), (50, 0.1), (119, 0.1)],
                                noise: 0.25, end: 0.1, floor: 0.05).values,
        ]
    }

    /// Levels by sample joined up, with noise that wanders and settles onto
    /// `end` over the last few samples. A level of 0 is an app not running.
    struct Shape {
        let values: [Double]

        init(seed: UInt32, knots: [(at: Int, level: Double)], noise: Double, end: Double, floor: Double) {
            var random = SeededRandom(seed)
            var wander = 0.0
            let count = OverviewFixtureTraces.samples
            var values = (0..<count).map { index in
                let knot = knots.indices.dropLast().last { $0 == 0 || index > knots[$0].at } ?? 0
                let (from, to) = (knots[knot], knots[knot + 1])
                let level = from.level + (to.level - from.level) * min(1, Double(index - from.at) / Double(to.at - from.at))
                wander += -wander * 0.35 + (random.next() - 0.5) * noise
                return level == 0 ? 0 : max(floor, level + wander + (random.next() - 0.5) * noise * 0.8)
            }
            let short = end - (values.last ?? 0)
            let settling = count - 9
            for index in (settling + 1)..<count {
                values[index] = max(floor, values[index] + short * pow(Double(index - settling) / 8, 0.8))
            }
            self.values = values
        }
    }

    /// A small generator (mulberry32) that gives one sequence for a seed, on
    /// any Mac: `SystemRandomNumberGenerator` takes none.
    struct SeededRandom {
        private var state: UInt32

        init(_ seed: UInt32) { state = seed }

        /// 0 to just under 1.
        mutating func next() -> Double {
            state &+= 0x6D2B_79F5
            var mixed = (state ^ state >> 15) &* (1 | state)
            mixed = (mixed &+ (mixed ^ mixed >> 7) &* (61 | mixed)) ^ mixed
            return Double(mixed ^ mixed >> 14) / 4_294_967_296
        }
    }
}
#endif
