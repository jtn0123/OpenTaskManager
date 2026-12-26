import CoreGraphics

/// Where the note on a peak stands in the CPU history: beside it, joined by a
/// hairline, on dots that aren't lit. In points from the lattice's top left.
public struct PeakNotePlacement: Equatable, Sendable {
    public enum Side: Sendable, Equatable { case left, right }

    /// Which of the wordings offered fits, the fullest that does.
    public let wording: Int
    public let side: Side
    /// The text's box. Its unlit dots are to be left out, so it stands on
    /// plain glass.
    public let frame: CGRect
    /// The hairline from the peak to the text: straight across where the
    /// dots beside the peak are dark, up and across where they aren't.
    public let line: [CGPoint]

    /// Dots between the peak and the note beside it, and beside a raised one.
    private static let reach = 6.0
    private static let raisedReach = 2.5
    /// Rows a note may be raised over its peak before it reads as another's.
    private static let mostRaised = 9

    /// The first place that fits, or nil for no note: level with the peak on
    /// either side, then a little over it, with the shorter wordings tried
    /// only when a longer one has nowhere to go. A note stays on `previous`'s
    /// side while it fits there, so it doesn't hop as the history steps.
    ///
    /// `widths` are the wordings' widths, a line of which is `lineHeight` tall.
    public static func place(peak column: Int, on lattice: Lattice, widths: [Double], lineHeight: Double,
                             previous: Side? = nil) -> PeakNotePlacement? {
        guard lattice.lit.indices.contains(column), lattice.lit[column] > 0, lattice.pitch > 0 else { return nil }
        let sides: [Side] = previous == .left ? [.left, .right] : [.right, .left]
        for (wording, width) in widths.enumerated() {
            let size = CGSize(width: width, height: lineHeight)
            for side in sides {
                if let place = lattice.note(wording, size, at: column, side: side, raised: nil) { return place }
                for raised in 1...mostRaised {
                    if let place = lattice.note(wording, size, at: column, side: side, raised: raised) { return place }
                }
            }
        }
        return nil
    }

    /// The dots a note has to stand clear of.
    public struct Lattice: Sendable {
        /// Each column's lit dots, `LatticeColumns.total`.
        let lit: [Int]
        let rows: Int
        let pitch: Double

        public init(lit: [Int], rows: Int, pitch: Double) {
            self.lit = lit
            self.rows = rows
            self.pitch = pitch
        }

        fileprivate func note(_ wording: Int, _ size: CGSize, at column: Int, side: Side, raised: Int?) -> PeakNotePlacement? {
            let peakTop = Double(rows - lit[column]) * pitch
            let centre = (Double(column) + 0.5) * pitch
            let level = peakTop + pitch / 2 - Double(raised ?? 0) * pitch
            let away: Double = side == .right ? 1 : -1
            // Half a dot out from the peak's own, then as far as the text.
            let edge = centre + away * ((raised == nil ? reach : raisedReach) + 0.5) * pitch
            let frame = CGRect(x: side == .right ? edge : edge - size.width, y: level - size.height / 2,
                               width: size.width, height: size.height)
            guard frame.minX >= 0, frame.minY >= 0, frame.maxX <= Double(lit.count) * pitch else { return nil }
            let near = raised == nil ? column + Int(away) * 2 : column
            guard isDark(from: side == .right ? near : Int(frame.minX / pitch),
                         to: side == .right ? Int((frame.maxX / pitch).rounded(.up)) - 1 : near, above: frame.maxY) else { return nil }
            let end = CGPoint(x: edge - away * pitch, y: level)
            let line = raised == nil ? [CGPoint(x: centre + away * 1.2 * pitch, y: level), end]
                : [CGPoint(x: centre, y: peakTop - pitch / 2), CGPoint(x: centre, y: level), end]
            return PeakNotePlacement(wording: wording, side: side, frame: frame, line: line)
        }

        /// Whether no column in the stretch lights a dot at or over `bottom`.
        private func isDark(from first: Int, to last: Int, above bottom: Double) -> Bool {
            guard first <= last, first >= 0, last < lit.count else { return false }
            return lit[first...last].allSatisfy { Double(rows - $0) * pitch >= bottom - 1e-9 }
        }
    }
}
