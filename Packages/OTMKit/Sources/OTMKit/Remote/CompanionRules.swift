import Foundation

/// When a phone's request should wait for a newer sample. Nothing is published
/// while no window or phone is watching, so the last snapshot can be hours old.
public enum CompanionFreshness {
    /// The longest a request waits. Well inside the phone's own 10 s limit.
    public static let maximumWait: TimeInterval = 3

    /// A sample's age by this Mac's clock, never negative after a clock change.
    public static func age(of timestamp: Date, now: Date = Date()) -> TimeInterval {
        max(now.timeIntervalSince(timestamp), 0)
    }

    /// One missed update is ordinary; more means sampling had stopped.
    public static func isStale(age: TimeInterval, interval: TimeInterval) -> Bool {
        age > max(interval, 0) * 2 + 1
    }
}

/// Whether the process a phone named is the one with that PID now.
public enum CompanionProcessCheck: Sendable, Equatable {
    case same(ProcessIdentity)
    /// It ended, or its PID now belongs to something else.
    case gone
    /// Without a start time on both sides a reused PID looks just the same.
    case unverified

    /// `ps` gives start times to the second, so nearly equal ones match.
    static let toleranceMs: Int64 = 2_000

    public init(live: ProcessIdentity?, startTimeMs: Int64?) {
        guard let live else {
            self = .gone
            return
        }
        guard let startTimeMs, let started = live.startTime else {
            self = .unverified
            return
        }
        let liveMs = Int64((started.timeIntervalSince1970 * 1000).rounded())
        let (difference, overflow) = liveMs.subtractingReportingOverflow(startTimeMs)
        self = !overflow && difference.magnitude <= Self.toleranceMs.magnitude ? .same(live) : .gone
    }

    /// Why a request about the process was refused.
    public func refusal(pid: Int32) -> String {
        switch self {
        case .same: ""
        case .gone: "Process \(pid) is no longer running or its PID was reused."
        case .unverified: "Can't confirm PID \(pid) is still the same process, because its start time isn't known."
        }
    }
}

/// How long to wait before listening again after the listener failed.
public enum CompanionListenerRetry {
    static let delays: [TimeInterval] = [2, 5, 15, 30, 60]

    /// `attempt` counts from 0; the last delay repeats.
    public static func delay(attempt: Int) -> TimeInterval {
        delays[min(max(attempt, 0), delays.count - 1)]
    }
}

/// Who holds the server's connections. Opening one costs a stranger nothing, so
/// one address can't have them all, and when they run out the one that has
/// waited longest without an authorized request gives way.
struct CompanionConnectionSlots<ID: Hashable & Sendable>: Sendable {
    enum Admission: Equatable, Sendable {
        case admitted
        /// Admitted, and this older connection must be closed.
        case replacing(ID)
        case refused
    }

    private struct Slot {
        let id: ID
        let peer: String
        var isServing = false
    }

    private let total: Int
    private let perPeer: Int
    /// Oldest first.
    private var slots: [Slot] = []

    init(total: Int = 32, perPeer: Int = 12) {
        self.total = total
        self.perPeer = perPeer
    }

    var count: Int { slots.count }

    mutating func admit(_ id: ID, peer: String) -> Admission {
        let peerIsFull = slots.count { $0.peer == peer } >= perPeer
        guard peerIsFull || slots.count >= total else {
            slots.append(Slot(id: id, peer: peer))
            return .admitted
        }
        guard let waiting = slots.firstIndex(where: { !$0.isServing && (!peerIsFull || $0.peer == peer) }) else { return .refused }
        let replaced = slots.remove(at: waiting).id
        slots.append(Slot(id: id, peer: peer))
        return .replacing(replaced)
    }

    /// Its request was authorized, so it keeps its place until it's answered.
    mutating func serve(_ id: ID) {
        guard let index = slots.firstIndex(where: { $0.id == id }) else { return }
        slots[index].isServing = true
    }

    mutating func remove(_ id: ID) {
        slots.removeAll { $0.id == id }
    }

    mutating func removeAll() {
        slots.removeAll()
    }
}

public extension CompanionHistoryEvent {
    /// An ending action's detail is stored as JSON for the recorder; the phone
    /// gets the same words as the History page.
    init(_ event: HistoryEvent) {
        let detail = switch event.kind {
        case .endedByApp: event.endAction.map { "PID \($0.identity.pid) · \($0.words)" } ?? ""
        default: event.detail
        }
        self.init(
            timestampMs: Int64((event.time.timeIntervalSince1970 * 1000).rounded()),
            kind: event.kind.rawValue,
            name: event.name,
            detail: detail
        )
    }
}
