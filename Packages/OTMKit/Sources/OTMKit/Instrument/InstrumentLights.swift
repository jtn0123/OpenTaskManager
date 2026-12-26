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
    private static let nightWarns = [RGB(0xFF3347), RGB(0xFF4FD8), RGB(0xFFE14A), RGB(0xFF8A3D)]
    private static let dayWarns = [RGB(0xBC0024), RGB(0x98007E), RGB(0x7A5600), RGB(0xA23205)]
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
        let readings = [panel.lit] + regions.flatMap { Self.readings($0.key, $0.value) }
        panel.warn = Self.attention(among: dark ? Self.nightWarns : Self.dayWarns, clearOf: readings)
        self.panel = panel
        self.regions = regions.mapValues {
            var inks = $0
            inks.warn = panel.warn
            return inks
        }
    }

    /// Everything a region draws a reading in; memory's wired cells are its dim second light.
    static func readings(_ region: Region, _ inks: InstrumentInk) -> [RGB] {
        [inks.lit, inks.mid, inks.second.mid, inks.third.lit] + (region == .memory ? [] : [inks.second.lit])
    }

    /// The first colour clear of every reading, or the one that comes nearest to it.
    private static func attention(among colors: [RGB], clearOf readings: [RGB]) -> RGB {
        func room(_ color: RGB) -> Double { readings.map { PerceptualColor.distance(color, $0) }.min() ?? .infinity }
        return colors.first { room($0) >= clearance } ?? colors.max { room($0) < room($1) } ?? colors[0]
    }
}

extension InstrumentInk {
    /// OKLab lightness the panel lights a resource's colour at by night, at
    /// least: blue and purple glow as amber does.
    static let nightLight = 0.74
    /// The contrast a colour takes on the pale glass by day, by its own
    /// lightness. Yellow, lime and amber are only themselves while they're
    /// light, and all turned the same olive at the depth that suits blue, so
    /// the paler a colour is the less deep it goes. Figures and marks are
    /// large enough for 3:1, and type on the glass never takes these.
    static let dayContrast = (deep: 5.8, pale: 3.3), dayTones = (deep: 0.66, pale: 0.77)
    /// The most chroma an ink has by day: purple and blue at full strength
    /// outshout everything else on the pale glass, and no other hue gets there.
    static let dayChroma = 0.17

    /// The panel lit in a resource's colour, every step as vivid as it goes.
    /// By day a palette that asks more than the usual 4.5:1 of a line gets
    /// it, up to High contrast's 7:1. By night every colour is past that already.
    func lit(as swatch: GraphPalette.Swatch) -> InstrumentInk {
        let tone = swatch.tone, own = tone.lightness, most = isDark ? .infinity : Self.dayChroma
        // A grey has no hue to make vivid, and only gets darker or paler.
        let isGrey = PerceptualColor.isGrey(tone)
        func shade(_ lightness: Double) -> RGB {
            isGrey ? tone.atLightness(lightness) : PerceptualColor.mostVivid(tone, atLightness: lightness, chroma: most)
        }
        guard !isDark else { return lit(in: shade(max(own, Self.nightLight)), shade: shade) }
        let paleness = min(max((own - Self.dayTones.deep) / (Self.dayTones.pale - Self.dayTones.deep), 0), 1)
        let floor = swatch.lightContrast > 4.5
            ? min(swatch.lightContrast, 7)
            : Self.dayContrast.deep + (Self.dayContrast.pale - Self.dayContrast.deep) * paleness
        var lightness = min(own, glass.lightness)
        while lightness > 0, ColorContrast.ratio(shade(lightness), glass) < floor { lightness -= 0.01 }
        return lit(in: shade(max(lightness, 0)), shade: shade)
    }
}
