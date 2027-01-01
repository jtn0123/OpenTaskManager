/// How the Overview's panel is divided at a width: the pitch of its dots, which is
/// also how far the CPU's history moves in a sample, and where its columns stand, every edge on a whole device pixel. All in
/// points from the glass's own left edge.
public struct InstrumentPageLayout: Equatable, Sendable {
    /// Under this much glass the bands stack: the verdict over its sentence,
    /// the CPU's figure over its history, cores over memory, four columns as
    /// two rows of two.
    public static let narrowWidth = 900.0
    /// Glass left of everything, and right of it.
    public static let leading = 16.0
    public static let trailing = 13.0
    /// Between columns, with a rule down its middle.
    public static let gutter = 33.0
    /// From the history to the labels at its right, and their room.
    public static let labelGap = 8.0
    static let labelRoom = 64.0
    /// The headline figure and the gap after it, in dots.
    public static let figureColumns = HeroGlyphs.columns + 6
    /// The pitch's bounds, and the glass it's set for, in dots.
    static let pitches = 4.0...7.5
    static let widthInDots = 191.0
    /// The history's height in pitches: the usual, the most and the least.
    public static let standardRows = 36
    static let mostRows = 52
    static let leastRows = 28

    public let width: Double
    public let scale: Double
    public let isNarrow: Bool
    /// From one of the history's samples to the next.
    public let pitch: Double
    /// The headline figure's: the history's own beside it, smaller above it.
    public let figurePitch: Double
    /// The verdict's.
    public let bannerPitch: Double

    public init(width: Double, scale: Double = 2) {
        self.width = width
        self.scale = max(scale, 1)
        isNarrow = width < Self.narrowWidth
        let pixel = 1 / self.scale
        let content = width - Self.leading - Self.trailing
        let columns = LoadCurves.samples + (isNarrow ? 0 : Self.figureColumns)
        // The widest that leaves the labels their room, however the width rounds.
        let widest = Self.floor((content - Self.labelGap - Self.labelRoom) / Double(columns), to: pixel)
        let wanted = isNarrow ? widest : ((width / Self.widthInDots) / pixel).rounded() * pixel
        // Smaller than the least pitch only where 120 columns don't fit at it.
        pitch = max(min(max(wanted, Self.pitches.lowerBound), Self.floor(Self.pitches.upperBound, to: pixel), widest), pixel)
        figurePitch = isNarrow ? min(pitch, Self.pitches.lowerBound) : pitch
        let room = isNarrow ? content : (content - Self.gutter) / 2
        let banner = isNarrow ? 6 : ((pitch * 6 / 5.5) / pixel).rounded() * pixel
        bannerPitch = max(min(banner, Self.floor(room / Double(InstrumentVerdict.mostColumns), to: pixel)), pixel)
    }

    /// The width between the margins.
    public var contentWidth: Double { max(width - Self.leading - Self.trailing, 0) }
    /// The history's left edge, after the figure where they stand side by side.
    public var historyStart: Double { Self.leading + (isNarrow ? 0 : Double(Self.figureColumns) * pitch) }
    public var historyEnd: Double { historyStart + Double(LoadCurves.samples) * pitch }
    /// Where the labels at the history's right start, and how wide they may be.
    public var labelStart: Double { historyEnd + Self.labelGap }
    public var labelWidth: Double { max(width - Self.trailing - labelStart, 0) }

    /// How many columns GPU, Power, Disk and Network stand in.
    public var resourceColumns: Int { isNarrow ? 2 : 4 }

    /// The left edge and width of the `index`th of `count` equal columns.
    public func column(_ index: Int, of count: Int) -> (start: Double, width: Double) {
        let count = max(count, 1)
        let each = (contentWidth - Self.gutter * Double(count - 1)) / Double(count)
        let start = snap(Self.leading + Double(index) * (each + Self.gutter))
        return (start, max(snap(Self.leading + Double(index) * (each + Self.gutter) + each) - start, 0))
    }

    /// The rule to the left of a column after the first.
    public func divider(before index: Int, of count: Int) -> Double {
        column(index, of: count).start - (Self.gutter / 2).rounded(.up)
    }

    /// The history's height, in pitches, when the window is `spare` points taller than the
    /// page: spare height goes to a taller one, up to a limit, and the rest of
    /// it is left as glass. A page a little too tall (`spare` under 0) takes
    /// rows away where that saves scrolling it, and otherwise none.
    public func historyRows(spare: Double) -> Int {
        guard spare.isFinite else { return Self.standardRows }
        if spare < 0 {
            let rows = Self.standardRows - Int(min(-spare / pitch, 1000).rounded(.up))
            return rows >= Self.leastRows ? rows : Self.standardRows
        }
        return min(Self.standardRows + Int(min(spare / pitch, 1000)), Self.mostRows)
    }

    /// `value` on a whole device pixel.
    public func snap(_ value: Double) -> Double { (value * scale).rounded() / scale }

    private static func floor(_ value: Double, to pixel: Double) -> Double {
        // A hair over, so 5.5 points of half-pixels aren't rounded down to 5.
        (max(value, 0) / pixel + 1e-6).rounded(.down) * pixel
    }
}
