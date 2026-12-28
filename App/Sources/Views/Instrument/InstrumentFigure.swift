import AppKit
import OTMKit
import SwiftUI

/// A figure on the glass that counts to each new value, through the same
/// cached glyphs as the app's other numbers. What follows its digits
/// ("21.4 W") is set in type beside them. Nil shows a dash.
struct InstrumentFigure: NSViewRepresentable {
    var value: Double?
    var cut = PanelFigure.Cut.readout
    var pitch: CGFloat
    /// Attention only: its ink instead of the lit ink.
    var warns = false
    /// The region's second light, for the second figure of a pair.
    var isSecond = false
    /// A colour of its own, for a figure off the Overview, whose regions light theirs.
    var color: Color?
    var format: (Double) -> String
    @Environment(\.instrumentLook) private var look

    /// The CPU's headline: a share of the whole, "0%" to "100%".
    static func hero(_ share: Double?, pitch: CGFloat, warns: Bool = false) -> InstrumentFigure {
        InstrumentFigure(value: share, cut: .hero, pitch: pitch, warns: warns) { HeroGlyphs.text(share: $0) }
    }

    private var figure: PanelFigure {
        PanelFigure(cut: cut, pitch: pitch, off: look.ink.off, unit: look.ink.ink, shade: cut == .hero ? look.ink.shade : nil, glows: look.glows)
    }

    func makeNSView(context: Context) -> AnimatedNumberView { AnimatedNumberView() }

    func updateNSView(_ view: AnimatedNumberView, context: Context) {
        let ink = color?.shown(dark: look.ink.isDark) ?? (warns ? look.ink.warn : isSecond ? look.ink.second.lit : look.ink.lit).nsColor
        view.configure(format: format, font: .systemFont(ofSize: NSFont.systemFontSize), color: ink,
                       centered: false, look: GlyphCache.Look(style: look.style, glow: .off, dark: look.ink.isDark, panel: figure))
        if let value, value.isFinite { view.set(value) } else { view.setUnread() }
    }

    func sizeThatFits(_ proposal: ProposedViewSize, nsView: AnimatedNumberView, context: Context) -> CGSize? {
        let text = value.map(format) ?? PanelFigures.unread
        return CGSize(width: PanelFigures.width(of: text, figure: figure, style: look.style).rounded(.up), height: figure.height)
    }
}

private extension Color {
    /// This colour as the window's appearance has it, which the glyphs are drawn in once.
    func shown(dark: Bool) -> NSColor {
        let color = NSColor(self)
        var shown = color
        NSAppearance(named: dark ? .darkAqua : .aqua)?.performAsCurrentDrawingAppearance {
            shown = NSColor(cgColor: color.cgColor) ?? color
        }
        return shown
    }
}

/// The verdict, set in type, or in capitals of dots where figures are dots or
/// bars: seven bars can't spell.
struct InstrumentWordsView: NSViewRepresentable {
    var verdict: InstrumentVerdict
    var pitch: CGFloat
    @Environment(\.instrumentLook) private var look

    func makeNSView(context: Context) -> InstrumentWordsNSView { InstrumentWordsNSView() }

    func updateNSView(_ view: InstrumentWordsNSView, context: Context) {
        view.update(verdict, pitch: pitch, look: look)
    }

    func sizeThatFits(_ proposal: ProposedViewSize, nsView: InstrumentWordsNSView, context: Context) -> CGSize? {
        CGSize(width: CGFloat(verdict.columns) * pitch, height: CGFloat(ReadoutGlyphs.rows) * pitch)
    }
}

final class InstrumentWordsNSView: InstrumentLayerView {
    private var verdict = InstrumentVerdict(nil)
    private var pitch: CGFloat = 6
    private let bitmap = StillLayer.plain()

    override var parts: [CALayer] { [bitmap] }

    func update(_ verdict: InstrumentVerdict, pitch: CGFloat, look: InstrumentLook) {
        // Not the finding's own figure, which moves every sample and isn't drawn.
        let changed = verdict.words != self.verdict.words || verdict.tone != self.verdict.tone || pitch != self.pitch
        (self.verdict, self.pitch) = (verdict, pitch)
        updateLayers(look: look, changed: changed)
    }

    private var color: NSColor {
        switch verdict.tone {
        case .lit: look.ink.lit.nsColor
        case .attention: look.ink.warn.nsColor
        case .quiet: look.ink.mid.nsColor
        }
    }

    override func rebuild() {
        let image = look.style.isType ? type() : dots()
        bitmap.contents = image
        bitmap.contentsScale = scale
        let size = CGSize(width: CGFloat(image?.width ?? 0) / scale, height: CGFloat(image?.height ?? 0) / scale)
        bitmap.frame = CGRect(origin: CGPoint(x: 0, y: look.style.isType ? -overhang : 0), size: size)
    }

    private func dots() -> CGImage? {
        let rows = ReadoutGlyphs.rows
        let size = CGSize(width: CGFloat(verdict.columns) * pitch, height: CGFloat(rows) * pitch)
        return InstrumentBitmap.image(size: size, scale: scale) { context in
            context.setFillColor(color.cgColor)
            for (index, character) in verdict.words.enumerated() {
                let pattern = ReadoutGlyphs.titleDots(for: character)
                for row in 0..<rows {
                    let line = pattern.map { Array($0[row]) }
                    for column in 0..<5 where line?[column] == "#" {
                        context.fillEllipse(in: InstrumentBitmap.dot(x: (CGFloat(index * 6 + column) + 0.5) * pitch,
                                                                     y: size.height - (CGFloat(row) + 0.5) * pitch,
                                                                     diameter: pitch * InstrumentDots.lit))
                    }
                }
            }
        }
    }

    /// Room over and under the dots' height for tails and round tops, in points.
    private var overhang: CGFloat { (pitch * 2).rounded(.up) }

    /// In sentence case, capitals a little under the dots' height and in the
    /// middle of it, in the dots' room.
    private func type() -> CGImage? {
        let height = CGFloat(ReadoutGlyphs.rows) * pitch
        let font = NSFont.numeric(size: height * 0.86 / 0.705, weight: .bold, rounded: true)
        let string = NSAttributedString(string: verdict.title, attributes: [.font: font, .foregroundColor: color])
        let line = CTLineCreateWithAttributedString(string)
        // Never wider than the dots would be: the sentence starts after them.
        let room = CGFloat(verdict.columns) * pitch
        let squeeze = min(room / max(CTLineGetTypographicBounds(line, nil, nil, nil), 1), 1)
        return InstrumentBitmap.image(size: CGSize(width: room, height: height + 2 * overhang), scale: scale) { context in
            context.translateBy(x: 0, y: overhang + (height - font.capHeight * squeeze) / 2)
            context.scaleBy(x: squeeze, y: squeeze)
            CTLineDraw(line, context)
        }
    }
}
