import AppKit
import OTMKit
import SwiftUI

/// The CPU's last 120 samples as a lattice of dots: the top app's share
/// bright at the foot, the rest of the load smaller and dimmer on it, with
/// its scale at the right, the time under it and a note on its one real
/// peak. It steps a column a sample.
///
/// The dots are three bitmaps of one row, repeated up the lattice and made
/// once per size and ink: all the unlit ones, and all the dim and all the
/// bright, which show only through the rectangles `LatticeColumns` gives. So
/// a sample costs two short paths and whichever labels changed, and nothing
/// is drawn between samples.
struct CPUHistoryLattice: NSViewRepresentable {
    /// The app whose dots are the bright ones.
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
    /// The share at the lattice's top.
    var top: Double
    var rows = LatticeColumns.standardRows
    var pitch: CGFloat
    /// The room for labels past the lattice's right edge and the gap there.
    var labelWidth: CGFloat
    var interval: TimeInterval
    @Environment(\.instrumentLook) private var look

    /// The lattice, the gap and the labels under it.
    static func height(rows: Int, pitch: CGFloat) -> CGFloat { CGFloat(rows) * pitch + CPUHistoryView.timeRow }

    func makeNSView(context: Context) -> CPUHistoryView { CPUHistoryView() }

    func updateNSView(_ view: CPUHistoryView, context: Context) {
        view.update(self, look: look)
    }

    func sizeThatFits(_ proposal: ProposedViewSize, nsView: CPUHistoryView, context: Context) -> CGSize? {
        CGSize(width: CGFloat(LatticeColumns.samples) * pitch + InstrumentPageLayout.labelGap + labelWidth,
               height: Self.height(rows: rows, pitch: pitch))
    }
}

final class CPUHistoryView: InstrumentLayerView {
    static let timeRow: CGFloat = 21
    private static let lineHeight = 16.0

    /// What the bitmaps are made for.
    private struct Cells: Equatable {
        var rows: Int
        var pitch: CGFloat
        var scale: CGFloat
        var look: InstrumentLook
    }

    /// What a redraw is for, beside the look.
    private struct Stamp: Equatable {
        var sample: TimeInterval
        var leader: String?
        var top: Double
        var rows: Int
        var pitch: CGFloat
        var labelWidth: CGFloat
        var interval: TimeInterval
    }

    private var content: CPUHistoryLattice?
    private var stamp: Stamp?
    private var cells: Cells?
    private var columns = LatticeColumns()
    private var labels: EndLabels?
    private var noteSide: PeakNotePlacement.Side?

    private let ghosts = CellRows()
    private let rest = CellRows()
    private let bright = CellRows()
    private let restMask = StillLayer.shape()
    private let brightMask = StillLayer.shape()
    /// Plain glass over the unlit dots the note stands on.
    private let clearing = StillLayer.shape()
    private let noteLine = StillLayer.shape()
    private let note = InstrumentLabel()
    private let scaleLabels = (top: InstrumentLabel(), middle: InstrumentLabel(), bottom: InstrumentLabel())
    private let liveLabels = (total: InstrumentLabel(), leader: InstrumentLabel())
    private let timeLabels = (start: InstrumentLabel(), collected: InstrumentLabel(), middle: InstrumentLabel(), now: InstrumentLabel())

    override var parts: [CALayer] {
        rest.layer.mask = restMask
        bright.layer.mask = brightMask
        noteLine.fillColor = nil
        return [ghosts.layer, rest.layer, bright.layer, clearing, noteLine, note.layer,
                scaleLabels.top.layer, scaleLabels.middle.layer, scaleLabels.bottom.layer, liveLabels.total.layer, liveLabels.leader.layer,
                timeLabels.start.layer, timeLabels.collected.layer, timeLabels.middle.layer, timeLabels.now.layer]
    }

    func update(_ new: CPUHistoryLattice, look: InstrumentLook) {
        let next = Stamp(sample: new.sample, leader: new.leader?.name, top: new.top, rows: new.rows, pitch: new.pitch,
                         labelWidth: new.labelWidth, interval: new.interval)
        let changed = next != stamp
        if changed {
            stamp = next
            content = new
            let cores = Double(max(new.leader?.cores ?? 1, 1))
            columns.update(total: new.total, leader: new.leader?.history, top: new.top, rows: new.rows, pitch: new.pitch) {
                $0.cpuPercent / 100 / cores
            }
        }
        updateLayers(look: look, changed: changed)
    }

    private var pitch: CGFloat { content?.pitch ?? 1 }
    private var lattice: CGRect {
        box(0, 0, CGFloat(columns.columns) * pitch, CGFloat(columns.rows) * pitch)
    }

    override func rebuild() {
        guard let content else { return }
        let cells = Cells(rows: content.rows, pitch: content.pitch, scale: scale, look: look)
        if cells != self.cells {
            self.cells = cells
            makeBitmaps()
        }
        for layer in [ghosts.layer, rest.layer, bright.layer, clearing, noteLine] where layer.frame != lattice { layer.frame = lattice }
        restMask.path = Self.path(columns.restRects)
        brightMask.path = Self.path(columns.leaderRects)
        placeScale(content)
        placeTimes(content)
        placeNote(content)
    }

    private static func path(_ rects: [CGRect]) -> CGPath {
        let path = CGMutablePath()
        path.addRects(rects)
        return path
    }

    private func makeBitmaps() {
        let ink = look.ink
        let row = CGSize(width: CGFloat(columns.columns) * pitch, height: pitch)
        func fill(_ cells: CellRows, _ diameter: Double, _ color: CGColor, shade: CGColor? = nil) {
            let dots = InstrumentBitmap.dots(columns: columns.columns, pitch: pitch,
                                             like: .init(diameter: diameter, color: color, shade: shade), scale: scale)
            cells.show(dots, rows: columns.rows, size: row)
        }
        fill(ghosts, InstrumentDots.off, ink.off.cgColor)
        fill(rest, InstrumentDots.mid, ink.mid.cgColor, shade: ink.shade?.cgColor)
        fill(bright, InstrumentDots.lit, ink.lit.cgColor, shade: ink.shade?.cgColor)
        clearing.fillColor = ink.glass.cgColor
        noteLine.strokeColor = ink.ink2.cgColor
        noteLine.lineWidth = hairline(1)
    }

    // MARK: Labels

    /// How far down from the top `share` stands.
    private func level(_ share: Double, _ content: CPUHistoryLattice) -> Double {
        lattice.height * (1 - min(max(share / max(content.top, 0.001), 0), 1))
    }

    private func placeScale(_ content: CPUHistoryLattice) {
        let ink = look.ink
        let middle = LatticeAxis.middle(top: content.top)
        let total = content.total.last
        // The leader's own figure waits for a reading of the whole to stand under, and
        // can't pass it: read at another instant, an app's can come out higher.
        let leader = total.flatMap { total in
            content.leader.flatMap { leader in
                leader.history?.last.map { (name: leader.name, share: min($0.cpuPercent / 100 / Double(max(leader.cores, 1)), total)) }
            }
        }
        // A live figure is level with the middle of the last dot it lights.
        func lit(_ share: Double) -> Double { level(share, content) + content.pitch / 2 }
        let places = EndLabels(height: lattice.height, line: Self.lineHeight, middleLevel: level(middle, content),
                               totalLevel: total.map(lit), leaderLevel: leader.map { lit($0.share) }, previous: labels)
        labels = places
        let x = lattice.maxX + InstrumentPageLayout.labelGap
        func put(_ label: InstrumentLabel, _ caption: InstrumentCaption?, at centre: Double?) {
            label.show(centre == nil ? nil : caption, scale: scale)
            if let centre { label.place(x: x, centre: centre, in: self) }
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
        put(liveLabels.total, total.map { live(Format.percent($0), "in all") }, at: places.total)
        put(liveLabels.leader, leader.map { live(Format.percent($0.share), named($0.name, $0.share)) }, at: places.leader)
    }

    private func placeTimes(_ content: CPUHistoryLattice) {
        let ink = look.ink.ink2, width = lattice.width
        let times = LatticeAxis.times(columns: columns.columns, interval: content.interval)
        let centre = lattice.height + Self.timeRow - Self.lineHeight / 2
        let coverage = GraphCoverage(samples: columns.recorded, capacity: columns.columns, interval: content.interval)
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

    private func placeNote(_ content: CPUHistoryLattice) {
        let ink = look.ink
        let peak = LoadPeak.find(in: columns.shares, recorded: columns.recorded, top: content.top)
        let wordings = peak?.wordings(interval: content.interval, leader: content.leaders.value(ago: peak?.ago ?? 0) ?? nil) ?? []
        let captions = wordings.map {
            InstrumentCaption([.init(text: $0.figure, ink: ink.ink, size: 13, weight: .semibold), .init(text: $0.rest, ink: ink.ink, size: 13)])
        }
        let widths = captions.map { Double($0.width) }
        let place = peak.flatMap { peak in
            PeakNotePlacement.place(peak: columns.columns - 1 - peak.ago, on: .init(lit: columns.total, rows: columns.rows, pitch: pitch),
                                    widths: widths, lineHeight: Self.lineHeight, previous: noteSide)
        }
        noteSide = place?.side
        // "56 s ago" is a new line every sample.
        note.show(place.map { captions[$0.wording] }, scale: scale, keeping: false)
        noteLine.isHidden = place == nil
        clearing.isHidden = place == nil
        guard let place, let peak else { return }
        note.place(x: place.frame.minX, centre: place.frame.midY, in: self)
        noteLine.path = path(along: place.line)
        clearing.path = cleared(for: place, beside: columns.columns - 1 - peak.ago)
    }

    /// The hairline, on whole pixels, in the lattice layer's own bottom-up coordinates.
    private func path(along points: [CGPoint]) -> CGPath {
        let path = CGMutablePath(), half = noteLine.lineWidth / 2
        path.addLines(between: points.map { CGPoint(x: snap($0.x) + half, y: snap(lattice.height - $0.y) + half) })
        return path
    }

    /// The cells under the note and its line, none of them lit.
    private func cleared(for place: PeakNotePlacement, beside peak: Int) -> CGPath {
        let path = CGMutablePath()
        func clear(_ first: Int, _ last: Int, _ top: Int, _ bottom: Int) {
            guard first <= last, top <= bottom else { return }
            path.addRect(CGRect(x: CGFloat(first) * pitch, y: lattice.height - CGFloat(bottom + 1) * pitch,
                                width: CGFloat(last - first + 1) * pitch, height: CGFloat(bottom - top + 1) * pitch))
        }
        // The line box has air over and under its letters, so a dot it only grazes stays.
        let slack = 0.35
        let frame = place.frame
        clear(Int(frame.minX / pitch), Int((frame.maxX / pitch).rounded(.up)) - 1,
              Int(frame.minY / pitch + slack), Int((frame.maxY / pitch - slack).rounded(.up)) - 1)
        guard let start = place.line.first, let end = place.line.last else { return path }
        let row = Int(end.y / pitch), column = Int(end.x / pitch)
        if place.line.count > 2 {
            clear(peak, peak, row, Int(start.y / pitch))
            clear(min(peak, column), max(peak, column), row, row)
        } else {
            // The neighbour's own dot may be lit as high as the peak's.
            clear(min(peak + 2, column), max(peak - 2, column), row, row)
        }
        return path
    }
}
