import CoreGraphics
import OTMKit

/// A series ready to turn into paths: each sample's height in points, and
/// the tangents of the curve through them. It passes through every sample and
/// never overshoots one (`GraphMath.monotoneTangents`). In `Double`, as
/// `GraphMath` works, so nothing is converted per point.
struct CurveTrace {
    let ys: [Double]
    let tangents: [Double]

    init(ys: [Double]) {
        self.ys = ys
        tangents = GraphMath.monotoneTangents(ys)
    }

    /// The newest sample's way from the one before, for a marker to glide along.
    var newestSegment: GraphMotionSegment? {
        let count = ys.count
        guard count > 1 else { return nil }
        return GraphMotionSegment(start: ys[count - 2], end: ys[count - 1], startTangent: tangents[count - 2], endTangent: tangents[count - 1])
    }

    /// The line along the samples, `step` apart from `firstX`, and the area
    /// between it and `floor`, or `below` for a stacked band.
    func paths(below: CurveTrace? = nil, floor: CGFloat = 0, firstX: CGFloat, step: CGFloat) -> (line: CGPath, area: CGPath) {
        let line = CGMutablePath()
        guard !ys.isEmpty else { return (line, line) }
        let lastX = firstX + CGFloat(ys.count - 1) * step
        line.move(to: CGPoint(x: firstX, y: CGFloat(ys[0])))
        append(to: line, firstX: firstX, step: step, reversed: false)

        let area = CGMutablePath()
        area.addPath(line)
        if let below, below.ys.count == ys.count {
            area.addLine(to: CGPoint(x: lastX, y: CGFloat(below.ys[below.ys.count - 1])))
            below.append(to: area, firstX: firstX, step: step, reversed: true)
        } else {
            area.addLine(to: CGPoint(x: lastX, y: floor))
            area.addLine(to: CGPoint(x: firstX, y: floor))
        }
        area.closeSubpath()
        return (line, area)
    }

    /// Cubic Bézier segments equivalent to the monotone Hermite curve.
    private func append(to path: CGMutablePath, firstX: CGFloat, step: CGFloat, reversed: Bool) {
        let count = ys.count
        guard count > 1, tangents.count == count else { return }
        let third = step / 3
        let direction: Double = reversed ? -1 : 1
        // A while loop over pointers, as in `init`.
        ys.withUnsafeBufferPointer { yBuffer in
            tangents.withUnsafeBufferPointer { tangentBuffer in
                guard let ys = yBuffer.baseAddress, let tangents = tangentBuffer.baseAddress else { return }
                var offset = 0
                while offset < count - 1 {
                    let index = reversed ? count - 1 - offset : offset
                    let next = reversed ? index - 1 : index + 1
                    let x = firstX + CGFloat(index) * step
                    let nextX = firstX + CGFloat(next) * step
                    path.addCurve(
                        to: CGPoint(x: nextX, y: CGFloat(ys[next])),
                        control1: CGPoint(x: x + CGFloat(direction) * third, y: CGFloat(ys[index] + direction * tangents[index] / 3)),
                        control2: CGPoint(x: nextX - CGFloat(direction) * third, y: CGFloat(ys[next] - direction * tangents[next] / 3))
                    )
                    offset += 1
                }
            }
        }
    }
}
