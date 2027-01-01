import AppKit
import OTMKit
import SwiftUI

/// What everything on the Overview's glass is drawn in: its inks, and how
/// figures are formed. One value, so a view can tell whether the look changed.
struct InstrumentLook: Hashable {
    var ink = InstrumentInk.night
    var style = RetroDisplay.Style.smooth
    /// The glow Settings has asked to be strong, which the figures bake into
    /// their bitmaps. The usual soft one is left out: at these sizes it only
    /// blurs the dots.
    var glows = false
    /// The light each curve sheds round its line, 0 for none.
    var bloom = 0.0

    init(ink: InstrumentInk, display: RetroDisplay) {
        self.ink = ink
        style = display.style
        glows = ink.isDark && display.isOn && display.glow == .strong
        bloom = ink.isDark && display.isOn ? display.bloom.opacity : 0
    }

    init() {}
}

extension EnvironmentValues {
    @Entry var instrumentLook = InstrumentLook()
    /// Every region's inks, worked out once per change of colours.
    @Entry var instrumentLights: InstrumentLights?
}

extension View {
    /// Puts the look for the window's appearance and the retro display's
    /// Settings in the environment.
    func instrumentLook() -> some View { modifier(InstrumentLookModifier()) }

    /// Lights what's inside in `region`'s colour, where the panel has more than one.
    func lit(as region: InstrumentLights.Region) -> some View { modifier(RegionLight(region: region)) }
}

private struct InstrumentLookModifier: ViewModifier {
    @Environment(\.colorScheme) private var scheme

    func body(content: Content) -> some View {
        let colors = GraphColors.shared, display = colors.retro
        let lights = InstrumentLights(dark: scheme == .dark, display: display, palette: colors.palette)
        content
            .environment(\.instrumentLook, InstrumentLook(ink: lights.panel, display: display))
            .environment(\.instrumentLights, lights)
    }
}

private struct RegionLight: ViewModifier {
    var region: InstrumentLights.Region
    @Environment(\.instrumentLook) private var look
    @Environment(\.instrumentLights) private var lights

    func body(content: Content) -> some View {
        var look = look
        if let lights { look.ink = lights[region] }
        return content.environment(\.instrumentLook, look)
    }
}

extension ColorContrast.RGB {
    /// On the glass a colour's shares are of Display P3's primaries, so a light at the edge of
    /// sRGB is as far out as the screen goes. Greys are the same in both.
    var nsColor: NSColor { NSColor(displayP3Red: red, green: green, blue: blue, alpha: 1) }
    var cgColor: CGColor { nsColor.cgColor }
    var color: Color { Color(nsColor: nsColor) }
}
