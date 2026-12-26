import OTMKit
import SwiftUI

/// The fourth band: GPU, Power, Disk and Network, four across or two by two.
struct ResourceRegions: View {
    var layout: InstrumentPageLayout
    var readings: OverviewReadings
    var open: (Resource) -> Void

    static func height(_ layout: InstrumentPageLayout) -> Double {
        let rows = Double(4 / layout.resourceColumns)
        return rows * ResourcePanel<EmptyView>.height + rows - 1
    }

    var body: some View {
        let count = layout.resourceColumns, height = ResourcePanel<EmptyView>.height
        ZStack(alignment: .topLeading) {
            ForEach(0..<4, id: \.self) { index in
                let column = layout.column(index % count, of: count), top = Double(index / count) * (height + 1)
                let x = column.start - InstrumentPageLayout.leading
                if index % count > 0 {
                    GlassRule(length: 160, isVertical: true)
                        .place(layout.divider(before: index % count, of: count) - InstrumentPageLayout.leading, top + 10)
                } else if index > 0 {
                    GlassRule(length: layout.contentWidth).place(0, top - 1)
                }
                region(index, width: column.width).place(x, top)
            }
        }
        .frame(width: layout.contentWidth, height: Self.height(layout), alignment: .topLeading)
    }

    @ViewBuilder private func region(_ index: Int, width: Double) -> some View {
        switch index {
        case 0: GPURegion(width: width, readings: readings, open: open).lit(as: .gpu)
        case 1: PowerRegion(width: width, readings: readings, open: open).lit(as: .power)
        case 2: DiskRegion(width: width, readings: readings, open: open).lit(as: .disk)
        default: NetworkRegion(width: width, readings: readings, open: open).lit(as: .network)
        }
    }
}

extension AppModel {
    /// "2 min" of traces, history and core peaks, or as long as that many
    /// samples take at the update speed.
    var tracedSpan: String { Format.timeSpan(Double(LoadCurves.samples) * samplingInterval) }
}

private extension OverviewReadings {
    /// Why nobody is named beside a resource whose use by app is read.
    var idleApps: String { hasRates ? "Every app idle" : "Reading apps…" }
}

private struct GPURegion: View {
    @Environment(AppModel.self) private var model
    var width: Double
    var readings: OverviewReadings
    var open: (Resource) -> Void

    var body: some View {
        GlassRegion(width: width, height: ResourcePanel<EmptyView>.height, help: "Open GPU in Performance") {
            // Without one, the page still says what this Mac does have.
            open(model.snapshot?.gpus.first.map { .gpu($0.id) } ?? .cpu)
        } content: {
            GPUPanel(width: width, readings: readings)
        }
    }
}

private struct GPUPanel: View {
    @Environment(AppModel.self) private var model
    var width: Double
    var readings: OverviewReadings

    var body: some View {
        let snapshot = model.snapshot, gpu = snapshot?.gpus.first, busy = gpu?.deviceUtilization
        let readings = self.readings.updated(by: model)
        let history = busy == nil ? nil : gpu.flatMap { model.gpuHistory[$0.id] }
        let peak = history?.peak(last: LoadCurves.samples), top = TraceScale.share.top(peak: history?.peak(last: LoadCurves.points) ?? 0)
        let absence = snapshot == nil ? "" : gpu == nil ? "No GPU found"
            : model.reportsProcessGPU == false ? "GPU time by app not reported" : readings.idleApps
        let figure = Format.percent(readings.gpu?.value ?? 0)
        ResourcePanel(
            name: "GPU", width: width,
            facts: [gpu?.coreCount.map { "\($0) \($0 == 1 ? "core" : "cores")" } ?? gpu?.tellingName ?? "",
                    "Memory " + (gpu?.memoryInUse.map { Format.compactBytes(Double($0)) } ?? "—"),
                    "Peak " + (peak.map { Format.percent($0) } ?? "—")],
            leader: GlassLeader(leader: readings.gpu, figure: figure, absence: absence, width: width),
            trace: InstrumentTrace(sample: snapshot?.uptime ?? 0, values: history?.values ?? [], top: top),
            caption: gpu != nil && busy == nil ? Unavailable.gpuUtilization : "Last \(model.tracedSpan)",
            scale: history == nil ? "" : TraceScale.share.caption(top: top),
            spoken: "GPU, " + (busy.map { "\(Format.percent($0)) busy" } ?? "load not reported")
                + (readings.gpu.map { ", \($0.name) using the most at \(figure)" } ?? ". \(absence)")
        ) {
            InstrumentFigure(value: busy, pitch: ResourcePanel<EmptyView>.pitch(width)) { Format.percent($0) }
        }
    }
}

private struct PowerRegion: View {
    var width: Double
    var readings: OverviewReadings
    var open: (Resource) -> Void

    var body: some View {
        GlassRegion(width: width, height: ResourcePanel<EmptyView>.height,
                    help: "Open Power in Performance. An app's power is macOS's estimate for its CPU and GPU work, "
                        + "so apps don't add up to the whole Mac's.") {
            open(.power)
        } content: {
            PowerPanel(width: width, readings: readings)
        }
        .samplingDemand(.sensors)
    }
}

private struct PowerPanel: View {
    @Environment(AppModel.self) private var model
    var width: Double
    var readings: OverviewReadings

    var body: some View {
        let snapshot = model.snapshot, power = snapshot?.power, sensors = model.sensors
        let readings = self.readings.updated(by: model)
        let watts = power?.systemWatts ?? power?.components?.total
        // The history keeps the whole Mac's figure alone, zero where there's none.
        let history = power?.systemWatts == nil ? [] : model.powerHistory.values
        let top = TraceScale.watts.top(peak: GraphMath.finitePeak(history, last: LoadCurves.points))
        let hottest = sensors?.hottest(.chip).map { Format.fixed($0, 1) + " °C" }
        // Several fans run at about one speed; the fastest speaks for them.
        let fan = sensors?.fans.map(\.rpm).max()
        let absence = snapshot == nil ? "" : model.measuresProcessEnergy == false ? "Power by app not reported" : readings.idleApps
        let figure = Self.watts(readings.power?.value ?? 0)
        ResourcePanel(
            name: "Power", width: width,
            facts: InstrumentWords.powerFacts(thermal: power?.thermalState, hottest: hottest, fans: fan.map(Self.speed), battery: power?.battery) {
                Self.fact($0).width + Self.nameRoom <= width
            },
            leader: GlassLeader(leader: readings.power, figure: figure, absence: absence, width: width),
            trace: InstrumentTrace(sample: snapshot?.uptime ?? 0, values: history, top: top),
            caption: snapshot != nil && watts == nil ? "Power not reported"
                : power != nil && history.isEmpty ? "History not kept" : "Last \(model.tracedSpan)",
            scale: history.isEmpty ? "" : TraceScale.watts.caption(top: top),
            spoken: "Power, " + (watts.map(Format.watts) ?? "not reported")
                + (readings.power.map { ", \($0.name) using the most at an estimated \(figure)" } ?? ". \(absence)")
                + (power.map { ". Thermal state \($0.thermalState.rawValue)" } ?? "") + (hottest.map { ", hottest \($0)" } ?? "")
                + (power?.battery.map { ", " + InstrumentWords.spokenBattery($0) } ?? "")
        ) {
            InstrumentFigure(value: watts, pitch: ResourcePanel<EmptyView>.pitch(width)) { Format.fixed($0, $0 >= 99.95 ? 0 : 1) + " W" }
        }
    }

    /// As coarse as the figure above it, and milliwatts under one.
    private static func watts(_ value: Double) -> String { value < 1 ? Format.watts(value) : Format.fixed(value, 1) + " W" }

    /// The panel's name and the least gap after it, beside the first fact.
    private static let nameRoom = 48.0

    /// A fact as `ResourcePanel` sets it, to measure.
    private static func fact(_ text: String) -> InstrumentCaption { InstrumentCaption(text, ink: InstrumentInk.night.ink2) }

    private static func speed(_ rpm: Double) -> String { rpm < 1 ? "off" : Format.rpm(rpm) }
}

private struct DiskRegion: View {
    @Environment(AppModel.self) private var model
    var width: Double
    var readings: OverviewReadings
    var open: (Resource) -> Void

    var body: some View {
        GlassRegion(width: width, height: ResourcePanel<EmptyView>.height,
                    help: "Open Disk in Performance. Every disk's reads and writes, added up.") {
            open(model.snapshot?.disks.first.map { .disk($0.id) } ?? .cpu)
        } content: {
            DiskPanel(width: width, readings: readings)
        }
    }
}

private struct DiskPanel: View {
    @Environment(AppModel.self) private var model
    var width: Double
    var readings: OverviewReadings

    var body: some View {
        let snapshot = model.snapshot, disks = snapshot?.disks ?? []
        let readings = self.readings.updated(by: model)
        PairedPanel(
            name: "Disk", fact: Self.fact(disks), names: ("Read", "Write"), width: width, sample: snapshot?.uptime ?? 0,
            rates: disks.isEmpty ? nil : (disks.reduce(0) { $0 + $1.readBytesPerSecond }, disks.reduce(0) { $0 + $1.writeBytesPerSecond }),
            histories: (disks.compactMap { model.diskReadHistory[$0.id]?.values }, disks.compactMap { model.diskWriteHistory[$0.id]?.values }),
            leader: readings.disk, absence: snapshot == nil ? "" : disks.isEmpty ? "No disks found" : readings.idleApps
        )
    }

    private static func fact(_ disks: [DiskSample]) -> String {
        guard let disk = disks.first, disks.count == 1 else { return disks.isEmpty ? "" : "All \(disks.count) disks" }
        let place = disk.isInternal.map { $0 ? "Internal " : "External " } ?? ""
        return disk.isSolidState == true ? place + "SSD" : place.isEmpty ? "Disk" : place + "disk"
    }
}

private struct NetworkRegion: View {
    @Environment(AppModel.self) private var model
    var width: Double
    var readings: OverviewReadings
    var open: (Resource) -> Void

    var body: some View {
        GlassRegion(width: width, height: ResourcePanel<EmptyView>.height,
                    help: "Open Network in Performance. In bytes a second, as disks are here; Performance shows bits, "
                        + "as links are sold by. One byte is eight bits.") {
            let links = model.snapshot?.network ?? []
            open((links.first(where: \.isPrimary) ?? links.first).map { .network($0.id) } ?? .cpu)
        } content: {
            NetworkPanel(width: width, readings: readings)
        }
    }
}

private struct NetworkPanel: View {
    @Environment(AppModel.self) private var model
    var width: Double
    var readings: OverviewReadings

    var body: some View {
        let snapshot = model.snapshot, links = snapshot?.network.filter(\.isPrimary) ?? []
        let readings = self.readings.updated(by: model)
        let store = model.networkActivity
        let absence = snapshot == nil ? "" : links.isEmpty ? "No active connection" : store.isUnavailable ? "Traffic by app not available"
            : store.hasMeasured ? "Every app quiet" : "Measuring by app…"
        let connected = links.count == 1 ? links[0].displayName : "All \(links.count) links"
        PairedPanel(
            name: "Network", fact: snapshot == nil ? "" : links.isEmpty ? "Not connected" : connected,
            names: ("Down", "Up"), width: width, sample: snapshot?.uptime ?? 0,
            rates: links.isEmpty ? nil : (links.reduce(0) { $0 + $1.receivedBytesPerSecond }, links.reduce(0) { $0 + $1.sentBytesPerSecond }),
            histories: (links.compactMap { model.networkInHistory[$0.id]?.values }, links.compactMap { model.networkOutHistory[$0.id]?.values }),
            leader: links.isEmpty ? nil : readings.network, absence: absence
        )
    }
}

/// Disk's and Network's panel: what comes in over what goes out, on one scale.
private struct PairedPanel: View {
    var name: String
    var fact: String
    var names: (String, String)
    var width: Double
    var sample: TimeInterval
    var rates: (Double, Double)?
    /// Each device's, which add up.
    var histories: ([[Double]], [[Double]])
    var leader: OverviewReadings.Leader?
    var absence: String

    var body: some View {
        let first = Self.sum(histories.0), second = Self.sum(histories.1), last = LoadCurves.points
        let scale = PairedTraceScale(.bytes, firstPeak: GraphMath.finitePeak(first, last: last), secondPeak: GraphMath.finitePeak(second, last: last))
        let total = rates.map { $0 + $1 } ?? 0
        let share = Format.rateShare(leader?.value ?? 0, of: total), isRoomy = width >= ResourcePanel<EmptyView>.roomy
        let alone = Format.rateParts(leader?.value ?? 0)
        // An average has no part in what's moving now.
        let hasShare = isRoomy && leader?.isLately != true
        ResourcePanel(
            name: name, width: width, facts: [fact],
            leader: GlassLeader(leader: leader, figure: hasShare ? share.part : alone.figure, rest: hasShare ? share.whole : " " + alone.unit,
                                absence: absence, width: width),
            trace: InstrumentTrace(sample: sample, values: first, below: .init(values: second, base: scale.base), top: scale.top),
            caption: isRoomy ? "\(names.0) above, \(names.1.lowercased()) below" : "\(names.0) over \(names.1.lowercased())",
            scale: first.isEmpty ? "" : TraceScale.bytes.caption(top: scale.top),
            spoken: "\(name), " + (rates.map { "\(names.0.lowercased()) \(Self.rate($0)), \(names.1.lowercased()) \(Self.rate($1))" } ?? fact)
                + (leader.map { ", \($0.name) using the most at \(alone.figure) \(alone.unit)" } ?? ". \(absence)")
        ) {
            PairedFigures(names: names, rates: rates, width: width)
        }
    }

    /// One device's history is already the sum.
    private static func sum(_ histories: [[Double]]) -> [Double] {
        histories.count == 1 ? histories[0] : GraphMath.tailSum(histories)
    }

    private static func rate(_ value: Double) -> String {
        let parts = Format.rateParts(value)
        return "\(parts.figure) \(parts.unit)"
    }
}
