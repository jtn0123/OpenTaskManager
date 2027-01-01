import AppKit
import OTMKit
import SwiftUI

/// A thin trace of the last two minutes. One series is a line over its
/// baseline. A second hangs under the same zero over a fuller wash, so the two
/// differ by form. It's drawn once a sample and glides on to the next
/// (`GlidingCurves`); the stretch before the first sample stays empty.
///
/// Its samples stand a point or two apart, so each is drawn with the two before
/// it (`CurveHeights.smoothed`): a load's shape, not a tooth for every flicker.
/// The figures beside it are the samples' own.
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
    var capacity = LoadCurves.samples
    @Environment(\.instrumentLook) private var look

    func makeNSView(context: Context) -> InstrumentTraceView { InstrumentTraceView() }

    func updateNSView(_ view: InstrumentTraceView, context: Context) {
        view.update(self, look: look, interval: context.environment.sampleInterval, glides: context.environment.streamsGraphs)
    }

    func sizeThatFits(_ proposal: ProposedViewSize, nsView: InstrumentTraceView, context: Context) -> CGSize? {
        CGSize(width: proposal.replacingUnspecifiedDimensions().width, height: Self.height)
    }
}

final class InstrumentTraceView: InstrumentLayerView {
    private static let endDot: CGFloat = 6
    /// Glass between zero and either series of a pair.
    private static let gap: CGFloat = 2

    private var content: InstrumentTrace?
    private var interval: TimeInterval = 1
    private var glides = true
    /// A sample has come since the last drawing.
    private var isNewSample = false
    /// The top and zero's place the curves were last drawn to.
    private var drawnScale: (top: Double, base: Double)?
    private let rules = StillLayer.shape()
    private let zero = StillLayer.shape()
    private let curves = GlidingCurves()

    override var parts: [CALayer] { [rules, zero, curves.layer, curves.dots] }

    override func viewDidMoveToWindow() {
        super.viewDidMoveToWindow()
        curves.stop()
    }

    func update(_ new: InstrumentTrace, look: InstrumentLook, interval: TimeInterval, glides: Bool) {
        let changed = new.sample != content?.sample || new.top != content?.top || new.capacity != content?.capacity
            || new.below?.base != content?.below?.base || interval != self.interval || glides != self.glides
        guard changed || look != self.look else { return }
        isNewSample = content.map { $0.sample != new.sample } ?? false
        (content, self.interval, self.glides) = (new, interval, glides)
        updateLayers(look: look, changed: changed)
        isNewSample = false
    }

    override func rebuild() {
        guard let content else { return }
        let ink = look.ink, width = bounds.width, height = bounds.height
        let pixel = hairline(1), base = content.below?.base ?? 1

        let edges = CGMutablePath()
        edges.addRect(CGRect(x: 0, y: height - pixel, width: width, height: pixel))
        if content.below != nil { edges.addRect(CGRect(x: 0, y: 0, width: width, height: pixel)) }
        rules.path = edges
        rules.fillColor = ink.rule.cgColor
        zero.path = CGPath(rect: CGRect(x: 0, y: foot(base), width: width, height: pixel), transform: nil)
        zero.fillColor = (content.below == nil ? ink.mid : ink.rule).cgColor

        // Oldest first, and one more than the width holds, which the glide takes out at the left.
        let points = max(content.capacity, 1) + 2
        let values = CurveHeights.smoothed(content.values, last: points)
        // A series that has been at zero all along is the rule it stands on, not a second line beside it.
        let second = content.below.map { CurveHeights.smoothed($0.values, last: points) }.flatMap { GraphMath.finitePeak($0) > 0 ? $0 : nil }

        // Zero stands on whole pixels, and each series a little clear of it where there are two.
        let gap = content.below == nil ? 0 : Self.gap
        var drawn = [GlidingCurves.Curve(trace: trace(values, content, top: content.top, base: base), floor: foot(base) + gap,
                                         light: ink.lit, width: 2, wash: ink.traceWash, dot: Self.endDot, bloom: look.bloom)]
        if let second {
            drawn.append(.init(trace: trace(second, content, top: content.top, base: base, isBelow: true), floor: foot(base) - gap + pixel,
                               light: ink.second.lit, width: 1.25, wash: ink.secondWash))
        }
        // A new top eases in; zero moving is a new chart.
        var before: [CurveTrace]?
        if let old = drawnScale, old.top != content.top, old.base == base {
            before = [trace(values, content, top: old.top, base: base)]
            if let second { before?.append(trace(second, content, top: old.top, base: base, isBelow: true)) }
        }
        drawnScale = (content.top, base)
        // Room at the right for the end dot.
        let chart = CGRect(x: 0, y: 0, width: width - Self.endDot / 2, height: height)
        curves.show(drawn, in: .init(rect: chart, step: chart.width / CGFloat(max(content.capacity, 1)), interval: interval, glides: glides,
                                     isNewSample: isNewSample, scale: scale), before: before, on: self)
    }

    /// Zero's height: the view's foot for one series.
    private func foot(_ base: Double) -> CGFloat { snap(bounds.height * (1 - base)) }

    private func trace(_ values: [Double], _ content: InstrumentTrace, top: Double, base: Double, isBelow: Bool = false) -> CurveTrace {
        let foot = foot(base), gap = content.below == nil ? 0 : Self.gap, room = bounds.height - foot - gap
        let unit = room / max(top, .leastNonzeroMagnitude)
        return CurveTrace(ys: isBelow
            ? CurveHeights.heights(values, last: values.count, zero: foot - gap + hairline(1), unit: -unit, reach: 1...max(foot - gap, 1))
            : CurveHeights.heights(values, last: values.count, zero: foot + gap, unit: unit, reach: 0.75...max(room - 0.75, 0.75)))
    }
}
