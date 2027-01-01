import SwiftUI

/// A one-line note among graphs where one would be, so saying a reading
/// can't be made doesn't take its room. The dashed edge marks something
/// missing rather than a reading.
struct NoticeStrip: View {
    var title: String
    var symbol: String
    var color: Color
    var text: String
    var help: String

    var body: some View {
        let shape = RoundedRectangle(cornerRadius: 8)
        HStack(spacing: 6) {
            Image(systemName: symbol).foregroundStyle(color)
            Text(title).fontWeight(.medium).fixedSize()
            Text(text).foregroundStyle(.secondaryText).lineLimit(1).truncationMode(.tail)
            Spacer(minLength: 0)
        }
        .font(.metadata)
        .padding(.horizontal, 10)
        .padding(.vertical, 6)
        .background(color.fillShade.opacity(0.06), in: shape)
        .overlay(shape.strokeBorder(Color.primary.opacity(0.14), style: StrokeStyle(lineWidth: 1, dash: [4, 3])))
        .help(help)
        .accessibilityElement(children: .combine)
    }
}
