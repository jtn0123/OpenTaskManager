/// A volume's bar on the Overview.
public struct StorageGauge: Equatable, Sendable {
    /// Over this share used, a volume is low on space. The Overview's attention ink
    /// is for what needs attention now, so it waits for what the storage
    /// bars show in red.
    public static let lowSpace = 0.9
    /// Anything used shows at least this much of the bar, in points, and so does any room left.
    static let least = 3.0

    /// How full it is, from 0 to 1.
    public let share: Double
    public let isLow: Bool

    public init(used: UInt64, total: UInt64) {
        share = total > 0 ? min(Double(used) / Double(total), 1) : 0
        isLow = share > Self.lowSpace
    }

    public init(_ volume: VolumeInfo) {
        self.init(used: volume.usedBytes, total: volume.totalBytes)
    }

    /// How much of a bar `width` long is lit.
    public func lit(of width: Double) -> Double {
        guard share > 0, width > 2 * Self.least else { return share > 0 ? max(width, 0) * share : 0 }
        return share < 1 ? min(max(width * share, Self.least), width - Self.least) : width
    }

    /// The figures beside it, in the parts they're set in: the free space
    /// stands out from "588 GB used, " before it and " of 1 TB" after.
    public struct Words: Sendable, Equatable {
        public let used: String
        public let free: String
        public let total: String
        public var text: String { used + free + total }

        public init(_ volume: VolumeInfo) {
            self.init(used: volume.usedBytes, available: volume.availableBytes, total: volume.totalBytes)
        }

        public init(used: UInt64, available: UInt64, total: UInt64) {
            func size(_ bytes: UInt64) -> String { Format.compactBytes(Double(bytes), trimsWhole: true) }
            self.used = "\(size(used)) used, "
            free = "\(size(available)) free"
            self.total = " of \(size(total))"
        }
    }
}
