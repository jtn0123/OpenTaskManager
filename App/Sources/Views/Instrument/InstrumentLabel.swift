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

/// A caption's bitmap, typeset once: a label that says what it said, or
/// says again what it said lately, costs nothing.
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

    private static var lines: [Key: Line] = [:]

    static func line(_ caption: InstrumentCaption, scale: CGFloat) -> Line? {
        let key = Key(caption: caption, scale: scale)
        if let line = lines[key] { return line }
        // Figures come and go; starting over keeps the cache to recent ones.
        if lines.count >= 1_000 { lines.removeAll(keepingCapacity: true) }
        let string = caption.string
        let whole = string.size()
        let size = CGSize(width: min(whole.width.rounded(.up), caption.limit?.rounded(.down) ?? .infinity), height: whole.height.rounded(.up))
        let image = InstrumentBitmap.image(size: size, scale: scale) { context in
            NSGraphicsContext.saveGraphicsState()
            NSGraphicsContext.current = NSGraphicsContext(cgContext: context, flipped: false)
            string.draw(with: CGRect(origin: .zero, size: size), options: [.usesLineFragmentOrigin, .truncatesLastVisibleLine])
            NSGraphicsContext.restoreGraphicsState()
        }
        guard let image else { return nil }
        let line = Line(image: image, size: size)
        lines[key] = line
        return line
    }
}

/// A caption in a layer, set only when it changes.
@MainActor
final class InstrumentLabel {
    enum Anchor { case leading, centre, trailing }

    let layer = StillLayer.plain()
    private var shown: (caption: InstrumentCaption, scale: CGFloat)?
    private(set) var size = CGSize.zero

    /// Shows `caption`, or nothing, measuring it for `place`.
    func show(_ caption: InstrumentCaption?, scale: CGFloat) {
        guard let caption else {
            layer.isHidden = true
            return
        }
        layer.isHidden = false
        guard shown?.caption != caption || shown?.scale != scale, let line = InstrumentType.line(caption, scale: scale) else { return }
        shown = (caption, scale)
        size = line.size
        layer.contents = line.image
        layer.contentsScale = scale
    }

    /// Stands it with its `anchor` at `x` and its middle `centre` points from the top of `view`.
    func place(x: CGFloat, centre: CGFloat, anchor: Anchor = .leading, in view: InstrumentLayerView) {
        let left = switch anchor {
        case .leading: x
        case .centre: x - size.width / 2
        case .trailing: x - size.width
        }
        let frame = view.box(left, centre - size.height / 2, size.width, size.height)
        if layer.frame != frame { layer.frame = frame }
    }
}
