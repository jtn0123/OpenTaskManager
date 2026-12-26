import AppKit
import OTMKit
import SwiftUI

/// A thin trace of the last two minutes. One series is a line over its
/// baseline. A second hangs under the same zero over a fuller wash, so the two
/// differ by form. It's drawn once a sample and doesn't glide; the stretch
/// before the first sample stays empty.
struct InstrumentTrace: NSViewRepresentable {
    static let height: CGFloat = 50

    /// The second series, and where zero stands for the two of them, as a
    /// share of the height (`PairedTraceScale`).
    struct Below {
        var values: [Double]
        var base: Double
    }

    /// Marks the sample the values end with; nothing is redrawn until it changes.
    var sample: TimeInterval
    /// Oldest first.
    var values: [Double]
    var below: Below?
    /// The value at the top. The second series is on the same scale.
    var top: Double
    /// Samples across the whole width.
    var capacity = LatticeColumns.samples
    @Environment(\.instrumentLook) private var look

    func makeNSView(context: Context) -> InstrumentTraceView { InstrumentTraceView() }

    func updateNSView(_ view: InstrumentTraceView, context: Context) {
        view.update(self, look: look)
    }

    func sizeThatFits(_ proposal: ProposedViewSize, nsView: InstrumentTraceView, context: Context) -> CGSize? {
        CGSize(width: proposal.replacingUnspecifiedDimensions().width, height: Self.height)
    }
}

final class InstrumentTraceView: InstrumentLayerView {
    private static let endDot: CGFloat = 5
    /// Glass between zero and either series of a pair.
    private static let gap: CGFloat = 2

    private var content: InstrumentTrace?
    private let rules = StillLayer.shape()
    private let zero = StillLayer.shape()
    private let wash = StillLayer.shape()
    private let secondWash = StillLayer.shape()
    private let line = StillLayer.shape()
    private let secondLine = StillLayer.shape()
    private let end = StillLayer.shape()

    override var parts: [CALayer] {
        for line in [line, secondLine] {
            line.fillColor = nil
            line.lineJoin = .round
            line.lineCap = .round
        }
        return [rules, wash, secondWash, zero, secondLine, line, end]
    }

    func update(_ new: InstrumentTrace, look: InstrumentLook) {
        let changed = new.sample != content?.sample || new.top != content?.top || new.capacity != content?.capacity
            || new.below?.base != content?.below?.base
        guard changed || look != self.look else { return }
        content = new
        updateLayers(look: look, changed: changed)
    }

    override func rebuild() {
        guard let content else { return }
        let ink = look.ink, width = bounds.width, height = bounds.height
        let pixel = hairline(1)
        // From the bottom, as layers are: zero stands on it for one series.
        let base = content.below.map { snap(height * (1 - $0.base)) } ?? 0
        let gap = content.below == nil ? 0 : Self.gap

        let edges = CGMutablePath()
        edges.addRect(CGRect(x: 0, y: height - pixel, width: width, height: pixel))
        if content.below != nil { edges.addRect(CGRect(x: 0, y: 0, width: width, height: pixel)) }
        rules.path = edges
        rules.fillColor = ink.rule.cgColor
        zero.path = CGPath(rect: CGRect(x: 0, y: base, width: width, height: pixel), transform: nil)
        zero.fillColor = (content.below == nil ? ink.mid : ink.rule).cgColor

        let scale = (height - base - gap) / max(content.top, .leastNonzeroMagnitude)
        let above = curve(content.values, from: base + gap, unit: scale, least: 0.4, capacity: content.capacity)
        line.path = above?.line
        line.strokeColor = ink.lit.cgColor
        line.lineWidth = 1.3
        wash.path = above?.area
        wash.fillColor = ink.lit.cgColor.copy(alpha: ink.traceFillOpacity)
        end.path = above.map { CGPath(ellipseIn: InstrumentBitmap.dot(x: $0.end.x, y: $0.end.y, diameter: Self.endDot), transform: nil) }
        end.fillColor = ink.lit.cgColor
        let under = content.below.flatMap {
            curve($0.values, from: base - gap + pixel, unit: -scale, least: 1, capacity: content.capacity)
        }
        secondLine.path = under?.line
        secondLine.strokeColor = ink.second.lit.cgColor
        secondLine.lineWidth = 1
        secondWash.path = under?.area
        secondWash.fillColor = ink.second.lit.cgColor.copy(alpha: ink.secondFillOpacity)
    }

    private struct Curve {
        let line: CGPath
        let area: CGPath
        let end: CGPoint
    }

    /// The newest `capacity` of `values` against `zero`, `unit` points up (or
    /// down) for each unit of value and `least` points at least.
    private func curve(_ values: [Double], from zero: CGFloat, unit: CGFloat, least: CGFloat, capacity: Int) -> Curve? {
        let count = min(values.count, capacity)
        guard count > 0, capacity > 1 else { return nil }
        // Room at the right for the end dot.
        let step = (bounds.width - 3) / CGFloat(capacity - 1), away: CGFloat = unit < 0 ? -1 : 1
        let line = CGMutablePath(), area = CGMutablePath()
        var point = CGPoint.zero
        let first = CGFloat(capacity - count) * step
        area.move(to: CGPoint(x: first, y: zero))
        // A while loop over a pointer, as `GraphMath.monotoneTangents` explains; the index stays inside the buffer.
        values.withUnsafeBufferPointer { buffer in
            guard let value = buffer.baseAddress else { return }
            let offset = buffer.count - count
            var index = 0
            while index < count {
                let reading = value[offset + index]
                let reach = reading.isFinite ? abs(CGFloat(reading) * unit) : 0
                point = CGPoint(x: first + CGFloat(index) * step, y: zero + away * max(reach, least))
                if index == 0 { line.move(to: point) } else { line.addLine(to: point) }
                area.addLine(to: point)
                index += 1
            }
        }
        area.addLine(to: CGPoint(x: point.x, y: zero))
        area.closeSubpath()
        return Curve(line: line, area: area, end: point)
    }
}
