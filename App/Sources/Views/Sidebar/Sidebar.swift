import AppKit
import OTMKit
import SwiftUI

/// The window's faceplate, in the look's plate colour.
struct PlateBackground: View {
    @Environment(\.instrumentLook) private var look

    var body: some View { look.ink.plate.color.ignoresSafeArea() }
}

/// Carries the plate over the toolbar, so it and the sidebar are one piece.
struct PlateToolbar: ViewModifier {
    @Environment(\.colorScheme) private var scheme

    func body(content: Content) -> some View {
        let ink = InstrumentLook(dark: scheme == .dark, display: GraphColors.shared.retro).ink
        content.toolbarBackground(ink.plate.color, for: .windowToolbar).toolbarBackground(.visible, for: .windowToolbar)
    }
}

/// The pages, on the window's plate: still a native list, so the keyboard,
/// type-select and VoiceOver work as in any sidebar, with the selection drawn
/// as a recess with a lit lamp in place of the accent. The Mac's facts stand
/// at its foot while there's room for both.
struct Sidebar: View {
    /// The pages, then the facts, in points.
    nonisolated private static let roomForFacts = 528.0

    @Binding var page: Page
    @State private var showsFacts = true
    @Environment(\.instrumentLook) private var look

    var body: some View {
        VStack(spacing: 0) {
            List(selection: Binding(get: { page }, set: { if let new = $0 { page = new } })) {
                ForEach(Page.allCases) { item in
                    SidebarRow(page: item, isSelected: item == page).tag(item)
                        .listRowInsets(EdgeInsets(top: 0, leading: -4, bottom: 0, trailing: -4))
                        .listRowSeparator(.hidden)
                        .listRowBackground(Color.clear)
                }
            }
            .scrollContentBackground(.hidden)
            .withoutEdgeEffect()
            .environment(\.defaultMinListRowHeight, 1)
            .background { SidebarTable() }
            .safeAreaInset(edge: .top, spacing: 0) { Color.clear.frame(height: 5) }
            if showsFacts { MacFacts() }
        }
        .onGeometryChange(for: Bool.self) { $0.size.height >= Self.roomForFacts } action: { showsFacts = $0 }
        .background { PlateBackground() }
    }
}

private extension View {
    /// The plate is one flat piece: no blur where the list meets the toolbar.
    @ViewBuilder func withoutEdgeEffect() -> some View {
        if #available(macOS 26, *) {
            scrollEdgeEffectHidden(true, for: .all)
        } else {
            self
        }
    }
}

private struct SidebarRow: View {
    @Environment(\.instrumentLook) private var look
    var page: Page
    var isSelected: Bool

    private var startsGroup: Bool { Page.groups.dropFirst().contains { $0.first == page } }

    var body: some View {
        let ink = look.ink
        VStack(spacing: 0) {
            if startsGroup { PlateCut().padding(.horizontal, 8).padding(.top, 7).padding(.bottom, 6) }
            HStack(spacing: 0) {
                ink.lamp.color.frame(width: 4, height: 12).opacity(isSelected ? 1 : 0)
                    .padding(.leading, 8).padding(.trailing, 10)
                Image(systemName: page.symbol)
                    .font(.system(size: 13, weight: .medium))
                    .foregroundStyle((isSelected ? ink.print : ink.print2).color)
                    .frame(width: 18)
                Text(page.rawValue)
                    .font(.system(size: 13, weight: isSelected ? .semibold : .regular))
                    .foregroundStyle(ink.print.color)
                    .lineLimit(1)
                    .padding(.leading, 8)
                Spacer(minLength: 0)
            }
            .frame(height: 32)
            .background { if isSelected { Recess() } }
            .padding(.vertical, 1)
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(page.rawValue)
    }
}

/// What the selected row sits in: shaded along the top, light along the foot.
private struct Recess: View {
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

/// A line scored in the plate: a dark cut with light on its lower lip.
private struct PlateCut: View {
    @Environment(\.instrumentLook) private var look

    var body: some View {
        VStack(spacing: 0) {
            look.ink.plateCut.color.frame(height: 1)
            look.ink.plateEdge.color.frame(height: 1)
        }
        .accessibilityHidden(true)
    }
}

/// Which Mac this is, read once, and how long it's been up.
private struct MacFacts: View {
    private static let machine = RecordingMachine.current()

    @Environment(AppModel.self) private var model
    @Environment(\.instrumentLook) private var look

    var body: some View {
        let facts = InstrumentWords.macFacts(Self.machine, cores: model.topology.logicalCores)
        VStack(alignment: .leading, spacing: 0) {
            PlateCut().padding(.bottom, 11)
            ForEach(Array(facts.enumerated()), id: \.offset) { index, fact in
                line(Text(fact).fontWeight(index == 0 ? .semibold : .regular), index == 0 ? look.ink.print : look.ink.print2)
            }
            Uptime { line(Text($0).monospacedDigit(), look.ink.print2) }
        }
        .padding(.horizontal, 20)
        .padding(.bottom, 17)
        .accessibilityElement(children: .combine)
    }

    private func line(_ text: Text, _ ink: ColorContrast.RGB) -> some View {
        text.font(.metadata).foregroundStyle(ink.color).lineLimit(1).truncationMode(.tail)
            .frame(maxWidth: .infinity, minHeight: 18, alignment: .leading)
    }
}

/// Alone in reading the sample, whose minutes change once in sixty seconds.
private struct Uptime<Content: View>: View {
    @Environment(AppModel.self) private var model
    @ViewBuilder var content: (String) -> Content

    var body: some View {
        content(InstrumentWords.uptime(model.snapshot?.uptime ?? .nan))
    }
}

/// Stops the list's table drawing its own selection over the rows'.
private struct SidebarTable: NSViewRepresentable {
    func makeNSView(context: Context) -> SidebarTableView { SidebarTableView() }
    func updateNSView(_ view: SidebarTableView, context: Context) { view.clearSelection() }
}

private final class SidebarTableView: NSView {
    override func hitTest(_ point: NSPoint) -> NSView? { nil }

    override func viewDidMoveToWindow() {
        super.viewDidMoveToWindow()
        // The list beside this view is made in the same pass, after it.
        Task { [weak self] in self?.clearSelection() }
    }

    func clearSelection() {
        var above = superview
        while let view = above {
            if let table = Self.table(in: view) {
                if table.selectionHighlightStyle != .none { table.selectionHighlightStyle = .none }
                return
            }
            above = view.superview
        }
    }

    private static func table(in view: NSView) -> NSTableView? {
        if let table = view as? NSTableView { return table }
        for subview in view.subviews {
            if let found = table(in: subview) { return found }
        }
        return nil
    }
}
