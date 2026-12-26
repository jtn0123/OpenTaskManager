import AppKit
import OTMKit
import SwiftUI

/// What everything on the Overview's glass is drawn in: its inks, and how
/// figures are formed. One value, so a view can tell whether the look changed.
struct InstrumentLook: Hashable {
    var ink = InstrumentInk.night
    var style = RetroDisplay.Style.dotMatrix
    /// The glow Settings has asked to be strong, which the figures bake into
    /// their bitmaps. The usual soft one is left out: at these sizes it only
    /// blurs the dots.
    var glows = false

    init(dark: Bool, display: RetroDisplay) {
        ink = .inks(dark: dark, display: display)
        style = display.style
        glows = dark && display.isOn && display.glow == .strong
    }

    init() {}
}

extension EnvironmentValues {
    @Entry var instrumentLook = InstrumentLook()
}

extension View {
    /// Puts the look for the window's appearance and the retro display's
    /// Settings in the environment.
    func instrumentLook() -> some View { modifier(InstrumentLookModifier()) }
}

private struct InstrumentLookModifier: ViewModifier {
    @Environment(\.colorScheme) private var scheme

    func body(content: Content) -> some View {
        content.environment(\.instrumentLook, InstrumentLook(dark: scheme == .dark, display: GraphColors.shared.retro))
    }
}

extension ColorContrast.RGB {
    var nsColor: NSColor { GraphColors.nsColor(self) }
    var cgColor: CGColor { nsColor.cgColor }
    var color: Color { Color(nsColor: nsColor) }
}
