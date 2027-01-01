import AppKit
import OTMKit

// The process table's cells and menu items (see `ProcessOutlineView`).

/// NSMenuItem that runs a closure.
final class ActionItem: NSMenuItem {
    private let handler: () -> Void

    init(_ title: String, handler: @escaping () -> Void) {
        self.handler = handler
        super.init(title: title, action: #selector(run), keyEquivalent: "")
        target = self
    }

    @available(*, unavailable)
    required init(coder: NSCoder) {
        fatalError("init(coder:) is not supported")
    }

    @objc private func run() {
        handler()
    }
}

/// Row view for the process outline: smoked glass (or warm paper by day) with
/// hairline rules, elevated group headers, and a recessed lamp selection.
final class ProcessRowView: NSTableRowView {
    /// The lamp is a faint wash, so Increase Contrast gets the system's own selection.
    private var usesLampSelection: Bool {
        GraphColors.shared.retro.isGlass && !NSWorkspace.shared.accessibilityDisplayShouldIncreaseContrast
    }

    override var interiorBackgroundStyle: NSView.BackgroundStyle {
        isSelected && usesLampSelection ? .normal : super.interiorBackgroundStyle
    }

    override func drawBackground(in dirtyRect: NSRect) {
        guard GraphColors.shared.retro.isGlass else {
            super.drawBackground(in: dirtyRect)
            return
        }
        let ink = glassInk(for: effectiveAppearance)
        if isGroupRowStyle {
            let lift = ink.isDark ? NSColor(white: 1, alpha: 0.045) : NSColor(white: 0, alpha: 0.04)
            ink.glass.nsColor.setFill()
            dirtyRect.fill()
            lift.setFill()
            dirtyRect.fill()
            ink.rule.nsColor.withAlphaComponent(0.75).setFill()
            NSRect(x: dirtyRect.minX, y: bounds.maxY - 1, width: dirtyRect.width, height: 1).fill()
            return
        }
        ink.glass.nsColor.setFill()
        dirtyRect.fill()
        ink.rule.nsColor.withAlphaComponent(0.35).setFill()
        NSRect(x: dirtyRect.minX, y: bounds.maxY - 1, width: dirtyRect.width, height: 0.5).fill()
    }

    override func drawSelection(in dirtyRect: NSRect) {
        guard usesLampSelection else {
            super.drawSelection(in: dirtyRect)
            return
        }
        let ink = glassInk(for: effectiveAppearance)
        let alpha: CGFloat = isEmphasized ? (ink.isDark ? 0.16 : 0.14) : 0.08
        ink.lamp.nsColor.withAlphaComponent(alpha).setFill()
        bounds.fill()
        let barAlpha: CGFloat = isEmphasized ? 0.95 : 0.45
        ink.lamp.nsColor.withAlphaComponent(barAlpha).setFill()
        NSRect(x: 0, y: 2, width: 3, height: max(bounds.height - 4, 0)).fill()
    }
}

final class SectionCell: NSTableCellView {
    override init(frame: NSRect) {
        super.init(frame: frame)
        let label = NSTextField(labelWithString: "")
        label.font = .systemFont(ofSize: 11.5, weight: .semibold)
        label.textColor = .secondaryText
        label.translatesAutoresizingMaskIntoConstraints = false
        addSubview(label)
        textField = label
        NSLayoutConstraint.activate([
            label.leadingAnchor.constraint(equalTo: leadingAnchor, constant: 6),
            label.centerYAnchor.constraint(equalTo: centerYAnchor),
        ])
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) {
        fatalError("init(coder:) is not supported")
    }
}

final class NameCell: NSTableCellView {
    private let badge = NSTextField(labelWithString: "")

    override init(frame: NSRect) {
        super.init(frame: frame)
        let icon = NSImageView()
        icon.translatesAutoresizingMaskIntoConstraints = false
        icon.imageScaling = .scaleProportionallyUpOrDown
        let label = NSTextField(labelWithString: "")
        label.lineBreakMode = .byTruncatingTail
        label.translatesAutoresizingMaskIntoConstraints = false
        label.setContentCompressionResistancePriority(.defaultLow, for: .horizontal)
        badge.font = .systemFont(ofSize: NSFont.smallSystemFontSize)
        badge.textColor = .secondaryLabelColor
        badge.translatesAutoresizingMaskIntoConstraints = false
        addSubview(icon)
        addSubview(label)
        addSubview(badge)
        imageView = icon
        textField = label
        NSLayoutConstraint.activate([
            icon.leadingAnchor.constraint(equalTo: leadingAnchor, constant: 2),
            icon.centerYAnchor.constraint(equalTo: centerYAnchor),
            icon.widthAnchor.constraint(equalToConstant: 16),
            icon.heightAnchor.constraint(equalToConstant: 16),
            label.leadingAnchor.constraint(equalTo: icon.trailingAnchor, constant: 6),
            label.centerYAnchor.constraint(equalTo: centerYAnchor),
            badge.leadingAnchor.constraint(equalTo: label.trailingAnchor, constant: 4),
            badge.trailingAnchor.constraint(lessThanOrEqualTo: trailingAnchor, constant: -4),
            badge.centerYAnchor.constraint(equalTo: centerYAnchor),
        ])
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) {
        fatalError("init(coder:) is not supported")
    }

    @MainActor
    func configure(process: ProcessSample, app: NSRunningApplication?, childCount: Int, isExpanded: Bool) {
        // Skip unchanged values: the table restyles visible rows every tick and
        // re-setting an image or string forces a redraw.
        let icon = IconCache.icon(for: process, app: app)
        if imageView?.image !== icon { imageView?.image = icon }
        let name = app?.localizedName ?? process.name
        if textField?.stringValue != name { textField?.stringValue = name }
        let color: NSColor = process.state == .stopped ? .secondaryLabelColor : .labelColor
        if textField?.textColor != color { textField?.textColor = color }
        var notes: [String] = []
        if childCount > 0, !isExpanded { notes.append("(\(childCount + 1))") }
        if process.state == .stopped { notes.append("Suspended") }
        if process.state == .zombie { notes.append("Zombie") }
        if process.isTranslated { notes.append("Rosetta") }
        let badgeText = notes.joined(separator: " · ")
        if badge.stringValue != badgeText { badge.stringValue = badgeText }
        if toolTip != process.executablePath { toolTip = process.executablePath }
    }
}

/// Value cell with an optional soft resource wash and crisp bottom meter bar
/// behind busy values, so digits never sit across a sharp fill boundary.
final class ValueCell: NSTableCellView {
    private static let regularFont = NSFont.numeric(size: 12.5, weight: .regular)
    private static let busyFont = NSFont.numeric(size: 12.5, weight: .medium)

    private let wash = CALayer()
    private let bar = CALayer()
    private var fraction: Double = 0
    private var isBusyWeight = false
    private let rightAligned: Bool

    func setMeter(_ fraction: Double, color: NSColor?) {
        let shown = color == nil || fraction < 0.01 ? 0 : min(fraction, 1)
        let onGlass = GraphColors.shared.retro.isGlass
        let dark = effectiveAppearance.bestMatch(from: [.aqua, .darkAqua]) == .darkAqua
        // Uniform soft wash over the cell (scales gently with load) + crisp 2pt meter underline on glass.
        let washAlpha = onGlass ? (dark ? 0.06 + 0.16 * shown : 0.06 + 0.14 * shown) : (0.20 + 0.40 * shown)
        let washColor = color?.withAlphaComponent(washAlpha).cgColor
        let barColor = onGlass ? color?.withAlphaComponent(dark ? 0.85 : 0.78).cgColor : nil
        if wash.backgroundColor != washColor || bar.backgroundColor != barColor {
            // A standalone layer animates every change unless told not to.
            CATransaction.begin()
            CATransaction.setDisableActions(true)
            wash.backgroundColor = washColor
            bar.backgroundColor = barColor
            bar.isHidden = !onGlass || shown == 0
            CATransaction.commit()
        }
        let busy = onGlass && shown >= 0.22
        if busy != isBusyWeight {
            isBusyWeight = busy
            textField?.font = busy ? Self.busyFont : Self.regularFont
        }
        guard shown != self.fraction else { return }
        self.fraction = shown
        needsLayout = true
    }

    override func layout() {
        super.layout()
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        let onGlass = GraphColors.shared.retro.isGlass
        let track = bounds.insetBy(dx: 2, dy: 2.5)
        if onGlass {
            wash.frame = track
            wash.isHidden = fraction == 0
            let barWidth = max(track.width * fraction, fraction > 0 ? 4 : 0)
            let barX = rightAligned ? track.maxX - barWidth : track.minX
            bar.frame = CGRect(x: barX, y: track.minY, width: barWidth, height: 2)
            bar.isHidden = fraction == 0
        } else {
            wash.frame = CGRect(x: track.minX, y: track.minY, width: track.width * fraction, height: track.height)
            wash.isHidden = fraction == 0
            bar.isHidden = true
        }
        CATransaction.commit()
    }

    init(alignment: NSTextAlignment) {
        rightAligned = alignment == .right
        super.init(frame: .zero)
        wantsLayer = true
        wash.cornerRadius = 4
        wash.isHidden = true
        bar.cornerRadius = 1
        bar.isHidden = true
        layer?.addSublayer(wash)
        layer?.addSublayer(bar)
        let label = NSTextField(labelWithString: "")
        label.alignment = alignment
        label.font = Self.regularFont
        label.lineBreakMode = .byTruncatingTail
        label.translatesAutoresizingMaskIntoConstraints = false
        addSubview(label)
        textField = label
        NSLayoutConstraint.activate([
            label.leadingAnchor.constraint(equalTo: leadingAnchor, constant: 4),
            label.trailingAnchor.constraint(equalTo: trailingAnchor, constant: -7),
            label.centerYAnchor.constraint(equalTo: centerYAnchor),
        ])
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) {
        fatalError("init(coder:) is not supported")
    }
}
