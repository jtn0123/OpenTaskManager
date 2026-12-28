import AppKit
import OTMKit
import SwiftUI

extension Font {
    /// A region's name, and figures in type.
    static let glassHeading = Font.tableText.weight(.semibold)
}

extension View {
    /// Sets this at a point of its band, both given from the band's corner,
    /// as the panel's drawing gives them.
    func place(_ x: Double, _ y: Double) -> some View { offset(x: x, y: y) }

    /// Type on the glass: one line, never cut by its neighbours.
    func glassText(_ font: Font = .tableText, _ ink: ColorContrast.RGB) -> some View {
        self.font(font).foregroundStyle(ink.color).lineLimit(1)
    }
}

/// A hairline between bands or columns.
struct GlassRule: View {
    var length: Double
    var isVertical = false
    @Environment(\.instrumentLook) private var look

    var body: some View {
        look.ink.rule.color.frame(width: isVertical ? 1 : length, height: isVertical ? length : 1).accessibilityHidden(true)
    }
}

/// A region of the glass that opens the page about it. Nothing marks it but
/// a faint wash under the pointer, so it costs nothing until then.
struct GlassRegion<Content: View>: View {
    var width: Double
    /// Nil takes the content's.
    var height: CGFloat?
    var help: String
    var action: () -> Void
    @ViewBuilder var content: Content

    var body: some View {
        Button(action: action) {
            content
                .frame(width: width, height: height, alignment: .topLeading)
                .contentShape(Rectangle())
        }
        .buttonStyle(GlassRegionStyle())
        .help(help)
        .accessibilityHint(help)
    }
}

private struct GlassRegionStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label.modifier(GlassHover(isPressed: configuration.isPressed))
    }
}

private struct GlassHover: ViewModifier {
    var isPressed: Bool
    @State private var isHovered = false
    @Environment(\.instrumentLook) private var look

    func body(content: Content) -> some View {
        content
            // Over the content, whose own patches of glass would show through a ground.
            .overlay {
                RoundedRectangle(cornerRadius: 5)
                    .fill(look.ink.ink.color.opacity(isPressed ? 0.1 : isHovered ? 0.05 : 0))
                    .padding(EdgeInsets(top: 5, leading: -9, bottom: 5, trailing: -9))
                    .allowsHitTesting(false)
            }
            .onHover { isHovered = $0 }
    }
}

/// An app's icon, its tile as tall as `size`: the margin icons keep round
/// their tiles hangs outside, so tiles line up with the type beside them. By
/// day it gets a hairline, since a white icon has no edge on pale glass.
struct GlassIcon: View {
    var image: NSImage
    var size: CGFloat
    /// A tile's share of its icon, by Apple's template.
    private static let tile: CGFloat = 824.0 / 1024
    @Environment(\.instrumentLook) private var look

    var body: some View {
        Color.clear
            .frame(width: size, height: size)
            .overlay {
                Image(nsImage: image)
                    .resizable()
                    .interpolation(.high)
                    .frame(width: size / Self.tile, height: size / Self.tile)
            }
            .overlay {
                if !look.ink.isDark {
                    RoundedRectangle(cornerRadius: size * 0.225).strokeBorder(look.ink.lit.color.opacity(0.18), lineWidth: 0.5)
                }
            }
    }
}

/// Who is using the most of a resource: icon, name, and the figure at the
/// line's end. A name too long for its room is cut in the middle, never the figure.
struct GlassLeader: View {
    var leader: OverviewReadings.Leader?
    /// The figure, and what follows it in plain type.
    var figure = ""
    var rest = ""
    /// Said when nobody is named: idle, or why it isn't known.
    var absence: String
    var width: Double
    @Environment(\.instrumentLook) private var look

    var body: some View {
        HStack(spacing: 0) {
            if let leader {
                GlassIcon(image: leader.icon, size: 16).padding(.trailing, 6)
                Text(leader.name).truncationMode(.middle).glassText(.tableText, look.ink.ink)
                Spacer(minLength: 6)
                (Text(figure).fontWeight(.semibold).foregroundStyle(look.ink.ink.color)
                    + Text(leader.isLately ? rest + " lately" : rest).foregroundStyle(look.ink.ink2.color))
                    .font(.tableText).monospacedDigit().lineLimit(1).fixedSize()
            } else {
                Text(absence).glassText(.tableText, look.ink.ink2)
            }
        }
        .frame(width: width, height: 16, alignment: .leading)
    }
}
