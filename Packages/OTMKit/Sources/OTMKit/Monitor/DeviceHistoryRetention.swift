import Foundation

/// Tracks last-seen tick numbers for dynamic device IDs (external drives,
/// GPUs, transient VPN/network interfaces) so departed live histories expire
/// after a bounded grace period instead of accumulating indefinitely.
public struct DeviceHistoryRetention: Sendable, Equatable {
    public let graceTicks: Int
    private var tick = 0
    private var lastSeen: [String: Int] = [:]

    public init(graceTicks: Int = 120) {
        self.graceTicks = max(graceTicks, 1)
    }

    /// Marks `activeIDs` present on the current tick and returns any previously
    /// tracked IDs that have been absent for more than `graceTicks`.
    @discardableResult
    public mutating func advance(activeIDs: some Sequence<String>) -> [String] {
        tick += 1
        for id in activeIDs {
            lastSeen[id] = tick
        }
        var expired: [String] = []
        for (id, seenAt) in lastSeen where tick - seenAt > graceTicks {
            expired.append(id)
        }
        for id in expired {
            lastSeen.removeValue(forKey: id)
        }
        return expired
    }

    public mutating func reset() {
        tick = 0
        lastSeen.removeAll()
    }
}
