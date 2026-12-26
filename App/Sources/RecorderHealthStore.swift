import Foundation
import Observation

/// Tracks live flight-recorder write health so automatic recording failures
/// surface cleanly in History without repeated modal dialogs, and clear as
/// soon as a subsequent write succeeds.
@Observable
@MainActor
final class RecorderHealthStore {
    private(set) var isAvailable: Bool
    private(set) var lastSuccessAt: Date?
    private(set) var lastFailure: String?
    private(set) var lastFailureAt: Date?
    private(set) var consecutiveFailures = 0

    init(isAvailable: Bool = true) {
        self.isAvailable = isAvailable
    }

    func recordSuccess(at date: Date = Date()) {
        isAvailable = true
        lastSuccessAt = date
        lastFailure = nil
        consecutiveFailures = 0
    }

    func recordFailure(_ error: any Error, at date: Date = Date()) {
        lastFailure = error.localizedDescription
        lastFailureAt = date
        consecutiveFailures += 1
    }
}
