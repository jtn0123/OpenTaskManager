import AppKit
import OTMKit
import SwiftUI

/// A volume, or several added up, as a slim bar lit as far as it's full, in
/// the attention ink when it's low on space.
struct StorageBar: NSViewRepresentable {
    static let height: CGFloat = 8

    var used: UInt64
    var total: UInt64
    /// In the attention ink, whatever share is used.
    var isLow: Bool
    @Environment(\.instrumentLook) private var look

    func makeNSView(context: Context) -> StorageBarView { StorageBarView() }

    func updateNSView(_ view: StorageBarView, context: Context) {
        view.update(self, look: look)
    }

    func sizeThatFits(_ proposal: ProposedViewSize, nsView: StorageBarView, context: Context) -> CGSize? {
        CGSize(width: proposal.replacingUnspecifiedDimensions().width, height: Self.height)
    }
}

final class StorageBarView: InstrumentLayerView {
    private var content: StorageBar?
    private var shown: (gauge: StorageGauge, isLow: Bool)?
    private let track = StillLayer.plain()
    private let used = StillLayer.plain()

    override var parts: [CALayer] {
        track.masksToBounds = true
        track.addSublayer(used)
        return [track]
    }

    func update(_ new: StorageBar, look: InstrumentLook) {
        content = new
        let gauge = StorageGauge(used: new.used, total: new.total)
        updateLayers(look: look, changed: shown.map { $0.gauge != gauge || $0.isLow != new.isLow } ?? true)
    }

    override func rebuild() {
        guard let content else { return }
        let gauge = StorageGauge(used: content.used, total: content.total), wasShown = shown != nil && track.frame == bounds
        shown = (gauge, content.isLow)
        let radius = bounds.height / 2
        (track.frame, track.cornerRadius, used.cornerRadius) = (bounds, radius, radius)
        track.backgroundColor = look.ink.off.cgColor
        used.backgroundColor = (content.isLow ? look.ink.warn : look.ink.lit).cgColor
        InstrumentEase.move(used, to: CGRect(x: 0, y: 0, width: snap(gauge.lit(of: bounds.width)), height: bounds.height), eased: wasShown)
    }
}
