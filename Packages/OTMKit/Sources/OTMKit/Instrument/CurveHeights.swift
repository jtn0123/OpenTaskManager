/// How high a chart's curve stands at each sample, in points.
///
/// Both run for every point each sample, so they're while loops over
/// pointers, as `GraphMath.monotoneTangents` explains.
public enum CurveHeights {
    /// The newest `points` of `values` at `zero` plus `unit` points for each unit of value, kept
    /// within `reach` points of zero. A negative `unit` hangs them under zero. One that isn't finite
    /// stands at the least of `reach`.
    public static func heights(_ values: [Double], last points: Int, zero: Double, unit: Double, reach: ClosedRange<Double>) -> [Double] {
        let count = min(values.count, max(points, 0)), away: Double = unit < 0 ? -1 : 1
        let (least, most) = (reach.lowerBound, reach.upperBound)
        var heights = [Double](repeating: zero, count: count)
        // Both arrays stay borrowed here; the newest `count` of the values and all of the heights are inside them.
        values.withUnsafeBufferPointer { valueBuffer in
            heights.withUnsafeMutableBufferPointer { heightBuffer in
                guard let value = valueBuffer.baseAddress, let height = heightBuffer.baseAddress else { return }
                let offset = valueBuffer.count - count
                var index = 0
                while index < count {
                    let reading = unsafe value[offset + index] * unit * away
                    let distance = reading.isFinite ? reading : 0
                    unsafe height[index] = zero + away * (distance < least ? least : distance > most ? most : distance)
                    index += 1
                }
            }
        }
        return heights
    }

    /// The newest `points` of `values`, each taken with the two samples before it: a quarter, a half
    /// and a quarter. For a chart whose samples stand closer than an eye can part, where every
    /// flicker would be a tooth. Only samples already in count, so a point never changes once it's
    /// drawn and the curve glides on without a jump; it follows a change a sample late.
    public static func smoothed(_ values: [Double], last points: Int) -> [Double] {
        let count = min(values.count, max(points, 0))
        var result = [Double](repeating: 0, count: count)
        // Both arrays stay borrowed here; the samples before one are looked up only where there are any.
        values.withUnsafeBufferPointer { valueBuffer in
            result.withUnsafeMutableBufferPointer { resultBuffer in
                guard let value = valueBuffer.baseAddress, let smooth = resultBuffer.baseAddress else { return }
                let offset = valueBuffer.count - count
                var index = 0
                while index < count {
                    let at = offset + index
                    let newest = unsafe value[at], before = unsafe value[at > 0 ? at - 1 : 0], first = unsafe value[at > 1 ? at - 2 : 0]
                    unsafe smooth[index] = (newest.isFinite ? newest : 0) / 4 + (before.isFinite ? before : 0) / 2 + (first.isFinite ? first : 0) / 4
                    index += 1
                }
            }
        }
        return result
    }
}
