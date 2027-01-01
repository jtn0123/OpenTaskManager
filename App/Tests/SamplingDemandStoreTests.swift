import OTMKit
import Testing

@MainActor
struct SamplingDemandStoreTests {
    nonisolated private static let sources: [SamplingDemand.Source] = [.sensors, .restrictedProcesses, .users, .sensorTable, .menuBarIcon]

    @Test(arguments: sources)
    func overlappingConsumersReleaseOnlyTheirOwnCount(source: SamplingDemand.Source) {
        let store = SamplingDemandStore()
        #expect(!store.contains(source))
        store.add(source)
        store.add(source)
        store.remove(source)
        #expect(store.contains(source))
        store.remove(source)
        #expect(!store.contains(source))
        store.remove(source)
        store.add(source)
        #expect(store.contains(source))
        store.remove(source)
        #expect(!store.contains(source))
    }

    @Test func sourcesAndStoreInstancesStayIndependent() {
        let first = SamplingDemandStore()
        let second = SamplingDemandStore()
        for source in Self.sources { first.add(source) }
        first.remove(.sensors)
        #expect(!first.contains(.sensors))
        for source in Self.sources {
            #expect(first.contains(source) == (source != .sensors))
            #expect(!second.contains(source))
        }
    }

    /// Only `-assumeVisible YES` makes a covered window count: the tests build for debug, as the flag needs.
    @Test func assumingVisibilityCountsACoveredWindow() {
        let usual = SamplingDemandStore(arguments: [:])
        let assuming = SamplingDemandStore(arguments: ["assumeVisible": "YES"])
        let refused = SamplingDemandStore(arguments: ["assumeVisible": "NO"])
        #expect(!usual.countsWindow(unoccluded: false))
        #expect(!refused.countsWindow(unoccluded: false))
        #expect(usual.countsWindow(unoccluded: true))
        #expect(assuming.countsWindow(unoccluded: false))
        // Whatever this Mac's display is doing; still nothing without a window to count.
        #expect(assuming.displayIsAwake)
        #expect(!assuming.hasVisibleWindow)
        assuming.add(.window)
        #expect(assuming.hasVisibleWindow)
    }
}
