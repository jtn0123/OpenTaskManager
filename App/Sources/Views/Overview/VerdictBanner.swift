import OTMKit
import SwiftUI

/// The first band: how the Mac is doing in dots, and who is using the most of
/// what matters beside it, or under it on a narrow page. A click opens the
/// readings behind the verdict.
struct VerdictBanner: View {
    var layout: InstrumentPageLayout
    var readings: OverviewReadings
    @State private var showsDetails = LaunchArgument.string("openPressureDetails") == "YES"

    static func height(_ layout: InstrumentPageLayout) -> Double {
        layout.isNarrow ? wordsHeight(layout) + 40 + VerdictLines.height : max(wordsHeight(layout) + 30, threeLines + 12)
    }

    /// Two lines of the headline and one under it, beside the words.
    static let threeLines = 60.0

    static func wordsHeight(_ layout: InstrumentPageLayout) -> Double { Double(ReadoutGlyphs.rows) * layout.bannerPitch }

    var body: some View {
        GlassRegion(width: layout.contentWidth, height: Self.height(layout), help: SystemPressureSummary.help) {
            showsDetails = true
        } content: {
            VerdictLines(layout: layout, readings: readings)
        }
        // For the hottest reading in its sentence, whatever's scrolled out below.
        .samplingDemand(.sensors)
        .sheet(isPresented: $showsDetails) { SystemPressureDetails().samplingDemand(.window) }
    }
}

private struct VerdictLines: View {
    static let height = 44.0
    private static let iconSize = 34.0
    private static let iconGap = 12.0

    @Environment(AppModel.self) private var model
    @Environment(\.instrumentLook) private var look
    var layout: InstrumentPageLayout
    var readings: OverviewReadings

    var body: some View {
        // Read before anything else, so a sample redraws this.
        let snapshot = model.snapshot
        let readings = self.readings.updated(by: model)
        let verdict = readings.verdict
        let spoken = VerdictSentence(verdict, figures: figures(snapshot))
        let column = layout.column(1, of: 2), wordsHeight = VerdictBanner.wordsHeight(layout)
        let width = layout.isNarrow ? layout.contentWidth : column.width
        let names = InstrumentWords.sentenceNames(width: width - Self.iconSize - Self.iconGap, lines: layout.isNarrow ? 1 : 2)
        let sentence = VerdictSentence(verdict, figures: figures(snapshot, names: names))
        // The words sit on the band's middle, a point low: the rule under it is lighter than the glass's edge.
        let top = layout.isNarrow ? 16 : (VerdictBanner.height(layout) - wordsHeight) / 2 + 1
        ZStack(alignment: .topLeading) {
            InstrumentWordsView(words: verdict.words, pitch: layout.bannerPitch, tone: tone(verdict))
                .place(0, top)
            lines(sentence)
                .frame(width: width, height: layout.isNarrow ? Self.height : VerdictBanner.height(layout) - 12, alignment: .leading)
                .place(layout.isNarrow ? 0 : column.start - InstrumentPageLayout.leading, layout.isNarrow ? wordsHeight + 28 : 7)
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("\(verdict.words.capitalized). \(spoken.headline) \(spoken.detail ?? "")")
    }

    private func lines(_ sentence: VerdictSentence) -> some View {
        HStack(spacing: Self.iconGap) {
            if let icon = icon(sentence.subject) { GlassIcon(image: icon, size: Self.iconSize) }
            VStack(alignment: .leading, spacing: 2) {
                Text(sentence.headline)
                    .font(.system(size: 17, weight: .semibold))
                    .foregroundStyle(look.ink.ink.color)
                    // Two only for a name that needs them.
                    .lineLimit(2)
                if let detail = sentence.detail {
                    // Down to 12 points before a figure at its end is cut.
                    Text(detail).glassText(.tableText, look.ink.ink2).minimumScaleFactor(0.92)
                }
            }
            .monospacedDigit()
        }
    }

    private func tone(_ verdict: InstrumentVerdict) -> InstrumentWordsView.Tone {
        switch verdict.tone {
        case .lit: .lit
        case .attention: .warn
        case .quiet: .mid
        }
    }

    private func icon(_ subject: VerdictSentence.Subject?) -> NSImage? {
        switch subject {
        case .cpu: readings.cpu.first?.icon
        case .memory: readings.memory?.icon
        case .gpu: readings.gpu?.icon
        case nil: nil
        }
    }

    /// What the sentence is made of. `names` shortens the names to what the
    /// lines hold, so a long one never costs the figure after it.
    private func figures(_ snapshot: SystemSnapshot?, names: InstrumentWords.SentenceNames? = nil) -> VerdictSentence.Figures {
        func user(_ leader: OverviewReadings.Leader, _ limit: Int?) -> VerdictSentence.User {
            .init(name: limit.map { InstrumentWords.shortened(leader.name, to: $0) } ?? leader.name, value: leader.value)
        }
        let swap = model.memoryDetail.swapUsed
        let back = min(swap.count, AppModel.shortGraphSpan + 1) - 1
        let before = back > 0 ? swap.value(ago: back) : nil
        return VerdictSentence.Figures(
            cpuScale: model.cpuScale,
            cpu: readings.cpu.enumerated().map { user($1, $0 == 0 ? names?.headline : names?.detail) },
            cpuUsage: snapshot?.cpu.usage ?? 0,
            hasRates: readings.hasRates,
            memory: readings.memory.map { user($0, names?.headline) },
            gpu: readings.gpu.map { user($0, names?.headline) },
            gpuUsage: snapshot?.gpus.compactMap(\.deviceUtilization).max(),
            swapUsed: Double(snapshot?.memory.swapUsed ?? 0),
            swapChange: before.map { Double(snapshot?.memory.swapUsed ?? 0) - $0 },
            swapSpan: Double(max(back, 0)) * model.samplingInterval,
            hottestCelsius: model.sensors?.hottest(.chip)
        )
    }
}
