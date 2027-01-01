import AppKit
import OTMKit
import SwiftUI

/// A bar for each logical CPU, by core type and in the order they're
/// numbered: its load, its peak over the graphs' window as a tick, its figure
/// under it, and a bracket under each type. Bars and ticks ease to each new
/// reading in the render server.
struct CoreMeters: NSViewRepresentable {
    /// Marks the sample; nothing is redrawn until it changes.
    var sample: TimeInterval
    var groups: [CoreMeterGroup]
    /// Each logical CPU's load, a fraction; one missing or not finite is unread.
    var usage: [Double]
    var peaks: [Double]
    @Environment(\.instrumentLook) private var look

    static let height = CoreMetersView.top + CoreMetersView.meterHeight + CoreMetersView.foot

    func makeNSView(context: Context) -> CoreMetersView { CoreMetersView() }

    func updateNSView(_ view: CoreMetersView, context: Context) {
        view.update(self, look: look)
    }

    func sizeThatFits(_ proposal: ProposedViewSize, nsView: CoreMetersView, context: Context) -> CGSize? {
        CGSize(width: proposal.replacingUnspecifiedDimensions().width, height: Self.height)
    }
}

final class CoreMetersView: InstrumentLayerView {
    /// Over the meters, so "100" can stand level with their tops.
    static let top: CGFloat = 5
    static let meterHeight: CGFloat = 96
    /// The numbers, the brackets and their labels.
    static let foot: CGFloat = 45
    /// From a meter's ends to the middle of the figures beside them.
    private static let axisInset: CGFloat = 2.5

    /// One core's meter: the bar that stands as high as its load, brighter to
    /// its top, and the tick at its peak.
    @MainActor private final class Bar {
        let fill = CAGradientLayer(), tick = StillLayer.plain()
        /// It has a reading to move on from.
        var isRead = false

        init() {
            fill.actions = StillLayer.actions
            fill.startPoint = CGPoint(x: 0.5, y: 0)
            fill.endPoint = CGPoint(x: 0.5, y: 1)
            // Rounded at its top alone, so a low one still stands flat on its foot.
            fill.maskedCorners = [.layerMinXMaxYCorner, .layerMaxXMaxYCorner]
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

    /// The meters' own room, unlit.
    private let tracks = StillLayer.shape()
    /// The bars and their ticks, over the tracks and under the type.
    private let stand = StillLayer.plain()
    private var bars: [Bar] = []
    private let brackets = StillLayer.shape()
    private let axis = [InstrumentLabel(), InstrumentLabel(), InstrumentLabel()]
    private var numbers: [InstrumentLabel] = []
    private var names: [InstrumentLabel] = []

    override var parts: [CALayer] { [tracks, stand, brackets] + axis.map(\.layer) }

    func update(_ new: CoreMeters, look: InstrumentLook) {
        let old = content
        let isSame = old?.sample == new.sample && old?.groups == new.groups
        guard !isSame || look != self.look else { return }
        content = new
        // Between samples of one layout only the loads move.
        if old?.groups == new.groups, look == self.look, grid != nil {
            showLoads(eased: true)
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
        (tracks.fillColor, brackets.fillColor) = (ink.off.cgColor, ink.rule.cgColor)
        let all = CGMutablePath(), radius = Self.radius(grid)
        for meter in meters { Self.add(bar(Self.meterHeight, of: meter), radius: radius, to: all) }
        tracks.path = all
        stand.frame = bounds
        fitBars()
        for (bar, meter) in zip(bars, meters) {
            // The slower types take the region's second light.
            let light = meter.isSlower ? ink.second : ink.first
            bar.fill.colors = [light.mid.cgColor, light.lit.cgColor]
            bar.tick.backgroundColor = light.mid.cgColor
        }
        placeAxis(ink.ink2)
        placeBrackets(groups, grid)
        showLoads(eased: false)
    }

    private static let footLine = top + meterHeight

    private static func radius(_ grid: CoreMeterLayout) -> CGFloat { min(3, CGFloat(grid.meterWidth) / 4) }

    /// A meter's track, its top rounded as its bar's is.
    private static func add(_ rect: CGRect, radius: CGFloat, to path: CGMutablePath) {
        path.move(to: CGPoint(x: rect.minX, y: rect.minY))
        path.addArc(tangent1End: CGPoint(x: rect.minX, y: rect.maxY), tangent2End: CGPoint(x: rect.maxX, y: rect.maxY), radius: radius)
        path.addArc(tangent1End: CGPoint(x: rect.maxX, y: rect.maxY), tangent2End: CGPoint(x: rect.maxX, y: rect.minY), radius: radius)
        path.addLine(to: CGPoint(x: rect.maxX, y: rect.minY))
        path.closeSubpath()
    }

    /// The room a bar `height` tall takes on its meter.
    private func bar(_ height: CGFloat, of meter: Meter) -> CGRect {
        box(meter.x, Self.footLine - height, grid?.meterWidth ?? 0, height)
    }

    private func fitBars() {
        while bars.count < meters.count {
            let bar = Bar()
            stand.addSublayer(bar.fill)
            stand.addSublayer(bar.tick)
            bars.append(bar)
        }
        while bars.count > meters.count {
            let bar = bars.removeLast()
            for layer in [bar.fill, bar.tick] { layer.removeFromSuperlayer() }
        }
    }

    private func placeAxis(_ ink: ColorContrast.RGB) {
        let last = Self.top + Self.axisInset, first = Self.footLine - Self.axisInset
        for (label, (text, centre)) in zip(axis, [("100", last), ("50", (first + last) / 2), ("0", first)]) {
            label.show(InstrumentCaption(text, ink: ink), scale: scale)
            label.place(x: 0, centre: centre, in: self)
        }
    }

    private func placeBrackets(_ groups: [CoreMeterGroup], _ grid: CoreMeterLayout) {
        // Without the numbers the brackets close up to the meters.
        let line = Self.footLine + (grid.showsNumbers ? 25 : 7)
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

    /// Stands every bar at its load and marks its peak, moving there when `eased`.
    private func showLoads(eased: Bool) {
        guard let content, let grid else { return }
        fill(&numbers, to: grid.showsNumbers ? meters.count : 0)
        for (index, meter) in meters.enumerated() {
            let usage = content.usage.indices.contains(meter.cpu) ? content.usage[meter.cpu] : nil
            let height = CoreMeter.height(usage, of: Self.meterHeight), bar = bars[index]
            let peak = height.flatMap { height in
                content.peaks.indices.contains(meter.cpu) ? CoreMeter.peakHeight(content.peaks[meter.cpu], over: height, of: Self.meterHeight) : nil
            }
            // A meter that had nothing to show stands at its reading at once.
            let eases = eased && bar.isRead
            bar.fill.isHidden = height == nil
            if let height {
                bar.fill.cornerRadius = min(Self.radius(grid), height)
                InstrumentEase.move(bar.fill, to: self.bar(height, of: meter), eased: eases)
            }
            let marked = !bar.tick.isHidden
            bar.tick.isHidden = peak == nil
            if let peak {
                let room = self.bar(peak, of: meter), thickness = hairline(1.5)
                let frame = CGRect(x: room.minX, y: room.maxY - thickness, width: room.width, height: thickness)
                InstrumentEase.move(bar.tick, to: frame, eased: eases && marked)
            }
            bar.isRead = height != nil
            guard grid.showsNumbers else { continue }
            let text = height == nil ? PanelFigures.unread : Format.fixed(min(max(usage ?? 0, 0), 1) * 100, 0)
            numbers[index].show(InstrumentCaption(text, ink: look.ink.ink), scale: scale)
            numbers[index].place(x: meter.x + CGFloat(grid.meterWidth) / 2, centre: Self.footLine + 13, anchor: .centre, in: self)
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
