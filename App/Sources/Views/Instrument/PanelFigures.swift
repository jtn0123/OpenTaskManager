import AppKit
import OTMKit

/// How a figure on the Overview's glass is cut: a cap height in dots of its
/// pitch, whatever the style, so switching between dots, segments and type
/// moves nothing beside it.
struct PanelFigure: Hashable {
    enum Cut: Hashable {
        /// The app's five by seven figures, as wide as what they say.
        case readout
        /// The headline's (`HeroGlyphs`), in a field that never changes.
        case hero
    }

    var cut = Cut.readout
    var pitch: CGFloat
    /// The dots and bars that aren't lit.
    var off: ColorContrast.RGB
    /// The unit in type after the digits.
    var unit: ColorContrast.RGB
    /// What a lit dot of the headline drops by day.
    var shade: ColorContrast.RGB?
    var glows = false

    var height: CGFloat { pitch * CGFloat(cut == .hero ? HeroGlyphs.rows : ReadoutGlyphs.rows) }
}

/// Places a panel figure's pieces for `AnimatedNumberView`, each a bitmap in
/// `GlyphCache`.
@MainActor
enum PanelFigures {
    /// What an unread figure says: a dash, as everywhere in the app.
    static let unread = "—"
    /// From a figure to the unit in type after it.
    private static let unitGap: CGFloat = 7
    private static let unitFont = NSFont.numeric(size: 13, weight: .semibold)

    /// One bitmap, its bottom left corner given from the figure's own.
    struct Piece {
        let glyph: GlyphCache.Glyph
        var x: CGFloat
        var y: CGFloat = 0
    }

    static func width(of text: String, figure: PanelFigure, style: RetroDisplay.Style) -> CGFloat {
        guard figure.cut == .readout else { return CGFloat(HeroGlyphs.columns) * figure.pitch }
        let cells = cells(of: text)
        let digits = cells.reduce(0) { $0 + advance($1, figure, style) } - gap(figure, style)
        guard let unit = unit(of: text) else { return max(digits, 0) }
        return digits + unitGap + (unit as NSString).size(withAttributes: [.font: unitFont]).width
    }

    static func pieces(of text: String, figure: PanelFigure, style: RetroDisplay.Style, color: NSColor, scale: CGFloat) -> [Piece] {
        figure.cut == .hero ? hero(text, figure, style, color, scale) : readout(text, figure, style, color, scale)
    }

    // MARK: Small figures

    /// The characters drawn as a display's. The set has no em dash, whose
    /// place a minus takes.
    private static func cells(of text: String) -> [Character] {
        text == unread ? ["−"] : Array(text.prefix { ReadoutGlyphs.drawn.contains($0) })
    }

    private static func unit(of text: String) -> String? {
        guard text != unread else { return nil }
        let rest = text.drop { ReadoutGlyphs.drawn.contains($0) }.trimmingCharacters(in: .whitespaces)
        return rest.isEmpty ? nil : rest
    }

    /// A character's room and the gap after it, in points.
    private static func advance(_ character: Character, _ figure: PanelFigure, _ style: RetroDisplay.Style) -> CGFloat {
        if character == "." || character == "," { return 2.4 * figure.pitch }
        // Type's percent sign is wider than its figures, unlike the dots'.
        if style == .off, character == "%" {
            return ("%" as NSString).size(withAttributes: [.font: type(for: figure)]).width
        }
        return CGFloat((ReadoutGlyphs.dotColumns(for: character) ?? 5) + 1) * figure.pitch
    }

    /// The gap after the last character, which the width leaves out.
    private static func gap(_ figure: PanelFigure, _ style: RetroDisplay.Style) -> CGFloat { style == .off ? 0 : figure.pitch }

    /// Rounded type whose figures are six dots apart, as the dots' are.
    private static func type(for figure: PanelFigure) -> NSFont { .numeric(size: figure.pitch * 9.6, weight: .semibold, rounded: true) }

    private static func readout(_ text: String, _ figure: PanelFigure, _ style: RetroDisplay.Style, _ color: NSColor,
                                _ scale: CGFloat) -> [Piece] {
        var x: CGFloat = 0
        var pieces: [Piece] = []
        for character in cells(of: text) {
            let advance = advance(character, figure, style)
            if style == .off {
                pieces += typed(String(character), in: x..<(x + advance), font: type(for: figure), color: color, scale: scale)
            } else if let glyph = GlyphCache.glyph(.init(text: String(character), width: advance, figure: figure, style: style, color: color,
                                                              scale: scale)) {
                pieces.append(Piece(glyph: glyph, x: x))
            }
            x += advance
        }
        if let unit = unit(of: text), let glyph = GlyphCache.glyph(unit, font: unitFont, color: figure.unit.nsColor, scale: scale, look: nil) {
            pieces.append(Piece(glyph: glyph, x: x - gap(figure, style) + unitGap, y: baseline(unitFont, scale)))
        }
        return pieces
    }

    // MARK: The headline

    /// The field's unlit dots, which never move, then its characters where
    /// `HeroGlyphs` has them.
    private static func hero(_ text: String, _ figure: PanelFigure, _ style: RetroDisplay.Style, _ color: NSColor,
                             _ scale: CGFloat) -> [Piece] {
        guard style != .off else { return heroType(text, figure, color, scale) }
        var pieces: [Piece] = []
        if style == .dotMatrix,
           let field = GlyphCache.glyph(.init(text: "", width: CGFloat(HeroGlyphs.columns) * figure.pitch, figure: figure, style: style,
                                               color: color, scale: scale)) {
            pieces.append(Piece(glyph: field, x: 0))
        }
        for slot in HeroGlyphs.slots(for: text) ?? [] {
            guard let glyph = GlyphCache.glyph(.init(text: String(slot.character), width: CGFloat(slot.width) * figure.pitch, figure: figure,
                                                          style: style, color: color, scale: scale)) else { continue }
            pieces.append(Piece(glyph: glyph, x: CGFloat(slot.column) * figure.pitch))
        }
        return pieces
    }

    /// In type the percent sign is set small at the field's right, which
    /// leaves two digits the full height. Three are set smaller, as the dots
    /// have a narrower cut of them.
    private static func heroType(_ text: String, _ figure: PanelFigure, _ color: NSColor, _ scale: CGFloat) -> [Piece] {
        let pitch = figure.pitch
        let digits = text.filter { $0 != "%" }
        let signWidth = 10.5 * pitch
        let field = CGFloat(HeroGlyphs.columns) * pitch - signWidth
        let cell = field / CGFloat(max(digits.count, 2))
        let font = NSFont.numeric(size: cell / 0.63, weight: .medium, rounded: true)
        // The type's own margin would set its first digit in from the page's.
        var x = field - cell * CGFloat(digits.count) - cell * 0.1
        var pieces: [Piece] = []
        for digit in digits {
            pieces += typed(String(digit), in: x..<(x + cell), font: font, color: color, scale: scale)
            x += cell
        }
        if text.hasSuffix("%") {
            pieces += typed("%", in: field..<(field + signWidth), font: .numeric(size: pitch * 11.5, weight: .medium, rounded: true),
                            color: color, scale: scale)
        }
        return pieces
    }

    // MARK: Type

    /// A character in the middle of its cell, standing on the figure's foot.
    private static func typed(_ text: String, in cell: Range<CGFloat>, font: NSFont, color: NSColor, scale: CGFloat) -> [Piece] {
        guard let glyph = GlyphCache.glyph(text, font: font, color: color, scale: scale, look: nil) else { return [] }
        let x = cell.lowerBound + (cell.upperBound - cell.lowerBound - glyph.advance) / 2
        return [Piece(glyph: glyph, x: (x * scale).rounded() / scale, y: baseline(font, scale))]
    }

    /// Where a line box starts for its baseline to be at the figure's foot.
    private static func baseline(_ font: NSFont, _ scale: CGFloat) -> CGFloat { (font.descender * scale).rounded() / scale }
}

extension PanelFigures {
    /// Draws one piece of a figure, or the headline's empty field for "",
    /// from the bottom left of its cell.
    static func draw(_ glyph: GlyphCache.PanelGlyph, in context: CGContext) {
        let text = glyph.text, width = glyph.width, figure = glyph.figure, style = glyph.style, color = glyph.color
        let paths = style == .dotMatrix ? dots(text, width: width, figure: figure) : bars(text, width: width, figure: figure)
        context.setFillColor(figure.off.cgColor)
        context.addPath(paths.unlit)
        context.fillPath()
        if let shade = figure.shade, figure.cut == .hero, style == .dotMatrix {
            let offset = InstrumentDots.shadeOffset
            var move = CGAffineTransform(translationX: figure.pitch * offset.x, y: -figure.pitch * offset.y)
            context.setFillColor(shade.cgColor)
            context.addPath(paths.lit.copy(using: &move) ?? paths.lit)
            context.fillPath()
        }
        if figure.glows {
            // A shadow's blur is in device pixels, whatever the scale.
            context.setShadow(offset: .zero, blur: glow(figure) * context.ctm.a, color: color.withAlphaComponent(0.85).cgColor)
        }
        context.setFillColor(color.cgColor)
        context.addPath(paths.lit)
        context.fillPath()
    }

    /// How far a glow reaches.
    static func glow(_ figure: PanelFigure) -> CGFloat {
        figure.glows ? figure.pitch * RetroDisplay.Glow.strong.readoutBlur : 0
    }

    private static func dots(_ text: String, width: CGFloat, figure: PanelFigure) -> (lit: CGPath, unlit: CGPath) {
        let lit = CGMutablePath(), unlit = CGMutablePath()
        let pitch = figure.pitch, height = figure.height
        func add(_ column: CGFloat, _ row: CGFloat, _ size: Double, to path: CGMutablePath) {
            path.addEllipse(in: InstrumentBitmap.dot(x: column * pitch, y: height - row * pitch, diameter: size * pitch))
        }
        guard figure.cut == .readout else {
            guard let character = text.first else {
                for row in 0..<HeroGlyphs.rows {
                    for column in 0..<HeroGlyphs.columns { add(CGFloat(column) + 0.5, CGFloat(row) + 0.5, InstrumentDots.off, to: unlit) }
                }
                return (lit, unlit)
            }
            let narrow = character != "%" && Int((width / pitch).rounded()) < HeroGlyphs.digitColumns
            for (row, line) in (HeroGlyphs.dots(for: character, narrow: narrow) ?? []).enumerated() {
                for (column, dot) in line.enumerated() where dot == "#" {
                    add(CGFloat(column) + 0.5, CGFloat(row) + 0.5, InstrumentDots.lit, to: lit)
                }
            }
            return (lit, unlit)
        }
        let sizes = InstrumentDots.readout(pitch: pitch)
        guard let character = text.first else { return (lit, unlit) }
        if character == "." || character == "," {
            // A point of its own, fuller than a dot, close in after its figure.
            add(0.7, 6.4, InstrumentDots.lit * 1.25, to: lit)
            if character == "," { add(0.35, 7.3, InstrumentDots.lit * 0.8, to: lit) }
            return (lit, unlit)
        }
        for (row, line) in (ReadoutGlyphs.dots(for: character) ?? []).enumerated() {
            for (column, dot) in line.enumerated() {
                add(CGFloat(column) + 0.5, CGFloat(row) + 0.5, dot == "#" ? sizes.lit : sizes.off, to: dot == "#" ? lit : unlit)
            }
        }
        return (lit, unlit)
    }

    private static func bars(_ text: String, width: CGFloat, figure: PanelFigure) -> (lit: CGPath, unlit: CGPath) {
        // The headline's cell is the figure alone; a small one's has the gap after it.
        let room = figure.cut == .hero ? width : width - figure.pitch * 0.5
        guard let character = text.first else { return (CGMutablePath(), CGMutablePath()) }
        return RetroFigures.segments(character == "—" ? "−" : character, metrics: .init(capHeight: figure.height, room: room), baseline: 0)
    }
}
