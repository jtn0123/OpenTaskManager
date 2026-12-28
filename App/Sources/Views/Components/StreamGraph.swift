import AppKit
import OTMKit
import SwiftUI

extension EnvironmentValues {
    /// Seconds between samples: how long a graph takes to scroll one step.
    @Entry var sampleInterval: TimeInterval = 1
    /// Scroll graphs continuously between samples instead of a step at a time.
    @Entry var streamsGraphs = true
    /// Samples across the graphs on a page that share its window (those
    /// that don't name a capacity of their own) and under their time axes:
    /// `AppModel.graphSpan`, or fewer while Performance fits its graphs to
    /// what's been collected (`GraphFit`).
    @Entry var graphWindow = AppModel.graphSpan
    /// Rows of the fine grid the graphs under it draw in place of the usual
    /// quarters: a device page's main graph (`heroPlot`). 0 keeps the usual grid.
    @Entry var fineGridRows = 0
}

struct GraphSeries {
    var values: [Double]
    var color: Color
    var fill = true
    var dashed = false
}

/// A task-manager graph: newest value on the right, older values sliding left.
///
/// Drawn by `StreamGraphView` with Core Animation. Each sample rebuilds the
/// paths once, and a shared window clock moves their layers in device-pixel
/// steps over the sampling interval, so the line streams in instead of jumping.
/// Until the window fills, the stretch before the first sample gets a light
/// neutral wash with a faint hatch (`UnrecordedLook`), a dashed line marks
/// where recording started, and a graph with an axis says at its foot how
/// much of its window it has ("40 s collected · 5 min window"), so the gap
/// isn't read as zero without outweighing the little data there is.
///
/// With the retro display look on (`RetroDisplay`), the graph is a sheet of
/// the Overview's glass: still hairlines, neutral labels, a rich wash under
/// each line in its own colour, no hatch. One colour's glass is dark in
/// either appearance, and so are instrument panels, flooded and ruled in the
/// graph's colour. That's the view's background and colours, set when the
/// look changes, so samples cost what they did.
struct GraphView: NSViewRepresentable {
    var series: [GraphSeries]
    /// Fixed top of the scale; nil auto-scales to the visible data.
    var maxValue: Double?
    /// Samples across the full width; nil takes the page's window, `graphWindow`.
    var capacity: Int?
    var showsGrid = true
    /// A little over the grid's and the unrecorded hatch's, so a low trace
    /// still stands out from them: a dashed line's width, which a solid
    /// line's is `GraphEmphasis.traceWidth` times.
    var lineWidth: CGFloat = 1.75
    /// Bloom under each line and a glowing marker on the newest value.
    var glows = false
    /// Draw each series on top of the ones before it, as filled bands.
    var stacked = false
    /// Auto-scaled graphs never zoom in further than this.
    var minimumCeiling: Double = 0
    /// ...or out further than this, so a noisy sample can't flatten the rest.
    var maximumCeiling: Double = .infinity
    /// Labels the top and middle of the scale; nil hides the axis.
    var axis: ((Double) -> String)?
    /// Units the axis is labelled in, so its top lands on a round number.
    var axisUnits: GraphMath.AxisUnits = .plain
    /// Said after the top label, such as "auto scale" for a top that isn't fixed.
    var axisNote: String?
    var cornerRadius: CGFloat = 0
    /// Older time to the left of the window; nil draws the window across the width.
    var squeeze: GraphSqueeze?

    func makeNSView(context: Context) -> StreamGraphView {
        StreamGraphView()
    }

    func updateNSView(_ view: StreamGraphView, context: Context) {
        let capacity = capacity ?? context.environment.graphWindow
        let fineRows = context.environment.fineGridRows
        let configuration = StreamGraphView.Configuration(
            lines: series.map {
                StreamGraphView.Line(values: Array($0.values.suffix(capacity + 1)), color: NSColor($0.color), fill: $0.fill, dashed: $0.dashed)
            },
            maxValue: maxValue, capacity: max(capacity, 2), showsGrid: showsGrid, fineRows: fineRows > 0 ? fineRows : nil,
            lineWidth: lineWidth, glows: glows,
            stacked: stacked, minimumCeiling: minimumCeiling, maximumCeiling: maximumCeiling,
            axis: axis, axisUnits: axisUnits, axisNote: axisNote, cornerRadius: cornerRadius,
            squeeze: squeeze
        )
        view.update(configuration, interval: context.environment.sampleInterval, streams: context.environment.streamsGraphs)
    }
}

final class StreamGraphView: NSView {
    struct Line {
        var values: [Double]
        var color: NSColor
        var fill: Bool
        var dashed: Bool
    }

    struct Configuration {
        var lines: [Line]
        var maxValue: Double?
        var capacity: Int
        var showsGrid: Bool
        /// Rows of a fine grid in place of the usual quarters (`FineGridLines`),
        /// its columns about as far apart; nil for the usual grid.
        var fineRows: Int?
        var lineWidth: CGFloat
        var glows: Bool
        var stacked: Bool
        var minimumCeiling: Double
        var maximumCeiling: Double
        var axis: ((Double) -> String)?
        var axisUnits: GraphMath.AxisUnits
        var axisNote: String?
        var cornerRadius: CGFloat
        var squeeze: GraphSqueeze?

        /// Whether `other` draws the same apart from its values, older time
        /// included (and its axis labels' wording, a closure that can't be compared).
        func drawsLike(_ other: Configuration) -> Bool {
            lines.count == other.lines.count
                && zip(lines, other.lines).allSatisfy { $0.color == $1.color && $0.fill == $1.fill && $0.dashed == $1.dashed }
                && maxValue == other.maxValue && capacity == other.capacity && showsGrid == other.showsGrid && fineRows == other.fineRows
                && lineWidth == other.lineWidth && glows == other.glows && stacked == other.stacked
                && minimumCeiling == other.minimumCeiling && maximumCeiling == other.maximumCeiling
                && (axis == nil) == (other.axis == nil) && axisUnits == other.axisUnits && axisNote == other.axisNote
                && cornerRadius == other.cornerRadius && (squeeze == nil) == (other.squeeze == nil)
        }
    }

    /// Layers for one series. The fill and line live in `scroller`; the
    /// head marker sits outside the clipped plot so it can straddle the edge.
    private final class SeriesLayers {
        let fill = CAGradientLayer()
        let fillMask = CAShapeLayer()
        let glow = CAShapeLayer()
        let line = CAShapeLayer()
        let head = CALayer()
        let halo = CALayer()
        let dot = CALayer()

        init() {
            fill.mask = fillMask
            for stroke in [glow, line] {
                stroke.fillColor = nil
                stroke.lineCap = .round
                stroke.lineJoin = .round
            }
            head.bounds = CGRect(x: 0, y: 0, width: 12, height: 12)
            // A tight halo and a faint shadow: enough to find the newest
            // value, not so much that it blurs the line it sits on.
            halo.frame = head.bounds.insetBy(dx: 1.5, dy: 1.5)
            halo.cornerRadius = 4.5
            dot.frame = head.bounds.insetBy(dx: 3, dy: 3)
            dot.cornerRadius = 3
            dot.shadowOffset = .zero
            dot.shadowRadius = 1.5
            dot.shadowOpacity = 0.45
            dot.shadowPath = CGPath(ellipseIn: CGRect(x: 0, y: 0, width: 6, height: 6), transform: nil)
            head.addSublayer(halo)
            head.addSublayer(dot)
        }

        func removeFromSuperlayers() {
            [fill, glow, line, head].forEach { $0.removeFromSuperlayer() }
        }
    }

    /// The axis labels' and the coverage caption's size: 12 pt, the app's
    /// metadata size.
    private static let captionFont = NSFont.monospacedDigitSystemFont(ofSize: 12, weight: .medium)
    /// The top label's note ("auto scale").
    private static let noteFont = NSFont.systemFont(ofSize: 12, weight: .medium)
    /// An axis label's or the caption's line. The caption sits a point off
    /// the plot's padding and a point under the middle label, so the two fit
    /// one above the other in a 72-point graph.
    private static let labelHeight: CGFloat = 15
    /// How much of the glass a label's chip has.
    private static let chipOpacity: CGFloat = 0.72

    private let plot = CALayer()
    private let grid = CAShapeLayer()
    /// A fine grid's firmer rows, at its quarters.
    private let majorGrid = CAShapeLayer()
    private let scroller = CALayer()
    /// The window's part of the plot, which clips the scroller: all of it,
    /// or with older time squeezed in (`GraphSqueeze`), the part right of it.
    private let linear = CALayer()
    private let olderTime = StreamGraphOlderTime()
    /// Moves on when the graph's colours or lines change, so its older time is drawn again.
    private var lookRevision = 0
    private lazy var motion = StreamGraphMotion(scroller: scroller)
    private let columns = CAShapeLayer()
    /// The stretch before the first sample, washed and faintly hatched. It lives in
    /// the scroller, so it slides with the data; the hatch is built once per
    /// size and each sample only moves layers.
    private let unrecorded = CALayer()
    private let hatch = CAShapeLayer()
    /// Dashed line at the first sample: where recording started.
    private let boundary = CAShapeLayer()
    /// "45 s collected · 5 min window", at the foot of the unrecorded stretch.
    private let captionBadge = CALayer()
    private let captionLabel = CATextLayer()
    private let topLabel = CATextLayer()
    private let midLabel = CATextLayer()
    private var series: [SeriesLayers] = []

    private var configuration: Configuration?
    /// The retro display look drawn, from `GraphColors`.
    private var retro = RetroDisplay(style: .off, tint: .green, glow: .soft)
    /// What lights the retro panel: its tint, or under Color its first line's colour.
    private var light = RetroDisplay.Tint.green.tone
    /// The first line's colour `light` was last resolved from, so a tick doesn't resolve it again.
    private var lead: NSColor?
    private var lastValues: [[Double]] = []
    private var lastSize: CGSize = .zero
    /// The step the paths were last laid out with, which a scroll under way moves by.
    private var lastStep: CGFloat = 0
    private var ceiling: Double = 1
    private var hasDrawn = false
    /// Whether it has a panel of its own. Off where a tile is the panel, on glass.
    var drawsPanel = true { didSet { if drawsPanel != oldValue { stylePanel() } } }
    /// Counts samples so the vertical grid lines scroll with the data.
    private var sampleIndex = 0
    private var interval: TimeInterval = 1
    private var streams = true
    /// The size the hatch and boundary paths were built for.
    private var hatchSize: CGSize = .zero
    /// The caption's strings and their widths, measured once per string.
    private var captionWidths: [String: CGFloat] = [:]
    /// What the caption shows, with the appearance it was coloured for.
    private var shownCaption = ""
    /// The caption VoiceOver reads as help, kept so it's set only on change.
    private var accessibilityCaption: String?

    override init(frame: NSRect) {
        super.init(frame: frame)
        wantsLayer = true
        plot.masksToBounds = true
        scroller.anchorPoint = .zero
        scroller.masksToBounds = false
        // Only its position changes between samples, so a cached bitmap
        // avoids drawing every stroke again at each device-pixel step.
        scroller.shouldRasterize = true
        for shape in [grid, majorGrid, columns] {
            shape.fillColor = nil
            shape.lineWidth = 0.5
        }
        for label in [topLabel, midLabel] {
            label.alignmentMode = .left
            label.shadowOpacity = 0.5
            label.shadowRadius = 2
            label.shadowOffset = .zero
        }
        unrecorded.anchorPoint = .zero
        unrecorded.masksToBounds = true
        hatch.anchorPoint = .zero
        hatch.fillColor = nil
        hatch.lineWidth = UnrecordedLook.hatchWidth
        unrecorded.addSublayer(hatch)
        boundary.anchorPoint = .zero
        boundary.fillColor = nil
        boundary.lineWidth = 1
        boundary.lineDashPattern = [3, 3]
        captionBadge.anchorPoint = .zero
        captionBadge.cornerRadius = 4
        captionBadge.isHidden = true
        captionLabel.anchorPoint = .zero
        captionLabel.alignmentMode = .left
        captionBadge.addSublayer(captionLabel)
        scroller.addSublayer(columns)
        scroller.addSublayer(unrecorded)
        scroller.addSublayer(boundary)
        linear.masksToBounds = true
        linear.addSublayer(scroller)
        olderTime.layer.isHidden = true
        olderTime.rules.isHidden = true
        plot.addSublayer(grid)
        plot.addSublayer(majorGrid)
        plot.addSublayer(olderTime.rules)
        plot.addSublayer(olderTime.layer)
        plot.addSublayer(linear)
        layer?.addSublayer(plot)
        layer?.addSublayer(captionBadge)
        layer?.addSublayer(topLabel)
        layer?.addSublayer(midLabel)
        setAccessibilityElement(true)
        setAccessibilityRole(.image)
        setAccessibilityLabel("Graph")
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) {
        fatalError("init(coder:) is not supported")
    }

    func update(_ configuration: Configuration, interval: TimeInterval, streams: Bool) {
        let values = configuration.lines.map(\.values)
        let changed = values != lastValues
        let previous = self.configuration
        self.configuration = configuration
        let retro = GraphColors.shared.retro
        if !retro.tint.isMulticolor { lead = nil }
        // Plain glass takes no light of its own from what it shows.
        let light = retro.isInstrument ? light(of: configuration) : retro.tint.tone
        // A page redrawn between samples (Performance's details redraw
        // a few milliseconds after each one) hands
        // its graphs what they already show. Drawing them again cut short
        // the scroll under way, so they jumped a step a sample; now there's
        // nothing to draw and the scroll runs on.
        // A closed bucket of older time is drawn whether or not a sample came with it.
        let olderChanged = configuration.squeeze?.revision != previous?.squeeze?.revision
        if !changed, !olderChanged, let previous, configuration.drawsLike(previous), interval == self.interval,
           streams == self.streams, retro == self.retro, light == self.light {
            return
        }
        if previous.map({ !configuration.drawsLike($0) }) ?? true || retro != self.retro || light != self.light {
            lookRevision += 1
        }
        if retro != self.retro || light != self.light {
            self.retro = retro
            self.light = light
            // Color's glass follows the window. The other panels are dark in either
            // appearance, so their colours resolve as dark mode's.
            appearance = retro.isDarkByDay ? NSAppearance(named: .darkAqua) : nil
            stylePanel()
        }
        // A new sample scrolls the graph a step, one that adds or drops a
        // line too (an app joining a by-app graph) as long as a line it
        // shares with the last moved on by a sample.
        let isNewSample = hasDrawn && changed && configuration.capacity == previous?.capacity
            && (configuration.lines.count == previous?.lines.count || GraphMath.advances(from: lastValues, to: values))
        if changed { sampleIndex += 1 }
        self.interval = interval
        self.streams = streams
        lastValues = values
        if let newest = configuration.lines.first?.values.last {
            setAccessibilityValue(String(format: "%.2f", newest))
        }
        render(newSample: isNewSample)
    }

    override func layout() {
        super.layout()
        guard bounds.size != lastSize else { return }
        render(newSample: false)
    }

    override func viewDidMoveToWindow() {
        super.viewDidMoveToWindow()
        motion.stop()
        render(newSample: false)
    }

    override func viewDidChangeBackingProperties() {
        super.viewDidChangeBackingProperties()
        let scale = window?.backingScaleFactor ?? 2
        scroller.rasterizationScale = scale
        topLabel.contentsScale = scale
        midLabel.contentsScale = scale
        captionLabel.contentsScale = scale
    }

    override func viewDidChangeEffectiveAppearance() {
        super.viewDidChangeEffectiveAppearance()
        lookRevision += 1
        stylePanel()
        render(newSample: false)
    }

    private var isDark: Bool { effectiveAppearance.bestMatch(from: [.aqua, .darkAqua]) == .darkAqua }

    /// The panel's glass is the layer's background, and an instrument
    /// panel's edge its border, which draws over the plot.
    private func stylePanel() {
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        layer?.backgroundColor = retro.isInstrument || retro.isGlass && drawsPanel ? retro.panel(lit: light, dark: isDark).cgColor : nil
        layer?.borderWidth = retro.isInstrument ? 1 : 0
        layer?.borderColor = retro.isInstrument ? tint(retro.ruling(lit: light).edge) : nil
        CATransaction.commit()
    }

    // MARK: - Drawing

    /// Room on the right for the head marker. A graph with nothing recorded
    /// has no marker, so its unrecorded shading runs to the edge.
    private var headInset: CGFloat {
        configuration?.glows == true && configuration?.lines.contains(where: { !$0.values.isEmpty }) == true ? 6 : 0
    }

    private var verticalPadding: CGFloat {
        guard let configuration else { return 2 }
        return configuration.glows ? 4 : max(configuration.lineWidth, 1.5)
    }

    private func render(newSample: Bool) {
        guard let configuration, bounds.width > 8, bounds.height > 8 else { return }
        lastSize = bounds.size
        let plotRect = CGRect(x: 0, y: 0, width: bounds.width - headInset, height: bounds.height)
        // Squeezed, the window keeps its scale over its share at the right.
        let squeeze = configuration.squeeze
        let linearWidth = squeeze == nil ? plotRect.width : (plotRect.width * CGFloat(TimeWarp.standard.linearShare)).rounded()
        let step = linearWidth / CGFloat(configuration.capacity - 1)
        let scale = window?.backingScaleFactor ?? 2
        let reduceMotion = NSWorkspace.shared.accessibilityDisplayShouldReduceMotion
        let scrolls = newSample && streams && !reduceMotion
        // Redrawn between samples at the same step (a new scale, a taller
        // card), the paths sit where they did, so a scroll under way runs on.
        let restep = step != lastStep
        lastStep = step

        let raw = configuration.lines.map(\.values)
        let shown = configuration.stacked ? GraphMath.stack(raw) : raw
        let previousCeiling = ceiling
        // Laid out only as a bucket closes; its peak shares the window's scale.
        let olderPeak = squeeze.map { olderTime.layOut($0, configuration: configuration, width: plotRect.width, scale: scale) } ?? 0
        // The peak is scanned for only when there's no fixed top.
        ceiling = configuration.maxValue
            ?? min(GraphMath.ceiling(peak: max(shown.map { GraphMath.finitePeak($0) }.max() ?? 0, olderPeak),
                                     floor: configuration.minimumCeiling, units: configuration.axisUnits),
                   configuration.maximumCeiling)
        let rescales = hasDrawn && !restep && previousCeiling != ceiling && !reduceMotion

        CATransaction.begin()
        CATransaction.setDisableActions(true)
        roundCorners(configuration.cornerRadius)
        plot.frame = plotRect
        linear.frame = CGRect(x: plotRect.width - linearWidth, y: 0, width: linearWidth, height: plotRect.height)
        olderTime.layer.isHidden = squeeze == nil
        olderTime.rules.isHidden = squeeze == nil
        scroller.frame = CGRect(x: 0, y: 0, width: linearWidth + 2 * step + 16, height: plotRect.height)
        scroller.rasterizationScale = scale
        motion.prepare(view: self, step: step, interval: interval, scrolls: scrolls,
                       reset: restep || !streams || reduceMotion)
        syncSeriesLayers(count: shown.count)

        var rescaleAnimations: [(CAShapeLayer, CGPath)] = []
        let emphasis = GraphColors.shared.emphasis
        let bloom = bloom(configuration)
        // Colours resolve for this view's appearance: the data colours are
        // deeper in light mode, and re-render when it changes.
        effectiveAppearance.performAsCurrentDrawingAppearance {
            drawGrid(in: plotRect, linearWidth: linearWidth, step: step, configuration: configuration, emphasis: emphasis)
            drawCoverage(samples: shown.map(\.count).max() ?? 0, in: plotRect, linearWidth: linearWidth, step: step,
                         configuration: configuration)
            // Each made once: a stacked band's lower edge is the band below's trace.
            let traces = shown.map { makeTrace($0, ceiling: ceiling, height: plotRect.height) }
            for (index, values) in shown.enumerated() {
                let line = configuration.lines[index]
                let layers = series[index]
                let trace = traces[index]
                let below = configuration.stacked && index > 0 ? traces[index - 1] : nil
                let firstX = linearWidth + step - CGFloat(values.count - 1) * step
                let paths = trace.paths(below: below, firstX: firstX, step: step)

                if rescales {
                    let oldTrace = makeTrace(values, ceiling: previousCeiling, height: plotRect.height)
                    let oldBelow = below == nil ? nil : makeTrace(shown[index - 1], ceiling: previousCeiling, height: plotRect.height)
                    let old = oldTrace.paths(below: oldBelow, firstX: firstX, step: step)
                    rescaleAnimations.append((layers.line, old.line))
                    if bloom > 0 { rescaleAnimations.append((layers.glow, old.line)) }
                    rescaleAnimations.append((layers.fillMask, old.area))
                }
                style(layers, index: index, configuration: configuration, emphasis: emphasis, paths: paths)
                if retro.isGlass, !layers.fill.isHidden { startWash(layers.fill, at: squeeze == nil ? trace : nil, height: plotRect.height) }
                placeHead(layers, line: line, trace: trace, edge: plotRect.maxX, animated: scrolls)
            }
            if squeeze != nil {
                let look = StreamGraphOlderTime.Look(padding: verticalPadding, bloom: bloom, spread: retro.isOn ? retro.bloom.spread : 8,
                                                     retro: retro, emphasis: emphasis, isDark: isDark, revision: lookRevision)
                let size = CGSize(width: max(plotRect.width - linearWidth, 0), height: plotRect.height)
                rescaleAnimations += olderTime.draw(configuration: configuration, size: size, ceiling: ceiling,
                                                    previousCeiling: rescales ? previousCeiling : nil, look: look)
            }
        }
        CATransaction.commit()
        motion.resume()

        for (shape, from) in rescaleAnimations {
            let morph = CABasicAnimation(keyPath: "path")
            morph.fromValue = from
            morph.duration = 0.45
            morph.timingFunction = CAMediaTimingFunction(name: .easeInEaseOut)
            shape.add(morph, forKey: "rescale")
        }
        hasDrawn = !shown.isEmpty
    }

    /// The opacity of the wide translucent stroke under each line: a glowing
    /// graph's, or on a retro panel every line's, as far as its Glow goes.
    /// Pale glass sheds none, as on the Overview.
    private func bloom(_ configuration: Configuration) -> Double {
        retro.isGlass && !isDark ? 0 : retro.isOn ? retro.bloom.opacity : configuration.glows ? 0.18 : 0
    }

    /// The retro panel's light at `opacity`.
    private func tint(_ opacity: Double) -> CGColor {
        GraphColors.nsColor(light).withAlphaComponent(opacity).cgColor
    }

    /// A graph's first line's colour as a dark panel shows it, for a Color
    /// display's panel to take; grey if it has none.
    private func light(of configuration: Configuration) -> ColorContrast.RGB {
        let lead = configuration.lines.first?.color
        if let lead, lead === self.lead { return self.light }
        self.lead = lead
        var light = RetroDisplay.Tint.color.tone
        guard let lead, let dark = NSAppearance(named: .darkAqua) else { return light }
        dark.performAsCurrentDrawingAppearance {
            if let srgb = lead.usingColorSpace(.sRGB) {
                light = ColorContrast.RGB(red: srgb.redComponent, green: srgb.greenComponent, blue: srgb.blueComponent)
            }
        }
        return light
    }

    /// An instrument panel keeps a display's rounded corners even where the
    /// graph has none. A graph on glass is one with the card under it, so a
    /// round corner there would only bite into its trace; a small one of its own, as a rail row's, keeps its edge.
    private func roundCorners(_ asked: CGFloat) {
        let radius = retro.isGlass ? (asked > 6 ? 0 : asked) : retro.isOn ? max(asked, 4) : asked
        layer?.cornerRadius = radius
        layer?.masksToBounds = radius > 0
    }

    /// Glass's wash starts where the trace peaks, so a low load is as rich as a high one.
    private func startWash(_ fill: CAGradientLayer, at trace: CurveTrace?, height: CGFloat) {
        let peak = trace.map { GraphMath.finitePeak($0.ys) / Double(max(height, 1)) } ?? 1
        fill.startPoint = CGPoint(x: 0.5, y: min(max(peak, 0.2), 1))
    }

    private func syncSeriesLayers(count: Int) {
        while series.count < count {
            let layers = SeriesLayers()
            scroller.addSublayer(layers.fill)
            scroller.addSublayer(layers.glow)
            scroller.addSublayer(layers.line)
            layer?.addSublayer(layers.head)
            series.append(layers)
        }
        while series.count > count {
            series.removeLast().removeFromSuperlayers()
        }
    }

    /// Screen y for each value, plus the curve's tangents.
    private func makeTrace(_ values: [Double], ceiling: Double, height: CGFloat) -> CurveTrace {
        let padding = Double(verticalPadding)
        let usable = Double(max(height - 2 * verticalPadding, 1))
        let top = max(ceiling, .leastNonzeroMagnitude)
        // A while loop over pointers, as this runs for every point of every
        // graph each sample: closures, generic min/max, a range's iterator and
        // an array's subscript each cost a call per point in a debug build.
        // Unreadable values sit on the baseline.
        let count = values.count
        var ys = [Double](repeating: padding, count: count)
        values.withUnsafeBufferPointer { valueBuffer in
            ys.withUnsafeMutableBufferPointer { yBuffer in
                guard let value = valueBuffer.baseAddress, let y = yBuffer.baseAddress else { return }
                var index = 0
                while index < count {
                    if value[index].isFinite {
                        let fraction = value[index] / top
                        y[index] = padding + usable * (fraction < 0 ? 0 : fraction > 1 ? 1 : fraction)
                    }
                    index += 1
                }
            }
        }
        return CurveTrace(ys: ys)
    }

    /// The line takes the colour's trace shade for this appearance (deeper in
    /// light mode), a solid one wider than the graph's `lineWidth`
    /// (`GraphEmphasis`); its glow and the area under it keep the bright fill
    /// shade, the area fainter than the line.
    private func style(_ layers: SeriesLayers, index: Int, configuration: Configuration, emphasis: GraphEmphasis,
                       paths: (line: CGPath, area: CGPath)) {
        let line = configuration.lines[index]
        let (bright, wash) = configuration.wash(of: index, retro: retro, emphasis: emphasis, dark: isDark)
        layers.line.path = paths.line
        layers.line.strokeColor = line.color.traceShade.cgColor
        layers.line.lineWidth = line.dashed ? configuration.lineWidth : configuration.lineWidth * GraphEmphasis.traceWidth
        layers.line.lineDashPattern = line.dashed ? [4, 3] : nil
        // A wide translucent stroke gives the bloom without an offscreen
        // shadow pass. It shares the line's path, rebuilt once per sample.
        let bloom = bloom(configuration)
        // On glass a dashed line has none: it would fill the gaps between the dashes.
        layers.glow.isHidden = bloom == 0 || retro.isGlass && line.dashed
        layers.glow.path = paths.line
        layers.glow.strokeColor = bright.withAlphaComponent(bloom).cgColor
        // Narrower on a retro panel, where the dark round it shows the whole width.
        layers.glow.lineWidth = layers.line.lineWidth + (retro.isOn ? retro.bloom.spread : 8)
        layers.glow.lineDashPattern = layers.line.lineDashPattern

        let filled = configuration.stacked || line.fill
        layers.fill.isHidden = !filled
        layers.fill.frame = scroller.bounds
        layers.fillMask.frame = layers.fill.bounds
        layers.fillMask.path = paths.area
        layers.fill.colors = [bright.withAlphaComponent(wash.top).cgColor, bright.withAlphaComponent(wash.foot).cgColor]
        layers.fill.startPoint = CGPoint(x: 0.5, y: 1)
        layers.fill.endPoint = CGPoint(x: 0.5, y: 0)
    }

    /// Puts the marker on the curve at the plot's right edge. While the graph
    /// scrolls, the marker glides along the newest segment in step with it.
    private func placeHead(_ layers: SeriesLayers, line: Line, trace: CurveTrace, edge: CGFloat, animated: Bool) {
        let isTop = configuration?.stacked != true || layers === series.last
        let visible = configuration?.glows == true && !line.dashed && isTop && !trace.ys.isEmpty
        layers.head.isHidden = !visible
        guard visible, let last = trace.ys.last else {
            motion.placeHead(layers.head, target: layers.head.position, segment: nil, animated: false)
            return
        }
        let bright = line.color.fillShade
        // On glass a plain dot, as the Overview's curves end in.
        layers.halo.isHidden = retro.isGlass
        layers.dot.shadowOpacity = retro.isGlass ? 0 : 0.45
        layers.halo.backgroundColor = bright.withAlphaComponent(0.16).cgColor
        layers.dot.backgroundColor = line.color.traceShade.cgColor
        layers.dot.shadowColor = bright.cgColor
        motion.placeHead(layers.head, target: CGPoint(x: edge, y: CGFloat(last)), segment: trace.newestSegment, animated: animated)
    }
}

extension StreamGraphView.Configuration {
    /// What the area under a line is filled with, and how strongly at its
    /// top and foot. On glass it's the line's own colour, as rich as the
    /// Overview's, a second area over the first fainter so both show, and a
    /// stack's bands fuller. Elsewhere the bright fill shade, fainter than the line.
    func wash(of index: Int, retro: RetroDisplay, emphasis: GraphEmphasis, dark: Bool) -> (color: NSColor, wash: InstrumentInk.Wash) {
        let line = lines[index]
        guard retro.isGlass else {
            let fade = stacked ? emphasis.bands : emphasis.fill
            return (line.color.fillShade, InstrumentInk.Wash(top: (stacked ? 0.70 : glows ? 0.45 : 0.35) * fade, foot: stacked ? 0.30 * fade : 0))
        }
        let ink = retro.graphInk(dark: dark)
        if stacked { return (line.color, ink.bandWash) }
        return (line.color, lines[..<index].contains(where: \.fill) ? ink.overlapWash : ink.traceWash)
    }
}

// MARK: - Grid and coverage

extension StreamGraphView {
    /// Runs inside `render`'s appearance block, so the colours resolve for this view.
    private func drawGrid(in plotRect: CGRect, linearWidth: CGFloat, step: CGFloat, configuration: Configuration,
                          emphasis: GraphEmphasis) {
        grid.isHidden = !configuration.showsGrid
        majorGrid.isHidden = !configuration.showsGrid || configuration.fineRows == nil || retro.isGlass
        columns.isHidden = !configuration.showsGrid || retro.isGlass
        // Light mode needs a firmer grid to hold up on a pale plot. Both stay
        // faint enough that a trace near the floor isn't lost among them,
        // fainter still by the palette's emphasis.
        // A retro panel's grid and labels are its own (`RetroDisplay.Ruling`).
        let isDark = isDark
        let ruling = retro.ruling(lit: light, dark: isDark)
        let ink = GraphColors.nsColor(ruling.ink)
        let lineColor = retro.isOn ? ink.withAlphaComponent(ruling.grid).cgColor
            : NSColor.labelColor.withAlphaComponent((isDark ? 0.065 : 0.11) * CGFloat(emphasis.grid)).cgColor
        let labelColor = retro.isOn ? ruling.label.cgColor : NSColor.secondaryText.cgColor
        let padding = verticalPadding
        let usable = plotRect.height - 2 * padding
        if configuration.showsGrid, retro.isGlass {
            grid.frame = plot.bounds
            grid.lineWidth = 1
            grid.path = hairlines(size: plotRect.size, labelled: configuration.axis != nil)
            grid.strokeColor = lineColor
        } else if configuration.showsGrid, let fineRows = configuration.fineRows {
            let colors = retro.isOn
                ? (minor: ink.withAlphaComponent(ruling.minorGrid).cgColor, major: ink.withAlphaComponent(ruling.majorGrid).cgColor)
                : FineGridLines.colors(dark: isDark, emphasis: emphasis)
            drawFineGrid(rows: fineRows, in: plotRect, linearWidth: linearWidth, step: step, colors: colors)
        } else if configuration.showsGrid {
            let rows = CGMutablePath()
            for fraction in [0.25, 0.5, 0.75] as [CGFloat] {
                let y = padding + usable * fraction
                rows.move(to: CGPoint(x: 0, y: y))
                rows.addLine(to: CGPoint(x: plotRect.width, y: y))
            }
            grid.frame = plot.bounds
            grid.lineWidth = 0.5
            grid.path = rows
            grid.strokeColor = lineColor
            columns.frame = scroller.bounds
            columns.path = verticals(every: max(configuration.capacity / 10, 1), width: linearWidth, height: plotRect.height, step: step)
            columns.strokeColor = lineColor
        }
        if configuration.squeeze != nil {
            // Firmer than the grid's quarters, so the zones read apart.
            let rule = retro.isOn ? ink.withAlphaComponent(ruling.majorGrid).cgColor
                : FineGridLines.colors(dark: isDark, emphasis: emphasis).major
            olderTime.drawRules(size: plotRect.size, color: rule)
        }

        let axis = configuration.axis
        topLabel.isHidden = axis == nil
        midLabel.isHidden = axis == nil
        guard let axis else { return }
        for (label, value, y) in [(topLabel, ceiling, plotRect.height - padding), (midLabel, ceiling / 2, padding + usable / 2)] {
            let color = NSColor(cgColor: labelColor) ?? .secondaryText
            let text = NSMutableAttributedString(string: axis(value), attributes: [.font: Self.captionFont, .foregroundColor: color])
            if label === topLabel, let note = configuration.axisNote {
                // The note in the accent colour, so a scale that isn't fixed
                // isn't read as one that is.
                let accent = retro.isGlass && retro.tint.isMulticolor ? retro.graphInk(dark: isDark).ink.nsColor
                    : retro.isOn ? GraphColors.nsColor(light)
                    : NSColor(cgColor: NSColor.controlAccentColor.cgColor) ?? .controlAccentColor
                text.append(NSAttributedString(string: "  ·  \(note)", attributes: [.font: Self.noteFont, .foregroundColor: accent]))
            }
            if (label.string as? NSAttributedString)?.string != text.string, hasDrawn {
                let fade = CATransition()
                fade.type = .fade
                fade.duration = 0.3
                label.add(fade, forKey: "fade")
            }
            label.string = text
            let width = min(ceil(text.size().width), max(plotRect.width - 10, 0))
            if retro.isGlass {
                // A chip of the glass keeps the label clear of a tall trace, with nothing blurred round it.
                label.alignmentMode = .center
                label.shadowOpacity = 0
                label.cornerRadius = 3
                label.backgroundColor = retro.panel(lit: light, dark: isDark).nsColor.withAlphaComponent(Self.chipOpacity).cgColor
                label.frame = CGRect(x: 2, y: y - Self.labelHeight - 1, width: width + 8, height: Self.labelHeight)
            } else {
                label.alignmentMode = .left
                label.shadowOpacity = 0.5
                label.backgroundColor = nil
                label.shadowColor = retro.isOn ? GraphColors.nsColor(retro.panel(lit: light)).cgColor : NSColor.windowBackgroundColor.cgColor
                label.frame = CGRect(x: 5, y: y - Self.labelHeight, width: max(plotRect.width - 10, 0), height: Self.labelHeight)
                label.shadowPath = CGPath(rect: CGRect(x: 0, y: 0, width: width, height: Self.labelHeight), transform: nil)
            }
        }
    }

    /// Glass's still rules, at the axis's figures and the quarters between
    /// them, fewer the shorter the graph. The lowest is the plot's own foot, where the areas stand.
    private func hairlines(size: CGSize, labelled: Bool) -> CGPath {
        let fractions: [CGFloat] = size.height >= 120 ? [0, 0.25, 0.5, 0.75, 1] : labelled ? [0, 0.5, 1] : size.height >= 40 ? [0, 0.5] : []
        let path = CGMutablePath()
        for fraction in fractions {
            let y = fraction == 0 ? 0.5 : (verticalPadding + (size.height - 2 * verticalPadding) * fraction).rounded(.down) + 0.5
            path.move(to: CGPoint(x: 0, y: y))
            path.addLine(to: CGPoint(x: size.width, y: y))
        }
        return path
    }

    /// A main graph's fine grid (`FineGridLines`): still rows, firmer at the
    /// quarters, and columns about as far apart that scroll with the data.
    private func drawFineGrid(rows: Int, in plotRect: CGRect, linearWidth: CGFloat, step: CGFloat,
                              colors: (minor: CGColor, major: CGColor)) {
        let lines = FineGridLines.rows(size: plotRect.size, inset: verticalPadding, rows: rows)
        grid.frame = plot.bounds
        grid.lineWidth = 0.5
        grid.path = lines.minor
        grid.strokeColor = colors.minor
        majorGrid.frame = plot.bounds
        majorGrid.path = lines.major
        majorGrid.strokeColor = colors.major
        let rowStep = FineGridSpacing.row(height: Double(plotRect.height), inset: Double(verticalPadding), rows: rows)
        let spacing = FineGridSpacing.columnSamples(rowStep: rowStep, sampleStep: Double(step))
        columns.frame = scroller.bounds
        columns.path = verticals(every: spacing, width: linearWidth, height: plotRect.height, step: step)
        columns.strokeColor = colors.minor
    }

    /// Vertical lines every `spacing` samples, counted from the newest,
    /// across a window `width` wide. They belong to sample times, so they
    /// scroll with the data.
    private func verticals(every spacing: Int, width: CGFloat, height: CGFloat, step: CGFloat) -> CGPath {
        let newestX = width + step
        let path = CGMutablePath()
        var age = sampleIndex % spacing
        while newestX - CGFloat(age) * step >= -step {
            let x = newestX - CGFloat(age) * step
            path.move(to: CGPoint(x: x, y: 0))
            path.addLine(to: CGPoint(x: x, y: height))
            age += spacing
        }
        return path
    }

    /// Shades the stretch before the first of `samples`, marks where
    /// recording started and captions how much is collected. A sample only
    /// moves and resizes layers here: the paths are rebuilt when the size
    /// changes, and the caption's text when its rounded figure does. Runs
    /// inside `render`'s appearance block, like `drawGrid`.
    private func drawCoverage(samples: Int, in plotRect: CGRect, linearWidth: CGFloat, step: CGFloat,
                              configuration: Configuration) {
        // The oldest sample's x in the scroller, as in `render`. Left of it
        // nothing was recorded; with a full window it's at or past the edge.
        let start = linearWidth + step - CGFloat(samples - 1) * step
        let filling = start > 0
        // On glass an empty stretch is empty glass; the caption says how much is collected.
        unrecorded.isHidden = !filling || retro.isGlass
        boundary.isHidden = !filling || samples == 0 || retro.isGlass
        var coverage = GraphCoverage(samples: samples, capacity: configuration.capacity, interval: interval)
        var room = start - step
        if configuration.squeeze != nil {
            // Squeezed, the caption covers the whole graph, from as far back as its older time reaches.
            let recorded = olderTime.recorded
            coverage = GraphCoverage(samples: max(samples, recorded?.age ?? 0),
                                     capacity: Int(Double(configuration.capacity) * TimeWarp.standard.span), interval: interval)
            room = recorded?.x ?? plotRect.width - linearWidth + max(start - step, 0)
        }
        defer { placeCaption(coverage, room: room, in: plotRect, configuration: configuration) }
        guard filling, !retro.isGlass else { return }

        let size = scroller.bounds.size
        if size != hatchSize {
            hatchSize = size
            let spacing = UnrecordedLook.hatchSpacing
            let diagonals = CGMutablePath()
            var x = -size.height
            while x < size.width + spacing {
                diagonals.move(to: CGPoint(x: x, y: 0))
                diagonals.addLine(to: CGPoint(x: x + size.height, y: size.height))
                x += spacing
            }
            hatch.path = diagonals
            hatch.bounds = CGRect(x: 0, y: 0, width: size.width + spacing, height: size.height)
            let line = CGMutablePath()
            line.move(to: CGPoint(x: 0.5, y: 0))
            line.addLine(to: CGPoint(x: 0.5, y: size.height))
            boundary.path = line
            boundary.bounds = CGRect(x: 0, y: 0, width: 1, height: size.height)
        }
        let isDark = isDark
        unrecorded.backgroundColor = NSColor.windowBackgroundColor.withAlphaComponent(UnrecordedLook.washOpacity(dark: isDark)).cgColor
        hatch.strokeColor = NSColor.labelColor.withAlphaComponent(UnrecordedLook.hatchOpacity(dark: isDark)).cgColor
        boundary.strokeColor = NSColor.labelColor.withAlphaComponent(UnrecordedLook.edgeOpacity(dark: isDark)).cgColor

        unrecorded.frame = CGRect(x: 0, y: 0, width: min(start, size.width), height: size.height)
        boundary.position = CGPoint(x: start - 0.5, y: 0)
        // The scroller jumps back a step at each sample and the data is
        // redrawn a step further left, so shift the hatch with it: the
        // diagonals then slide on with the data instead of snapping back.
        let phase = (CGFloat(sampleIndex) * step).truncatingRemainder(dividingBy: UnrecordedLook.hatchSpacing)
        hatch.position = CGPoint(x: -phase, y: 0)
    }

    /// Shows the coverage caption, "40 s collected · 5 min window", at the
    /// foot of a graph with an axis: the stretch's only label, so it says
    /// what the shading is without a second line in the middle of the plot.
    /// In full or short form, whichever fits the `room` left of the first
    /// sample, and only below the axis's middle label.
    private func placeCaption(_ coverage: GraphCoverage, room: CGFloat, in plotRect: CGRect, configuration: Configuration) {
        let bottom = verticalPadding + 1
        let height = Self.labelHeight
        // The middle axis label's lower edge (see `drawGrid`).
        let clearance = plotRect.height / 2 - Self.labelHeight
        if coverage.caption != accessibilityCaption {
            accessibilityCaption = coverage.caption
            setAccessibilityHelp(coverage.spokenCaption)
        }
        guard configuration.axis != nil, bottom + height + 1 <= clearance,
              let full = coverage.caption, let short = coverage.shortCaption else {
            captionBadge.isHidden = true
            return
        }
        // In line with the axis labels' figures.
        let inset: CGFloat = retro.isGlass ? 2 : 5
        let text = [full, short].first { inset + captionWidth($0) + 8 + 6 <= room }
        captionBadge.isHidden = text == nil
        guard let text else { return }

        let isDark = isDark
        let key = text + (isDark ? " dark" : " light") + (retro.isOn ? " \(retro) \(light)" : "")
        let width = captionWidth(text)
        if key != shownCaption {
            shownCaption = key
            // Resolved now, for this appearance: the layer draws it later. The
            // app's secondary tone, as the system's falls under 4.5:1 here,
            // or on a retro panel the panel's labels'.
            let secondary = NSColor(cgColor: NSColor.secondaryText.cgColor) ?? .secondaryText
            let color = retro.isOn ? retro.ruling(lit: light, dark: isDark).label.nsColor : secondary
            captionLabel.string = NSAttributedString(string: text, attributes: [.font: Self.captionFont, .foregroundColor: color])
            captionBadge.backgroundColor = retro.isOn
                ? retro.panel(lit: light, dark: isDark).nsColor.withAlphaComponent(retro.isGlass ? Self.chipOpacity : 0.85).cgColor
                : NSColor.windowBackgroundColor.withAlphaComponent(isDark ? 0.7 : 0.8).cgColor
        }
        captionBadge.frame = CGRect(x: inset, y: bottom, width: width + 8, height: height)
        captionLabel.frame = CGRect(x: 4, y: 0, width: width + 1, height: height)
    }

    private func captionWidth(_ text: String) -> CGFloat {
        if let width = captionWidths[text] { return width }
        if captionWidths.count > 64 { captionWidths.removeAll() }
        let width = ceil(NSAttributedString(string: text, attributes: [.font: Self.captionFont]).size().width)
        captionWidths[text] = width
        return width
    }
}
