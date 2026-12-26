/// How the Overview's last band sets out this Mac's volumes. One has a line
/// to itself. More stand in the columns of the resources over them, so
/// storage stays one band; past the fourth, the last column adds up the rest.
public struct StorageBand: Equatable, Sendable {
    static let mostCells = 4
    /// With one volume, or none found.
    public static let lineHeight = 42.0
    /// From one row of columns to the next, on a page with room for two abreast.
    public static let rowPitch = 62.0

    /// Volumes with a place of their own, in the order given.
    public let shown: Int
    /// Volumes the last cell adds up.
    public let rest: Int
    public let columns: Int

    public init(volumes: Int, columns: Int) {
        let volumes = max(volumes, 0)
        self.columns = volumes > 1 ? max(columns, 1) : 1
        shown = volumes > Self.mostCells ? Self.mostCells - 1 : volumes
        rest = volumes - shown
    }

    public var isLine: Bool { shown + rest <= 1 }
    public var cells: Int { shown + (rest > 0 ? 1 : 0) }
    public var height: Double {
        isLine ? Self.lineHeight : 12 + Double((cells + columns - 1) / columns) * Self.rowPitch
    }

    /// The volumes without a place of their own as one: "3 more volumes",
    /// their space added up, and how many are low on it.
    public struct Rest: Equatable, Sendable {
        public let name: String
        public let used: UInt64
        public let total: UInt64
        public let low: Int

        public init?(_ volumes: some Sequence<VolumeInfo>) {
            var count = 0, used: UInt64 = 0, total: UInt64 = 0, low = 0
            for volume in volumes {
                count += 1
                used += volume.usedBytes
                total += volume.totalBytes
                if StorageGauge(volume, width: 0).isLow { low += 1 }
            }
            guard count > 0 else { return nil }
            name = "\(count) more \(count == 1 ? "volume" : "volumes")"
            (self.used, self.total, self.low) = (used, total, low)
        }

        public var available: UInt64 { total - min(used, total) }
    }
}
