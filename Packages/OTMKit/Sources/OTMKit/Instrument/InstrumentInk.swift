import Foundation

/// The inks of the instrument Overview and of the plate round it (sidebar
/// and toolbar): a fluorescent tube behind smoked glass by night, a
/// reflective LCD by day. Data and maths only; the app draws with it.
///
/// `warn` means attention and nothing else: orange, except where the panel is
/// lit in so near a colour that orange would pass for a reading, as it is with
/// a colour for each resource (`InstrumentLights`).
public struct InstrumentInk: Sendable, Hashable {
    public typealias RGB = ColorContrast.RGB

    public var isDark: Bool

    /// The panel, its hairline rules, and its edge: the thin line round it
    /// and the lighter one that catches the light under it.
    public var glass: RGB
    public var rule: RGB
    public var edge: RGB
    public var edgeLight: RGB
    /// Type on the glass: figures and names, then captions.
    public var ink: RGB
    public var ink2: RGB
    /// What's lit, the dimmer parts beside it, a deep shade, and the ghost
    /// of what isn't lit.
    public var lit: RGB
    public var mid: RGB
    public var low: RGB
    public var off: RGB
    /// A region's second and third lights: writes under reads, wired and
    /// compressed beside an app's memory, slower cores. The first again where
    /// the panel has one colour, and form alone tells them apart.
    public var second: Light
    public var third: Light
    /// Attention only, and never near `lit`.
    public var warn: RGB
    /// What a lit dot drops on the reflector behind it, offset and never
    /// blurred. Nil by night: a tube lights itself.
    public var shade: RGB?

    /// The faceplate, a recessed shade of it, and the light and dark sides
    /// of its cuts.
    public var plate: RGB
    public var plate2: RGB
    public var plateEdge: RGB
    public var plateCut: RGB
    /// Type on the plate.
    public var print: RGB
    public var print2: RGB
    /// The recess the selected sidebar row sits in, and its lamp.
    public var selection: RGB
    public var lamp: RGB
    /// A key on the plate and its lit top edge.
    public var key: RGB
    public var keyTop: RGB

    /// A colour lit, and dimmer beside that.
    public struct Light: Sendable, Hashable {
        public var lit: RGB
        public var mid: RGB
    }

    /// The region's first light, as a pair.
    public var first: Light { Light(lit: lit, mid: mid) }

    /// How strong the wash under a curve is, at the chart's top and at its foot.
    public struct Wash: Sendable, Hashable {
        public var top: Double
        public var foot: Double
        public static let none = Wash(top: 0, foot: 0)

        public init(top: Double, foot: Double) {
            self.top = top
            self.foot = foot
        }
    }

    /// The wash under a trace's line, in `lit`, and the fuller one of the series below it, in `second`.
    public var traceWash: Wash { isDark ? Wash(top: 0.62, foot: 0.14) : Wash(top: 0.46, foot: 0.12) }
    public var secondWash: Wash { Wash(top: 0.6, foot: 0.6) }
    /// A second trace's area over the first's, faint enough for both to show, and a stack's bands, each edged by its line.
    public var overlapWash: Wash { isDark ? Wash(top: 0.36, foot: 0.08) : Wash(top: 0.28, foot: 0.08) }
    public var bandWash: Wash { isDark ? Wash(top: 0.64, foot: 0.44) : Wash(top: 0.6, foot: 0.46) }
    /// The CPU's: all of the load, and over it the top app's part, much the fuller, so the
    /// two stay apart without colour.
    public var loadWash: Wash { isDark ? Wash(top: 0.6, foot: 0.2) : Wash(top: 0.42, foot: 0.16) }
    public var leaderWash: Wash { isDark ? Wash(top: 0.92, foot: 0.55) : Wash(top: 0.84, foot: 0.5) }

    public static let night = InstrumentInk(
        isDark: true,
        glass: RGB(0x0A0B0D), rule: RGB(0x272B30), edge: RGB(0x000000), edgeLight: RGB(0x3C3E43),
        ink: RGB(0xF0F3F4), ink2: RGB(0xA2A9B0),
        lit: RGB(0x2BEFB0), mid: RGB(0x0B8D66), low: RGB(0x07573F), off: RGB(0x0C1C19),
        second: Light(lit: RGB(0x2BEFB0), mid: RGB(0x0B8D66)), third: Light(lit: RGB(0x2BEFB0), mid: RGB(0x0B8D66)),
        warn: RGB(0xFF8A3D), shade: nil,
        plate: RGB(0x212226), plate2: RGB(0x1C1D21), plateEdge: RGB(0x36373C), plateCut: RGB(0x111215),
        print: RGB(0xE4E6E9), print2: RGB(0xA6A9AF),
        selection: RGB(0x111215), lamp: RGB(0x2BEFB0), key: RGB(0x2C2D32), keyTop: RGB(0x43454B)
    )

    public static let day = InstrumentInk(
        isDark: false,
        glass: RGB(0xF7F6F1), rule: RGB(0xD9D6CB), edge: RGB(0xA9A698), edgeLight: RGB(0xFFFFFF),
        ink: RGB(0x1B1B18), ink2: RGB(0x55534B),
        lit: RGB(0x007A58), mid: RGB(0x3FA583), low: RGB(0x94C9B3), off: RGB(0xE4EDE6),
        second: Light(lit: RGB(0x007A58), mid: RGB(0x3FA583)), third: Light(lit: RGB(0x007A58), mid: RGB(0x3FA583)),
        warn: RGB(0xA23205), shade: RGB(0xDDDACF),
        plate: RGB(0xE4E1D8), plate2: RGB(0xDAD7CC), plateEdge: RGB(0xF7F5EF), plateCut: RGB(0xBAB6A9),
        print: RGB(0x282620), print2: RGB(0x5C594E),
        selection: RGB(0xCFCBBE), lamp: RGB(0x007A58), key: RGB(0xF2F0E9), keyTop: RGB(0xFFFFFF)
    )

    /// The inks for an appearance under a retro tint. `.color` is the
    /// panel's own; one colour re-lights the readings in that colour alone,
    /// with type, glass and plate as they were, and `warn` too unless it's
    /// close to that colour.
    public static func inks(dark: Bool, tint: RetroDisplay.Tint = .color) -> InstrumentInk {
        let base = dark ? night : day
        guard !tint.isMulticolor else { return base }
        // By night the lit parts are the tone itself; by day they are an ink of its hue, dark enough for the pale glass.
        let tone = tint.tone
        var inks = base.lit(in: dark ? tone : tone.atLightness(Self.dayInkLightness)) { tone.atLightness($0) }
        inks.lamp = inks.lit
        // Orange on amber or red is a shade of the readings. Red stands apart on the one and yellow on the other.
        switch tint {
        case .amber: inks.warn = RGB(dark ? 0xFF4B3E : 0xB0121B)
        case .red: inks.warn = RGB(dark ? 0xFFD23F : 0x855800)
        default: break
        }
        return inks
    }

    /// The inks for the Settings the retro display has. A tint is part of
    /// that look, so with it off the panel keeps its own colour.
    public static func inks(dark: Bool, display: RetroDisplay) -> InstrumentInk {
        inks(dark: dark, tint: display.isOn ? display.tint : .color)
    }

    /// Inks lit in `ink`, each step taking the share of the contrast
    /// between lit and glass that the panel's own does: equal steps of
    /// lightness ran together at the glass end in red and green. `shade`
    /// gives the ink at a lightness, darker or paler in its own hue.
    func lit(in ink: RGB, shade: (Double) -> RGB) -> InstrumentInk {
        var inks = self
        inks.lit = ink
        inks.mid = step(of: ink, like: mid, shade: shade)
        inks.low = step(of: ink, like: low, shade: shade)
        // A ghost is the glass with a trace of the light, as `off` is.
        inks.off = ColorContrast.composite(ink, opacity: Self.ghostOpacity, over: glass)
        inks.second = inks.first
        inks.third = inks.first
        return inks
    }

    /// `ink` as far toward the glass as `own` stands from the panel's own lit ink.
    private func step(of ink: RGB, like own: RGB, shade: (Double) -> RGB) -> RGB {
        let share = log(ColorContrast.displayP3Ratio(own, glass)) / log(ColorContrast.displayP3Ratio(lit, glass))
        let target = pow(ColorContrast.displayP3Ratio(ink, glass), share)
        // Contrast grows steadily from the glass's lightness to the lit ink's, so bisect for it.
        var (near, far) = (glass.lightness, ink.lightness)
        for _ in 0..<20 {
            let middle = (near + far) / 2
            if ColorContrast.displayP3Ratio(shade(middle), glass) < target { near = middle } else { far = middle }
        }
        return shade(far)
    }

    /// OKLab lightness of a tint's ink on the day glass: as deep as keeps
    /// its hue plain to see.
    static let dayInkLightness = 0.32
    /// How much of `lit` shows in an unlit part.
    static let ghostOpacity = 0.075
}

/// The dots of the panel's figures, as shares of their pitch. They all but
/// touch, and those that aren't lit aren't drawn, so a figure reads as
/// strokes first and as dots second.
public enum InstrumentDots {
    public static let lit = 0.92
    /// Where a lit dot's shade falls by day, right and down.
    public static let shadeOffset = (x: 0.17, y: 0.2)
}
