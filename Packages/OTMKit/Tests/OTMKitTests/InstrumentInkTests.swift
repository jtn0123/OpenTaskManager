import Testing
@testable import OTMKit

struct InstrumentInkTests {
    private typealias RGB = ColorContrast.RGB

    /// Both appearances under every tint.
    private static let all = [true, false].flatMap { dark in
        RetroDisplay.Tint.allCases.map { (dark: dark, tint: $0) }
    }

    @Test(arguments: all)
    func typeReadsOnTheGlassAndThePlate(dark: Bool, tint: RetroDisplay.Tint) {
        let inks = InstrumentInk.inks(dark: dark, tint: tint)
        for ink in [inks.ink, inks.ink2, inks.warn] {
            #expect(ColorContrast.displayP3Ratio(ink, inks.glass) >= 4.5)
        }
        for plate in [inks.plate, inks.plate2, inks.selection, inks.key] {
            #expect(ColorContrast.displayP3Ratio(inks.print, plate) >= 4.5)
        }
        #expect(ColorContrast.displayP3Ratio(inks.print2, inks.plate) >= 4.5)
    }

    /// A lit cell, a dim one, a deep one and a ghost are told apart by
    /// brightness alone, whatever the colour.
    @Test(arguments: all)
    func eachStepOfLightStandsClearOfTheNext(dark: Bool, tint: RetroDisplay.Tint) {
        let inks = InstrumentInk.inks(dark: dark, tint: tint)
        for (stronger, weaker) in zip([inks.lit, inks.mid, inks.low], [inks.mid, inks.low, inks.off]) {
            #expect(ColorContrast.displayP3Ratio(stronger, weaker) >= 1.5)
            #expect(ColorContrast.displayP3Ratio(stronger, inks.glass) > ColorContrast.displayP3Ratio(weaker, inks.glass))
        }
        // Figures and the leader's dots carry readings; ghosts only hint at the cells.
        #expect(ColorContrast.displayP3Ratio(inks.lit, inks.glass) >= 4.5)
        #expect(ColorContrast.displayP3Ratio(inks.off, inks.glass) < 1.5)
        #expect(inks.off != inks.glass)
    }

    @Test(arguments: all)
    func aTintLightsTheCellsAndNothingElse(dark: Bool, tint: RetroDisplay.Tint) {
        let base = dark ? InstrumentInk.night : .day
        var inks = InstrumentInk.inks(dark: dark, tint: tint)
        #expect(inks.lit == base.lit || tint != .color)
        #expect(inks.lamp == inks.lit)
        #expect(inks.second == inks.first && inks.third == inks.first)
        #expect(inks.warn == base.warn || tint == .amber || tint == .red)
        inks.warn = base.warn
        (inks.lit, inks.mid, inks.low, inks.off, inks.lamp) = (base.lit, base.mid, base.low, base.off, base.lamp)
        (inks.second, inks.third) = (base.second, base.third)
        #expect(inks == base)
    }

    /// Attention has to look unlike a reading under every tint: amber cells
    /// and an orange warning are 0.05 apart, shades of one light.
    @Test(arguments: all)
    func attentionStandsApartFromTheReadings(dark: Bool, tint: RetroDisplay.Tint) {
        let inks = InstrumentInk.inks(dark: dark, tint: tint)
        for cell in [inks.lit, inks.mid] {
            #expect(OKLab.distance(inks.warn, cell) >= 0.12)
        }
        #expect(OKLab.distance(inks.warn, inks.lit) >= 0.19)
    }

    @Test func nightIsLitInTheTintItself() {
        #expect(InstrumentInk.inks(dark: true, tint: .amber).lit == RetroDisplay.Tint.amber.tone)
    }

    /// The approved palette, so a change to it is a decision.
    @Test func thePanelsOwnColours() {
        let (night, day) = (InstrumentInk.inks(dark: true), InstrumentInk.inks(dark: false))
        #expect([night.glass, night.rule, night.ink, night.ink2] == [RGB(0x0A0B0D), RGB(0x272B30), RGB(0xF0F3F4), RGB(0xA2A9B0)])
        #expect([night.lit, night.mid, night.low, night.off] == [RGB(0x2BEFB0), RGB(0x0B8D66), RGB(0x07573F), RGB(0x0C1C19)])
        #expect(night.warn == RGB(0xFF8A3D))
        #expect(night.shade == nil)
        #expect([day.glass, day.rule, day.ink, day.ink2] == [RGB(0xF7F6F1), RGB(0xD9D6CB), RGB(0x1B1B18), RGB(0x55534B)])
        #expect([day.lit, day.mid, day.low, day.off] == [RGB(0x007A58), RGB(0x3FA583), RGB(0x94C9B3), RGB(0xE4EDE6)])
        #expect(day.warn == RGB(0xA23205))
        #expect(day.shade == RGB(0xDDDACF))
        #expect(night.isDark && !day.isDark)
    }

    @Test func aTintCountsOnlyWhileTheRetroDisplayIsOn() {
        var display = RetroDisplay(style: .dotMatrix, tint: .green, glow: .soft)
        #expect(InstrumentInk.inks(dark: true, display: display) == .inks(dark: true, tint: .green))
        display.style = .off
        #expect(InstrumentInk.inks(dark: true, display: display) == .night)
    }

    /// They share a colour, so the wash under the leader's part is what tells it from the rest.
    @Test func theLeadersWashIsMuchTheFuller() {
        for ink in [InstrumentInk.night, .day] {
            #expect(ink.leaderWash.top - ink.loadWash.top >= 0.3 && ink.leaderWash.foot - ink.loadWash.foot >= 0.2)
            for wash in [ink.traceWash, ink.secondWash, ink.loadWash, ink.leaderWash] {
                #expect((0...1).contains(wash.top) && (0...1).contains(wash.foot) && wash.foot <= wash.top)
            }
        }
    }
}
