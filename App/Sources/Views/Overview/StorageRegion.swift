import OTMKit
import SwiftUI

/// The last band: this Mac's mounted volumes, which open Storage. One has a
/// line to itself; more stand in the resources' columns (`StorageBand`).
struct StorageRegion: View {
    /// With one volume.
    static let height = StorageBand.lineHeight

    var layout: InstrumentPageLayout
    var open: () -> Void

    var body: some View {
        GlassRegion(width: layout.contentWidth, help: "Open Storage", action: open) { StoragePanel(layout: layout) }
    }
}

private struct StoragePanel: View {
    /// "Storage" and the gap after it, before the first volume's name.
    private static let headingRoom = 56.0

    @Environment(AppModel.self) private var model
    @Environment(\.instrumentLook) private var look
    var layout: InstrumentPageLayout

    var body: some View {
        let volumes = model.snapshot?.volumes ?? []
        let band = StorageBand(volumes: volumes.count, columns: layout.resourceColumns)
        ZStack(alignment: .topLeading) {
            Text("Storage").glassText(.glassHeading, look.ink.ink).place(0, band.isLine ? 13 : 11)
            if band.isLine {
                if let volume = volumes.first { line(volume).place(0, 13) }
            } else {
                columns(volumes, band)
            }
        }
        .frame(width: layout.contentWidth, height: band.height, alignment: .topLeading)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("Storage. " + (volumes.isEmpty ? "No volumes found" : volumes.map(spoken).joined(separator: ". ")))
    }

    // MARK: One volume

    private func line(_ volume: VolumeInfo) -> some View {
        let words = StorageGauge.Words(volume), isLow = isLow(volume)
        return ZStack(alignment: .topLeading) {
            name(volume.name, width: cellsStart - Self.headingRoom - 12).place(Self.headingRoom, 0)
            StorageCells(used: volume.usedBytes, total: volume.totalBytes, isLow: isLow).frame(width: cellsWidth).place(cellsStart, 3)
            (Text(words.used) + free(words, isLow: isLow) + Text(words.total))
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

    // MARK: Several

    private func columns(_ volumes: [VolumeInfo], _ band: StorageBand) -> some View {
        ForEach(0..<band.cells, id: \.self) { index in
            let column = layout.column(index % band.columns, of: band.columns)
            cell(index, volumes, band, width: column.width)
                .place(column.start - InstrumentPageLayout.leading, 11 + Double(index / band.columns) * StorageBand.rowPitch)
        }
    }

    @ViewBuilder private func cell(_ index: Int, _ volumes: [VolumeInfo], _ band: StorageBand, width: Double) -> some View {
        let indent = index == 0 ? Self.headingRoom : 0
        if index < band.shown, volumes.indices.contains(index) {
            let volume = volumes[index], words = StorageGauge.Words(volume), isLow = isLow(volume)
            ZStack(alignment: .topLeading) {
                name(volume.name, width: width - indent).place(indent, 0)
                StorageCells(used: volume.usedBytes, total: volume.totalBytes, isLow: isLow).frame(width: width).place(0, 21)
                (free(words, isLow: isLow) + Text(words.total)).glassText(.tableText, look.ink.ink).monospacedDigit().place(0, 36)
            }
        } else if let rest = StorageBand.Rest(volumes.dropFirst(band.shown)) {
            let words = StorageGauge.Words(used: rest.used, available: rest.available, total: rest.total)
            ZStack(alignment: .topLeading) {
                name(rest.name, width: width)
                StorageCells(used: rest.used, total: rest.total, isLow: false).frame(width: width).place(0, 21)
                // One low among them matters more than what they add up to.
                (rest.low > 0 ? Text("\(rest.low) low on space").fontWeight(.semibold).foregroundStyle(look.ink.warn.color)
                    : free(words, isLow: false) + Text(words.total))
                    .glassText(.tableText, look.ink.ink).monospacedDigit().place(0, 36)
            }
        }
    }

    private func name(_ text: String, width: Double) -> some View {
        Text(text).glassText(.tableText, look.ink.ink2).truncationMode(.middle).frame(width: width, alignment: .leading)
    }

    private func free(_ words: StorageGauge.Words, isLow: Bool) -> Text {
        Text(words.free).fontWeight(.semibold).foregroundStyle((isLow ? look.ink.warn : look.ink.ink).color)
    }

    private func isLow(_ volume: VolumeInfo) -> Bool { StorageGauge(volume, width: 0).isLow }

    private func spoken(_ volume: VolumeInfo) -> String {
        "\(volume.name), \(StorageGauge.Words(volume).text)" + (isLow(volume) ? ", low on space" : "")
    }
}
