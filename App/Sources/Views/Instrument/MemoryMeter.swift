import AppKit
import OTMKit
import SwiftUI

/// Memory as one bar: apps' solid, wired with a wire along it, compressed outlined, and what
/// remains unlit, on a foot in the attention ink when memory is tight. The kinds differ
/// by form and by their order, which is the key's, not by colour alone. Its marks in
/// gigabytes stand under it, and each stretch eases to its new length in the render server.
struct MemoryMeter: NSViewRepresentable {
    static let height: CGFloat = 50

    /// Nil before the first reading: an empty bar.
    var memory: MemorySample?
    var warns = false
    @Environment(\.instrumentLook) private var look

    func makeNSView(context: Context) -> MemoryMeterView { MemoryMeterView() }

    func updateNSView(_ view: MemoryMeterView, context: Context) {
        view.update(memory, warns: warns, look: look)
    }

    func sizeThatFits(_ proposal: ProposedViewSize, nsView: MemoryMeterView, context: Context) -> CGSize? {
        CGSize(width: proposal.replacingUnspecifiedDimensions().width, height: Self.height)
    }
}

/// The sign beside a kind's name in the key, formed as its stretch of the bar is.
struct MemoryKeyMark: View {
    var kind: MemoryBar.Kind
    @Environment(\.instrumentLook) private var look

    var body: some View {
        let form = MemoryForm(kind, look.ink), shape = RoundedRectangle(cornerRadius: 2)
        shape.fill(form.fill.color.opacity(form.opacity))
            .overlay { if form.isOutlined { shape.strokeBorder(form.fill.color, lineWidth: MemoryForm.outline) } }
            .overlay { if form.isWired { look.ink.glass.color.opacity(MemoryForm.wireOpacity).frame(height: MemoryForm.wire) } }
            .frame(width: 8, height: 12)
            .accessibilityHidden(true)
    }
}

/// How a kind is drawn.
struct MemoryForm {
    static let outline: CGFloat = 1.5
    /// The line of glass along wired memory.
    static let wire: CGFloat = 2
    /// Faint, so the bar isn't cut in two.
    static let wireOpacity = 0.45

    let fill: ColorContrast.RGB
    var opacity = 1.0
    var isOutlined = false
    var isWired = false

    init(_ kind: MemoryBar.Kind, _ ink: InstrumentInk) {
        switch kind {
        case .app: fill = ink.lit
        case .wired: (fill, isWired) = (ink.second.lit, true)
        case .compressed: (fill, opacity, isOutlined) = (ink.third.lit, ink.isDark ? 0.42 : 0.55, true)
        case .remaining: fill = ink.off
        }
    }
}

final class MemoryMeterView: InstrumentLayerView {
    private static let barHeight: CGFloat = 24
    private static let radius: CGFloat = 4
    /// How much of what remains the attention ink fills when memory is tight: a form no kind has.
    private static let footHeight: CGFloat = 7

    private var memory: MemorySample?
    private var bar: MemoryBar?
    private var warns = false
    /// The whole bar, which rounds its ends.
    private let whole = StillLayer.plain()
    private let kinds = MemoryBar.Kind.allCases.map { _ in StillLayer.plain() }
    private let wire = StillLayer.plain()
    private let foot = StillLayer.plain()
    private let ticks = StillLayer.shape()
    private var marks: [InstrumentLabel] = []
    /// A reading has come, and nothing else has changed.
    private var isNewReading = false

    override var parts: [CALayer] {
        whole.cornerRadius = Self.radius
        whole.masksToBounds = true
        for layer in kinds + [wire, foot] { whole.addSublayer(layer) }
        return [whole, ticks]
    }

    func update(_ memory: MemorySample?, warns: Bool, look: InstrumentLook) {
        self.memory = memory
        let changed = warns != self.warns || bar(of: memory) != bar
        self.warns = warns
        isNewReading = look == self.look && bar != nil
        updateLayers(look: look, changed: changed)
        isNewReading = false
    }

    /// The bar a reading makes. Most readings move nothing by a pixel, and those redraw nothing.
    private func bar(of memory: MemorySample?) -> MemoryBar? {
        guard bounds.width > 0 else { return nil }
        return memory.map { MemoryBar($0, width: bounds.width, scale: scale) }
    }

    override func rebuild() {
        let new = bar(of: memory), room = box(0, 0, bounds.width, Self.barHeight), eased = isNewReading
        bar = new
        if whole.frame != room { whole.frame = room }
        // Until there's a reading the glass's ghost of a bar stands there.
        whole.backgroundColor = new == nil ? look.ink.off.cgColor : nil
        for (layer, kind) in zip(kinds, MemoryBar.Kind.allCases) {
            let form = MemoryForm(kind, look.ink)
            layer.backgroundColor = form.fill.cgColor.copy(alpha: form.opacity)
            (layer.borderColor, layer.borderWidth) = (form.fill.cgColor, form.isOutlined ? hairline(MemoryForm.outline) : 0)
            show(layer, new?[kind], height: Self.barHeight, eased: eased)
        }
        wire.backgroundColor = look.ink.glass.cgColor.copy(alpha: MemoryForm.wireOpacity)
        show(wire, new?[.wired], y: (Self.barHeight - MemoryForm.wire) / 2, height: MemoryForm.wire, eased: eased)
        foot.backgroundColor = look.ink.warn.cgColor
        show(foot, warns ? new?[.remaining] : nil, height: Self.footHeight, eased: eased)
        placeTicks(new)
    }

    private func show(_ layer: CALayer, _ stretch: MemoryBar.Stretch?, y: CGFloat = 0, height: CGFloat, eased: Bool) {
        let wasHidden = layer.isHidden
        layer.isHidden = stretch == nil
        guard let stretch else { return }
        InstrumentEase.move(layer, to: CGRect(x: stretch.start, y: y, width: stretch.width, height: height), eased: eased && !wasHidden)
    }

    private func placeTicks(_ bar: MemoryBar?) {
        let values = bar?.ticks ?? []
        while marks.count < values.count {
            let mark = InstrumentLabel()
            layer?.addSublayer(mark.layer)
            marks.append(mark)
        }
        while marks.count > values.count { marks.removeLast().layer.removeFromSuperlayer() }
        let path = CGMutablePath(), width = hairline(1)
        for (index, value) in values.enumerated() {
            guard let bar else { break }
            let x = bar.position(ofTick: value), isLast = index == values.count - 1
            path.addRect(box(min(x, bounds.width - width), Self.barHeight + 4, width, 4))
            marks[index].show(InstrumentCaption(bar.label(ofTick: value), ink: look.ink.ink2), scale: scale)
            marks[index].place(x: x, centre: 42, anchor: index == 0 ? .leading : isLast ? .trailing : .centre, in: self)
        }
        ticks.path = path
        ticks.fillColor = look.ink.ink2.cgColor
    }
}
