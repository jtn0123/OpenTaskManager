import AppKit
import OTMKit
import SwiftUI

/// A volume, or several added up, as a slim row of cells, lit as far as it's
/// full, in the attention ink when it's low on space.
struct StorageCells: NSViewRepresentable {
    static let height: CGFloat = 10

    var used: UInt64
    var total: UInt64
    /// In the attention ink, whatever share is used.
    var isLow: Bool
    @Environment(\.instrumentLook) private var look

    func makeNSView(context: Context) -> StorageCellsView { StorageCellsView() }

    func updateNSView(_ view: StorageCellsView, context: Context) {
        view.update(self, look: look)
    }

    func sizeThatFits(_ proposal: ProposedViewSize, nsView: StorageCellsView, context: Context) -> CGSize? {
        CGSize(width: proposal.replacingUnspecifiedDimensions().width, height: Self.height)
    }
}

final class StorageCellsView: InstrumentLayerView {
    /// The gap's share of a cell's pitch.
    private static let gapShare: CGFloat = 0.314

    private var content: StorageCells?
    private var shown: (gauge: StorageGauge, isLow: Bool)?
    private let used = StillLayer.shape()
    private let free = StillLayer.shape()

    override var parts: [CALayer] { [free, used] }

    func update(_ new: StorageCells, look: InstrumentLook) {
        content = new
        let gauge = StorageGauge(used: new.used, total: new.total, width: bounds.width)
        updateLayers(look: look, changed: shown.map { $0.gauge != gauge || $0.isLow != new.isLow } ?? true)
    }

    override func rebuild() {
        guard let content else { return }
        let gauge = StorageGauge(used: content.used, total: content.total, width: bounds.width)
        shown = (gauge, content.isLow)
        let pitch = bounds.width / (CGFloat(gauge.cells) - Self.gapShare)
        let width = max((pitch * (1 - Self.gapShare) * scale).rounded(.down), 1) / scale
        let lit = CGMutablePath(), dark = CGMutablePath()
        for cell in 0..<gauge.cells {
            (cell < gauge.used ? lit : dark).addRect(CGRect(x: snap(CGFloat(cell) * pitch), y: 0, width: width, height: bounds.height))
        }
        used.path = lit
        free.path = dark
        used.fillColor = (content.isLow ? look.ink.warn : look.ink.lit).cgColor
        free.fillColor = look.ink.off.cgColor
    }
}
