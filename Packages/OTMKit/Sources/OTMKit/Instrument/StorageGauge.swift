/// A volume's row of cells on the Overview.
public struct StorageGauge: Equatable, Sendable {
    /// Over this share used, a volume is low on space. The Overview's attention ink
    /// is for what needs attention now, so it waits for what the storage
    /// bars show in red.
    public static let lowSpace = 0.9
    static let leastPitch = 4.0

    public let cells: Int
    public let used: Int
    public let isLow: Bool

    /// A hundred cells, a hundredth of the volume each, or fifty where
    /// they'd run together. Anything used lights one, and one stays dark
    /// while there's any room left.
    public init(used: UInt64, total: UInt64, width: Double) {
        cells = width / 100 >= Self.leastPitch ? 100 : 50
        guard total > 0 else {
            (self.used, isLow) = (0, false)
            return
        }
        let share = min(Double(used) / Double(total), 1)
        self.used = CellShares.allocate([share, 1 - share], cells: cells)[0]
        isLow = share > Self.lowSpace
    }

    public init(_ volume: VolumeInfo, width: Double) {
        self.init(used: volume.usedBytes, total: volume.totalBytes, width: width)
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
