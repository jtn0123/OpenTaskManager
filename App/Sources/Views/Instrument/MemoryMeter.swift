import AppKit
import OTMKit
import SwiftUI

/// Memory as a row of cells, a gigabyte each where they fit: an app's solid,
/// wired hatched, compressed outlined, and what remains unlit, or orange when
/// memory is tight. The kinds differ by form, not by colour alone. Its marks
/// in gigabytes stand under it.
struct MemoryMeter: NSViewRepresentable {
    static let height: CGFloat = 50

    /// Nil before the first reading: an empty row of cells.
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

/// The sign beside a kind's name in the key, drawn as its cells are.
struct MemoryKeyMark: View {
    var kind: MemoryCells.Kind
    @Environment(\.instrumentLook) private var look
    @Environment(\.displayScale) private var scale

    var body: some View {
        MemoryCellShape(kind: kind, scale: scale)
            .fill(MemoryCellShape.ink(kind, look.ink).color, style: FillStyle(eoFill: true))
            .frame(width: 8, height: 12)
            .accessibilityHidden(true)
    }
}

/// One cell's form. Every part is a rectangle on whole pixels, filled by the
/// even-odd rule, so an outline is as sharp as a solid.
struct MemoryCellShape: Shape {
    var kind: MemoryCells.Kind
    var scale: CGFloat

    static func ink(_ kind: MemoryCells.Kind, _ ink: InstrumentInk) -> ColorContrast.RGB {
        switch kind {
        case .app, .compressed: ink.lit
        case .wired: ink.mid
        case .remaining: ink.off
        }
    }

    func path(in rect: CGRect) -> Path { Path(Self.path(kind, in: rect, scale: scale, isFlipped: true)) }

    static func path(_ kind: MemoryCells.Kind, in rect: CGRect, scale: CGFloat, isFlipped: Bool) -> CGPath {
        let path = CGMutablePath()
        func pixels(_ value: CGFloat) -> CGFloat { max((value * scale).rounded(), 1) / scale }
        switch kind {
        case .app, .remaining:
            path.addRect(rect)
        case .wired:
            // Stripes from the top down, a gap a little thinner than each.
            let stripe = pixels(2.4)
            for offset in stride(from: 0, to: rect.height, by: 4) {
                path.addRect(CGRect(x: rect.minX, y: isFlipped ? rect.minY + offset : rect.maxY - offset - stripe,
                                    width: rect.width, height: stripe))
            }
        case .compressed:
            path.addRect(rect)
            path.addRect(rect.insetBy(dx: pixels(1.3), dy: pixels(1.3)))
        }
        return path
    }
}

final class MemoryMeterView: InstrumentLayerView {
    private static let cellHeight: CGFloat = 24

    private var memory: MemorySample?
    private var cells: MemoryCells?
    private var warns = false
    private let kinds = MemoryCells.Kind.allCases.map { _ in StillLayer.shape() }
    private let ticks = StillLayer.shape()
    private var marks: [InstrumentLabel] = []

    override var parts: [CALayer] { kinds + [ticks] }

    func update(_ memory: MemorySample?, warns: Bool, look: InstrumentLook) {
        self.memory = memory
        let changed = warns != self.warns || cells(of: memory) != cells
        self.warns = warns
        updateLayers(look: look, changed: changed)
    }

    /// The cells a reading lights. Most readings move none, and those redraw nothing.
    private func cells(of memory: MemorySample?) -> MemoryCells? {
        guard bounds.width > 0 else { return nil }
        return memory.map { MemoryCells($0, width: bounds.width, scale: scale) }
    }

    override func rebuild() {
        let new = cells(of: memory)
        cells = new
        let paths = kinds.map { _ in CGMutablePath() }
        for cell in 0..<(new?.count ?? 0) {
            guard let new, let index = MemoryCells.Kind.allCases.firstIndex(of: new.kind(of: cell)) else { continue }
            let frame = box(new.position(of: cell), 0, new.cellWidth, Self.cellHeight)
            paths[index].addPath(MemoryCellShape.path(MemoryCells.Kind.allCases[index], in: frame, scale: scale, isFlipped: false))
        }
        for (index, kind) in MemoryCells.Kind.allCases.enumerated() {
            let ink = MemoryCellShape.ink(kind, look.ink).cgColor
            let isTight = kind == .remaining && warns
            kinds[index].fillRule = .evenOdd
            kinds[index].fillColor = isTight ? look.ink.warn.cgColor.copy(alpha: look.ink.warnCellOpacity) : ink
            kinds[index].path = paths[index]
        }
        placeTicks(new)
    }

    private func placeTicks(_ cells: MemoryCells?) {
        let values = cells?.ticks ?? []
        while marks.count < values.count {
            let mark = InstrumentLabel()
            layer?.addSublayer(mark.layer)
            marks.append(mark)
        }
        while marks.count > values.count { marks.removeLast().layer.removeFromSuperlayer() }
        let path = CGMutablePath(), width = hairline(1)
        for (index, value) in values.enumerated() {
            guard let cells else { break }
            let x = cells.position(ofTick: value), isLast = index == values.count - 1
            path.addRect(box(min(x, bounds.width - width), Self.cellHeight + 4, width, 4))
            marks[index].show(InstrumentCaption(cells.label(ofTick: value), ink: look.ink.ink2), scale: scale)
            marks[index].place(x: isLast ? cells.position(ofTick: value) : x, centre: 42,
                               anchor: index == 0 ? .leading : isLast ? .trailing : .centre, in: self)
        }
        ticks.path = path
        ticks.fillColor = look.ink.ink2.cgColor
    }
}
