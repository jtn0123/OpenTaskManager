import OTMKit
import SwiftUI

/// The last band: a row for each mounted volume, which opens Storage.
struct StorageRegion: View {
    /// With one volume.
    static let height = 42.0

    var layout: InstrumentPageLayout
    var open: () -> Void

    var body: some View {
        GlassRegion(width: layout.contentWidth, help: "Open Storage", action: open) { StoragePanel(layout: layout) }
    }
}

private struct StoragePanel: View {
    private static let most = 4
    private static let pitch = 26.0

    @Environment(AppModel.self) private var model
    @Environment(\.instrumentLook) private var look
    var layout: InstrumentPageLayout

    var body: some View {
        let volumes = model.snapshot?.volumes.prefix(Self.most) ?? []
        ZStack(alignment: .topLeading) {
            Text("Storage").glassText(.glassHeading, look.ink.ink).place(0, 13)
            ForEach(Array(volumes.enumerated()), id: \.element.id) { index, volume in
                row(volume).place(0, 13 + Double(index) * Self.pitch)
            }
        }
        .frame(width: layout.contentWidth, height: StorageRegion.height + Self.pitch * Double(max(volumes.count, 1) - 1), alignment: .topLeading)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("Storage. " + (volumes.isEmpty ? "No volumes found" : volumes.map(spoken).joined(separator: ". ")))
    }

    private func row(_ volume: VolumeInfo) -> some View {
        let words = StorageGauge.Words(volume), isLow = StorageGauge(volume, width: cellsWidth).isLow
        return ZStack(alignment: .topLeading) {
            Text(volume.name).glassText(.tableText, look.ink.ink2).truncationMode(.middle)
                .frame(width: cellsStart - 56 - 12, alignment: .leading).place(56, 0)
            StorageCells(volume: volume).frame(width: cellsWidth).place(cellsStart, 3)
            let free = Text(words.free).fontWeight(.semibold).foregroundStyle((isLow ? look.ink.warn : look.ink.ink).color)
            (Text(words.used) + free + Text(words.total))
                .glassText(.tableText, look.ink.ink).monospacedDigit()
                .frame(width: layout.contentWidth, alignment: .trailing)
        }
    }

    /// The cells stand under Power and Disk; on a narrow page, wherever the words leave room.
    private var cellsStart: Double {
        layout.isNarrow ? 190 : layout.column(1, of: 4).start - InstrumentPageLayout.leading
    }

    private var cellsWidth: Double {
        guard layout.isNarrow else {
            let last = layout.column(2, of: 4)
            // In a page just wide enough for four columns the words reach under Disk.
            return min(last.start + last.width - InstrumentPageLayout.leading, layout.contentWidth - 232) - cellsStart
        }
        return layout.contentWidth - 232 - cellsStart
    }

    private func spoken(_ volume: VolumeInfo) -> String {
        "\(volume.name), \(StorageGauge.Words(volume).text)" + (StorageGauge(volume, width: cellsWidth).isLow ? ", low on space" : "")
    }
}
