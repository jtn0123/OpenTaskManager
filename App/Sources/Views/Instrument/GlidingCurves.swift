import AppKit
import OTMKit

/// The curves of a chart on the glass. Each sample they're drawn once, a step
/// further on, and glide that step over the sampling interval on the window's
/// shared clock (`StreamGraphMotion`), their newest points marked at the
/// right edge. With Reduce Motion on, or streaming off in Settings, they
/// move a step at a time.
@MainActor
final class GlidingCurves {
    struct Curve {
        /// Its heights, `LoadCurves.points` of them once there are as many.
        var trace: CurveTrace
        /// Where its wash ends: zero's height.
        var floor: CGFloat = 0
        var light: ColorContrast.RGB
        var width: CGFloat
        var wash: InstrumentInk.Wash
        /// The newest point's dot.
        var dot: CGFloat?
        /// How strong the light round its line is.
        var bloom = 0.0
    }

    /// Where the chart stands and how it moves.
    struct Frame {
        var rect: CGRect
        /// From one sample to the next.
        var step: CGFloat
        var interval: TimeInterval
        var glides: Bool
        /// A sample has come since the last drawing.
        var isNewSample: Bool
        var scale: CGFloat
    }

    @MainActor private final class Layers {
        let wash = CAGradientLayer(), washMask = StillLayer.shape(), line = StillLayer.shape(), dot = StillLayer.plain()
        /// A wide faint stroke under the line, which costs far less than a blur.
        let bloom = StillLayer.shape()
        /// Back to front.
        var all: [CALayer] { [wash, bloom, line, dot] }
        private var colored: Colors?

        private struct Colors: Equatable {
            var light: ColorContrast.RGB
            var wash: InstrumentInk.Wash
            var width: CGFloat
            var bloom: Double
        }

        init() {
            wash.actions = StillLayer.actions
            wash.mask = washMask
            // From the top down.
            wash.startPoint = CGPoint(x: 0.5, y: 1)
            wash.endPoint = CGPoint(x: 0.5, y: 0)
            for stroke in [line, bloom] {
                stroke.fillColor = nil
                stroke.lineJoin = .round
                stroke.lineCap = .round
            }
        }

        /// Sets what a new sample doesn't change, when something has.
        func color(_ curve: Curve) {
            let next = Colors(light: curve.light, wash: curve.wash, width: curve.width, bloom: curve.bloom)
            guard next != colored else { return }
            colored = next
            line.strokeColor = curve.light.cgColor
            line.lineWidth = curve.width
            bloom.strokeColor = curve.light.cgColor.copy(alpha: curve.bloom)
            bloom.lineWidth = curve.width + GlidingCurves.bloomSpread
            bloom.isHidden = curve.bloom == 0
            wash.colors = [curve.wash.top, curve.wash.foot].compactMap { curve.light.cgColor.copy(alpha: $0) }
            dot.backgroundColor = curve.light.cgColor
        }
    }

    /// Holds the curves, cut off at the chart's edges.
    let layer = StillLayer.plain()
    /// Over them all and never cut off.
    let dots = StillLayer.plain()
    /// What stands on the curves and glides with them. A point in it is `lead` further right than it ends up.
    let riders = StillLayer.plain()
    private let scroller = StillLayer.plain()
    private lazy var motion = StreamGraphMotion(scroller: scroller)
    private var series: [Layers] = []
    private var step: CGFloat = 0
    private static let rescale = "rescale"
    private static let bloomSpread: CGFloat = 5

    init() {
        layer.masksToBounds = true
        scroller.anchorPoint = .zero
        // Only its position changes between samples, so its bitmap is kept.
        scroller.shouldRasterize = true
        scroller.addSublayer(riders)
        layer.addSublayer(scroller)
    }

    /// How far a step takes everything in the scroller, which starts that far to the right.
    var lead: CGFloat { step }

    func stop() { motion.stop() }

    /// Draws `curves`, back to front. `before` is the same curves on the scale
    /// they were last drawn to, when that has changed: they ease from it.
    func show(_ curves: [Curve], in frame: Frame, before: [CurveTrace]? = nil, on view: NSView) {
        let size = frame.rect.size
        let calm = NSWorkspace.shared.accessibilityDisplayShouldReduceMotion
        let isMoving = frame.isNewSample && frame.glides && !calm && step == frame.step
        let restep = step != frame.step
        step = frame.step
        if layer.frame != frame.rect { (layer.frame, dots.frame) = (frame.rect, frame.rect) }
        let room = CGRect(x: 0, y: 0, width: size.width + 2 * step, height: size.height)
        // Its position is the motion's.
        if scroller.bounds != room { (scroller.bounds, riders.frame) = (room, room) }
        scroller.rasterizationScale = frame.scale
        motion.prepare(view: view, step: step, interval: frame.interval, scrolls: isMoving, reset: restep || !frame.glides || calm)
        let rescales = before != nil && !restep && !calm
        fit(to: curves.count, fading: frame.isNewSample && !calm)
        if rescales { fadeInRiders() } else if restep || calm { riders.removeAnimation(forKey: Self.rescale) }
        for (index, curve) in curves.enumerated() {
            let layers = series[index]
            let paths = paths(of: curve.trace, floor: curve.floor, width: size.width)
            if rescales, let before, before.indices.contains(index) {
                let old = self.paths(of: before[index], floor: curve.floor, width: size.width)
                for stroke in [layers.line, layers.bloom] { ease(stroke, from: old.line) }
                ease(layers.washMask, from: old.area)
                ease(layers.dot, from: before[index], to: curve.trace, isMoving: isMoving)
            } else if restep || calm {
                for layer in [layers.line, layers.bloom, layers.washMask, layers.dot] { layer.removeAnimation(forKey: Self.rescale) }
            }
            (layers.line.path, layers.bloom.path, layers.washMask.path) = (paths.line, paths.line, paths.area)
            if layers.wash.frame != room { (layers.wash.frame, layers.washMask.frame) = (room, room) }
            layers.color(curve)
            place(layers.dot, on: curve, at: size.width, isMoving: isMoving)
        }
        motion.resume()
    }

    private func paths(of trace: CurveTrace, floor: CGFloat, width: CGFloat) -> (line: CGPath, area: CGPath) {
        trace.paths(floor: floor, firstX: width + step - CGFloat(trace.ys.count - 1) * step, step: step)
    }

    private func place(_ dot: CALayer, on curve: Curve, at edge: CGFloat, isMoving: Bool) {
        dot.isHidden = curve.dot == nil || curve.trace.ys.isEmpty
        guard let diameter = curve.dot, let newest = curve.trace.ys.last else { return }
        dot.bounds = CGRect(x: 0, y: 0, width: diameter, height: diameter)
        dot.cornerRadius = diameter / 2
        motion.placeHead(dot, target: CGPoint(x: edge, y: newest), segment: curve.trace.newestSegment, animated: isMoving)
    }

    private func ease(_ shape: CAShapeLayer, from old: CGPath) {
        // No `toValue`: it ends at whatever the layer holds by then, a newer sample's curve or this one.
        let morph = CABasicAnimation(keyPath: "path")
        morph.fromValue = old
        morph.duration = InstrumentEase.seconds
        morph.timingFunction = CAMediaTimingFunction(name: .easeInEaseOut)
        shape.add(morph, forKey: Self.rescale)
    }

    /// Keeps the end's dot on its line while that eases to a new scale. It's added to the glide, not in its place.
    private func ease(_ dot: CALayer, from old: CurveTrace, to new: CurveTrace, isMoving: Bool) {
        // Where the glide starts: on the sample before the newest.
        let index = new.ys.count - (isMoving && new.ys.count > 1 ? 2 : 1)
        guard index >= 0, old.ys.count == new.ys.count else { return }
        let offset = CABasicAnimation(keyPath: "position.y")
        offset.isAdditive = true
        (offset.fromValue, offset.toValue) = (old.ys[index] - new.ys[index], 0)
        offset.duration = InstrumentEase.seconds
        offset.timingFunction = CAMediaTimingFunction(name: .easeInEaseOut)
        dot.add(offset, forKey: Self.rescale)
    }

    /// What stands on the curves is set for the new scale, so it waits until they're nearly there.
    private func fadeInRiders() {
        let fade = CAKeyframeAnimation(keyPath: "opacity")
        (fade.values, fade.keyTimes) = ([0, 0, 1], [0, 0.6, 1])
        fade.duration = InstrumentEase.seconds * 1.4
        riders.add(fade, forKey: Self.rescale)
    }

    /// A series that joins others with a sample fades in.
    private func fit(to count: Int, fading: Bool) {
        let isJoining = fading && !series.isEmpty
        while series.count < count {
            let layers = Layers()
            for layer in [layers.wash, layers.bloom, layers.line] { scroller.insertSublayer(layer, below: riders) }
            dots.addSublayer(layers.dot)
            series.append(layers)
            guard isJoining else { continue }
            let fade = CABasicAnimation(keyPath: "opacity")
            fade.fromValue = 0
            fade.duration = InstrumentEase.seconds
            for layer in layers.all { layer.add(fade, forKey: "join") }
        }
        while series.count > count {
            let layers = series.removeLast()
            for layer in layers.all { layer.removeFromSuperlayer() }
        }
    }
}

/// How bars and labels move from one reading to the next: in the render
/// server, so the app draws nothing in between.
@MainActor
enum InstrumentEase {
    static let seconds = 0.45
    /// A move this short is made at once: it can't be seen as a jump, and a frame is spared.
    private static let least: CGFloat = 1
    /// Smooth over so short a way, without a fast display's every frame.
    private static let rate = CAFrameRateRange(minimum: 30, maximum: 60, preferred: 60)

    /// Whether anything should: not with Reduce Motion on.
    static var isOn: Bool { !NSWorkspace.shared.accessibilityDisplayShouldReduceMotion }

    /// Gives a layer `frame`, easing from where it's seen to be when `eased`.
    static func move(_ layer: CALayer, to frame: CGRect, eased: Bool) {
        guard layer.frame != frame else { return }
        let old = layer.presentation() ?? layer, was = (old.position, old.bounds)
        layer.frame = frame
        let isFar = abs(was.0.x - layer.position.x) > least || abs(was.0.y - layer.position.y) > least
            || abs(was.1.width - frame.width) > least || abs(was.1.height - frame.height) > least
        guard eased, isOn, isFar else { return layer.removeAnimation(forKey: key) }
        let position = CABasicAnimation(keyPath: "position"), bounds = CABasicAnimation(keyPath: "bounds")
        (position.fromValue, bounds.fromValue) = (was.0, was.1)
        let group = CAAnimationGroup()
        group.animations = was.1.size == layer.bounds.size ? [position] : [position, bounds]
        group.duration = seconds
        group.timingFunction = CAMediaTimingFunction(name: .easeOut)
        group.preferredFrameRateRange = rate
        layer.add(group, forKey: key)
    }

    /// Slides a layer up or down to `frame`. Its size and its place across are the new ones at
    /// once, so type is never stretched on the way.
    static func slide(_ layer: CALayer, to frame: CGRect, eased: Bool) {
        guard layer.frame != frame else { return }
        let was = (layer.presentation() ?? layer).position.y
        layer.frame = frame
        guard eased, isOn, abs(was - layer.position.y) > least else { return layer.removeAnimation(forKey: key) }
        let slide = CABasicAnimation(keyPath: "position.y")
        slide.fromValue = was
        slide.duration = seconds
        slide.timingFunction = CAMediaTimingFunction(name: .easeOut)
        slide.preferredFrameRateRange = rate
        layer.add(slide, forKey: key)
    }

    private static let key = "move"
}
