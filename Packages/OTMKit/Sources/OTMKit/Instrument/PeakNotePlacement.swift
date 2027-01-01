import CoreGraphics

/// Where the note on a peak stands in the CPU history: beside it, joined by a
/// hairline, clear of the curve. In points from the history's top left.
public struct PeakNotePlacement: Equatable, Sendable {
    public enum Side: Sendable, Equatable { case left, right }

    /// Which of the wordings offered fits, the fullest that does.
    public let wording: Int
    public let side: Side
    /// The peak itself, on the curve.
    public let peak: CGPoint
    /// The text's box.
    public let frame: CGRect
    /// The hairline from the peak to the text: straight across where the
    /// curve falls away beside the peak, up and across where it doesn't.
    public let line: [CGPoint]

    /// Samples between the peak and the note beside it, and beside a raised one.
    private static let reach = 6.0
    private static let raisedReach = 3.0
    /// Samples' widths a note may be raised over its peak before it reads as another's.
    private static let mostRaised = 9
    /// Glass between the note and the curve's own line.
    static let clearance = 2.0

    /// The first place that fits, or nil for no note: level with the peak on
    /// either side, then a little over it, with the shorter wordings tried
    /// only when a longer one has nowhere to go. A note stays on `previous`'s
    /// side while it fits there, so it doesn't hop as the history moves on.
    ///
    /// `widths` are the wordings' widths, a line of which is `lineHeight` tall.
    public static func place(peak index: Int, on curve: Curve, widths: [Double], lineHeight: Double,
                             previous: Side? = nil) -> PeakNotePlacement? {
        guard curve.heights.indices.contains(index), curve.heights[index] > 0, curve.step > 0 else { return nil }
        let sides: [Side] = previous == .left ? [.left, .right] : [.right, .left]
        for (wording, width) in widths.enumerated() {
            let size = CGSize(width: width, height: lineHeight)
            for side in sides {
                for raised in 0...mostRaised {
                    if let place = curve.note(wording, size, at: index, side: side, raised: raised) { return place }
                }
            }
        }
        return nil
    }

    /// The curve a note has to stand clear of. Between two samples it never
    /// passes either of them (`GraphMath.monotoneTangents`).
    public struct Curve: Sendable {
        /// Each sample's height over the foot, oldest first, 0 where there's none.
        let heights: [Double]
        /// The whole history's height.
        let height: Double
        /// From one sample to the next, the first at the left edge and the last at the right.
        let step: Double

        public init(heights: [Double], height: Double, step: Double) {
            self.heights = heights
            self.height = height
            self.step = step
        }

        fileprivate func note(_ wording: Int, _ size: CGSize, at index: Int, side: Side, raised: Int) -> PeakNotePlacement? {
            let peak = CGPoint(x: Double(index) * step, y: height - heights[index])
            let level = peak.y - Double(raised) * step
            let away: Double = side == .right ? 1 : -1
            let edge = peak.x + away * (raised == 0 ? reach : raisedReach) * step
            let frame = CGRect(x: side == .right ? edge : edge - size.width, y: level - size.height / 2,
                               width: size.width, height: size.height)
            // A step short of the right edge: the glide starts that much further right.
            guard frame.minX >= 0, frame.minY >= 0, frame.maxX <= Double(heights.count - 2) * step else { return nil }
            let near = raised == 0 ? index + Int(away) * 2 : index
            guard isClear(from: side == .right ? near : Int(frame.minX / step),
                          to: side == .right ? Int((frame.maxX / step).rounded(.up)) : near, above: frame.maxY + clearance) else { return nil }
            let end = CGPoint(x: edge - away * step, y: level)
            let line = raised == 0 ? [CGPoint(x: peak.x + away * 1.2 * step, y: level), end]
                : [CGPoint(x: peak.x, y: peak.y - step), CGPoint(x: peak.x, y: level), end]
            return PeakNotePlacement(wording: wording, side: side, peak: peak, frame: frame, line: line)
        }

        /// Whether no sample in the stretch reaches `bottom`.
        private func isClear(from first: Int, to last: Int, above bottom: Double) -> Bool {
            guard first <= last, first >= 0, last < heights.count else { return false }
            return heights[first...last].allSatisfy { height - $0 >= bottom - 1e-9 }
        }
    }
}
