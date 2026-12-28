import AppKit
import OTMKit
import SwiftUI

/// The window's faceplate, in the look's plate colour: behind the sidebar and every page.
struct PlateBackground: View {
    @Environment(\.instrumentLook) private var look

    var body: some View { look.ink.plate.color.ignoresSafeArea() }
}

/// The plate behind something pinned over a page, which covers what scrolls under it.
struct PlateFill: View {
    @Environment(\.instrumentLook) private var look

    var body: some View { look.ink.plate.color }
}

/// Glass let into the plate: a dark lip round it, and light caught under its foot.
struct GlassEdge: ViewModifier {
    var radius: Double
    @Environment(\.instrumentLook) private var look

    func body(content: Content) -> some View {
        let shape = RoundedRectangle(cornerRadius: radius)
        content
            .background(look.ink.glass.color)
            .clipShape(shape)
            .overlay { shape.strokeBorder(look.ink.edge.color, lineWidth: 1).allowsHitTesting(false) }
            .background { shape.fill(look.ink.edgeLight.color).offset(y: 1) }
    }
}

extension View {
    /// A tile on a card: on glass a faint, neutral ground, its colour left to
    /// what's in it, else a wash of `tint`. `caution` edges a tile whose figure is qualified.
    func insetTile(tint: Color, caution: Color? = nil) -> some View {
        modifier(InsetTile(tint: tint, caution: caution))
    }

    /// Gives a SwiftUI `Table` the Overview's smoked glass (or warm paper by day),
    /// with crisp hairline row rules and no heavy alternating zebra stripes.
    func glassTable(inset: CGFloat = 12) -> some View {
        modifier(GlassTable(inset: inset))
    }
}

private struct GlassTable: ViewModifier {
    var inset: CGFloat

    func body(content: Content) -> some View {
        let revision = GraphColors.shared.revision
        let onGlass = GraphColors.shared.retro.isGlass
        if onGlass {
            content
                .scrollContentBackground(.hidden)
                .alternatingRowBackgrounds(.disabled)
                .background(GlassTableProbe(onGlass: true, revision: revision))
                .modifier(GlassEdge(radius: 8))
                .padding(.horizontal, inset)
        } else {
            content
                .background(GlassTableProbe(onGlass: false, revision: revision))
        }
    }
}

/// Styles the `NSTableView` backing a SwiftUI `Table`: clears its default
/// control background so `GlassEdge` shows through and draws faint hairline
/// horizontal rules between rows. Runs on appear and palette changes only.
private struct GlassTableProbe: NSViewRepresentable {
    var onGlass: Bool
    var revision: Int

    func makeNSView(context: Context) -> GlassTableProbeView {
        GlassTableProbeView()
    }

    func updateNSView(_ view: GlassTableProbeView, context: Context) {
        view.apply(onGlass: onGlass, revision: revision)
    }
}

private final class GlassTableProbeView: NSView {
    private var onGlass = false
    private var revision = -1

    private static let ruleColor = NSColor(name: nil) { appearance in
        glassInk(for: appearance).rule.nsColor.withAlphaComponent(0.35)
    }

    override func hitTest(_ point: NSPoint) -> NSView? { nil }

    override func viewDidMoveToWindow() {
        super.viewDidMoveToWindow()
        scheduleStyle()
    }

    func apply(onGlass: Bool, revision: Int) {
        guard onGlass != self.onGlass || revision != self.revision else { return }
        self.onGlass = onGlass
        self.revision = revision
        scheduleStyle()
    }

    private func scheduleStyle() {
        DispatchQueue.main.async { [weak self] in self?.styleNearestTable() }
    }

    private func styleNearestTable() {
        guard window != nil, let table = nearestTable() else { return }
        if onGlass {
            table.backgroundColor = .clear
            table.usesAlternatingRowBackgroundColors = false
            table.gridStyleMask = .solidHorizontalGridLineMask
            table.gridColor = Self.ruleColor
            table.enclosingScrollView?.drawsBackground = false
        } else {
            table.backgroundColor = .controlBackgroundColor
            table.usesAlternatingRowBackgroundColors = true
            table.gridStyleMask = []
            table.enclosingScrollView?.drawsBackground = true
        }
        table.needsDisplay = true
    }

    private func nearestTable() -> NSTableView? {
        var ancestor = superview
        while let view = ancestor {
            if let table = Self.firstTable(in: view) { return table }
            ancestor = view.superview
        }
        return nil
    }

    private static func firstTable(in view: NSView) -> NSTableView? {
        if let table = view as? NSTableView { return table }
        for subview in view.subviews {
            if let found = firstTable(in: subview) { return found }
        }
        return nil
    }
}

private struct InsetTile: ViewModifier {
    var tint: Color
    var caution: Color?

    func body(content: Content) -> some View {
        let shape = RoundedRectangle(cornerRadius: 8), onGlass = GraphColors.shared.retro.isGlass
        content
            .background(onGlass ? Color.primary.opacity(0.045) : tint.fillShade.opacity(0.08), in: shape)
            .overlay { shape.strokeBorder(caution ?? (onGlass ? Color.primary.opacity(0.10) : tint.opacity(0.22))) }
    }
}

/// What a selected row or chip sits in, pressed into the plate: shaded along
/// the top, light along the foot.
struct Recess: View {
    @Environment(\.instrumentLook) private var look

    var body: some View {
        let shape = RoundedRectangle(cornerRadius: 5), ink = look.ink
        shape.fill(ink.selection.color)
            .overlay {
                shape.strokeBorder(LinearGradient(colors: [.black.opacity(ink.isDark ? 0.55 : 0.28), .clear],
                                                  startPoint: .top, endPoint: .center), lineWidth: 1)
            }
            .background { shape.fill(ink.plateEdge.color).offset(y: 1) }
    }
}

/// A line scored in the plate: a dark cut with light on its far lip.
struct PlateCut: View {
    var isVertical = false
    @Environment(\.instrumentLook) private var look

    var body: some View {
        let lines = isVertical ? AnyLayout(HStackLayout(spacing: 0)) : AnyLayout(VStackLayout(spacing: 0))
        lines {
            line(look.ink.plateCut)
            line(look.ink.plateEdge)
        }
        .accessibilityHidden(true)
    }

    private func line(_ ink: ColorContrast.RGB) -> some View {
        ink.color.frame(width: isVertical ? 1 : nil, height: isVertical ? nil : 1)
    }
}
