import OTMKit
import SwiftUI

/// Receive and send rates across the primary network interfaces, with their
/// history: one short row with the rates beside the graph, to sit among
/// Connections' summary cards, over a fixed 2 minutes. Reads the model
/// itself, so on a page that otherwise refreshes slowly only this card
/// redraws every tick. The graph grows to whatever height the row gives it.
struct NetworkTrafficCard: View {
    private static let figureFont = NSFont.numeric(size: 13, weight: .medium)

    @Environment(AppModel.self) private var model
    /// What the graph's column has room for. Set from its width, so it
    /// changes on a resize, never with the numbers.
    @State private var graphRoom = GraphRoom.graphAndAxis

    /// A graph column narrower than a readable graph shows none, and its
    /// time axis shows only where its words fit on one line: squeezed, they
    /// wrapped a letter at a time, made the card (and the cards in its row)
    /// tall, and pushed it past the page's edge.
    private enum GraphRoom {
        case none, graph, graphAndAxis

        init(width: CGFloat) {
            self = width >= 96 ? .graphAndAxis : width >= 40 ? .graph : .none
        }
    }

    var body: some View {
        let links = model.snapshot?.network.filter(\.isPrimary) ?? []
        Card(tint: Theme.network) {
            HStack(alignment: .top, spacing: 12) {
                VStack(alignment: .leading, spacing: 6) {
                    Label("Network traffic", systemImage: "network")
                        .font(.explanation.weight(.medium))
                        .foregroundStyle(.secondaryText)
                    rate(links.reduce(0) { $0 + $1.receivedBytesPerSecond }, symbol: "arrow.down", color: Theme.network).help("Receive")
                    rate(links.reduce(0) { $0 + $1.sentBytesPerSecond }, symbol: "arrow.up", color: Theme.networkSecondary).help("Send")
                }
                // Fixed, so the graph doesn't shift as the numbers change width.
                .frame(width: 112, alignment: .leading)
                VStack(spacing: 2) {
                    if graphRoom == .none {
                        Color.clear
                    } else {
                        graph(links.map(\.id)).frame(minHeight: 34, maxHeight: .infinity)
                    }
                    if graphRoom == .graphAndAxis { TimeAxis(samples: AppModel.shortGraphSpan) }
                }
                .frame(minWidth: 0, maxWidth: .infinity)
                .onGeometryChange(for: GraphRoom.self) { GraphRoom(width: $0.size.width) } action: { graphRoom = $0 }
            }
        }
        .help("Network rates use bits per second (bps, Kbps, Mbps). Disk rates use bytes per second (B/s, KB/s, MB/s). One byte is eight bits.")
    }

    private func graph(_ ids: [String]) -> GraphView {
        GraphView(
            series: [
                GraphSeries(values: GraphMath.tailSum(ids.map { model.networkInHistory[$0]?.values ?? [] }), color: Theme.network),
                GraphSeries(values: GraphMath.tailSum(ids.map { model.networkOutHistory[$0]?.values ?? [] }),
                            color: Theme.networkSecondary, fill: false, dashed: true),
            ],
            // The least scale keeps a quiet link from magnifying noise to full height.
            capacity: AppModel.shortGraphSpan, showsGrid: false, glows: true, minimumCeiling: 125_000, axisUnits: .bits, cornerRadius: 0
        )
    }

    private func rate(_ value: Double, symbol: String, color: Color) -> some View {
        HStack(spacing: 4) {
            Image(systemName: symbol).font(.caption.weight(.bold)).foregroundStyle(color)
            AnimatedNumber(value: value, format: Format.bitsPerSecond, font: Self.figureFont)
        }
    }
}
