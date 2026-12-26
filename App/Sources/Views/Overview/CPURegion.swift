import OTMKit
import SwiftUI

/// The second band: the CPU's load as the page's largest figure, on the same
/// dots as its last two minutes beside it. On a narrow page the figure stands
/// smaller over the history, which keeps its 120 columns at any width.
struct CPURegion: View {
    var layout: InstrumentPageLayout
    var readings: OverviewReadings
    var rows: Int
    var open: () -> Void

    static func height(_ layout: InstrumentPageLayout, rows: Int) -> Double {
        latticeTop(layout) + CPUHistoryLattice.height(rows: rows, pitch: layout.pitch) + 11
    }

    /// From the band's rule to the history, past the figure where it's above it.
    static func latticeTop(_ layout: InstrumentPageLayout) -> Double {
        layout.isNarrow ? 16 + figureHeight(layout) + 16 : 16
    }

    static func figureHeight(_ layout: InstrumentPageLayout) -> Double { Double(HeroGlyphs.rows) * layout.figurePitch }

    var body: some View {
        GlassRegion(width: layout.contentWidth, height: Self.height(layout, rows: rows), help: "Open CPU in Performance", action: open) {
            ZStack(alignment: .topLeading) {
                CPUFigures(layout: layout, readings: readings, isShort: isShort).place(0, 12)
                CPUFigure(pitch: layout.figurePitch).place(figureX, figureY)
                CPULattice(layout: layout, readings: readings, rows: rows)
                    .place(layout.historyStart - InstrumentPageLayout.leading, Self.latticeTop(layout))
            }
        }
    }

    private var figureX: Double { layout.isNarrow ? layout.contentWidth - Double(HeroGlyphs.columns) * layout.figurePitch : 0 }
    /// A history that gave up rows brings the figure up under the second line.
    private var isShort: Bool { !layout.isNarrow && figureY < 12 + 66 + 8 }
    /// Its foot is the history's, dot for dot, where they stand side by side.
    private var figureY: Double {
        layout.isNarrow ? 16 : Self.latticeTop(layout) + Double(rows - HeroGlyphs.rows) * layout.pitch
    }
}

private struct CPUFigure: View {
    @Environment(AppModel.self) private var model
    var pitch: Double

    var body: some View {
        InstrumentFigure.hero(model.snapshot?.cpu.usage, pitch: pitch).accessibilityHidden(true)
    }
}

/// What the figure is made of, and what the whole band says to VoiceOver.
private struct CPUFigures: View {
    @Environment(AppModel.self) private var model
    @Environment(\.instrumentLook) private var look
    var layout: InstrumentPageLayout
    var readings: OverviewReadings
    /// Two lines instead of three.
    var isShort: Bool

    var body: some View {
        let cpu = model.snapshot?.cpu
        let readings = self.readings.updated(by: model)
        let scope = InstrumentWords.cpuScope(cores: model.topology.logicalCores)
        let leader = readings.cpu.first.map { VerdictSentence.User(name: $0.name, value: $0.value) }
        ZStack(alignment: .topLeading) {
            HStack(alignment: .firstTextBaseline, spacing: 10) {
                Text("CPU").glassText(.system(size: 22, weight: .semibold), look.ink.ink)
                if isShort { Text(scope).glassText(.tableText, look.ink.ink2) }
            }
            Text(cpu.map(InstrumentWords.cpuParts) ?? "Not read yet").glassText(.tableText, look.ink.ink).monospacedDigit().place(0, 32)
            if !isShort { Text(scope).glassText(.tableText, look.ink.ink2).place(0, 50) }
        }
        .fixedSize()
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(InstrumentWords.spokenCPU(usage: cpu?.usage, leader: leader, scale: model.cpuScale) + ". "
            + (cpu.map(InstrumentWords.cpuParts) ?? "") + ". \(scope).")
    }
}

private struct CPULattice: View {
    @Environment(AppModel.self) private var model
    @Setting(Settings.cpuGraphScale) private var scale: CPUGraphScale
    var layout: InstrumentPageLayout
    var readings: OverviewReadings
    var rows: Int

    var body: some View {
        let history = model.cpuHistory, samples = LatticeColumns.samples
        let sample = model.snapshot?.uptime ?? 0
        let readings = self.readings.updated(by: model)
        let top = scale == .auto ? readings.bounds.bound("cpu", peak: history.peak(last: samples)) : 1
        let leader = readings.cpu.first.map { leader in
            CPUHistoryLattice.Leader(name: leader.name, history: leader.identity.flatMap(model.appGroupHistory), cores: model.topology.logicalCores)
        }
        CPUHistoryLattice(sample: sample, total: history, leaders: model.cpuLeaders, leader: leader, top: top, rows: rows,
                          pitch: layout.pitch, labelWidth: layout.labelWidth, interval: model.samplingInterval)
            .accessibilityElement()
            .accessibilityLabel("CPU history. "
                + InstrumentWords.spokenHistory(shares: history.values.suffix(samples), recorded: history.count, interval: model.samplingInterval))
    }
}
