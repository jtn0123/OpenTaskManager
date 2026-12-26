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
        let ink = warns ? look.ink.warn : isSecond ? look.ink.second.lit : look.ink.lit
        view.configure(format: format, font: .systemFont(ofSize: NSFont.systemFontSize), color: ink.nsColor,
                       centered: false, look: GlyphCache.Look(style: look.style, glow: .off, dark: look.ink.isDark, panel: figure))
        if let value, value.isFinite { view.set(value) } else { view.setUnread() }
    }

    func sizeThatFits(_ proposal: ProposedViewSize, nsView: AnimatedNumberView, context: Context) -> CGSize? {
        let text = value.map(format) ?? PanelFigures.unread
        return CGSize(width: PanelFigures.width(of: text, figure: figure, style: look.style).rounded(.up), height: figure.height)
    }
}

/// The verdict's capitals, on dots whatever the figures' style: seven bars
/// can't spell. With the retro display off they are type like the rest.
struct InstrumentWordsView: NSViewRepresentable {
    enum Tone { case lit, warn, mid }

    var words: String
    var pitch: CGFloat
    var tone = Tone.lit
    @Environment(\.instrumentLook) private var look

    func makeNSView(context: Context) -> InstrumentWordsNSView { InstrumentWordsNSView() }

    func updateNSView(_ view: InstrumentWordsNSView, context: Context) {
        view.update(words, pitch: pitch, tone: tone, look: look)
    }

    func sizeThatFits(_ proposal: ProposedViewSize, nsView: InstrumentWordsNSView, context: Context) -> CGSize? {
        CGSize(width: CGFloat(InstrumentVerdict.columns(words)) * pitch, height: CGFloat(ReadoutGlyphs.rows) * pitch)
    }
}

final class InstrumentWordsNSView: InstrumentLayerView {
    private var words = ""
    private var pitch: CGFloat = 6
    private var tone = InstrumentWordsView.Tone.lit
    private let bitmap = StillLayer.plain()

    override var parts: [CALayer] { [bitmap] }

    func update(_ words: String, pitch: CGFloat, tone: InstrumentWordsView.Tone, look: InstrumentLook) {
        let changed = words != self.words || pitch != self.pitch || tone != self.tone
        (self.words, self.pitch, self.tone) = (words, pitch, tone)
        updateLayers(look: look, changed: changed)
    }

    private var color: NSColor {
        switch tone {
        case .lit: look.ink.lit.nsColor
        case .warn: look.ink.warn.nsColor
        case .mid: look.ink.mid.nsColor
        }
    }

    override func rebuild() {
        let image = look.style == .off ? type() : dots()
        bitmap.contents = image
        bitmap.contentsScale = scale
        let size = CGSize(width: CGFloat(image?.width ?? 0) / scale, height: CGFloat(image?.height ?? 0) / scale)
        bitmap.frame = CGRect(origin: CGPoint(x: 0, y: look.style == .off ? -Self.overshoot : 0), size: size)
    }

    private func dots() -> CGImage? {
        let rows = ReadoutGlyphs.rows, sizes = InstrumentDots.readout(pitch: pitch)
        let size = CGSize(width: CGFloat(InstrumentVerdict.columns(words)) * pitch, height: CGFloat(rows) * pitch)
        return InstrumentBitmap.image(size: size, scale: scale) { context in
            for (index, character) in words.enumerated() {
                let pattern = ReadoutGlyphs.titleDots(for: character)
                for row in 0..<rows {
                    let line = pattern.map { Array($0[row]) }
                    for column in 0..<5 {
                        let isLit = line?[column] == "#"
                        context.setFillColor(isLit ? color.cgColor : look.ink.off.cgColor)
                        context.fillEllipse(in: InstrumentBitmap.dot(x: (CGFloat(index * 6 + column) + 0.5) * pitch,
                                                                     y: size.height - (CGFloat(row) + 0.5) * pitch,
                                                                     diameter: pitch * (isLit ? sizes.lit : sizes.off)))
                    }
                }
            }
        }
    }

    /// Round letters stand a little over and under the flat ones.
    private static let overshoot: CGFloat = 2

    /// Capitals as tall as the dots', in their room.
    private func type() -> CGImage? {
        let height = CGFloat(ReadoutGlyphs.rows) * pitch
        let font = NSFont.numeric(size: height / 0.715, weight: .semibold, rounded: true)
        let string = NSAttributedString(string: words, attributes: [.font: font, .foregroundColor: color])
        let line = CTLineCreateWithAttributedString(string)
        // Never wider than the dots would be: the sentence starts after them.
        let room = CGFloat(InstrumentVerdict.columns(words)) * pitch
        let squeeze = min(room / max(CTLineGetTypographicBounds(line, nil, nil, nil), 1), 1)
        return InstrumentBitmap.image(size: CGSize(width: room, height: height + 2 * Self.overshoot), scale: scale) { context in
            context.translateBy(x: 0, y: Self.overshoot)
            context.scaleBy(x: squeeze, y: squeeze)
            CTLineDraw(line, context)
        }
    }
}
