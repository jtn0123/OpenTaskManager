import OTMKit
import SwiftUI

/// A meter for every logical CPU, which opens the CPU page's graphs of them.
struct CoresRegion: View {
    static let height = 198.0

    var width: Double
    var open: () -> Void

    var body: some View {
        GlassRegion(width: width, height: Self.height, help: "Open each core's graph in Performance", action: open) {
            CoresPanel(width: width)
        }
    }
}

private struct CoresPanel: View {
    @Environment(AppModel.self) private var model
    @Environment(\.instrumentLook) private var look
    var width: Double

    var body: some View {
        let snapshot = model.snapshot
        let usage = snapshot?.cpu.coreUsage ?? [], groups = CoreMeterGroup.groups(model.topology)
        ZStack(alignment: .topLeading) {
            Text("Cores").glassText(.glassHeading, look.ink.ink).place(0, 12)
            HStack(spacing: 10) {
                // The ticks' own colours, one for each type of core.
                HStack(spacing: 2) {
                    look.ink.mid.color.frame(width: 14, height: 1.5)
                    if groups.count > 1, look.ink.second != look.ink.first {
                        look.ink.second.mid.color.frame(width: 14, height: 1.5)
                    }
                }
                Text("Peak, last \(model.tracedSpan)").glassText(.metadata, look.ink.ink2)
            }
            .frame(width: width, alignment: .trailing)
            .place(0, 12)
            CoreMeters(sample: snapshot?.uptime ?? 0, groups: groups, usage: usage,
                       peaks: model.coreHistory.map { $0.peak(last: LatticeColumns.samples) })
                .frame(width: width, height: CoreMeters.height(segments: CoreMeter.standardSegments))
                .place(0, 43)
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(spoken(usage))
    }

    /// Each type's average, not a figure a core.
    private func spoken(_ usage: [Double]) -> String {
        let groups = CoreMeterGroup.groups(model.topology).compactMap { group -> String? in
            let shares = group.cpus.compactMap { usage.indices.contains($0) && usage[$0].isFinite ? usage[$0] : nil }
            guard let busiest = shares.max() else { return nil }
            let average = shares.reduce(0, +) / Double(shares.count)
            return "\(group.label), average \(Format.percent(average)), busiest \(Format.percent(busiest))"
        }
        return "Cores. " + (groups.isEmpty ? "Not read yet" : groups.joined(separator: ". "))
    }
}

/// Memory in use: how much, of what kind, who holds the most, and how hard
/// macOS is working to find more.
struct MemoryRegion: View {
    static let height = 198.0

    var width: Double
    var readings: OverviewReadings
    var open: () -> Void

    var body: some View {
        GlassRegion(width: width, height: Self.height, help: "Open Memory in Performance", action: open) {
            MemoryPanel(width: width, readings: readings)
        }
    }
}

private struct MemoryPanel: View {
    private static let pitch = 5.0

    @Environment(AppModel.self) private var model
    @Environment(\.instrumentLook) private var look
    @Environment(\.displayScale) private var scale
    var width: Double
    var readings: OverviewReadings

    var body: some View {
        let memory = model.snapshot?.memory
        let readings = self.readings.updated(by: model)
        let isTight = memory.map { $0.pressure != .normal } ?? false
        ZStack(alignment: .topLeading) {
            Text("Memory").glassText(.glassHeading, look.ink.ink).place(0, 12)
            pressure(memory, isTight: isTight).frame(width: width, alignment: .trailing).place(0, 12)
            // The figure's foot, the line it's part of and who holds the most stand level.
            HStack(alignment: .bottom, spacing: 12) {
                InstrumentFigure(value: memory.map { Double($0.used) / 1_073_741_824 }, pitch: Self.pitch, warns: isTight) {
                    Format.fixed($0, $0 >= 99.95 ? 0 : 1)
                }
                whole(memory).fixedSize().padding(.bottom, -3)
                Spacer(minLength: 12)
                GlassLeader(leader: readings.memory, figure: Format.compactBytes(readings.memory?.value ?? 0), absence: "",
                            width: min(max(width - 250, 120), 194))
                    .padding(.bottom, -2)
            }
            .frame(width: width, height: 7 * Self.pitch, alignment: .bottomLeading)
            .place(0, 38)
            MemoryMeter(memory: memory, warns: isTight).frame(width: width, height: MemoryMeter.height).place(0, 86)
            key(memory).place(0, 150)
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(spoken(memory))
    }

    private func whole(_ memory: MemorySample?) -> some View {
        let physical = memory.map { Format.compactBytes(Double($0.physical), trimsWhole: true) } ?? "—"
        let share = memory.map { Format.percent($0.usedFraction) } ?? ""
        return (Text("of \(physical)" + (share.isEmpty ? "" : ", ")) + Text(share).fontWeight(.semibold))
            .font(.system(size: 15)).monospacedDigit().foregroundStyle(look.ink.ink.color).lineLimit(1)
    }

    @ViewBuilder private func pressure(_ memory: MemorySample?, isTight: Bool) -> some View {
        if let memory {
            HStack(spacing: 5) {
                if isTight { look.ink.warn.color.frame(width: 4, height: 12) }
                Text(InstrumentWords.memoryPressure(memory))
                    .glassText(isTight ? .metadata.weight(.semibold) : .metadata, isTight ? look.ink.warn : look.ink.ink2)
            }
        }
    }

    /// The kinds, each beside its cells' form, with swap apart: it's on disk.
    private func key(_ memory: MemorySample?) -> some View {
        let step = (width * 0.259).rounded(), swap = (width * 0.843).rounded()
        return ZStack(alignment: .topLeading) {
            item("App", memory?.app, .app).place(0, 0)
            item("Wired", memory?.wired, .wired).place(step, 0)
            item("Compressed", memory?.compressed, .compressed).place(step * 2, 0)
            GlassRule(length: 32, isVertical: true).place(swap - 15, 2)
            item("Swap", memory?.swapUsed, nil).place(swap, 0)
            if let caption = memory.flatMap({ MemoryCells($0, width: width, scale: scale).unitCaption }) {
                Text(caption).glassText(.metadata, look.ink.ink2).frame(width: width, alignment: .trailing).place(0, -72)
            }
        }
    }

    private func item(_ name: String, _ bytes: UInt64?, _ kind: MemoryCells.Kind?) -> some View {
        HStack(alignment: .top, spacing: 7) {
            if let kind { MemoryKeyMark(kind: kind).padding(.top, 2) }
            VStack(alignment: .leading, spacing: 3) {
                Text(name).glassText(.metadata, look.ink.ink2)
                Text(bytes.map { Format.compactBytes(Double($0)) } ?? "—").glassText(.glassHeading, look.ink.ink).monospacedDigit()
            }
        }
        .fixedSize()
    }

    private func spoken(_ memory: MemorySample?) -> String {
        guard let memory else { return "Memory, not read yet" }
        let leader = readings.memory.map { ", \($0.name) using the most at \(Format.compactBytes($0.value))" } ?? ""
        return "Memory, \(Format.percent(memory.usedFraction)) of \(Format.compactBytes(Double(memory.physical), trimsWhole: true)) used\(leader). "
            + "\(InstrumentWords.memoryPressure(memory)). Swap \(Format.compactBytes(Double(memory.swapUsed)))."
    }
}
