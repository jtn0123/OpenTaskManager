import OTMKit
import SwiftUI

/// "Methodology" at the foot of a benchmark card or section: what the test
/// does and how its figures are taken, folded away so the figures come
/// first. Folded, the line beside the title says in brief what it holds.
/// Warnings that change what a figure means stay out of it, beside the figures.
struct MethodologyDisclosure<Content: View>: View {
    /// What the test measures, in a line: "FP32 compute, memory and fill rate · about 10 s".
    var preview: String
    @ViewBuilder var content: Content
    @State private var isExpanded = false

    var body: some View {
        DetailDisclosure("Methodology", preview: preview, isExpanded: $isExpanded) {
            VStack(alignment: .leading, spacing: 6) { content }
                .font(.explanation)
                .foregroundStyle(.secondaryText)
                .textSelection(.enabled)
                .fixedSize(horizontal: false, vertical: true)
                .padding(.top, 2)
        }
    }
}

/// "Timing unverified" with a caution mark, right under a figure in doubt,
/// the reason and the measured timing in its tooltip.
struct FigureCaveatLabel: View {
    var caveat: BenchmarkFigureCaveat
    /// What was measured, after the reason: "449 ms on the GPU, 492 ms from commit to completion".
    var detail: String?

    var body: some View {
        Label(caveat.title, systemImage: "exclamationmark.triangle.fill")
            .font(.callout.weight(.medium))
            .foregroundStyle(BenchmarkLook.caution)
            .lineLimit(1)
            .help(caveat.explanation + (detail.map { " Each repeat: \($0)." } ?? ""))
    }
}

/// The caution mark alone, before a figure in a table of runs.
struct FigureCaveatMark: View {
    var caveat: BenchmarkFigureCaveat

    var body: some View {
        Image(systemName: "exclamationmark.triangle.fill")
            .imageScale(.small)
            .foregroundStyle(BenchmarkLook.caution)
            .accessibilityLabel(caveat.title)
    }
}

/// Under a table of runs where a figure is marked: what the mark means, in a line.
struct FigureCaveatFootnote: View {
    var caveat: BenchmarkFigureCaveat

    var body: some View {
        HStack(alignment: .firstTextBaseline, spacing: 5) {
            FigureCaveatMark(caveat: caveat)
            Text("\(caveat.title): \(caveat.brief).")
                .font(.explanation)
                .foregroundStyle(.secondaryText)
                .fixedSize(horizontal: false, vertical: true)
        }
        .help(caveat.explanation)
    }
}

// MARK: - Saved runs on a resource's card

/// "Saved runs (7)" under a benchmark or speed-test card's latest figures on
/// a resource's detail. The runs fold away, since the Benchmarks workspace
/// keeps them too, with their trends; Compare in Benchmarks opens it with the
/// newest run and the latest earlier one it can be compared with ticked, at
/// their comparison. Whether the runs show is remembered per test. It
/// changes only with the runs, never with a run's progress or per tick.
struct SavedRunsDisclosure: View, Equatable {
    let kind: BenchmarkKind
    /// Newest first, all on one Mac, volume or interface.
    let runs: [BenchmarkRun]
    /// Where they ran, for the tooltips: "on this Mac", "on Macintosh HD".
    let place: String
    @Setting<Bool, Bool> private var isExpanded: Bool

    init(kind: BenchmarkKind, runs: [BenchmarkRun], place: String) {
        self.kind = kind
        self.runs = runs
        self.place = place
        _isExpanded = Setting(Settings.benchmarkCardShowsRuns(kind))
    }

    nonisolated static func == (lhs: Self, rhs: Self) -> Bool {
        lhs.kind == rhs.kind && lhs.runs == rhs.runs && lhs.place == rhs.place
    }

    var body: some View {
        let pair = BenchmarkComparison.latestPair(runs)
        VStack(alignment: .leading, spacing: 8) {
            HStack(alignment: .firstTextBaseline, spacing: 8) {
                Button { isExpanded.toggle() } label: {
                    HStack(alignment: .firstTextBaseline, spacing: 4) {
                        Image(systemName: "chevron.right")
                            .font(.system(size: 9, weight: .semibold))
                            .rotationEffect(.degrees(isExpanded ? 90 : 0))
                            .frame(width: 10)
                            .foregroundStyle(.secondaryText)
                        Text("Saved runs").fontWeight(.semibold)
                        Text("(\(runs.count))").foregroundStyle(.secondaryText).monospacedDigit()
                    }
                    .font(.callout)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .help(isExpanded ? "Hide the saved runs" : "Show the \(runs.count) runs saved \(place)")
                .accessibilityValue(isExpanded ? "Expanded" : "Collapsed")
                Spacer(minLength: 8)
                Button("Compare in Benchmarks") { BenchmarkWorkspace.shared.compareInWorkspace(runs) }
                    .linkButtonStyle()
                    .font(.explanation)
                    .lineLimit(1)
                    .help(pair.map { "Open the Benchmarks workspace with the runs of \(BenchmarkLook.span($0.earlier.date, $0.later.date)) "
                        + "ticked, at their comparison and every run's trend" }
                        ?? "Open the Benchmarks workspace at this test's trends: no earlier run \(place) can be compared with the newest")
            }
            if isExpanded {
                RunsTable(kind: kind, runs: runs, picking: false, showsTarget: false)
                    .padding(.leading, 14)
                if let caveat = runs.lazy.flatMap(\.measurements).compactMap(\.caveat).first {
                    FigureCaveatFootnote(caveat: caveat)
                        .padding(.leading, 14)
                }
            }
        }
    }
}

// MARK: - Scrolling the workspace

/// What the Benchmarks workspace scrolls to: a test's section, or its comparison.
enum BenchmarkAnchor {
    static func section(_ kind: BenchmarkKind) -> String { "benchmark-section-\(kind.rawValue)" }
    static func comparison(_ kind: BenchmarkKind) -> String { "benchmark-compare-\(kind.rawValue)" }
}

extension EnvironmentValues {
    /// How far over a scroll target the workspace's pinned strip reaches.
    @Entry var benchmarkScrollClearance: CGFloat = 0
}

/// Marks a view as a scroll target that starts `benchmarkScrollClearance`
/// above it, so a jump to the top lands the view under the pinned strip,
/// not behind it.
struct BenchmarkScrollAnchor: ViewModifier {
    let id: String
    @Environment(\.benchmarkScrollClearance) private var clearance

    func body(content: Content) -> some View {
        content.background {
            Color.clear
                .id(id)
                .padding(.top, -clearance)
                .allowsHitTesting(false)
        }
    }
}

/// The qualification stays available once per card; each saved result keeps its build badge.
struct DebugBuildHelp: View {
    let kind: BenchmarkKind
    @State private var isExpanded = false

    var body: some View {
        DetailDisclosure("About debug builds", preview: "", isExpanded: $isExpanded) {
            Text(kind == .gpu
                ? "The GPU runs the same shaders and times them itself in any build, so a debug build's GPU figures match a release "
                    + "build's. The app still keeps build types separate when comparing saved runs."
                : "Debug builds run the app's own CPU workloads many times slower than release builds. These figures describe this "
                    + "build's performance; do not compare them with a release build's. Saved comparisons keep build types separate.")
                .font(.explanation)
                .foregroundStyle(.secondaryText)
                .fixedSize(horizontal: false, vertical: true)
        }
    }
}

struct DebugBadge: View {
    var body: some View {
        let onGlass = GraphColors.shared.retro.isGlass
        HStack(spacing: 4) {
            if onGlass {
                Circle().fill(BenchmarkLook.debug).frame(width: 5, height: 5)
            }
            Text("Debug build")
                .font(.metadata.weight(.medium))
                .foregroundStyle(onGlass ? AnyShapeStyle(.secondaryText) : AnyShapeStyle(BenchmarkLook.debug))
        }
        .padding(.horizontal, 6)
        .padding(.vertical, 1)
        .background(onGlass ? Color.primary.opacity(0.05) : BenchmarkLook.debug.fillShade.opacity(0.16), in: Capsule())
        .overlay(Capsule().strokeBorder(onGlass ? Color.primary.opacity(0.12) : BenchmarkLook.debug.opacity(0.4)))
        .fixedSize()
        .help("Recorded in a debug build. About debug builds explains how to read its figures.")
    }
}
