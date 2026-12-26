/// The panel's headline figure: digits fourteen dots wide and twenty high in
/// three-dot strokes, on the same pitch as the history beside them, so the
/// two read as one lattice. `ReadoutGlyphs` has the five-by-seven set the
/// smaller figures and the verdict's capitals use.
public enum HeroGlyphs {
    public static let rows = 20
    /// The figure's fixed field: two digits and a percent sign, two dots apart.
    public static let columns = 46
    /// A character's own columns, but for the narrower cut of "100".
    public static let digitColumns = 14

    /// One character placed in the field.
    public struct Slot: Sendable, Hashable {
        public let character: Character
        public let column: Int
        public let width: Int
    }

    /// Where each character of `text` sits. The percent sign never moves:
    /// digits end at its left whatever their number, and "100" takes a
    /// narrower cut to hold the same two cells, so nothing beside the figure
    /// shifts. Nil for text the field can't hold.
    public static func slots(for text: String) -> [Slot]? {
        var characters = Array(text)
        guard !characters.isEmpty else { return nil }
        var slots: [Slot] = []
        if characters.last == "%" {
            slots.append(Slot(character: "%", column: columns - digitColumns, width: digitColumns))
            characters.removeLast()
        }
        let narrow = characters.count > 2
        var end = columns - digitColumns - 2
        for character in characters.reversed() {
            guard let cells = dots(for: character, narrow: narrow)?.first?.count, end - cells >= 0 else { return nil }
            slots.append(Slot(character: character, column: end - cells, width: cells))
            end -= cells + 2
        }
        return slots.reversed()
    }

    /// A character's dots, a row a string from the top as `ReadoutGlyphs`
    /// has them. `narrow` is the cut "100" is set in: only 1 and 0 have one,
    /// as no other share runs to three digits.
    public static func dots(for character: Character, narrow: Bool = false) -> [String]? {
        narrow ? narrowPatterns[character] : patterns[character]
    }

    /// The field with `text` lit in it.
    public static func figure(_ text: String) -> Figure? {
        guard let slots = slots(for: text) else { return nil }
        let narrow = slots.contains { $0.character != "%" && $0.width < digitColumns }
        var lit = [UInt64](repeating: 0, count: rows)
        for slot in slots {
            guard let pattern = dots(for: slot.character, narrow: narrow && slot.character != "%") else { return nil }
            for (row, line) in pattern.enumerated() {
                for (offset, dot) in line.enumerated() where dot == "#" {
                    lit[row] |= 1 << UInt64(slot.column + offset)
                }
            }
        }
        return Figure(rows: lit)
    }

    /// A share of the CPU as the hero sets it, "0%" to "100%", and a dash
    /// for one that hasn't been read.
    public static func text(share: Double?) -> String {
        guard let share, share.isFinite else { return "—" }
        return Format.percent(min(max(share, 0), 1))
    }

    /// Which dots of the field are lit: a word a row, the lowest bit the
    /// leftmost dot, so two figures compare at once and drawing walks bits.
    public struct Figure: Sendable, Hashable {
        public let rows: [UInt64]

        public func isLit(row: Int, column: Int) -> Bool {
            guard rows.indices.contains(row), (0..<HeroGlyphs.columns).contains(column) else { return false }
            return rows[row] >> UInt64(column) & 1 == 1
        }
    }

    private static func cut(_ pattern: String) -> [String] {
        pattern.split(separator: "\n").map(String.init)
    }

    // Drawn for this app. Every figure is as wide as the next, so a changing
    // number shifts nothing.
    private static let patterns: [Character: [String]] = [
        "0": cut("""
        ....######....
        ..##########..
        .############.
        ####......####
        ###........###
        ###........###
        ###........###
        ###........###
        ###........###
        ###........###
        ###........###
        ###........###
        ###........###
        ###........###
        ###........###
        ###........###
        ####......####
        .############.
        ..##########..
        ....######....
        """),
        "1": cut("""
        ......###.....
        .....####.....
        ....#####.....
        ...######.....
        ..#######.....
        ..###.###.....
        ......###.....
        ......###.....
        ......###.....
        ......###.....
        ......###.....
        ......###.....
        ......###.....
        ......###.....
        ......###.....
        ......###.....
        ......###.....
        ..###########.
        ..###########.
        ..###########.
        """),
        "2": cut("""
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
        """),
        "3": cut("""
        ....######....
        ..##########..
        .############.
        ####......####
        ###........###
        ...........###
        ...........###
        ..........####
        ....#########.
        ....########..
        ....########..
        ....#########.
        ..........####
        ...........###
        ...........###
        ###........###
        ####......####
        .############.
        ..##########..
        ....######....
        """),
        "4": cut("""
        ........####..
        .......#####..
        ......######..
        .....#######..
        ....####.###..
        ...####..###..
        ..####...###..
        .####....###..
        ####.....###..
        ###......###..
        ###......###..
        ##############
        ##############
        ##############
        .........###..
        .........###..
        .........###..
        .........###..
        .........###..
        .........###..
        """),
        "5": cut("""
        ##############
        ##############
        ##############
        ###...........
        ###...........
        ###...........
        ###.######....
        ############..
        #############.
        ####......####
        ...........###
        ...........###
        ...........###
        ...........###
        ...........###
        ###........###
        ####......####
        .############.
        ..##########..
        ....######....
        """),
        "6": cut("""
        ....######....
        ..##########..
        .############.
        ####......####
        ###........###
        ###...........
        ###...........
        ###...........
        ###.######....
        ############..
        #############.
        ####......####
        ###........###
        ###........###
        ###........###
        ###........###
        ####......####
        .############.
        ..##########..
        ....######....
        """),
        "7": cut("""
        ##############
        ##############
        ##############
        ...........###
        ..........####
        ..........###.
        .........####.
        .........###..
        ........####..
        ........###...
        .......####...
        .......###....
        ......####....
        ......###.....
        .....####.....
        .....###......
        .....###......
        .....###......
        .....###......
        .....###......
        """),
        "8": cut("""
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
        """),
        "9": cut("""
        ....######....
        ..##########..
        .############.
        ####......####
        ###........###
        ###........###
        ###........###
        ###........###
        ####......####
        .#############
        ..############
        ....######.###
        ...........###
        ...........###
        ...........###
        ###........###
        ####......####
        .############.
        ..##########..
        ....######....
        """),
        "%": cut("""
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
        """),
        "—": cut(String(repeating: "..............\n", count: 9)
            + "##############\n##############\n##############\n" + String(repeating: "..............\n", count: 8)),
    ]

    /// Six and ten dots wide: "100" then takes the thirty dots two digits do.
    private static let narrowPatterns: [Character: [String]] = [
        "1": cut("...###\n..####\n.#####\n######\n######\n##.###\n" + String(repeating: "...###\n", count: 14)),
        "0": cut("...####...\n.########.\n.########.\n####..####\n" + String(repeating: "###....###\n", count: 12)
            + "####..####\n.########.\n.########.\n...####...\n"),
    ]
}
