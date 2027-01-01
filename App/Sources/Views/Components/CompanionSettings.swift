import AppKit
import OTMKit
import SwiftUI

/// Settings section for pairing the OpenTaskManager Android companion app.
struct CompanionSettings: View {
    @Environment(AppModel.self) private var model
    @State private var copiedLink = false
    @State private var copiedTask: Task<Void, Never>?
    @State private var portText = ""
    @State private var confirmsRotateKey = false
    @State private var confirmsRegenerateCert = false

    var body: some View {
        let companion = model.companion
        Group {
            Section("Phone / Remote Companion") {
                Toggle("Allow Android companion access", isOn: Binding(
                    get: { companion.enabled },
                    set: { companion.enabled = $0 }
                ))
                .help("Run a local encrypted HTTPS server so OpenTaskManager for Android can monitor this Mac.")
                .accessibilityHint("Starts or stops the encrypted local companion HTTPS server")

                Text("Starts an encrypted local HTTPS server inside OpenTaskManager so the Android companion app can monitor this Mac "
                     + "over Wi-Fi or your VPN. Keeps running when the main window closes.")
                    .font(.explanation)
                    .foregroundStyle(.secondaryText)
                    .fixedSize(horizontal: false, vertical: true)

                if companion.enabled {
                    statusRow(companion)

                    if let error = companion.lastError {
                        errorCallout(error)
                    }

                    Toggle("Allow remote actions (Quit, Sample, Benchmarks)", isOn: Binding(
                        get: { companion.allowControls },
                        set: { companion.allowControls = $0 }
                    ))
                    .help("Allow paired phones to end processes, sample threads, and run benchmarks on this Mac.")

                    portControl(companion)

                    if companion.availableHosts.count > 1 {
                        Picker("Pairing address", selection: Binding(
                            get: { companion.selectedHost },
                            set: { companion.selectedHost = $0 }
                        )) {
                            ForEach(companion.availableHosts, id: \.self) { host in
                                Text(host).tag(host)
                            }
                        }
                        .help("Choose which local network or VPN address is embedded in the pairing QR code.")
                    }
                }
            }

            if companion.enabled, companion.isRunning, !companion.pairingURL.isEmpty {
                Section("Pair Android Device") {
                    pairingCard(companion)
                }
            }
        }
        .onAppear {
            portText = String(model.companion.port)
            model.companion.refreshAvailableHosts()
        }
        .onChange(of: companion.port) { _, newPort in
            portText = String(newPort)
        }
        .onDisappear {
            copiedTask?.cancel()
            copiedTask = nil
        }
        .alert("Rotate Bearer Key?", isPresented: $confirmsRotateKey) {
            Button("Cancel", role: .cancel) {}
            Button("Rotate Key", role: .destructive) {
                companion.rotateToken()
            }
        } message: {
            Text("Previously paired phones will lose access until you scan the new QR code or paste the updated pairing link.")
        }
        .alert("Regenerate TLS Certificate?", isPresented: $confirmsRegenerateCert) {
            Button("Cancel", role: .cancel) {}
            Button("Regenerate Certificate", role: .destructive) {
                companion.regenerateCertificate()
            }
        } message: {
            Text("Creates a fresh self-signed TLS certificate with a new SHA-256 fingerprint. Paired phones must re-pair to trust it.")
        }
    }

    private func portControl(_ companion: CompanionStore) -> some View {
        let parsed = Int(portText)
        let isValidPort = parsed.map { (1024...65535).contains($0) } ?? false
        return HStack(spacing: 8) {
            Text("HTTPS port")
            Spacer()
            TextField("8847", text: $portText)
                .textFieldStyle(.roundedBorder)
                .monospacedDigit()
                .frame(width: 82)
                .multilineTextAlignment(.trailing)
                .onSubmit { applyPort() }
                .accessibilityLabel("HTTPS port number")
                .help("TCP port between 1024 and 65535 used by the local companion HTTPS server.")
            Button("Apply") { applyPort() }
                .disabled(!isValidPort || parsed == companion.port)
                .help("Restart the companion server on the chosen port.")
                .accessibilityLabel("Apply port number")
        }
    }

    private func statusRow(_ companion: CompanionStore) -> some View {
        let isListening = companion.isRunning && companion.boundPort != nil
        let statusTint: Color = isListening ? Theme.data(.systemGreen) : Theme.data(.systemOrange)
        let rawTint: Color = isListening ? .green : .orange
        let statusText = if let bound = companion.boundPort, companion.isRunning {
            "Listening · Port \(bound)"
        } else if companion.lastError != nil {
            "Listener error"
        } else {
            "Starting server…"
        }

        return HStack(spacing: 8) {
            HStack(spacing: 6) {
                Circle()
                    .fill(rawTint)
                    .frame(width: 7, height: 7)
                    .accessibilityHidden(true)
                Text(statusText)
                    .font(.metadata.weight(.semibold))
                    .foregroundStyle(statusTint)
                    .monospacedDigit()
            }
            .padding(.horizontal, 9)
            .padding(.vertical, 4)
            .background(rawTint.opacity(0.14), in: Capsule())
            .overlay(Capsule().strokeBorder(rawTint.opacity(0.28), lineWidth: 0.75))
            .accessibilityElement(children: .combine)
            .accessibilityLabel("Companion server status: \(statusText)")

            Spacer(minLength: 4)

            if let lastSeen = companion.lastClientSeen {
                HStack(spacing: 5) {
                    Image(systemName: "iphone")
                        .font(.caption2.weight(.semibold))
                        .foregroundStyle(Theme.data(.systemGreen))
                        .accessibilityHidden(true)
                    Text("Phone active \(lastSeen, style: .relative) ago")
                        .font(.metadata)
                        .foregroundStyle(.secondaryText)
                        .monospacedDigit()
                }
                .padding(.horizontal, 8)
                .padding(.vertical, 4)
                .background(Color.primary.opacity(0.05), in: Capsule())
                .overlay(Capsule().strokeBorder(Color.primary.opacity(0.12), lineWidth: 0.75))
                .help("Most recent authenticated request received from a paired Android device.")
                .accessibilityElement(children: .combine)
            }
        }
    }

    private func errorCallout(_ message: String) -> some View {
        HStack(alignment: .top, spacing: 8) {
            Image(systemName: "exclamationmark.triangle.fill")
                .foregroundStyle(Color.red)
                .padding(.top, 1)
                .accessibilityHidden(true)
            Text(message)
                .font(.explanation)
                .foregroundStyle(.primary)
                .fixedSize(horizontal: false, vertical: true)
            Spacer(minLength: 0)
        }
        .padding(.horizontal, 10)
        .padding(.vertical, 8)
        .background(Color.red.opacity(0.10), in: RoundedRectangle(cornerRadius: 8, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 8, style: .continuous)
                .strokeBorder(Color.red.opacity(0.28), lineWidth: 1)
        )
        .accessibilityElement(children: .combine)
        .accessibilityLabel("Companion server error: \(message)")
    }

    private func pairingCard(_ companion: CompanionStore) -> some View {
        let endpoint = endpointAddress(companion)
        let cardShape = RoundedRectangle(cornerRadius: 12, style: .continuous)
        return VStack(alignment: .leading, spacing: 12) {
            HStack(alignment: .center, spacing: 16) {
                qrBadge(companion)
                VStack(alignment: .leading, spacing: 8) {
                    Label("Scan in OpenTaskManager for Android", systemImage: "qrcode.viewfinder")
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(GraphColors.shared.retroAccent ?? .primary)
                        .fixedSize(horizontal: false, vertical: true)
                    Text("Carries your bearer key and pinned TLS fingerprint so Android connects over encrypted HTTPS automatically.")
                        .font(.explanation)
                        .foregroundStyle(.secondaryText)
                        .fixedSize(horizontal: false, vertical: true)
                    endpointPill(endpoint)
                    pairingActions(companion)
                }
            }

            if !companion.certificateFingerprint.isEmpty {
                Divider()
                VStack(alignment: .leading, spacing: 3) {
                    HStack(spacing: 5) {
                        Image(systemName: "checkmark.shield")
                            .font(.caption)
                            .foregroundStyle(.secondaryText)
                            .accessibilityHidden(true)
                        Text("TLS Certificate SHA-256")
                            .font(.metadata.weight(.medium))
                            .foregroundStyle(.secondaryText)
                    }
                    CopyableText(value: companion.certificateFingerprint, monospaced: true)
                        .font(.system(.caption2, design: .monospaced))
                        .foregroundStyle(.secondaryText)
                        .accessibilityLabel("TLS certificate SHA-256 fingerprint: \(companion.certificateFingerprint)")
                }
            }

            Divider()

            HStack(spacing: 8) {
                Button("Rotate Key…") {
                    confirmsRotateKey = true
                }
                .buttonStyle(.bordered)
                .controlSize(.small)
                .help("Generate a new bearer token and lock out previously paired phones.")
                .accessibilityLabel("Rotate companion bearer key")

                Button("Regenerate Certificate…") {
                    confirmsRegenerateCert = true
                }
                .buttonStyle(.bordered)
                .controlSize(.small)
                .help("Create a fresh self-signed TLS certificate; paired phones will need to re-pair.")
                .accessibilityLabel("Regenerate companion TLS certificate")

                Spacer(minLength: 0)
            }
        }
        .padding(14)
        .background(Color.primary.opacity(0.035), in: cardShape)
        .overlay(cardShape.strokeBorder(Color.primary.opacity(0.12), lineWidth: 1))
        .padding(.vertical, 2)
    }

    @ViewBuilder
    private func qrBadge(_ companion: CompanionStore) -> some View {
        if let image = companion.qrImage(size: 132) {
            let shape = RoundedRectangle(cornerRadius: 10, style: .continuous)
            Image(nsImage: image)
                .interpolation(.none)
                .resizable()
                .frame(width: 132, height: 132)
                .padding(10)
                .background(Color.white, in: shape)
                .overlay(shape.strokeBorder(Color.black.opacity(0.08), lineWidth: 0.75))
                .shadow(color: Color.black.opacity(0.12), radius: 6, x: 0, y: 2)
                .help("Scan with OpenTaskManager for Android to pair over local HTTPS.")
                .accessibilityLabel("Android pairing QR code")
                .accessibilityHint("Scan this code in OpenTaskManager for Android to pair with this Mac")
        }
    }

    private func endpointPill(_ endpoint: String) -> some View {
        HStack(spacing: 5) {
            Image(systemName: "lock.fill")
                .font(.caption2)
                .foregroundStyle(Theme.data(.systemGreen))
                .accessibilityHidden(true)
            Text(endpoint)
                .font(.system(.caption, design: .monospaced))
                .lineLimit(1)
                .truncationMode(.middle)
                .textSelection(.enabled)
        }
        .padding(.horizontal, 9)
        .padding(.vertical, 5)
        .background(Color.primary.opacity(0.06), in: Capsule())
        .overlay(Capsule().strokeBorder(Color.primary.opacity(0.12), lineWidth: 0.75))
        .help("Encrypted HTTPS endpoint advertised by this Mac: \(endpoint)")
        .accessibilityElement(children: .combine)
        .accessibilityLabel("Companion endpoint \(endpoint)")
    }

    private func pairingActions(_ companion: CompanionStore) -> some View {
        HStack(spacing: 8) {
            Button {
                copyPairingLink(companion.pairingURL)
            } label: {
                Label(copiedLink ? "Copied!" : "Copy Link", systemImage: copiedLink ? "checkmark.circle.fill" : "doc.on.doc")
                    .contentTransition(.symbolEffect(.replace))
                    .foregroundStyle(copiedLink ? AnyShapeStyle(Theme.data(.systemGreen)) : AnyShapeStyle(.primary))
                    .frame(minWidth: 78)
            }
            .buttonStyle(.bordered)
            .controlSize(.small)
            .help("Copy the full HTTPS pairing link (including bearer key and TLS pin) to the clipboard.")
            .accessibilityLabel(copiedLink ? "Pairing link copied" : "Copy pairing link")

            Button {
                companion.refreshAvailableHosts()
            } label: {
                Label("Refresh IPs", systemImage: "arrow.clockwise")
            }
            .buttonStyle(.bordered)
            .controlSize(.small)
            .help("Re-scan active Wi-Fi, Ethernet, and VPN addresses for this Mac.")
            .accessibilityLabel("Refresh available IP addresses")
        }
    }

    private func endpointAddress(_ companion: CompanionStore) -> String {
        let rawHost = companion.selectedHost.isEmpty ? (companion.availableHosts.first ?? "127.0.0.1") : companion.selectedHost
        let formattedHost = rawHost.contains(":") && !rawHost.hasPrefix("[") ? "[\(rawHost)]" : rawHost
        let activePort = companion.boundPort ?? companion.port
        return "https://\(formattedHost):\(activePort)"
    }

    private func copyPairingLink(_ url: String) {
        let pasteboard = NSPasteboard.general
        pasteboard.clearContents()
        let item = NSPasteboardItem()
        item.setString(url, forType: .string)
        item.setData(Data(), forType: NSPasteboard.PasteboardType("org.nspasteboard.TransientType"))
        item.setData(Data(), forType: NSPasteboard.PasteboardType("org.nspasteboard.ConcealedType"))
        pasteboard.writeObjects([item])
        withAnimation(.snappy(duration: 0.2)) {
            copiedLink = true
        }
        copiedTask?.cancel()
        copiedTask = Task {
            try? await Task.sleep(for: .seconds(2))
            guard !Task.isCancelled else { return }
            withAnimation(.snappy(duration: 0.2)) {
                copiedLink = false
            }
        }
    }

    private func applyPort() {
        guard let parsed = Int(portText), (1024...65535).contains(parsed) else { return }
        model.companion.port = parsed
    }
}
