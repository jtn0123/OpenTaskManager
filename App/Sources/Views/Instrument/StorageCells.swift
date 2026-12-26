import AppKit
import OTMKit
import SwiftUI

/// A volume as a slim row of cells, lit as far as it's full, orange when
/// it's low on space.
struct StorageCells: NSViewRepresentable {
    static let height: CGFloat = 10

    var volume: VolumeInfo
    @Environment(\.instrumentLook) private var look

    func makeNSView(context: Context) -> StorageCellsView { StorageCellsView() }

    func updateNSView(_ view: StorageCellsView, context: Context) {
        view.update(volume, look: look)
    }

    func sizeThatFits(_ proposal: ProposedViewSize, nsView: StorageCellsView, context: Context) -> CGSize? {
        CGSize(width: proposal.replacingUnspecifiedDimensions().width, height: Self.height)
    }
}

final class StorageCellsView: InstrumentLayerView {
    /// The gap's share of a cell's pitch.
    private static let gapShare: CGFloat = 0.314

    private var volume: VolumeInfo?
    private var gauge: StorageGauge?
    private let used = StillLayer.shape()
    private let free = StillLayer.shape()

    override var parts: [CALayer] { [free, used] }

    func update(_ volume: VolumeInfo, look: InstrumentLook) {
        self.volume = volume
        updateLayers(look: look, changed: StorageGauge(volume, width: bounds.width) != gauge)
    }

    override func rebuild() {
        guard let volume else { return }
        let gauge = StorageGauge(volume, width: bounds.width)
        self.gauge = gauge
        let pitch = bounds.width / (CGFloat(gauge.cells) - Self.gapShare)
        let width = max((pitch * (1 - Self.gapShare) * scale).rounded(.down), 1) / scale
        let lit = CGMutablePath(), dark = CGMutablePath()
        for cell in 0..<gauge.cells {
            (cell < gauge.used ? lit : dark).addRect(CGRect(x: snap(CGFloat(cell) * pitch), y: 0, width: width, height: bounds.height))
        }
        used.path = lit
        free.path = dark
        used.fillColor = (gauge.isLow ? look.ink.warn : look.ink.lit).cgColor
        free.fillColor = look.ink.off.cgColor
    }
}
