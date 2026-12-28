import AppKit
import OTMKit
import SwiftUI

/// A Performance detail's level: a slot of glass let into the plate, filled
/// from the left in the device's colour as far as the current reading. nil,
/// for a reading this Mac doesn't give, leaves the slot empty.
///
/// Core Animation: a reading only resizes the fill, which eases in the
/// render server.
struct LevelBar: NSViewRepresentable {
    var fraction: Double?
    var color: Color
    /// What the bar measures, for VoiceOver ("CPU busy").
    var label: String

    func makeNSView(context: Context) -> LevelBarView {
        LevelBarView()
    }

    func updateNSView(_ view: LevelBarView, context: Context) {
        view.update(fraction: fraction, color: NSColor(color), label: label)
    }
}

final class LevelBarView: NSView {
    private static let radius: CGFloat = 4
    /// The glass left showing round the fill.
    private static let inset: CGFloat = 2

    /// The light under the slot's foot, a point below it.
    private let foot = CALayer()
    private let slot = CALayer()
    private let lit = CAGradientLayer()
    private var fraction: Double?
    private var color: NSColor?
    private var shownWidth: CGFloat = -1

    override init(frame: NSRect) {
        super.init(frame: frame)
        wantsLayer = true
        for part in [foot, slot] { part.cornerRadius = Self.radius }
        slot.borderWidth = 1
        lit.anchorPoint = .zero
        lit.cornerRadius = Self.radius - Self.inset + 0.5
        lit.startPoint = CGPoint(x: 0, y: 0.5)
        lit.endPoint = CGPoint(x: 1, y: 0.5)
        for part in [foot, slot, lit] { layer?.addSublayer(part) }
        setAccessibilityElement(true)
        setAccessibilityRole(.levelIndicator)
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) {
        fatalError("init(coder:) is not supported")
    }

    override func hitTest(_ point: NSPoint) -> NSView? { nil }

    func update(fraction: Double?, color: NSColor, label: String) {
        let restyles = color != self.color
        self.fraction = fraction
        self.color = color
        if accessibilityLabel() != label { setAccessibilityLabel(label) }
        if restyles { applyColors() }
        applyLevel(animated: true)
    }

    override func layout() {
        super.layout()
        guard slot.bounds.size != CGSize(width: bounds.width, height: max(bounds.height - 1, 0)) else { return }
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        // The slot, and the lit point under it, inside the view's own height.
        slot.frame = CGRect(x: 0, y: 1, width: bounds.width, height: max(bounds.height - 1, 0))
        foot.frame = slot.frame.offsetBy(dx: 0, dy: -1)
        CATransaction.commit()
        shownWidth = -1
        applyLevel(animated: false)
    }

    override func viewDidChangeEffectiveAppearance() {
        super.viewDidChangeEffectiveAppearance()
        applyColors()
    }

    private func applyColors() {
        guard let color else { return }
        let dark = effectiveAppearance.bestMatch(from: [.aqua, .darkAqua]) == .darkAqua
        let ink = dark ? InstrumentInk.night : .day
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        effectiveAppearance.performAsCurrentDrawingAppearance {
            foot.backgroundColor = ink.edgeLight.cgColor
            slot.backgroundColor = ink.glass.cgColor
            slot.borderColor = ink.edge.cgColor
            lit.colors = [color.withAlphaComponent(0.72).cgColor, color.cgColor]
        }
        CATransaction.commit()
    }

    /// Fills the slot as far as the reading, easing between readings. The least load shows.
    private func applyLevel(animated: Bool) {
        let room = max(slot.bounds.width - 2 * Self.inset, 0), height = max(slot.bounds.height - 2 * Self.inset, 0)
        let share = fraction.map { $0.isFinite ? min(max($0, 0), 1) : 0 } ?? 0
        let width = share > 0 ? max((room * share).rounded(), min(3, room)) : 0
        guard width != shownWidth else { return }
        shownWidth = width
        CATransaction.begin()
        if animated && !NSWorkspace.shared.accessibilityDisplayShouldReduceMotion {
            CATransaction.setAnimationDuration(0.35)
            CATransaction.setAnimationTimingFunction(CAMediaTimingFunction(name: .easeOut))
        } else {
            CATransaction.setDisableActions(true)
        }
        lit.frame = CGRect(x: Self.inset, y: slot.frame.minY + Self.inset, width: width, height: height)
        CATransaction.commit()
        setAccessibilityValue(fraction.map { Format.percent($0) } ?? "Not reported")
    }
}
