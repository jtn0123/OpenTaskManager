import Foundation
import Testing

@Suite @MainActor struct RecorderHealthStoreTests {
    private struct DummyError: LocalizedError {
        let message: String
        var errorDescription: String? { message }
    }

    @Test func recordsFailuresAndRecoversOnNextSuccess() {
        let store = RecorderHealthStore(isAvailable: true)
        #expect(store.lastFailure == nil)
        #expect(store.consecutiveFailures == 0)

        let t1 = Date(timeIntervalSince1970: 1_700_000_000)
        store.recordFailure(DummyError(message: "disk full"), at: t1)
        #expect(store.lastFailure == "disk full")
        #expect(store.lastFailureAt == t1)
        #expect(store.consecutiveFailures == 1)

        store.recordFailure(DummyError(message: "still full"), at: t1.addingTimeInterval(10))
        #expect(store.consecutiveFailures == 2)

        let t2 = t1.addingTimeInterval(20)
        store.recordSuccess(at: t2)
        #expect(store.lastFailure == nil)
        #expect(store.consecutiveFailures == 0)
        #expect(store.lastSuccessAt == t2)
    }
}
