import AppKit
import OTMKit

/// The base of the glass's drawing views: layers, laid out only when the
/// size, the backing scale or the look changes, and never animated. Each
/// region is one accessibility element, made by the page, so these are none.
@MainActor
class InstrumentLayerView: NSView {
    private(set) var look = InstrumentLook()
    private var builtSize = CGSize.zero
    private var builtScale: CGFloat = 0

    /// Pixels a point. Bitmaps and edges are made for it.
    var scale: CGFloat { window?.backingScaleFactor ?? 2 }

    override init(frame: NSRect) {
        super.init(frame: frame)
        wantsLayer = true
        setAccessibilityElement(false)
        for part in parts { layer?.addSublayer(part) }
    }

    /// The view's layers, back to front. Overridden.
    var parts: [CALayer] { [] }

    @available(*, unavailable)
    required init?(coder: NSCoder) {
        fatalError("init(coder:) is not supported")
    }

    /// Lays everything out again. Overridden; `updateLayers` calls it with a size to fill.
    func rebuild() {}

    /// Takes the look, and rebuilds for it or for `changed` content.
    func updateLayers(look newLook: InstrumentLook, changed: Bool) {
        guard changed || newLook != look else { return }
        look = newLook
        rebuildNow()
    }

    private func rebuildNow() {
        guard bounds.width > 0, bounds.height > 0 else { return }
        (builtSize, builtScale) = (bounds.size, scale)
        rebuild()
    }

    override func layout() {
        super.layout()
        if bounds.size != builtSize || scale != builtScale { rebuildNow() }
    }

    override func viewDidChangeBackingProperties() {
        super.viewDidChangeBackingProperties()
        if scale != builtScale { rebuildNow() }
    }

    /// A box given from the view's top left, on whole pixels.
    func box(_ x: CGFloat, _ y: CGFloat, _ width: CGFloat, _ height: CGFloat) -> CGRect {
        CGRect(x: snap(x), y: snap(bounds.height - y - height), width: snap(width), height: snap(height))
    }

    func snap(_ value: CGFloat) -> CGFloat { (value * scale).rounded() / scale }

    /// A stroke's or stripe's thickness in whole pixels, one at least.
    func hairline(_ value: CGFloat) -> CGFloat { max((value * scale).rounded(), 1) / scale }
}

/// Layers that change without Core Animation easing them.
@MainActor
enum StillLayer {
    static let actions: [String: any CAAction] = [
        "contents": NSNull(), "position": NSNull(), "bounds": NSNull(), "hidden": NSNull(), "contentsScale": NSNull(),
        "path": NSNull(), "fillColor": NSNull(), "strokeColor": NSNull(), "backgroundColor": NSNull(), "opacity": NSNull(),
        "sublayers": NSNull(), "mask": NSNull(), "lineWidth": NSNull(), "onOrderIn": NSNull(), "onOrderOut": NSNull(),
        "instanceCount": NSNull(), "instanceTransform": NSNull(),
    ]

    static func plain() -> CALayer {
        let layer = CALayer()
        layer.actions = actions
        return layer
    }

    static func shape() -> CAShapeLayer {
        let layer = CAShapeLayer()
        layer.actions = actions
        return layer
    }
}

/// Rows of cells all alike: one row's bitmap repeated up the layer, so its
/// memory doesn't grow with the rows.
@MainActor
struct CellRows {
    let layer = CAReplicatorLayer()
    private let row = StillLayer.plain()

    init() {
        layer.actions = StillLayer.actions
        layer.addSublayer(row)
    }

    func show(_ image: CGImage?, rows: Int, size: CGSize) {
        row.contents = image
        row.frame = CGRect(origin: .zero, size: size)
        layer.instanceCount = rows
        layer.instanceTransform = CATransform3DMakeTranslation(0, size.height, 0)
    }
}

/// Bitmaps of the glass's cells, drawn from the bottom left in points.
enum InstrumentBitmap {
    static func image(size: CGSize, scale: CGFloat, draw: (CGContext) -> Void) -> CGImage? {
        let width = Int((size.width * scale).rounded(.up)), height = Int((size.height * scale).rounded(.up))
        guard width > 0, height > 0, let space = CGColorSpace(name: CGColorSpace.sRGB),
              let context = CGContext(data: nil, width: width, height: height, bitsPerComponent: 8, bytesPerRow: 0,
                                      space: space, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue) else { return nil }
        context.scaleBy(x: scale, y: scale)
        draw(context)
        return context.makeImage()
    }

    /// How a dot is drawn: its size as a share of the pitch and, by day, the
    /// flat `shade` it drops right and down, under it.
    struct Dot {
        let diameter: Double
        let color: CGColor
        var shade: CGColor?
    }

    /// A row of `columns` dots, all lit alike: one cell drawn and tiled, as
    /// the pitch is whole pixels.
    static func dots(columns: Int, pitch: CGFloat, like look: Dot, scale: CGFloat) -> CGImage? {
        let cell = image(size: CGSize(width: pitch, height: pitch), scale: scale) { context in
            if let shade = look.shade {
                let offset = InstrumentDots.shadeOffset
                context.setFillColor(shade)
                context.fillEllipse(in: dot(x: pitch * (0.5 + offset.x), y: pitch * (0.5 - offset.y), diameter: pitch * look.diameter))
            }
            context.setFillColor(look.color)
            context.fillEllipse(in: dot(x: pitch / 2, y: pitch / 2, diameter: pitch * look.diameter))
        }
        guard let cell else { return nil }
        let size = CGSize(width: pitch * CGFloat(columns), height: pitch)
        return image(size: size, scale: scale) { context in
            context.interpolationQuality = .none
            context.clip(to: CGRect(origin: .zero, size: size))
            context.draw(cell, in: CGRect(x: 0, y: 0, width: pitch, height: pitch), byTiling: true)
        }
    }

    static func dot(x: CGFloat, y: CGFloat, diameter: CGFloat) -> CGRect {
        CGRect(x: x - diameter / 2, y: y - diameter / 2, width: diameter, height: diameter)
    }
}
