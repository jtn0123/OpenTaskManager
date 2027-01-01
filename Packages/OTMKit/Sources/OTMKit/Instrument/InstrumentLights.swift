import Foundation

/// The Overview's inks, region by region. In Color each region is lit in its
/// resource's own colour, from the palette Settings picks and the user's own
/// changes to it, as every other page draws that resource; the verdict and
/// the plate keep the panel's light. In one colour, every region is the same.
public struct InstrumentLights: Sendable, Hashable {
    public typealias RGB = ColorContrast.RGB

    /// What lights in a colour of its own.
    public enum Region: String, CaseIterable, Sendable {
        case cpu, memory, gpu, power, disk, network, storage

        /// Its colour, then those of its second and third parts.
        var roles: [GraphPalette.Role] {
            switch self {
            case .cpu: [.cpu, .slowerTier]
            case .memory: [.memory, .wired, .compressed]
            case .gpu: [.gpu]
            case .power: [.power]
            case .disk: [.disk, .diskSecondary]
            case .network: [.network, .networkSecondary]
            // What the disk holds, in the disk's colour.
            case .storage: [.disk]
            }
        }
    }

    /// The colours attention can take, the first of them unless a reading is lit too near it.
    private static let nightWarns = [RGB(0xFF3B30), RGB(0xFF4FD8), RGB(0xFFE14A), RGB(0xFF8A3D), RGB(0xFFADF7)]
    private static let dayWarns = [RGB(0xBC0024), RGB(0xC80010), RGB(0x98007E), RGB(0x7A5600), RGB(0xA23205)]
    /// How far from every reading attention stands, in OKLab.
    static let clearance = 0.12

    /// The verdict's, the sidebar's and the toolbar's.
    public let panel: InstrumentInk
    private let regions: [Region: InstrumentInk]

    public subscript(region: Region) -> InstrumentInk { regions[region] ?? panel }

    public init(dark: Bool, display: RetroDisplay, palette: GraphPalette) {
        var panel = InstrumentInk.inks(dark: dark, display: display)
        guard !display.isOn || display.tint.isMulticolor else {
            (self.panel, regions) = (panel, [:])
            return
        }
        // The retro look's palette is vivid already; without it the glass is the same glass.
        let palette = display.isOn ? palette : palette.vivid()
        var regions: [Region: InstrumentInk] = [:]
        for region in Region.allCases {
            let lights = region.roles.map { panel.lit(as: palette[$0]) }
            var inks = lights[0]
            if lights.count > 1 { (inks.second, inks.third) = (lights[1].first, lights[1].first) }
            if lights.count > 2 { inks.third = lights[2].first }
            regions[region] = inks
        }
        // Orange is network's here, so attention is red, and another colour for whoever picks red for a resource.
        let readings = [panel.lit] + regions.values.flatMap(Self.readings)
        panel.warn = Self.attention(among: dark ? Self.nightWarns : Self.dayWarns, clearOf: readings)
        self.panel = panel
        self.regions = regions.mapValues {
            var inks = $0
            inks.warn = panel.warn
            return inks
        }
    }

    /// Everything a region draws a reading in.
    static func readings(_ inks: InstrumentInk) -> [RGB] {
        [inks.lit, inks.mid, inks.second.lit, inks.second.mid, inks.third.lit]
    }

    /// The first colour clear of every reading, or the one that comes nearest to it.
    private static func attention(among colors: [RGB], clearOf readings: [RGB]) -> RGB {
        func room(_ color: RGB) -> Double { readings.map { PerceptualColor.distance(color, $0) }.min() ?? .infinity }
        return colors.first { room($0) >= clearance } ?? colors.max { room($0) < room($1) } ?? colors[0]
    }
}

extension InstrumentInk {
    /// The least OKLab lightness a resource's colour is lit at by night, and how
    /// far it goes from its own toward the lightness its hue is purest at: blue and
    /// purple are rich where they're deep, green, cyan and yellow where they're bright.
    static let nightLight = 0.64, nightPull = 0.7, nightGrey = 0.59
    /// The contrast a colour takes on the pale glass by day, by its own
    /// lightness. Yellow, lime and amber are only themselves while they're
    /// light, and all turned the same olive at the depth that suits blue, so
    /// the paler a colour is the less deep it goes. Figures and marks are
    /// large enough for 3:1, and type on the glass never takes these.
    static let dayContrast = (deep: 4.6, pale: 3.3), dayTones = (deep: 0.66, pale: 0.77)
    /// The most chroma an ink has by day: purple and blue at full strength
    /// outshout everything else on the pale glass, and no other hue gets there.
    static let dayChroma = 0.26

    /// The panel lit in a resource's colour, every step as vivid as it goes.
    /// By day a palette that asks more than the usual 4.5:1 of a line gets
    /// it, up to High contrast's 7:1, and by night too.
    func lit(as swatch: GraphPalette.Swatch) -> InstrumentInk {
        lit(in: tone(for: swatch)) { shade(of: swatch.tone, at: $0) }
    }

    /// `tone` at a lightness, as vivid as it goes there. A grey has no hue
    /// to make vivid, and only gets darker or paler.
    private func shade(of tone: RGB, at lightness: Double) -> RGB {
        PerceptualColor.isGrey(tone) ? tone.atLightness(lightness)
            : PerceptualColor.mostVivid(tone, atLightness: lightness, chroma: isDark ? .infinity : Self.dayChroma)
    }

    /// What a resource's colour is lit in on this glass, its shares of Display P3's primaries.
    public func tone(for swatch: GraphPalette.Swatch) -> RGB {
        let tone = swatch.tone, own = tone.lightness
        func shade(_ lightness: Double) -> RGB { self.shade(of: tone, at: lightness) }
        guard !isDark else {
            // A grey stays as dim as it is, under the colours round it.
            var lightness = PerceptualColor.isGrey(tone) ? max(own, Self.nightGrey)
                : max(own + (PerceptualColor.purestLightness(of: tone) - own) * Self.nightPull, Self.nightLight)
            while lightness < 1, ColorContrast.displayP3Ratio(shade(lightness), glass) < swatch.darkContrast { lightness += 0.01 }
            return shade(min(lightness, 1))
        }
        let paleness = min(max((own - Self.dayTones.deep) / (Self.dayTones.pale - Self.dayTones.deep), 0), 1)
        let floor = swatch.lightContrast > 4.5
            ? min(swatch.lightContrast, 7)
            : Self.dayContrast.deep + (Self.dayContrast.pale - Self.dayContrast.deep) * paleness
        var lightness = min(own, glass.lightness)
        while lightness > 0, ColorContrast.displayP3Ratio(shade(lightness), glass) < floor { lightness -= 0.01 }
        return shade(max(lightness, 0))
    }
}
