import AppKit
import OTMKit

/// A line of type on the glass, in runs of one ink and weight each.
struct InstrumentCaption: Hashable {
    struct Run: Hashable {
        var text: String
        var ink: ColorContrast.RGB
        var size: CGFloat = 12
        var weight = NSFont.Weight.regular
    }

    var runs: [Run]
    /// Cut with an ellipsis past this.
    var limit: CGFloat?

    init(_ runs: [Run], limit: CGFloat? = nil) {
        self.runs = runs
        self.limit = limit
    }

    init(_ text: String, ink: ColorContrast.RGB, size: CGFloat = 12) {
        self.init([Run(text: text, ink: ink, size: size)])
    }

    /// How wide it is set, without drawing it.
    var width: CGFloat { min(string.size().width.rounded(.up), limit?.rounded(.down) ?? .infinity) }

    fileprivate var string: NSAttributedString {
        let result = NSMutableAttributedString()
        let paragraph = NSMutableParagraphStyle()
        paragraph.lineBreakMode = .byTruncatingTail
        for run in runs {
            result.append(NSAttributedString(string: run.text, attributes: [
                .font: NSFont.numeric(size: run.size, weight: run.weight), .foregroundColor: run.ink.nsColor, .paragraphStyle: paragraph,
            ]))
        }
        return result
    }
}

/// A caption's bitmap. One that comes round again (a share, a load, an axis
/// label) is kept, so a label that says what it said lately costs nothing.
@MainActor
enum InstrumentType {
    struct Line {
        let image: CGImage
        let size: CGSize
    }

    private struct Key: Hashable {
        let caption: InstrumentCaption
        let scale: CGFloat
    }

    /// Figures come and go, so the bitmaps are in two halves: what's asked for
    /// moves to `recent`, and when that's full the rest is let go.
    private static let half = 160
    private static var recent: [Key: Line] = [:]
    private static var older: [Key: Line] = [:]

    static func line(_ caption: InstrumentCaption, scale: CGFloat) -> Line? {
        let key = Key(caption: caption, scale: scale)
        if let line = recent[key] { return line }
        guard let line = older[key] ?? draw(caption, scale: scale) else { return nil }
        if recent.count >= half { (older, recent) = (recent, [:]) }
        recent[key] = line
        return line
    }

    /// Sets a caption afresh and keeps nothing.
    static func draw(_ caption: InstrumentCaption, scale: CGFloat) -> Line? {
        let string = caption.string
        let whole = string.size()
        let size = CGSize(width: min(whole.width.rounded(.up), caption.limit?.rounded(.down) ?? .infinity), height: whole.height.rounded(.up))
        let image = InstrumentBitmap.image(size: size, scale: scale) { context in
            NSGraphicsContext.saveGraphicsState()
            NSGraphicsContext.current = NSGraphicsContext(cgContext: context, flipped: false)
            string.draw(with: CGRect(origin: .zero, size: size), options: [.usesLineFragmentOrigin, .truncatesLastVisibleLine])
            NSGraphicsContext.restoreGraphicsState()
        }
        return image.map { Line(image: $0, size: size) }
    }
}

/// A caption in a layer, set only when it changes.
@MainActor
final class InstrumentLabel {
    enum Anchor { case leading, centre, trailing }

    let layer = StillLayer.plain()
    private var shown: (caption: InstrumentCaption, scale: CGFloat)?
    private(set) var size = CGSize.zero
    /// It stood somewhere, in sight, when last placed.
    private var isPlaced = false

    /// Shows `caption`, or nothing, measuring it for `place`. One that won't
    /// be said again (a time ago) isn't `keeping` its bitmap for the next time.
    func show(_ caption: InstrumentCaption?, scale: CGFloat, keeping: Bool = true) {
        guard let caption else {
            layer.isHidden = true
            isPlaced = false
            return
        }
        layer.isHidden = false
        guard shown?.caption != caption || shown?.scale != scale,
              let line = keeping ? InstrumentType.line(caption, scale: scale) : InstrumentType.draw(caption, scale: scale) else { return }
        shown = (caption, scale)
        size = line.size
        layer.contents = line.image
        layer.contentsScale = scale
    }

    /// Stands it with its `anchor` at `x` and its middle `centre` points from the top of `view`,
    /// at once, or `eased` up or down from where it was.
    func place(x: CGFloat, centre: CGFloat, anchor: Anchor = .leading, eased: Bool = false, in view: InstrumentLayerView) {
        let left = switch anchor {
        case .leading: x
        case .centre: x - size.width / 2
        case .trailing: x - size.width
        }
        let frame = view.box(left, centre - size.height / 2, size.width, size.height)
        InstrumentEase.slide(layer, to: frame, eased: eased && isPlaced)
        isPlaced = !layer.isHidden
    }
}
