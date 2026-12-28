import AppKit
import OTMKit
import SwiftUI

/// The CPU's last two minutes as two curves on one foot: all of its load, and
/// over it the top app's part, a fuller wash under a finer line. Its scale
/// stands at the right, the time under it, and a note on its one real peak.
///
/// It's drawn once a sample and glides on to the next (`GlidingCurves`), the
/// note with it. The stretch before the first sample stays empty glass.
struct CPUHistoryChart: NSViewRepresentable {
    /// The app whose part is told apart.
    struct Leader {
        var name: String
        var history: History<ProcessPoint>?
        /// Percent of one core, over this, is a share of the whole CPU.
        var cores: Int
    }

    /// Marks the sample the histories end with; nothing is redrawn until it changes.
    var sample: TimeInterval
    var total: History<Double>
    /// Who led at each of `total`'s samples.
    var leaders: History<LoadLeader?>
    var leader: Leader?
    /// The share at the chart's top.
    var top: Double
    /// Its height in pitches; a sample is one pitch wide.
    var rows = InstrumentPageLayout.standardRows
    var pitch: CGFloat
    /// The room for labels past the chart's right edge and the gap there.
    var labelWidth: CGFloat
    @Environment(\.instrumentLook) private var look

    /// The curves and the labels under them.
    static func height(rows: Int, pitch: CGFloat) -> CGFloat { CGFloat(rows) * pitch + CPUHistoryView.timeRow }

    func makeNSView(context: Context) -> CPUHistoryView { CPUHistoryView() }

    func updateNSView(_ view: CPUHistoryView, context: Context) {
        view.update(self, look: look, interval: context.environment.sampleInterval, glides: context.environment.streamsGraphs)
    }

    func sizeThatFits(_ proposal: ProposedViewSize, nsView: CPUHistoryView, context: Context) -> CGSize? {
        CGSize(width: CGFloat(LoadCurves.samples) * pitch + InstrumentPageLayout.labelGap + labelWidth,
               height: Self.height(rows: rows, pitch: pitch))
    }
}

final class CPUHistoryView: InstrumentLayerView {
    static let timeRow: CGFloat = 21
    private static let lineHeight = 16.0
    /// An idle sample's curve stands this far over the foot, so it isn't cut by it.
    private static let foot = 1.0
    private static let endDot: CGFloat = 8
    private static let peakDot: CGFloat = 5

    /// What a redraw is for, beside the look.
    private struct Stamp: Equatable {
        var sample: TimeInterval
        var leader: String?
        var top: Double
        var rows: Int
        var pitch: CGFloat
        var labelWidth: CGFloat
        var interval: TimeInterval
        var glides: Bool
    }

    private var content: CPUHistoryChart?
    private var stamp: Stamp?
    private var load = LoadCurves()
    private var labels: EndLabels?
    private var noteSide: PeakNotePlacement.Side?
    /// A sample has come since the last drawing.
    private var isNewSample = false
    private var drawnTop: Double?

    private struct Ruled: Equatable {
        var top: Double
        /// Its place too, which goes by the view's height.
        var room: CGRect
        var ink: ColorContrast.RGB
        var scale: CGFloat
    }

    private var ruled: Ruled?

    private let grid = StillLayer.shape()
    private let curves = GlidingCurves()
    /// Plain glass behind the note, over the grid's rules.
    private let clearing = StillLayer.plain()
    private let noteLine = StillLayer.shape()
    private let peakDot = StillLayer.shape()
    private let note = InstrumentLabel()
    private let scaleLabels = (top: InstrumentLabel(), middle: InstrumentLabel(), bottom: InstrumentLabel())
    private let liveLabels = (total: InstrumentLabel(), leader: InstrumentLabel())
    private let timeLabels = (start: InstrumentLabel(), collected: InstrumentLabel(), middle: InstrumentLabel(), now: InstrumentLabel())

    override var parts: [CALayer] {
        noteLine.fillColor = nil
        for layer in [clearing, noteLine, peakDot, note.layer] { curves.riders.addSublayer(layer) }
        return [grid, curves.layer, curves.dots,
                scaleLabels.top.layer, scaleLabels.middle.layer, scaleLabels.bottom.layer, liveLabels.total.layer, liveLabels.leader.layer,
                timeLabels.start.layer, timeLabels.collected.layer, timeLabels.middle.layer, timeLabels.now.layer]
    }

    override func viewDidMoveToWindow() {
        super.viewDidMoveToWindow()
        curves.stop()
    }

    func update(_ new: CPUHistoryChart, look: InstrumentLook, interval: TimeInterval, glides: Bool) {
        let next = Stamp(sample: new.sample, leader: new.leader?.name, top: new.top, rows: new.rows, pitch: new.pitch,
                         labelWidth: new.labelWidth, interval: interval, glides: glides)
        let changed = next != stamp
        if changed {
            isNewSample = stamp.map { $0.sample != next.sample } ?? false
            stamp = next
            content = new
            let cores = Double(max(new.leader?.cores ?? 1, 1))
            load.update(total: new.total, leader: new.leader?.history) { $0.cpuPercent / 100 / cores }
        }
        updateLayers(look: look, changed: changed)
        isNewSample = false
    }

    private var pitch: CGFloat { content?.pitch ?? 1 }
    private var chart: CGRect {
        box(0, 0, CGFloat(LoadCurves.samples) * pitch, CGFloat(content?.rows ?? 0) * pitch)
    }

    override func rebuild() {
        guard let content, let stamp else { return }
        drawGrid(content)
        drawCurves(content, stamp)
        placeScale(content)
        placeTimes(stamp.interval)
        placeNote(content, stamp.interval)
    }

    /// Rules at the scale's labels, and fainter ones at every half minute's place.
    private func drawGrid(_ content: CPUHistoryChart) {
        // Drawn afresh for a new scale, place or look, not for a sample.
        let next = Ruled(top: content.top, room: chart, ink: look.ink.rule, scale: scale)
        guard next != ruled else { return }
        ruled = next
        grid.frame = chart
        let path = CGMutablePath(), pixel = hairline(1), size = chart.size
        for share in [0, HistoryAxis.middle(top: content.top) / max(content.top, 0.001), 1] {
            path.addRect(CGRect(x: 0, y: min(snap(size.height * share), size.height - pixel), width: size.width, height: pixel))
        }
        for quarter in 1..<4 { path.addRect(CGRect(x: snap(size.width * CGFloat(quarter) / 4), y: 0, width: pixel, height: size.height)) }
        grid.path = path
        grid.fillColor = look.ink.rule.cgColor.copy(alpha: 0.7)
    }

    private func drawCurves(_ content: CPUHistoryChart, _ stamp: Stamp) {
        let ink = look.ink
        func traces(top: Double) -> [CurveTrace] {
            var traces = [CurveTrace(ys: heights(load.whole, last: load.recorded, top: top, least: Self.foot))]
            // An app launched a moment ago has no part before that.
            let ledFor = min(content.leader?.history?.count ?? 0, load.recorded)
            if ledFor > 0 { traces.append(CurveTrace(ys: heights(load.leader, last: ledFor, top: top, least: Self.foot))) }
            return traces
        }
        let now = traces(top: content.top)
        let before = drawnTop.flatMap { $0 == content.top ? nil : traces(top: $0) }
        drawnTop = content.top
        let drawn = now.enumerated().map { index, trace in
            index == 0 ? GlidingCurves.Curve(trace: trace, light: ink.lit, width: 2.5, wash: ink.loadWash, dot: Self.endDot, bloom: look.bloom)
                : .init(trace: trace, light: ink.lit, width: 1, wash: ink.leaderWash)
        }
        curves.show(drawn, in: .init(rect: chart, step: pitch, interval: stamp.interval, glides: stamp.glides,
                                     isNewSample: isNewSample, scale: scale), before: before, on: self)
    }

    /// The newest `last` of `shares` as the curve has them, a point clear of the chart's top at least.
    private func heights(_ shares: [Double], last: Int, top: Double, least: Double) -> [Double] {
        CurveHeights.heights(shares, last: last, zero: 0, unit: chart.height / max(top, 0.001), reach: least...max(chart.height - 1, least))
    }

    // MARK: Labels

    /// How far down from the top `share` stands.
    private func level(_ share: Double, _ content: CPUHistoryChart) -> Double {
        chart.height * (1 - min(max(share / max(content.top, 0.001), 0), 1))
    }

    private func placeScale(_ content: CPUHistoryChart) {
        let ink = look.ink
        let middle = HistoryAxis.middle(top: content.top)
        let total = content.total.last
        // The leader's own figure waits for a reading of the whole to stand under, and
        // can't pass it: read at another instant, an app's can come out higher.
        let leader = total.flatMap { total in
            content.leader.flatMap { leader in
                leader.history?.last.map { (name: leader.name, share: min($0.cpuPercent / 100 / Double(max(leader.cores, 1)), total)) }
            }
        }
        let places = EndLabels(height: chart.height, line: Self.lineHeight, middleLevel: level(middle, content),
                               totalLevel: total.map { level($0, content) }, leaderLevel: leader.map { level($0.share, content) }, previous: labels)
        // The live labels ease to the curve's new end while it glides there, but never across one of the scale's.
        let eased = isNewSample && stamp?.glides == true && labels.map(places.sharesGaps) == true
        labels = places
        let x = chart.maxX + InstrumentPageLayout.labelGap
        func put(_ label: InstrumentLabel, _ caption: InstrumentCaption?, at centre: Double?, eased: Bool = false) {
            label.show(centre == nil ? nil : caption, scale: scale)
            if let centre { label.place(x: x, centre: centre, eased: eased, in: self) }
        }
        func live(_ figure: String, _ rest: String) -> InstrumentCaption {
            InstrumentCaption([.init(text: figure, ink: ink.ink, weight: .semibold), .init(text: " " + rest, ink: ink.ink)])
        }
        /// Beside two digits at least, so the name doesn't change with the figure's length.
        func named(_ name: String, _ share: Double) -> String {
            let widest = share < 0.995 ? "00%" : "100%"
            // A label may stand in the margin, but not over the glass's edge.
            let room = content.labelWidth + InstrumentPageLayout.trailing - 2
            let label = InstrumentWords.endLabel(name) { live(widest, $0).width <= room }
            return live(widest, label).width <= room ? label : "top"
        }
        put(scaleLabels.top, InstrumentCaption(CPUGraphScale.axisLabel(content.top), ink: ink.ink2), at: places.top)
        put(scaleLabels.middle, InstrumentCaption(CPUGraphScale.axisLabel(middle), ink: ink.ink2), at: places.middle)
        put(scaleLabels.bottom, InstrumentCaption("0%", ink: ink.ink2), at: places.bottom)
        put(liveLabels.total, total.map { live(Format.percent($0), "in all") }, at: places.total, eased: eased)
        put(liveLabels.leader, leader.map { live(Format.percent($0.share), named($0.name, $0.share)) }, at: places.leader, eased: eased)
    }

    private func placeTimes(_ interval: TimeInterval) {
        let ink = look.ink.ink2, width = chart.width
        let times = HistoryAxis.times(columns: LoadCurves.samples, interval: interval)
        let centre = chart.height + Self.timeRow - Self.lineHeight / 2
        let coverage = GraphCoverage(samples: load.recorded, capacity: LoadCurves.samples, interval: interval)
        timeLabels.start.show(InstrumentCaption(times.start, ink: ink), scale: scale)
        timeLabels.start.place(x: 0, centre: centre, in: self)
        timeLabels.middle.show(InstrumentCaption(times.middle, ink: ink), scale: scale)
        timeLabels.middle.place(x: width / 2, centre: centre, anchor: .centre, in: self)
        timeLabels.now.show(InstrumentCaption("now", ink: ink), scale: scale)
        timeLabels.now.place(x: width, centre: centre, anchor: .trailing, in: self)
        timeLabels.collected.show(coverage.shortCaption.map { InstrumentCaption($0, ink: look.ink.ink) }, scale: scale)
        timeLabels.collected.place(x: width / 4, centre: centre, anchor: .centre, in: self)
    }

    // MARK: The note

    /// It stands in the curves' own layer, so it glides with its peak.
    private func placeNote(_ content: CPUHistoryChart, _ interval: TimeInterval) {
        let ink = look.ink, points = LoadCurves.samples + 1
        // The point on its way out at the left is past the two minutes.
        let peak = LoadPeak.find(in: load.whole, recorded: min(load.recorded, points), top: content.top)
        let wordings = peak?.wordings(interval: interval, leader: content.leaders.value(ago: peak?.ago ?? 0) ?? nil) ?? []
        let captions = wordings.map {
            InstrumentCaption([.init(text: $0.figure, ink: ink.ink, size: 13, weight: .semibold), .init(text: $0.rest, ink: ink.ink, size: 13)])
        }
        let place = peak.flatMap { peak in
            let heights = heights(load.whole, last: points, top: content.top, least: 0)
            return PeakNotePlacement.place(
                peak: points - 1 - peak.ago, on: .init(heights: heights, height: chart.height, step: pitch),
                widths: captions.map { Double($0.width) }, lineHeight: Self.lineHeight, previous: noteSide
            )
        }
        noteSide = place?.side
        // "56 s ago" is a new line every sample.
        note.show(place.map { captions[$0.wording] }, scale: scale, keeping: false)
        for layer in [noteLine, peakDot, clearing] { layer.isHidden = place == nil }
        guard let place else { return }
        /// A point from the chart's top left, where the curves' layer has it before it glides.
        func inner(_ point: CGPoint) -> CGPoint { CGPoint(x: snap(point.x + curves.lead), y: snap(chart.height - point.y)) }
        let corner = inner(CGPoint(x: place.frame.minX, y: place.frame.midY + note.size.height / 2))
        note.layer.frame = CGRect(origin: corner, size: note.size)
        clearing.frame = note.layer.frame.insetBy(dx: -3, dy: 0)
        clearing.backgroundColor = ink.glass.cgColor
        let line = CGMutablePath()
        noteLine.lineWidth = hairline(1)
        noteLine.strokeColor = ink.ink2.cgColor
        line.addLines(between: place.line.map { CGPoint(x: inner($0).x + noteLine.lineWidth / 2, y: inner($0).y + noteLine.lineWidth / 2) })
        noteLine.path = line
        // Whole, even on a peak at the chart's top.
        let level = min(chart.height - place.peak.y, chart.height - Self.peakDot / 2)
        peakDot.fillColor = ink.ink.cgColor
        peakDot.path = CGPath(ellipseIn: InstrumentBitmap.dot(x: place.peak.x + curves.lead, y: level, diameter: Self.peakDot),
                              transform: nil)
    }
}
