import OTMKit
import SwiftUI

/// How GPU, Power, Disk and Network stand in their columns: name and facts,
/// figures, the app using the most, and two minutes of history over its scale.
struct ResourcePanel<Figures: View>: View {
    static var height: Double { 178 }
    /// Under this width the figures' dots are smaller and the lines shorter.
    static var roomy: Double { 225 }
    static func pitch(_ width: Double) -> Double { width < roomy ? 3 : 4 }

    @Environment(\.instrumentLook) private var look
    var name: String
    var width: Double
    /// At the right: beside the name, then beside the figures.
    var facts: [String]
    var leader: GlassLeader
    var trace: InstrumentTrace
    var caption: String
    var scale: String
    var spoken: String
    @ViewBuilder var figures: Figures

    var body: some View {
        ZStack(alignment: .topLeading) {
            Text(name).glassText(.glassHeading, look.ink.ink).place(0, 10)
            ForEach(Array(facts.enumerated()), id: \.offset) { index, fact in
                Text(fact).glassText(.metadata, look.ink.ink2).monospacedDigit()
                    .frame(width: width, alignment: .trailing)
                    .place(0, index == 0 ? 10 : 15 + Double(index) * 16)
            }
            // The foot of the dots stays where it is as their size changes.
            figures.frame(width: width, height: 28, alignment: .bottomLeading).place(0, 34)
            leader.place(0, 71)
            trace.frame(width: width).place(0, 98)
            HStack(spacing: 4) {
                Text(caption)
                Spacer(minLength: 0)
                Text(scale).monospacedDigit()
            }
            .glassText(.metadata, look.ink.ink2)
            .frame(width: width)
            .place(0, 153)
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(spoken)
    }
}

/// Two rates side by side, each with its direction and unit in type.
struct PairedFigures: View {
    /// The widest name and unit, with the gap before them.
    private static let nameRoom = 40.0

    @Environment(\.instrumentLook) private var look
    var names: (String, String)
    /// Bytes a second; nil where nothing measures them.
    var rates: (Double, Double)?
    var width: Double

    var body: some View {
        let pitch = ResourcePanel<EmptyView>.pitch(width)
        // Room for three digits at all times, so nothing moves as a rate reaches 100.
        let second = min((width * 0.58).rounded(), (width - 17 * pitch - Self.nameRoom).rounded(.down))
        ZStack(alignment: .bottomLeading) {
            figure(names.0, rates?.0, pitch: pitch)
            // Four characters fit there only in a wide column.
            figure(names.1, rates?.1, pitch: pitch, isSecond: true, whole: width - second < 20 * pitch + Self.nameRoom).offset(x: second)
        }
    }

    private func figure(_ name: String, _ rate: Double?, pitch: Double, isSecond: Bool = false, whole: Bool = false) -> some View {
        HStack(alignment: .bottom, spacing: 10) {
            InstrumentFigure(value: rate, pitch: pitch, isSecond: isSecond) { Format.rateFigure($0, toward: rate ?? 0, whole: whole) }
            VStack(alignment: .leading, spacing: 1) {
                Text(name).glassText(.metadata, look.ink.ink)
                Text(rate.map { Format.rateParts($0).unit } ?? "").glassText(.metadata, look.ink.ink2)
            }
            .fixedSize()
        }
    }
}
