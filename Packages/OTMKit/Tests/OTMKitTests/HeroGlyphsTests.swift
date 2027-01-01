import Testing
@testable import OTMKit

struct HeroGlyphsTests {
    /// The approved mockup's cut of the three characters it shows.
    private static let approved: [Character: String] = [
        "2": """
        ....######....
        ..##########..
        .############.
        .####....####.
        ####......####
        ###........###
        ...........###
        ...........###
        ..........####
        .........####.
        ........####..
        .......####...
        ......####....
        .....####.....
        ....####......
        ...####.......
        ..####........
        .#############
        ##############
        ##############
        """,
        "8": """
        ....######....
        ..##########..
        .############.
        ####......####
        ###........###
        ###........###
        ###........###
        ####......####
        .############.
        ..##########..
        ..##########..
        .############.
        ####......####
        ###........###
        ###........###
        ###........###
        ####......####
        .############.
        ..##########..
        ....######....
        """,
        "%": """
        .####......###
        ######.....###
        ##..##....###.
        ##..##....###.
        ##..##...###..
        ######...###..
        .####...###...
        ........###...
        .......###....
        .......###....
        ......###.....
        ......###.....
        .....###......
        .....###.####.
        ....###.######
        ....###.##..##
        ...###..##..##
        ...###..##..##
        ..###...######
        ..###....####.
        """,
    ]

    @Test(arguments: ["2", "8", "%"] as [Character])
    func theCutIsTheApprovedOne(character: Character) throws {
        let expected = try #require(Self.approved[character]).split(separator: "\n").map(String.init)
        #expect(HeroGlyphs.dots(for: character) == expected)
    }

    @Test(arguments: Array("0123456789%—"))
    func everyCharacterFillsItsCell(character: Character) throws {
        let dots = try #require(HeroGlyphs.dots(for: character))
        #expect(dots.count == HeroGlyphs.rows)
        #expect(dots.allSatisfy { $0.count == HeroGlyphs.digitColumns })
        #expect(dots.joined().allSatisfy { $0 == "#" || $0 == "." })
        // Digits stand on the same line and reach the same height.
        if character != "—" { #expect(dots.first?.contains("#") == true && dots.last?.contains("#") == true) }
    }

    @Test func everyDigitDiffers() {
        let digits = Array("0123456789").compactMap { HeroGlyphs.dots(for: $0) }
        #expect(Set(digits).count == 10)
    }

    @Test func everyShareFitsWithThePercentSignStill() throws {
        for percent in 0...100 {
            let text = HeroGlyphs.text(share: Double(percent) / 100)
            #expect(text == "\(percent)%")
            let slots = try #require(HeroGlyphs.slots(for: text))
            #expect(slots.map(\.character) == Array(text))
            #expect(slots.last?.column == 32 && slots.last?.width == 14)
            #expect(slots.dropLast().last.map { $0.column + $0.width } == 30, "digits end two dots short of the sign")
            #expect((slots.first?.column ?? -1) >= 0)
            for (left, right) in zip(slots, slots.dropFirst()) { #expect(left.column + left.width + 2 == right.column) }
            #expect(HeroGlyphs.figure(text) != nil)
        }
    }

    @Test func aHundredFillsTheTwoDigitsRoom() throws {
        let slots = try #require(HeroGlyphs.slots(for: "100%"))
        #expect(slots.map(\.column) == [0, 8, 20, 32])
        #expect(slots.map(\.width) == [6, 10, 10, 14])
        for character in "10" {
            let dots = try #require(HeroGlyphs.dots(for: character, narrow: true))
            #expect(dots.count == HeroGlyphs.rows)
            #expect(Set(dots.map(\.count)).count == 1)
        }
        let full = try #require(HeroGlyphs.figure("100%"))
        let half = try #require(HeroGlyphs.figure("50%"))
        for row in 0..<HeroGlyphs.rows { #expect(full.rows[row] >> 32 == half.rows[row] >> 32, "the sign doesn't move") }
    }

    @Test func aFigureLightsEachCharactersDots() throws {
        let figure = try #require(HeroGlyphs.figure("28%"))
        #expect(figure.rows.count == HeroGlyphs.rows)
        for (index, character) in "28%".enumerated() {
            let dots = try #require(HeroGlyphs.dots(for: character))
            for (row, line) in dots.enumerated() {
                for (column, dot) in line.enumerated() {
                    #expect(figure.isLit(row: row, column: index * 16 + column) == (dot == "#"))
                }
            }
        }
        #expect(!figure.isLit(row: 0, column: 14) && !figure.isLit(row: 0, column: 46))
        #expect(!figure.isLit(row: -1, column: 0) && !figure.isLit(row: 20, column: 0))
        #expect(figure.rows.allSatisfy { $0 >> UInt64(HeroGlyphs.columns) == 0 })
    }

    @Test func anUnreadShareIsADash() throws {
        #expect(HeroGlyphs.text(share: nil) == "—")
        #expect(HeroGlyphs.text(share: .nan) == "—")
        #expect(HeroGlyphs.text(share: 1.2) == "100%")
        #expect(HeroGlyphs.text(share: -0.1) == "0%")
        #expect(try #require(HeroGlyphs.slots(for: "—")).count == 1)
        #expect(HeroGlyphs.figure("—") != nil)
    }

    @Test func whatDoesNotFitIsRefused() {
        for text in ["", "1000%", "200%", "4.2%", "GPU"] { #expect(HeroGlyphs.figure(text) == nil) }
    }
}
