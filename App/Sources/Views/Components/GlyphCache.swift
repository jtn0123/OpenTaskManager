import AppKit
import OTMKit

/// Bitmaps of the characters animated numbers are built from, rendered once
/// per font, colour, scale and look. Digits and separators are cached one by
/// one; a unit suffix like " MB/s" is cached whole so its kerning survives.
@MainActor
enum GlyphCache {
    struct Glyph {
        let image: CGImage
        let advance: CGFloat
        /// Room left round the character for its glow, on every side.
        var inset: CGFloat = 0
    }

    /// The retro display look figures are drawn in; nil when it's off. `dark`
    /// is the window's appearance, which their glow and unlit parts follow.
    struct Look: Hashable {
        let style: RetroDisplay.Style
        let glow: RetroDisplay.Glow
        var dark = true
        /// Set for the Overview's glass, which has figures and inks of its own.
        var panel: PanelFigure?
    }

    /// The look in use, from `GraphColors`.
    static var look: Look? {
        let retro = GraphColors.shared.retro
        return retro.isOn ? Look(style: retro.style, glow: retro.glow) : nil
    }

    private struct Key: Hashable {
        let text: String
        let font: NSFont
        let color: [CGFloat]
        let scale: CGFloat
        let look: Look?
    }

    private static var glyphs: [Key: Glyph] = [:]
    /// What's split off one character at a time: what a retro display draws.
    private static let numeric = ReadoutGlyphs.drawn

    /// Splits "312.5 MB/s" into "3", "1", "2", ".", "5" and " MB/s".
    static func pieces(of string: String) -> [String] {
        var result: [String] = []
        var index = string.startIndex
        while index < string.endIndex, numeric.contains(string[index]) {
            result.append(String(string[index]))
            index = string.index(after: index)
        }
        if index < string.endIndex { result.append(String(string[index...])) }
        return result
    }

    static func lineHeight(_ font: NSFont) -> CGFloat {
        ceil(font.ascender - font.descender)
    }

    private struct WidthKey: Hashable {
        let text: String
        let font: NSFont
        let look: Look?
    }

    private static var widths: [WidthKey: CGFloat] = [:]

    /// `text`'s width in `font`, typeset once. SwiftUI asks every number on a
    /// page for its size on each layout pass, and setting the text each time
    /// cost about 3% of a core on a page of figures.
    static func width(of text: String, font: NSFont, look: Look?) -> CGFloat {
        let key = WidthKey(text: text, font: font, look: look)
        if let width = widths[key] { return width }
        // Figures come and go; a cap keeps the cache to recent ones.
        if widths.count >= 4_096 { widths.removeAll(keepingCapacity: true) }
        let width = if let look, !look.style.isType {
            pieces(of: text).reduce(0) { $0 + RetroFigures.advance(of: $1, font: font, style: look.style) }
        } else {
            (text as NSString).size(withAttributes: [.font: font]).width
        }
        widths[key] = width
        return width
    }

    static func glyph(_ text: String, font: NSFont, color: NSColor, scale: CGFloat, look: Look?) -> Glyph? {
        let rgba = color.usingColorSpace(.displayP3)
        let components = [rgba?.redComponent ?? 1, rgba?.greenComponent ?? 1, rgba?.blueComponent ?? 1, rgba?.alphaComponent ?? 1]
        let key = Key(text: text, font: font, color: components, scale: scale, look: look)
        if let cached = glyphs[key] { return cached }
        // Values and units vary, but not without bound; start over rather than grow forever.
        if glyphs.count > 2_000 { glyphs.removeAll() }
        if let look, !look.style.isType {
            let glyph = retroGlyph(text, font: font, color: rgba ?? color, scale: scale, look: look)
            glyphs[key] = glyph
            return glyph
        }

        let string = NSAttributedString(string: text, attributes: [.font: font, .foregroundColor: color])
        let advance = string.size().width
        let height = lineHeight(font)
        let width = Int(ceil((advance + 1) * scale))
        guard width > 0,
              let space = CGColorSpace(name: CGColorSpace.displayP3),
              let context = CGContext(data: nil, width: width, height: Int(ceil(height * scale)), bitsPerComponent: 8,
                                      bytesPerRow: 0, space: space, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)
        else { return nil }
        context.scaleBy(x: scale, y: scale)
        NSGraphicsContext.saveGraphicsState()
        NSGraphicsContext.current = NSGraphicsContext(cgContext: context, flipped: false)
        // The point is the bottom of the line box, not the baseline.
        string.draw(at: .zero)
        NSGraphicsContext.restoreGraphicsState()
        guard let image = context.makeImage() else { return nil }
        let glyph = Glyph(image: image, advance: advance)
        glyphs[key] = glyph
        return glyph
    }

    /// A character of a panel figure in a cell `width` points wide.
    struct PanelGlyph: Hashable {
        let text: String
        let width: CGFloat
        let figure: PanelFigure
        let style: RetroDisplay.Style
        let color: NSColor
        let scale: CGFloat
    }

    private static var panelGlyphs: [PanelGlyph: Glyph] = [:]

    /// The character's bitmap, with its unlit parts and any glow.
    static func glyph(_ key: PanelGlyph) -> Glyph? {
        let figure = key.figure, scale = key.scale
        if let cached = panelGlyphs[key] { return cached }
        // A resize steps through pitches; start over rather than keep them all.
        if panelGlyphs.count > 1_000 { panelGlyphs.removeAll() }
        // A shade or a comma's tail reaches just past the cell, and a glow further.
        let inset = (max(PanelFigures.glow(figure) * 1.5, figure.pitch * 0.5) * scale).rounded(.up) / scale
        let size = CGSize(width: key.width + 2 * inset, height: figure.height + 2 * inset)
        let image = InstrumentBitmap.image(size: size, scale: scale) { context in
            context.translateBy(x: inset, y: inset)
            PanelFigures.draw(key, in: context)
        }
        guard let image else { return nil }
        let glyph = Glyph(image: image, advance: key.width, inset: inset)
        panelGlyphs[key] = glyph
        return glyph
    }

    /// `text` laid out as `AnimatedNumberView` lays out its pieces, in one
    /// bitmap: for a still preview.
    static func image(of text: String, font: NSFont, color: NSColor, scale: CGFloat, look: Look?) -> CGImage? {
        let glyphs = pieces(of: text).compactMap { glyph($0, font: font, color: color, scale: scale, look: look) }
        let inset = glyphs.map(\.inset).max() ?? 0
        let advance = glyphs.reduce(0) { $0 + $1.advance }
        let width = Int(ceil((advance + 1 + 2 * inset) * scale))
        let height = Int(ceil((lineHeight(font) + 2 * inset) * scale))
        guard width > 0, height > 0,
              let space = CGColorSpace(name: CGColorSpace.displayP3),
              let context = CGContext(data: nil, width: width, height: height, bitsPerComponent: 8,
                                      bytesPerRow: 0, space: space, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)
        else { return nil }
        var x = inset
        for glyph in glyphs {
            context.draw(glyph.image, in: CGRect(x: (x - glyph.inset) * scale, y: (inset - glyph.inset) * scale,
                                                 width: CGFloat(glyph.image.width), height: CGFloat(glyph.image.height)))
            x += glyph.advance
        }
        return context.makeImage()
    }

    /// A character, or a unit, as a retro display draws it, with room round
    /// it for its glow.
    private static func retroGlyph(_ text: String, font: NSFont, color: NSColor, scale: CGFloat, look: Look) -> Glyph? {
        let advance = RetroFigures.advance(of: text, font: font, style: look.style)
        // Lit figures glow on a dark window; on a pale one a glow only blurs them.
        let blur = look.dark ? look.glow.readoutBlur * RetroFigures.cell(font: font, style: look.style) : 0
        let inset = blur > 0 ? ceil(blur * 1.5) + 1 : 0
        let width = Int(ceil((advance + 1 + 2 * inset) * scale))
        let height = Int(ceil((lineHeight(font) + 2 * inset) * scale))
        guard width > 0, height > 0,
              let space = CGColorSpace(name: CGColorSpace.displayP3),
              let context = CGContext(data: nil, width: width, height: height, bitsPerComponent: 8,
                                      bytesPerRow: 0, space: space, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)
        else { return nil }
        context.scaleBy(x: scale, y: scale)
        context.translateBy(x: inset, y: inset)
        let ink = RetroFigures.Ink(font: font, style: look.style, color: color, unlit: RetroDisplay.unlitOpacity(dark: look.dark),
                                   blur: blur, scale: scale)
        RetroFigures.draw(text, in: context, with: ink)
        guard let image = context.makeImage() else { return nil }
        return Glyph(image: image, advance: advance, inset: inset)
    }
}

extension NSFont {
    /// System font with digits of equal width, optionally in the rounded design.
    static func numeric(size: CGFloat, weight: NSFont.Weight, rounded: Bool = false) -> NSFont {
        let base = NSFont.monospacedDigitSystemFont(ofSize: size, weight: weight)
        guard rounded, let descriptor = base.fontDescriptor.withDesign(.rounded) else { return base }
        return NSFont(descriptor: descriptor, size: size) ?? base
    }
}
