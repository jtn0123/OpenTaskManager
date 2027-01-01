import AppKit
import OTMKit
import SwiftUI

/// A number that counts to each new value instead of jumping to it.
///
/// SwiftUI's own numeric transitions re-run layout for the whole window on
/// every frame. This view instead composes pre-rendered glyph bitmaps, and
/// only touches them while a change is in flight and the text differs. With
/// the retro display look on, those bitmaps are its dots or bars
/// (`RetroFigures`), in the display's colour unless the number has its own.
struct AnimatedNumber: NSViewRepresentable {
    var value: Double
    var format: (Double) -> String
    var font: NSFont
    var color: Color?
    var alignment: Alignment = .leading

    enum Alignment {
        case leading, center
    }

    func makeNSView(context: Context) -> AnimatedNumberView {
        AnimatedNumberView()
    }

    func updateNSView(_ view: AnimatedNumberView, context: Context) {
        view.configure(format: format, font: font, color: color.map(NSColor.init), centered: alignment == .center,
                       look: GlyphCache.look)
        view.set(value)
    }

    func sizeThatFits(_ proposal: ProposedViewSize, nsView: AnimatedNumberView, context: Context) -> CGSize? {
        CGSize(width: ceil(GlyphCache.width(of: format(value), font: font, look: GlyphCache.look)) + 1, height: GlyphCache.lineHeight(font))
    }
}

final class AnimatedNumberView: NSView, WindowAnimationClient {
    private static let duration: CFTimeInterval = 0.6
    private static let noAnimations: [String: any CAAction] = [
        "contents": NSNull(), "position": NSNull(), "bounds": NSNull(), "hidden": NSNull(), "contentsScale": NSNull(),
    ]

    private var format: (Double) -> String = { String($0) }
    private var font = NSFont.systemFont(ofSize: NSFont.systemFontSize)
    private var color: NSColor?
    private var centered = false
    private var look: GlyphCache.Look?
    private var pieces: [CALayer] = []
    private var shown: Double?
    private var target = 0.0
    private var timing = GraphMotionTiming(start: 0, interval: AnimatedNumberView.duration)
    private var curve = GraphMotionCurve(GraphMotionSegment(start: 0, end: 0, startTangent: 0, endTangent: 0))
    private var renderedText = ""
    private var isUnread = false
    private var clock: WindowAnimationClock?
    var animationView: NSView? { self }

    override init(frame: NSRect) {
        super.init(frame: frame)
        wantsLayer = true
        setAccessibilityElement(true)
        setAccessibilityRole(.staticText)
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) {
        fatalError("init(coder:) is not supported")
    }

    func configure(format: @escaping (Double) -> String, font: NSFont, color: NSColor?, centered: Bool, look: GlyphCache.Look?) {
        self.format = format
        let restyle = font != self.font || color != self.color || centered != self.centered || look != self.look
        self.font = font
        self.color = color
        self.centered = centered
        self.look = look
        if restyle { draw(shown ?? target, force: true) }
    }

    /// Shows a dash, for a reading that isn't there. The next one appears at
    /// once: there's nothing to count from.
    func setUnread() {
        guard !isUnread else { return }
        stopTicking()
        isUnread = true
        shown = nil
        draw(target, force: false)
    }

    func set(_ value: Double) {
        guard value.isFinite else { return }
        isUnread = false
        guard let current = shown, !NSWorkspace.shared.accessibilityDisplayShouldReduceMotion else {
            stopTicking()
            target = value
            shown = value
            draw(value, force: false)
            return
        }
        guard value != target else {
            // Same value, but the formatter may have changed (units, digits).
            if clock == nil { draw(value, force: false) }
            return
        }
        target = value
        // A change hidden by rounding or units needs no counting frames.
        if format(current) == format(value) {
            stopTicking()
            shown = value
            draw(value, force: false)
            return
        }
        timing = GraphMotionTiming(start: CACurrentMediaTime(), interval: Self.duration)
        curve = GraphMotionCurve(GraphMotionSegment(start: current, end: value, startTangent: 3 * (value - current), endTangent: 0))
        startTicking()
    }

    override func layout() {
        super.layout()
        draw(shown ?? target, force: true)
    }

    override func viewDidChangeBackingProperties() {
        super.viewDidChangeBackingProperties()
        draw(shown ?? target, force: true)
    }

    override func viewDidChangeEffectiveAppearance() {
        super.viewDidChangeEffectiveAppearance()
        draw(shown ?? target, force: true)
    }

    override func viewDidMoveToWindow() {
        super.viewDidMoveToWindow()
        stopTicking()
        animationStopped()
    }

    private func startTicking() {
        if let next = WindowAnimationClock.start(self) {
            clock = next
        } else {
            stopTicking()
            animationStopped()
        }
    }

    private func stopTicking() {
        clock?.remove(self)
        clock = nil
    }

    func frameRate(displayRate: Double) -> Double { min(30, displayRate) }

    func animate(at time: CFTimeInterval) -> Bool {
        let progress = timing.progress(at: time)
        let value = progress == 1 ? target : curve.value(at: progress)
        shown = value
        draw(value, force: false)
        return progress < 1
    }

    func animationStopped() {
        clock = nil
        shown = target
        draw(target, force: false)
    }

    private func draw(_ value: Double, force: Bool) {
        let string = isUnread ? PanelFigures.unread : format(value)
        guard force || string != renderedText else { return }
        renderedText = string
        guard bounds.width > 0 else { return }

        var resolved = NSColor.labelColor
        let plain = look == nil ? NSColor.labelColor : GraphColors.shared.readoutColor
        effectiveAppearance.performAsCurrentDrawingAppearance {
            resolved = NSColor(cgColor: (color ?? plain).cgColor) ?? .labelColor
        }
        let isDark = effectiveAppearance.bestMatch(from: [.aqua, .darkAqua]) == .darkAqua
        let scale = window?.backingScaleFactor ?? 2
        if let look, let panel = look.panel {
            return show(PanelFigures.pieces(of: string, figure: panel, style: look.style, color: resolved, scale: scale), of: string, scale: scale)
        }
        let look = look.map { GlyphCache.Look(style: $0.style, glow: $0.glow, dark: isDark) }
        let glyphs = GlyphCache.pieces(of: string).compactMap {
            GlyphCache.glyph($0, font: font, color: resolved, scale: scale, look: look)
        }
        let total = glyphs.reduce(0) { $0 + $1.advance }
        let height = GlyphCache.lineHeight(font)
        var x = centered ? (bounds.width - total) / 2 : 0
        let y = (bounds.height - height) / 2
        show(glyphs.map { glyph in
            defer { x += glyph.advance }
            return PanelFigures.Piece(glyph: glyph, x: x, y: y)
        }, of: string, scale: scale)
    }

    /// Puts each glyph's bitmap in a layer of its own.
    private func show(_ glyphs: [PanelFigures.Piece], of string: String, scale: CGFloat) {
        // No explicit transaction: every number that changes this frame then
        // lands in the run loop's single implicit commit.
        while pieces.count < glyphs.count {
            let piece = CALayer()
            piece.contentsGravity = .bottomLeft
            piece.actions = Self.noAnimations
            layer?.addSublayer(piece)
            pieces.append(piece)
        }
        for (index, piece) in pieces.enumerated() {
            guard index < glyphs.count else {
                piece.isHidden = true
                continue
            }
            let place = glyphs[index], glyph = place.glyph
            piece.isHidden = false
            piece.contents = glyph.image
            piece.contentsScale = scale
            // A glowing figure's bitmap has room for the glow round it.
            piece.frame = CGRect(x: place.x - glyph.inset, y: place.y - glyph.inset, width: CGFloat(glyph.image.width) / scale,
                                 height: CGFloat(glyph.image.height) / scale)
        }
        setAccessibilityValue(string)
    }
}
