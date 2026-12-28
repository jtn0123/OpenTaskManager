import OTMKit
import SwiftUI

/// Measurements that share a name ("Integer" on one worker and on all),
/// side by side in a table under one heading, in one unit.
struct BenchmarkFigureGroup: Identifiable {
    let name: String
    let ids: [String]
    /// "GB/s", and what to divide by for it.
    let unit: String
    let divisor: Double

    var id: String { ids.first ?? name }

    /// The ids in order, grouped by name, each group scaled to its largest figure in `runs`.
    static func groups(_ ids: [String], in runs: [BenchmarkRun]) -> [BenchmarkFigureGroup] {
        var groups: [BenchmarkFigureGroup] = []
        var pending: [String] = []
        func close() {
            guard let first = pending.first, let sample = runs.lazy.compactMap({ $0.measurement(first) }).first else { return }
            let largest = runs.flatMap { run in pending.compactMap { run.measurement($0)?.value } }.max() ?? 0
            let scale = sample.unit.scale(largest)
            groups.append(BenchmarkFigureGroup(name: sample.name, ids: pending, unit: scale.unit, divisor: scale.divisor))
            pending = []
        }
        for id in ids {
            let name = runs.lazy.compactMap { $0.measurement(id)?.name }.first
            if let first = pending.first, runs.lazy.compactMap({ $0.measurement(first)?.name }).first != name { close() }
            pending.append(id)
        }
        close()
        return groups
    }
}

// MARK: - Saved runs and comparison

/// A test's compact saved-run list, newest first, each with a box to pick it for
/// comparison, and the comparison of the two picked. Debug builds' runs are
/// marked; with one run picked, those it can't be compared with drop to
/// secondary text, the reason in their tooltip. It changes only with the runs or the picks.
struct SavedRuns: View, Equatable {
    let kind: BenchmarkKind
    let runs: [BenchmarkRun]

    nonisolated static func == (lhs: Self, rhs: Self) -> Bool {
        lhs.kind == rhs.kind && lhs.runs == rhs.runs
    }

    var body: some View {
        let workspace = BenchmarkWorkspace.shared
        let picked = workspace.picked(kind, among: runs)
        Card {
            VStack(alignment: .leading, spacing: 8) {
                HStack(alignment: .firstTextBaseline, spacing: 8) {
                    Text("Saved runs and sessions").font(.headline)
                    Text(hint(picked))
                        .font(.explanation)
                        .foregroundStyle(.secondaryText)
                        .fixedSize(horizontal: false, vertical: true)
                }
                if runs.isEmpty {
                    Text("No saved runs yet. Run this test below to save its figures.")
                        .font(.explanation)
                        .foregroundStyle(.secondaryText)
                } else {
                    CompactRunsList(runs: runs, picked: picked)
                }
                if let caveat = runs.lazy.flatMap(\.measurements).compactMap(\.caveat).first {
                    FigureCaveatFootnote(caveat: caveat)
                }
                if runs.contains(where: { $0.build?.optimized == false }) { DebugBuildHelp(kind: kind) }
                if picked.count == 2 {
                    PlateCut()
                    ComparisonPanel(kind: kind, earlier: picked[0], later: picked[1])
                        .modifier(BenchmarkScrollAnchor(id: BenchmarkAnchor.comparison(kind)))
                }
            }
        }
    }

    private func hint(_ picked: [BenchmarkRun]) -> String {
        if runs.count < 2 { return "Run the test again to compare two runs." }
        switch picked.count {
        case 0: return "Tick two to compare them."
        case 1: return "Tick one more to compare it with \(BenchmarkLook.when(picked[0].date))."
        default: return ""
        }
    }
}

/// A test's runs, newest first: when, the build and the volume or interface
/// where they differ, then each figure in its column's unit. The headings are
/// secondary text; the runs' figures are body text in the primary colour (a
/// debug run is marked in its Build cell, not dimmed), so they read at a glance.
struct RunsTable: View {
    let kind: BenchmarkKind
    let runs: [BenchmarkRun]
    var picked: [BenchmarkRun] = []
    /// A box on each row to tick it for comparison: the workspace's table has
    /// them, a resource card's doesn't.
    var picking = true
    /// The volume or interface column; nil shows it for the tests that have one.
    /// A card's runs are all on its own volume or interface.
    var showsTarget: Bool?

    var body: some View {
        let ids = Self.ids(runs)
        let groups = BenchmarkFigureGroup.groups(ids, in: runs)
        let variants = groups.contains { $0.ids.count > 1 }
        let showsBuild = runs.contains { $0.build != nil }
        let showsTarget = showsTarget ?? (!kind.measuresThisMac || kind == .disk)
        Grid(alignment: .trailing, horizontalSpacing: 12, verticalSpacing: 4) {
            // A heading wraps over its unit, to three lines ("Random / 4K read / IOPS"), rather than truncate where the card is narrow.
            GridRow(alignment: .bottom) {
                if picking { Text("").gridColumnAlignment(.leading) }
                Text(variants ? "" : "When").gridColumnAlignment(.leading)
                if showsBuild { Text(variants ? "" : "Build").gridColumnAlignment(.leading) }
                if showsTarget { Text(variants ? "" : "On").gridColumnAlignment(.leading) }
                ForEach(groups) { group in
                    Text("\(group.name) \(group.unit)")
                        .lineLimit(3)
                        .multilineTextAlignment(group.ids.count > 1 ? .center : .trailing)
                        .fixedSize(horizontal: false, vertical: true)
                        .gridCellColumns(group.ids.count)
                        .gridCellAnchor(group.ids.count > 1 ? .center : .trailing)
                }
            }
            .font(.tableText)
            .foregroundStyle(.secondaryText)
            if variants {
                GridRow {
                    if picking { Text("") }
                    Text("When")
                    if showsBuild { Text("Build") }
                    if showsTarget { Text("On") }
                    ForEach(groups) { group in
                        ForEach(group.ids, id: \.self) { id in
                            Text(Self.shortVariant(runs.lazy.compactMap { $0.measurement(id)?.variant }.first))
                        }
                    }
                }
                .font(.tableText)
                .foregroundStyle(.secondaryText)
                .help("One worker, then one per logical CPU")
            }
            ForEach(runs) { run in
                RunRow(run: run, groups: groups, showsBuild: showsBuild, showsTarget: showsTarget, picking: picking,
                       picked: picked.contains { $0.id == run.id }, refusal: picking ? refusal(run) : nil)
            }
        }
        .monospacedDigit()
        .lineLimit(1)
    }

    /// Why `run` can't be compared with the one run picked.
    private func refusal(_ run: BenchmarkRun) -> BenchmarkRefusal? {
        guard picked.count == 1, let one = picked.first, one.id != run.id else { return nil }
        guard case let .refused(refusal) = BenchmarkComparison.compare(one, run) else { return nil }
        return refusal
    }

    /// Every measurement's id, in the order the runs list them, newest first.
    private static func ids(_ runs: [BenchmarkRun]) -> [String] {
        var ids: [String] = []
        for run in runs {
            for measurement in run.measurements where !ids.contains(measurement.id) {
                ids.append(measurement.id)
            }
        }
        return ids
    }

    /// "8" for "8 workers", as the column's heading under its measure.
    private static func shortVariant(_ variant: String?) -> String {
        guard let variant else { return "" }
        let first = variant.split(separator: " ").first.map(String.init) ?? variant
        return Int(first) != nil ? first : variant
    }
}

/// A run's row. With one run ticked, a run that can't be compared with it
/// drops to secondary text (still readable, never faded), the reason in its tooltip.
private struct RunRow: View {
    let run: BenchmarkRun
    let groups: [BenchmarkFigureGroup]
    let showsBuild: Bool
    let showsTarget: Bool
    let picking: Bool
    let picked: Bool
    let refusal: BenchmarkRefusal?

    var body: some View {
        let debug = run.build?.optimized == false
        GridRow {
            if picking {
                Toggle("Compare", isOn: Binding(get: { picked }, set: { _ in BenchmarkWorkspace.shared.togglePick(run) }))
                    .toggleStyle(.checkbox)
                    .labelsHidden()
                    .accessibilityLabel("Compare the run of \(BenchmarkLook.when(run.date))")
            }
            Text(BenchmarkLook.when(run.date)).fixedSize()
            if showsBuild {
                if debug {
                    DebugBadge()
                } else {
                    Text(run.build?.title ?? "—").foregroundStyle(.secondaryText)
                }
            }
            if showsTarget {
                // Room for a usual volume name ("Macintosh HD") before the wrapping headings take it.
                Text(run.target?.name ?? "—").truncationMode(.middle).frame(minWidth: 90, maxWidth: 140, alignment: .leading)
            }
            ForEach(groups) { group in
                ForEach(group.ids, id: \.self) { id in
                    let measurement = run.measurement(id)
                    let number = measurement.map { $0.unit.number($0.value, divisor: group.divisor) } ?? "—"
                    let spread = measurement?.plusMinus.map { "\($0) over \(measurement?.repeats ?? 0) repeats" } ?? ""
                    if let caveat = measurement?.caveat {
                        // Marked at the figure, which drops to secondary text.
                        HStack(alignment: .firstTextBaseline, spacing: 3) {
                            FigureCaveatMark(caveat: caveat)
                            Text(number).foregroundStyle(.secondaryText).fontWeight(.regular)
                        }
                        .help("\(caveat.title): \(measurement?.timingDetail ?? caveat.explanation)" + (spread.isEmpty ? "" : " (\(spread))"))
                    } else {
                        Text(number).help(spread)
                    }
                }
            }
        }
        .font(.body)
        .fontWeight(picked ? .semibold : nil)
        .foregroundStyle(refusal != nil ? AnyShapeStyle(.secondaryText) : AnyShapeStyle(.primary))
        .help(refusal.map { "Can't be compared with the run picked: \($0.reason)" } ?? Self.details(run))
    }

    /// What ran and how, then how the Mac stood as it started.
    private static func details(_ run: BenchmarkRun) -> String {
        var parts = [run.build.map { "\($0.title) build · \($0.app)" }, run.osVersion, run.target?.detail].compactMap { $0 }
        parts += run.conditions
        parts.append(run.sessionSummary)
        let started = run.context?.conditionsLine ?? ""
        parts.append(started.isEmpty ? BenchmarkContext.notRecorded : "Started \(started)")
        return parts.joined(separator: " · ")
    }
}

/// The two picked runs compared figure by figure, or why they can't be.
private struct ComparisonPanel: View {
    let kind: BenchmarkKind
    let earlier: BenchmarkRun
    let later: BenchmarkRun

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(alignment: .firstTextBaseline) {
                Text("\(BenchmarkLook.when(earlier.date)) → \(BenchmarkLook.when(later.date))")
                    .font(.callout.weight(.semibold))
                Spacer(minLength: 8)
                Button("Clear") { BenchmarkWorkspace.shared.clearPicks(kind) }
                    .help("Untick both runs")
            }
            switch BenchmarkComparison.compare(earlier, later) {
            case let .refused(refusal):
                HStack(alignment: .top, spacing: 10) {
                    Image(systemName: "nosign").font(.title3).foregroundStyle(BenchmarkLook.debug)
                    VStack(alignment: .leading, spacing: 3) {
                        Text("Not compared").font(.body.weight(.semibold))
                        Text(refusal.reason)
                            .font(.body)
                            .foregroundStyle(.secondaryText)
                            .fixedSize(horizontal: false, vertical: true)
                    }
                }
                .padding(10)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(BenchmarkLook.debug.fillShade.opacity(0.08), in: RoundedRectangle(cornerRadius: 8))
                .overlay(RoundedRectangle(cornerRadius: 8).strokeBorder(BenchmarkLook.debug.opacity(0.35)))
            case let .compared(comparison):
                if let summary = comparison.changes.first?.conditionSummary {
                    FlowRow(spacing: 8, lineSpacing: 4, spreads: false) {
                        Text(comparison.verdictSummary).fontWeight(.medium)
                        Text(summary)
                    }
                    .font(.explanation)
                    .foregroundStyle(BenchmarkLook.caution)
                }
                ChangeTable(changes: comparison.changes)
                if !comparison.contextWarnings.isEmpty {
                    ContextWarnings(warnings: comparison.contextWarnings)
                }
                ForEach(comparison.caveats.filter { $0 != BenchmarkComparison.debugBuildQualification }, id: \.self) { caveat in
                    Label(caveat, systemImage: "info.circle")
                        .font(.explanation)
                        .foregroundStyle(.secondaryText)
                        .fixedSize(horizontal: false, vertical: true)
                }
                Text("A change counts only when the two runs' ranges of repeats, slowest to fastest, don't overlap; "
                    + "± is half a run's range.")
                    .font(.explanation)
                    .foregroundStyle(.secondaryText)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
        .padding(10)
        .background(Color.primary.opacity(0.03), in: RoundedRectangle(cornerRadius: 8))
        .overlay(RoundedRectangle(cornerRadius: 8).strokeBorder(Color.primary.opacity(0.10)))
    }
}

/// How two compared runs' starts differed (power, heat, load, memory, the
/// Mac or the app): warnings beside the figures, apart from the refusals,
/// since the runs are still compared.
private struct ContextWarnings: View {
    let warnings: [BenchmarkContextWarning]

    var body: some View {
        VStack(alignment: .leading, spacing: 5) {
            Label("The runs started differently", systemImage: "exclamationmark.triangle")
                .font(.body.weight(.semibold))
                .foregroundStyle(BenchmarkLook.caution)
            ForEach(warnings) { warning in
                Label {
                    Text(warning.text).fixedSize(horizontal: false, vertical: true)
                } icon: {
                    Image(systemName: Self.symbol(warning.topic)).foregroundStyle(.secondaryText)
                }
                .font(.explanation)
            }
            Text("The figures are compared anyway: these can move them, but don't make the runs incompatible.")
                .font(.explanation)
                .foregroundStyle(.secondaryText)
                .fixedSize(horizontal: false, vertical: true)
        }
        .padding(10)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(BenchmarkLook.caution.fillShade.opacity(0.07), in: RoundedRectangle(cornerRadius: 8))
        .overlay(RoundedRectangle(cornerRadius: 8).strokeBorder(BenchmarkLook.caution.opacity(0.35)))
    }

    private static func symbol(_ topic: BenchmarkContextWarning.Topic) -> String {
        switch topic {
        case .notRecorded: "questionmark.circle"
        case .power: "powerplug"
        case .thermal: "thermometer.medium"
        case .cpuLoad: "cpu"
        case .memory: "memorychip"
        case .hardware: "desktopcomputer"
        case .build: "hammer"
        }
    }
}

private struct ChangeTable: View {
    let changes: [BenchmarkChange]

    var body: some View {
        Grid(alignment: .trailing, horizontalSpacing: 12, verticalSpacing: 4) {
            GridRow {
                Text("Figure").gridColumnAlignment(.leading)
                Text("Earlier")
                Text("Later")
                Text("Change")
                Text("Spread")
                Text("Verdict").gridColumnAlignment(.leading)
            }
            .foregroundStyle(.secondaryText)
            ForEach(changes) { change in
                // Figures keep their width; in a narrow window the name drops
                // its variant to a second line ("Floating point," over "1 worker"),
                // the two spreads stack and the verdict wraps, or keeps only its direction.
                // A figure in doubt in either run is marked at its figures,
                // which drop to secondary text, and its verdict isn't coloured.
                GridRow {
                    ViewThatFits(in: .horizontal) {
                        Text(change.title)
                        Text(change.title.replacingOccurrences(of: ", ", with: ",\n")).lineLimit(2)
                        Text(change.title).lineLimit(2).fixedSize(horizontal: false, vertical: true)
                    }
                    figure(change.unit.format(change.baseline), caveat: change.baselineCaveat, detail: change.baselineTimingDetail)
                    figure(change.unit.format(change.compared), caveat: change.comparedCaveat, detail: change.comparedTimingDetail)
                    Text(change.change.map(BenchmarkChange.formatChange) ?? "—")
                        .fontWeight(change.caveat == nil ? .semibold : .regular)
                        .foregroundStyle(change.caveat == nil ? AnyShapeStyle(.primary) : AnyShapeStyle(.secondaryText))
                        .fixedSize()
                    ViewThatFits(in: .horizontal) {
                        Text(change.spreadText)
                        Text(change.spreadText.replacingOccurrences(of: " / ", with: " /\n")).lineLimit(2)
                    }
                    .multilineTextAlignment(.trailing)
                    .foregroundStyle(.secondaryText)
                    // A qualified verdict keeps its whole wording where it fits, else its
                    // direction alone: the heading over the table names the conditions.
                    ViewThatFits(in: .horizontal) {
                        verdict(change, title: change.verdictTitle)
                        verdict(change, title: change.verdictTitle.replacingOccurrences(of: " · ", with: " ·\n"))
                        verdict(change, title: change.shortVerdictTitle)
                    }
                    .foregroundStyle(BenchmarkLook.color(change))
                    .help(change.verdictExplanation + (change.caveatNote.map { " \($0)" } ?? ""))
                }
            }
        }
        .font(.tableText)
        .monospacedDigit()
        .lineLimit(1)
    }

    private func verdict(_ change: BenchmarkChange, title: String) -> some View {
        Label(title, systemImage: BenchmarkLook.symbol(change))
            .lineLimit(2)
            .fixedSize()
    }

    @ViewBuilder
    private func figure(_ text: String, caveat: BenchmarkFigureCaveat?, detail: String?) -> some View {
        if let caveat {
            HStack(alignment: .firstTextBaseline, spacing: 3) {
                FigureCaveatMark(caveat: caveat)
                Text(text).foregroundStyle(.secondaryText)
            }
            .fixedSize()
            .help(detail ?? "\(caveat.title): \(caveat.explanation)")
        } else {
            Text(text).fixedSize().help(detail ?? "")
        }
    }
}
