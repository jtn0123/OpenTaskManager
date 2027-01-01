import Foundation
import Testing
@testable import OTMKit

struct InstrumentLightsTests {
    private typealias RGB = ColorContrast.RGB
    private typealias Region = InstrumentLights.Region

    private static let color = RetroDisplay(style: .dotMatrix, tint: .color, glow: .soft)

    /// Every preset in both appearances, as the retro display shows it.
    private static let all = GraphPalette.Preset.allCases.flatMap { preset in [true, false].map { (preset: preset, dark: $0) } }

    private static func lights(_ preset: GraphPalette.Preset = .standard, dark: Bool, own: [GraphPalette.Role: RGB] = [:]) -> InstrumentLights {
        InstrumentLights(dark: dark, display: color, palette: .retro(.color, base: .preset(preset).overriding(own)))
    }

    private static func hue(_ color: RGB) -> Double {
        let lab = PerceptualColor.lab(color)
        return atan2(lab.b, lab.a) * 180 / .pi
    }

    @Test(arguments: all)
    func everyReadingReadsOnTheGlass(preset: GraphPalette.Preset, dark: Bool) {
        let lights = Self.lights(preset, dark: dark)
        for region in Region.allCases {
            let inks = lights[region]
            for light in [inks.first, inks.second, inks.third] {
                #expect(ColorContrast.displayP3Ratio(light.lit, inks.glass) >= (preset == .highContrast ? 7 : 3.29), "\(region)")
                #expect(ColorContrast.displayP3Ratio(light.lit, light.mid) >= 1.5, "\(region)")
                #expect(ColorContrast.displayP3Ratio(light.mid, inks.off) >= 1.5, "\(region)")
            }
            #expect(ColorContrast.displayP3Ratio(inks.off, inks.glass) < 1.5)
        }
    }

    /// As on every other page: blue stays blue on the glass, only brighter or deeper.
    @Test(arguments: all)
    func aRegionKeepsItsResourcesHue(preset: GraphPalette.Preset, dark: Bool) {
        let palette = GraphPalette.retro(.color, base: .preset(preset)), lights = Self.lights(preset, dark: dark)
        for (region, role) in [(Region.cpu, GraphPalette.Role.cpu), (.memory, .memory), (.gpu, .gpu), (.power, .power),
                               (.disk, .disk), (.network, .network), (.storage, .disk)] {
            let turn = abs(Self.hue(lights[region].lit) - Self.hue(palette[role].tone))
            #expect(min(turn, 360 - turn) < 4, "\(region)")
        }
    }

    /// By night a colour goes toward where its hue is purest, so none is a pastel of itself.
    @Test func nightColoursAreNearTheirPurest() {
        let lights = Self.lights(dark: true)
        for region in Region.allCases {
            let lit = lights[region].lit, purest = PerceptualColor.purestLightness(of: lit)
            let most = PerceptualColor.lab(PerceptualColor.mostVivid(lit, atLightness: purest)).chroma
            #expect(PerceptualColor.lab(lit).chroma >= most * 0.75, "\(region)")
        }
    }

    @Test(arguments: [true, false])
    func resourcesAreToldApart(dark: Bool) {
        let lights = Self.lights(dark: dark), regions = Region.allCases.filter { $0 != .storage }
        for (index, one) in regions.enumerated() {
            for other in regions[(index + 1)...] {
                #expect(OKLab.distance(lights[one].lit, lights[other].lit) >= 0.05, "\(one) and \(other)")
            }
        }
        #expect(lights[.storage].lit == lights[.disk].lit)
    }

    /// A page that shows orange for network can't warn in it.
    @Test(arguments: all)
    func attentionIsOneColourClearOfEveryReading(preset: GraphPalette.Preset, dark: Bool) {
        let lights = Self.lights(preset, dark: dark)
        for region in Region.allCases {
            #expect(lights[region].warn == lights.panel.warn)
            for reading in InstrumentLights.readings(lights[region]) + [lights.panel.lit] {
                #expect(OKLab.distance(lights.panel.warn, reading) >= 0.12, "\(region)")
            }
        }
        #expect(ColorContrast.displayP3Ratio(lights.panel.warn, lights.panel.glass) >= 4.5)
    }

    /// Nor in red, for someone whose memory or disk is red.
    @Test(arguments: [0xFF3B30, 0xFF0000, 0xE0245E, 0xFF3347, 0xBC0024], [true, false])
    func attentionKeepsClearOfAPickedRed(hex: UInt32, dark: Bool) {
        for role in [GraphPalette.Role.memory, .disk, .cpu, .network] {
            let lights = Self.lights(dark: dark, own: [role: RGB(hex)])
            for region in Region.allCases {
                #expect(lights[region].warn == lights.panel.warn)
                for reading in InstrumentLights.readings(lights[region]) {
                    #expect(OKLab.distance(lights.panel.warn, reading) >= 0.1, "\(role), \(region)")
                }
            }
            #expect(ColorContrast.displayP3Ratio(lights.panel.warn, lights.panel.glass) >= 4.5)
        }
    }

    /// By day a pair is told apart by depth as well as hue, which darkening alone took away.
    @Test func pairsAreToldApartByDay() {
        let lights = Self.lights(dark: false)
        for region in [Region.disk, .network, .cpu] {
            let inks = lights[region]
            #expect(OKLab.distance(inks.lit, inks.second.lit) >= 0.08, "\(region)")
        }
        #expect(OKLab.distance(lights[.power].lit, lights[.network].lit) >= 0.08)
    }

    /// Whatever someone picks in Settings, near black, white and grey included.
    @Test(arguments: [0x000000, 0xFFFFFF, 0x808080, 0x0000FF, 0xFFFF00, 0x00FF00, 0xFF00FF, 0x203010], [true, false])
    func anyColourPickedReads(hex: UInt32, dark: Bool) {
        let inks = Self.lights(dark: dark, own: [.cpu: RGB(hex)])[.cpu]
        #expect(ColorContrast.displayP3Ratio(inks.lit, inks.glass) >= 3.29)
        #expect(ColorContrast.displayP3Ratio(inks.lit, inks.mid) >= 1.5)
        #expect(ColorContrast.displayP3Ratio(inks.mid, inks.glass) >= 1.5)
    }

    @Test(arguments: RetroDisplay.Tint.allCases.filter { !$0.isMulticolor }, [true, false])
    func oneColourLightsEveryRegionAlike(tint: RetroDisplay.Tint, dark: Bool) {
        let display = RetroDisplay(style: .segments, tint: tint, glow: .soft)
        let lights = InstrumentLights(dark: dark, display: display, palette: .retro(tint))
        #expect(lights.panel == .inks(dark: dark, tint: tint))
        for region in Region.allCases { #expect(lights[region] == lights.panel) }
    }

    /// With the retro display off, a tint waits, and the palette's colours show.
    @Test func offKeepsAColourForEachResource() {
        let display = RetroDisplay(style: .off, tint: .green, glow: .soft)
        let lights = InstrumentLights(dark: true, display: display, palette: .preset(.standard))
        #expect(lights.panel.lit == InstrumentInk.night.lit)
        for region in Region.allCases { #expect(lights[region] == Self.lights(dark: true)[region]) }
        #expect(lights[.cpu].lit != lights[.memory].lit)
    }

    /// Only cells change: type, glass and plate are the panel's everywhere.
    @Test(arguments: [true, false])
    func aRegionsTypeAndGlassAreThePanels(dark: Bool) {
        let lights = Self.lights(dark: dark), panel = lights.panel
        for region in Region.allCases {
            var inks = lights[region]
            (inks.lit, inks.mid, inks.low, inks.off) = (panel.lit, panel.mid, panel.low, panel.off)
            (inks.second, inks.third) = (panel.second, panel.third)
            #expect(inks == panel)
        }
    }
}
