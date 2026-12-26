import AppKit
import OTMKit
import SwiftUI

/// A segment meter for each logical CPU, by core type and in the order
/// they're numbered: its load, its peak over the graphs' window as a tick,
/// its figure under it, and a bracket under each type.
struct CoreMeters: NSViewRepresentable {
    /// Marks the sample; nothing is redrawn until it changes.
    var sample: TimeInterval
    var groups: [CoreMeterGroup]
    /// Each logical CPU's load, a fraction; one missing or not finite is unread.
    var usage: [Double]
    var peaks: [Double]
    var segments = CoreMeter.standardSegments
    @Environment(\.instrumentLook) private var look

    static func height(segments: Int) -> CGFloat { CoreMetersView.top + CoreMetersView.meterHeight(segments) + CoreMetersView.foot }

    func makeNSView(context: Context) -> CoreMetersView { CoreMetersView() }

    func updateNSView(_ view: CoreMetersView, context: Context) {
        view.update(self, look: look)
    }

    func sizeThatFits(_ proposal: ProposedViewSize, nsView: CoreMetersView, context: Context) -> CGSize? {
        CGSize(width: proposal.replacingUnspecifiedDimensions().width, height: Self.height(segments: segments))
    }
}

final class CoreMetersView: InstrumentLayerView {
    /// Over the first segment, so "100" can stand level with it.
    static let top: CGFloat = 5
    /// The numbers, the brackets and their labels.
    static let foot: CGFloat = 45
    private static let segmentHeight: CGFloat = 5

    static func meterHeight(_ segments: Int) -> CGFloat {
        CGFloat(segments) * CoreMeter.segmentPitch - (CoreMeter.segmentPitch - segmentHeight)
    }

    /// What moves with the loads, in one light: the lit segments, each meter's last, and its peak.
    @MainActor private final class Segments {
        let under = StillLayer.shape(), last = StillLayer.shape(), ticks = StillLayer.shape()
        var layers: [CAShapeLayer] { [under, last, ticks] }

        func fill(_ light: InstrumentInk.Light) {
            (under.fillColor, last.fillColor, ticks.fillColor) = (light.mid.cgColor, light.lit.cgColor, light.mid.cgColor)
        }
    }

    private var content: CoreMeters?
    private var grid: CoreMeterLayout?
    private struct Meter {
        var cpu: Int
        /// Its left edge.
        var x: CGFloat
        /// Of a type after the first.
        var isSlower: Bool
    }

    private var meters: [Meter] = []

    private let ghosts = StillLayer.shape()
    /// The fastest type's segments, then the others', in the region's second light.
    private let types = [Segments(), Segments()]
    private let brackets = StillLayer.shape()
    private let axis = [InstrumentLabel(), InstrumentLabel(), InstrumentLabel()]
    private var numbers: [InstrumentLabel] = []
    private var names: [InstrumentLabel] = []

    override var parts: [CALayer] { [ghosts] + types.flatMap(\.layers) + [brackets] + axis.map(\.layer) }

    func update(_ new: CoreMeters, look: InstrumentLook) {
        let old = content
        let isSame = old?.sample == new.sample && old?.segments == new.segments && old?.groups == new.groups
        guard !isSame || look != self.look else { return }
        content = new
        // Between samples of one layout only the loads move.
        if old?.segments == new.segments, old?.groups == new.groups, look == self.look, grid != nil {
            showLoads()
        } else {
            updateLayers(look: look, changed: true)
        }
    }

    /// Where the grid, the brackets and every fixed label go.
    override func rebuild() {
        guard let content else { return }
        let ink = look.ink
        let widest = InstrumentType.line(InstrumentCaption("100", ink: ink.ink), scale: scale)?.size.width ?? 0
        let grid = CoreMeterLayout(counts: content.groups.map(\.cpus.count), width: bounds.width, numberWidth: widest, scale: scale)
        self.grid = grid
        let groups = content.groups.filter { !$0.cpus.isEmpty }
        meters = zip(groups, grid.positions).enumerated().flatMap { index, places in
            zip(places.0.cpus, places.1).map { Meter(cpu: $0, x: CGFloat($1), isSlower: index > 0) }
        }
        (ghosts.fillColor, brackets.fillColor) = (ink.off.cgColor, ink.rule.cgColor)
        types[0].fill(ink.first)
        types[1].fill(ink.second)
        let all = CGMutablePath()
        for meter in meters {
            for segment in 0..<content.segments { all.addRect(self.segment(segment, of: meter.x)) }
        }
        ghosts.path = all
        placeAxis(ink.ink2)
        placeBrackets(groups, grid)
        showLoads()
    }

    private var footLine: CGFloat { Self.top + Self.meterHeight(content?.segments ?? 0) }

    /// A meter's `index`th segment from the foot.
    private func segment(_ index: Int, of x: CGFloat) -> CGRect {
        box(x, footLine - CGFloat(index) * CoreMeter.segmentPitch - Self.segmentHeight, grid?.meterWidth ?? 0, Self.segmentHeight)
    }

    private func placeAxis(_ ink: ColorContrast.RGB) {
        let last = Self.top + Self.segmentHeight / 2, first = footLine - Self.segmentHeight / 2
        for (label, (text, centre)) in zip(axis, [("100", last), ("50", (first + last) / 2), ("0", first)]) {
            label.show(InstrumentCaption(text, ink: ink), scale: scale)
            label.place(x: 0, centre: centre, in: self)
        }
    }

    private func placeBrackets(_ groups: [CoreMeterGroup], _ grid: CoreMeterLayout) {
        // Without the numbers the brackets close up to the meters.
        let line = footLine + (grid.showsNumbers ? 25 : 7)
        let path = CGMutablePath()
        fill(&names, to: groups.count)
        for (label, group) in zip(names, groups) { label.show(InstrumentCaption(group.label, ink: look.ink.ink2), scale: scale) }
        let centres = grid.labelCentres(widths: zip(names, groups).map { Double($0.0.size.width) }, width: bounds.width)
        for index in groups.indices {
            let (start, end) = grid.bracket(index)
            path.addRect(box(start, line, end - start, hairline(1)))
            names[index].place(x: centres[index], centre: line + 12, anchor: .centre, in: self)
        }
        brackets.path = path
    }

    private func showLoads() {
        guard let content, let grid else { return }
        let paths = types.map { _ in (under: CGMutablePath(), last: CGMutablePath(), ticks: CGMutablePath()) }
        fill(&numbers, to: grid.showsNumbers ? meters.count : 0)
        for (index, meter) in meters.enumerated() {
            let usage = content.usage.indices.contains(meter.cpu) && content.usage[meter.cpu].isFinite ? content.usage[meter.cpu] : nil
            let path = paths[meter.isSlower ? 1 : 0]
            let height = CoreMeter.lit(usage, segments: content.segments)
            for segment in 0..<height { (segment == height - 1 ? path.last : path.under).addRect(self.segment(segment, of: meter.x)) }
            if usage != nil, content.peaks.indices.contains(meter.cpu),
               let peak = CoreMeter.peakSegment(content.peaks[meter.cpu], lit: height, segments: content.segments) {
                let cell = segment(peak, of: meter.x), thickness = hairline(1.5)
                path.ticks.addRect(CGRect(x: cell.minX, y: snap(cell.midY - thickness / 2), width: cell.width, height: thickness))
            }
            guard grid.showsNumbers else { continue }
            let text = usage.map { Format.fixed(min(max($0, 0), 1) * 100, 0) } ?? PanelFigures.unread
            numbers[index].show(InstrumentCaption(text, ink: look.ink.ink), scale: scale)
            numbers[index].place(x: meter.x + CGFloat(grid.meterWidth) / 2, centre: footLine + 13, anchor: .centre, in: self)
        }
        for (type, path) in zip(types, paths) {
            (type.under.path, type.last.path, type.ticks.path) = (path.under, path.last, path.ticks)
        }
    }

    /// Keeps as many labels as there's something to say with.
    private func fill(_ labels: inout [InstrumentLabel], to count: Int) {
        while labels.count < count {
            let label = InstrumentLabel()
            layer?.addSublayer(label.layer)
            labels.append(label)
        }
        while labels.count > count { labels.removeLast().layer.removeFromSuperlayer() }
    }
}
