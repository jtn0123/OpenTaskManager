import OTMKit
import SwiftUI

/// Centralized data-source health panel (#22): shows each telemetry and
/// persistence subsystem's icon, status capsule, explanation, and a refresh action.
struct DataSourceHealthPopover: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        let entries = model.dataSourceHealthEntries()
        let degradedCount = entries.filter { $0.status == .degraded }.count
        let pausedCount = entries.filter { $0.status == .paused }.count

        VStack(alignment: .leading, spacing: 0) {
            header(total: entries.count, degradedCount: degradedCount, pausedCount: pausedCount)
            Divider()
            VStack(alignment: .leading, spacing: 0) {
                ForEach(entries) { entry in
                    entryRow(entry)
                    if entry.id != entries.last?.id {
                        Divider().padding(.leading, 52)
                    }
                }
            }
            .padding(.vertical, 4)
        }
        .frame(width: 390)
        .tint(GraphColors.shared.retroAccent)
    }

    private func header(total: Int, degradedCount: Int, pausedCount: Int) -> some View {
        let subtitle: String = if degradedCount > 0 {
            degradedCount == 1 ? "1 source needs attention" : "\(degradedCount) sources need attention"
        } else if pausedCount > 0 {
            "\(total) sources checked · sampling paused"
        } else {
            "\(total) sources checked"
        }

        return HStack(alignment: .center, spacing: 10) {
            VStack(alignment: .leading, spacing: 2) {
                Text("Data-Source Health")
                    .font(.headline)
                    .foregroundStyle(GraphColors.shared.retroAccent ?? .primary)
                Text(subtitle)
                    .font(.explanation)
                    .foregroundStyle(degradedCount > 0 ? AnyShapeStyle(Theme.data(.systemOrange)) : AnyShapeStyle(.secondaryText))
            }
            Spacer(minLength: 8)
            Button {
                model.refreshNow()
            } label: {
                Label("Refresh", systemImage: "arrow.clockwise")
            }
            .buttonStyle(.bordered)
            .controlSize(.small)
            .help("Trigger an immediate metrics sample across all active sources (⌘R)")
            .accessibilityLabel("Refresh data sources now")
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 12)
    }

    private func entryRow(_ entry: DataSourceEntry) -> some View {
        let style = statusStyle(for: entry.status)
        let iconShape = RoundedRectangle(cornerRadius: 7, style: .continuous)

        return HStack(alignment: .top, spacing: 10) {
            Image(systemName: symbol(for: entry.id))
                .font(.system(size: 12, weight: .semibold))
                .foregroundStyle(style.foreground)
                .frame(width: 26, height: 26)
                .background(style.background, in: iconShape)
                .overlay(iconShape.strokeBorder(style.border, lineWidth: 0.75))
                .accessibilityHidden(true)

            VStack(alignment: .leading, spacing: 3) {
                HStack(alignment: .center, spacing: 8) {
                    Text(entry.name)
                        .font(.callout.weight(.semibold))
                        .lineLimit(1)
                    Spacer(minLength: 4)
                    statusCapsule(style)
                }
                Text(entry.detail)
                    .font(.explanation)
                    .foregroundStyle(.secondaryText)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 9)
        .accessibilityElement(children: .combine)
        .accessibilityLabel("\(entry.name), \(style.label). \(entry.detail)")
    }

    private func statusCapsule(_ style: StatusStyle) -> some View {
        HStack(spacing: 4) {
            Circle()
                .fill(style.dot)
                .frame(width: 6, height: 6)
                .accessibilityHidden(true)
            Text(style.label)
                .font(.caption2.weight(.semibold))
                .foregroundStyle(style.foreground)
        }
        .padding(.horizontal, 7)
        .padding(.vertical, 2.5)
        .background(style.background, in: Capsule())
        .overlay(Capsule().strokeBorder(style.border, lineWidth: 0.6))
        .fixedSize()
    }

    private func symbol(for id: String) -> String {
        switch id {
        case "sampler": "cpu"
        case "gpu": "display"
        case "energy": "bolt.fill"
        case "sensors": "thermometer.medium"
        case "recorder": "waveform.path.ecg"
        case "companion": "iphone"
        default: "circle.grid.2x2"
        }
    }

    private struct StatusStyle {
        let label: String
        let dot: Color
        let foreground: AnyShapeStyle
        let background: Color
        let border: Color
    }

    private func statusStyle(for status: DataSourceStatus) -> StatusStyle {
        switch status {
        case .healthy:
            StatusStyle(
                label: "Healthy",
                dot: .green,
                foreground: AnyShapeStyle(Theme.data(.systemGreen)),
                background: Color.green.opacity(0.13),
                border: Color.green.opacity(0.28)
            )
        case .degraded:
            StatusStyle(
                label: "Degraded",
                dot: .orange,
                foreground: AnyShapeStyle(Theme.data(.systemOrange)),
                background: Color.orange.opacity(0.14),
                border: Color.orange.opacity(0.30)
            )
        case .paused:
            StatusStyle(
                label: "Paused",
                dot: .yellow,
                foreground: AnyShapeStyle(Theme.data(.systemYellow)),
                background: Color.yellow.opacity(0.15),
                border: Color.yellow.opacity(0.32)
            )
        case .unavailable:
            StatusStyle(
                label: "Unavailable",
                dot: Color.secondary.opacity(0.75),
                foreground: AnyShapeStyle(.secondaryText),
                background: Color.primary.opacity(0.06),
                border: Color.primary.opacity(0.13)
            )
        case .disabled:
            StatusStyle(
                label: "Off",
                dot: Color.secondary.opacity(0.6),
                foreground: AnyShapeStyle(.secondaryText),
                background: Color.primary.opacity(0.05),
                border: Color.primary.opacity(0.11)
            )
        }
    }
}
