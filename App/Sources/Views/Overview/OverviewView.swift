import AppKit
import OTMKit
import SwiftUI

/// How the Mac is doing, on one sheet of glass set in the window's plate: the
/// verdict in words, the CPU and its last two minutes, cores and memory, the
/// other resources, and storage. Every region opens the page about it.
///
/// The bands keep one order and only fold on a narrow page
/// (`InstrumentPageLayout`). Nothing here reads a sample: each panel reads
/// the model itself, so a tick redraws figures and never lays out the page.
struct OverviewView: View {
    /// Plate between the glass and the window's edges.
    private static let margin = 8.0
    private static let radius = 8.0
    /// `-openScroll bottom` starts the page scrolled to the end, for screenshots.
    private static let startsAtEnd = LaunchArgument.string("openScroll") == "bottom"

    @Environment(AppModel.self) private var model
    @CurrentPage private var page
    @Environment(\.displayScale) private var scale
    /// The sidebar stands against the glass; without it there's plate there too.
    var sidebarShown: Bool
    @State private var readings = OverviewReadings()
    /// Changes with the volumes mounted, not with a sample.
    @State private var storageHeight = StorageRegion.height

    var body: some View {
        GeometryReader { proxy in
            let leading = sidebarShown ? 0 : Self.margin
            let size = CGSize(width: max(proxy.size.width - leading - Self.margin, 0), height: max(proxy.size.height - Self.margin, 0))
            glass(size)
                .frame(width: size.width, height: size.height)
                .modifier(GlassEdge(radius: Self.radius))
                .offset(x: leading)
        }
        .background { PlateBackground() }
        // Keeps nettop running for Network's busiest app.
        .task { await model.networkActivity.track(model: model) }
    }

    private func glass(_ size: CGSize) -> some View {
        let full = InstrumentPageLayout(width: size.width, scale: scale)
        let scrolls = height(full, rows: rows(full, in: size)) > size.height
        // A scroll bar that's always shown takes its width from the glass.
        let bar = scrolls && NSScroller.preferredScrollerStyle == .legacy
            ? NSScroller.scrollerWidth(for: .regular, scrollerStyle: .legacy) : 0
        let layout = bar > 0 ? InstrumentPageLayout(width: size.width - bar, scale: scale) : full
        return ScrollView {
            bands(layout, rows: rows(layout, in: size))
                .padding(.leading, InstrumentPageLayout.leading)
                .frame(width: layout.width, alignment: .leading)
        }
        .scrollBounceBehavior(.basedOnSize)
        .defaultScrollAnchor(Self.startsAtEnd ? .bottom : .top)
        .followsEnd(Self.startsAtEnd)
    }

    private func bands(_ layout: InstrumentPageLayout, rows: Int) -> some View {
        let openMemory = { open(.memory) }, openCPU = { open(.cpu) }
        return VStack(alignment: .leading, spacing: 0) {
            VerdictBanner(layout: layout, readings: readings)
            CPURegion(layout: layout, readings: readings, rows: rows, open: openCPU).lit(as: .cpu).ruled(layout.contentWidth)
            if layout.isNarrow {
                CoresRegion(width: layout.contentWidth, open: openCPU).lit(as: .cpu).ruled(layout.contentWidth)
                MemoryRegion(width: layout.contentWidth, readings: readings, open: openMemory).lit(as: .memory).ruled(layout.contentWidth)
            } else {
                let memory = layout.column(1, of: 2), leading = InstrumentPageLayout.leading
                ZStack(alignment: .topLeading) {
                    CoresRegion(width: layout.column(0, of: 2).width, open: openCPU).lit(as: .cpu)
                    GlassRule(length: 178, isVertical: true).place(layout.divider(before: 1, of: 2) - leading, 12)
                    MemoryRegion(width: memory.width, readings: readings, open: openMemory).lit(as: .memory).place(memory.start - leading, 0)
                }
                .frame(width: layout.contentWidth, alignment: .topLeading)
                .ruled(layout.contentWidth)
            }
            ResourceRegions(layout: layout, readings: readings, open: open).ruled(layout.contentWidth)
            StorageRegion(layout: layout) { page = .storage }
                .lit(as: .storage)
                .ruled(layout.contentWidth)
                .onGeometryChange(for: Double.self) { $0.size.height } action: { storageHeight = $0 }
        }
    }

    private func rows(_ layout: InstrumentPageLayout, in size: CGSize) -> Int {
        layout.historyRows(spare: size.height - height(layout, rows: InstrumentPageLayout.standardRows))
    }

    private func height(_ layout: InstrumentPageLayout, rows: Int) -> Double {
        VerdictBanner.height(layout) + CPURegion.height(layout, rows: rows) + CoresRegion.height
            + (layout.isNarrow ? MemoryRegion.height : 0) + ResourceRegions.height(layout) + storageHeight
    }

    private func open(_ resource: Resource) {
        model.requestedResource = resource
        page = .performance
    }
}

/// Glass let into the plate: a dark lip round it, and light caught under its foot.
private struct GlassEdge: ViewModifier {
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

private extension View {
    /// The hairline over every band but the first, inside the band's own height.
    func ruled(_ width: Double) -> some View { overlay(alignment: .topLeading) { GlassRule(length: width) } }

    /// For `-openScroll bottom`: the page grows as volumes are read, which
    /// left it short of the end, so it follows the end until someone
    /// scrolls. Without the flag, nothing is attached.
    @ViewBuilder func followsEnd(_ follows: Bool) -> some View {
        if #available(macOS 15, *), follows {
            modifier(FollowsEnd())
        } else {
            self
        }
    }
}

@available(macOS 15, *)
private struct FollowsEnd: ViewModifier {
    @State private var position = ScrollPosition(edge: .bottom)
    @State private var isFollowing = true

    func body(content: Content) -> some View {
        content
            .scrollPosition($position)
            .onScrollGeometryChange(for: CGFloat.self, of: \.contentSize.height) { _, _ in
                if isFollowing { position.scrollTo(edge: .bottom) }
            }
            .onScrollPhaseChange { _, phase in
                if phase == .interacting { isFollowing = false }
            }
    }
}
