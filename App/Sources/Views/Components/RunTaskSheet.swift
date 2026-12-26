import AppKit
import SwiftUI
import UniformTypeIdentifiers

/// Sheet for File → Run New Task… (⌘N): launches an app bundle, executable
/// path, or shell command cleanly and keeps recent launches for the session.
struct RunTaskSheet: View {
    @Environment(\.dismiss) private var dismiss
    @State private var command = ""
    @State private var runInShell = false
    @State private var errorMessage: String?
    @State private var isLaunching = false
    @State private var recent = RunTaskHistory.shared.items
    @FocusState private var isCommandFocused: Bool

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            header

            VStack(alignment: .leading, spacing: 6) {
                HStack(spacing: 8) {
                    TextField("Terminal, /Applications/Safari.app, or /usr/bin/open .", text: $command)
                        .textFieldStyle(.roundedBorder)
                        .focused($isCommandFocused)
                        .onSubmit { launch() }
                        .accessibilityLabel("Application name, executable path, or command")
                        .accessibilityHint("Press Return to run this task")

                    Button("Browse…") { browse() }
                        .help("Choose an application bundle or executable from Finder")
                        .accessibilityLabel("Browse for an application or executable")
                }

                Text("Enter an app name, .app bundle, full path, or command. Press ↩ to run or ⎋ to cancel.")
                    .font(.metadata)
                    .foregroundStyle(.secondaryText)
                    .fixedSize(horizontal: false, vertical: true)
            }

            Toggle("Run command in shell (/bin/zsh -lc)", isOn: $runInShell)
                .toggleStyle(.checkbox)
                .help("Runs through your login zsh environment so PATH, aliases, and shell syntax work.")
                .accessibilityLabel("Run command in zsh login shell")

            if !recent.isEmpty {
                recentCommandsSection
            }

            if let errorMessage {
                errorCallout(errorMessage)
            }

            Divider()

            HStack(spacing: 8) {
                Spacer()
                Button("Cancel") { dismiss() }
                    .keyboardShortcut(.cancelAction)
                    .accessibilityLabel("Cancel running a new task")
                Button("Run") { launch() }
                    .keyboardShortcut(.defaultAction)
                    .buttonStyle(.borderedProminent)
                    .disabled(isLaunching || command.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                    .accessibilityLabel("Run task")
            }
        }
        .padding(20)
        .frame(width: 480)
        .tint(GraphColors.shared.retroAccent)
        .onAppear { isCommandFocused = true }
        .onChange(of: command) {
            if errorMessage != nil { errorMessage = nil }
        }
    }

    private var header: some View {
        let accent = GraphColors.shared.retroAccent ?? Color.accentColor
        let badgeShape = RoundedRectangle(cornerRadius: 10, style: .continuous)

        return HStack(alignment: .center, spacing: 12) {
            Image(systemName: "terminal.fill")
                .font(.system(size: 17, weight: .semibold))
                .foregroundStyle(accent)
                .frame(width: 38, height: 38)
                .background(accent.opacity(0.14), in: badgeShape)
                .overlay(badgeShape.strokeBorder(accent.opacity(0.28), lineWidth: 1))
                .accessibilityHidden(true)

            VStack(alignment: .leading, spacing: 2) {
                Text("Run New Task")
                    .font(.title3.weight(.semibold))
                Text("Start an application, executable path, or shell command.")
                    .font(.explanation)
                    .foregroundStyle(.secondaryText)
            }
        }
    }

    private var recentCommandsSection: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack {
                Text("Recent")
                    .font(.metadata.weight(.medium))
                    .foregroundStyle(.secondaryText)
                Spacer()
                Button("Clear") {
                    RunTaskHistory.shared.clear()
                    recent = []
                }
                .buttonStyle(.plain)
                .font(.metadata)
                .foregroundStyle(.secondaryText)
                .help("Clear recent commands from this session")
                .accessibilityLabel("Clear recent commands")
            }

            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 6) {
                    ForEach(recent, id: \.self) { item in
                        Button {
                            command = item
                            errorMessage = nil
                            isCommandFocused = true
                        } label: {
                            HStack(spacing: 4) {
                                Image(systemName: "clock.arrow.circlepath")
                                    .font(.caption2)
                                    .foregroundStyle(.secondaryText)
                                    .accessibilityHidden(true)
                                Text(item)
                                    .font(.system(.caption, design: .monospaced))
                                    .lineLimit(1)
                            }
                        }
                        .buttonStyle(.bordered)
                        .buttonBorderShape(.capsule)
                        .controlSize(.small)
                        .help("Fill command: \(item)")
                        .accessibilityLabel("Use recent command \(item)")
                    }
                }
                .padding(.vertical, 1)
            }
        }
    }

    private func errorCallout(_ message: String) -> some View {
        let shape = RoundedRectangle(cornerRadius: 8, style: .continuous)
        return HStack(alignment: .top, spacing: 8) {
            Image(systemName: "exclamationmark.triangle.fill")
                .foregroundStyle(Color.red)
                .padding(.top, 1)
                .accessibilityHidden(true)
            Text(message)
                .font(.explanation)
                .foregroundStyle(.primary)
                .fixedSize(horizontal: false, vertical: true)
                .textSelection(.enabled)
            Spacer(minLength: 0)
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 9)
        .background(Color.red.opacity(0.10), in: shape)
        .overlay(shape.strokeBorder(Color.red.opacity(0.28), lineWidth: 1))
        .accessibilityElement(children: .combine)
        .accessibilityLabel("Launch error: \(message)")
    }

    private func browse() {
        let panel = NSOpenPanel()
        panel.canChooseFiles = true
        panel.canChooseDirectories = false
        panel.allowsMultipleSelection = false
        panel.directoryURL = URL(fileURLWithPath: "/Applications")
        panel.allowedContentTypes = [.application, .unixExecutable, .executable]
        if panel.runModal() == .OK, let url = panel.url {
            command = url.path
            errorMessage = nil
        }
    }

    private struct LaunchError: Error, Sendable {
        let message: String
    }

    private func launch() {
        let trimmed = command.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty, !isLaunching else { return }
        errorMessage = nil

        if runInShell {
            launchProcess(executable: "/bin/zsh", arguments: ["-lc", trimmed], record: trimmed)
            return
        }

        let expanded = (trimmed as NSString).expandingTildeInPath
        if expanded.hasSuffix(".app"), FileManager.default.fileExists(atPath: expanded) {
            openApplication(at: URL(fileURLWithPath: expanded), record: trimmed)
            return
        }

        var isDir: ObjCBool = false
        if expanded.hasPrefix("/"), FileManager.default.fileExists(atPath: expanded, isDirectory: &isDir) {
            if isDir.boolValue {
                errorMessage = "“\(trimmed)” is a folder, not an executable."
                return
            }
            if FileManager.default.isExecutableFile(atPath: expanded) {
                launchProcess(executable: expanded, arguments: [], record: trimmed)
                return
            }
        }

        if !trimmed.contains("/"), let appURL = installedAppURL(named: trimmed) {
            openApplication(at: appURL, record: trimmed)
            return
        }

        if !trimmed.contains(" "), !trimmed.contains("/") {
            openAppByName(trimmed)
            return
        }

        let parts = trimmed.split(separator: " ").map(String.init)
        guard let first = parts.first else { return }
        var firstIsDir: ObjCBool = false
        if first.hasPrefix("/"), FileManager.default.fileExists(atPath: first, isDirectory: &firstIsDir), firstIsDir.boolValue {
            errorMessage = "“\(first)” is a folder, not an executable."
            return
        }
        let execPath = first.hasPrefix("/") ? first : "/usr/bin/env"
        let args = first.hasPrefix("/") ? Array(parts.dropFirst()) : parts
        launchProcess(executable: execPath, arguments: args, record: trimmed)
    }

    private func installedAppURL(named name: String) -> URL? {
        let bundleName = name.hasSuffix(".app") ? name : "\(name).app"
        let homeApps = (NSHomeDirectory() as NSString).appendingPathComponent("Applications")
        let roots = [
            "/Applications",
            "/Applications/Utilities",
            "/System/Applications",
            "/System/Applications/Utilities",
            homeApps,
        ]
        for root in roots {
            let candidate = (root as NSString).appendingPathComponent(bundleName)
            if FileManager.default.fileExists(atPath: candidate) {
                return URL(fileURLWithPath: candidate)
            }
        }
        return nil
    }

    private func openApplication(at url: URL, record: String) {
        isLaunching = true
        NSWorkspace.shared.openApplication(at: url, configuration: NSWorkspace.OpenConfiguration()) { _, error in
            let failureMessage = error?.localizedDescription
            Task { @MainActor in
                isLaunching = false
                if let failureMessage {
                    errorMessage = failureMessage
                } else {
                    finish(recording: record)
                }
            }
        }
    }

    private func openAppByName(_ name: String) {
        isLaunching = true
        Task {
            let result = await Task.detached(priority: .userInitiated) { () -> Result<Void, LaunchError> in
                let process = Process()
                process.executableURL = URL(fileURLWithPath: "/usr/bin/open")
                process.arguments = ["-a", name]
                let stderrPipe = Pipe()
                process.standardOutput = FileHandle.nullDevice
                process.standardError = stderrPipe
                process.standardInput = FileHandle.nullDevice
                do {
                    try process.run()
                } catch {
                    return .failure(LaunchError(message: error.localizedDescription))
                }
                let stderrData = stderrPipe.fileHandleForReading.readDataToEndOfFile()
                process.waitUntilExit()
                guard process.terminationStatus == 0 else {
                    let raw = String(decoding: stderrData, as: UTF8.self)
                        .trimmingCharacters(in: .whitespacesAndNewlines)
                    let message = raw.isEmpty ? "Could not open application “\(name)”." : raw
                    return .failure(LaunchError(message: message))
                }
                return .success(())
            }.value

            isLaunching = false
            switch result {
            case .success:
                finish(recording: name)
            case let .failure(error):
                errorMessage = error.message
            }
        }
    }

    private func launchProcess(executable: String, arguments: [String], record: String) {
        let process = Process()
        process.executableURL = URL(fileURLWithPath: executable)
        process.arguments = arguments
        process.standardOutput = FileHandle.nullDevice
        process.standardError = FileHandle.nullDevice
        process.standardInput = FileHandle.nullDevice
        do {
            try process.run()
            finish(recording: record)
        } catch {
            errorMessage = error.localizedDescription
        }
    }

    private func finish(recording entry: String) {
        RunTaskHistory.shared.remember(entry)
        recent = RunTaskHistory.shared.items
        dismiss()
    }
}

@MainActor
final class RunTaskHistory {
    static let shared = RunTaskHistory()
    private(set) var items: [String] = []

    func remember(_ command: String) {
        items.removeAll { $0 == command }
        items.insert(command, at: 0)
        if items.count > 8 { items = Array(items.prefix(8)) }
    }

    func clear() {
        items.removeAll()
    }
}
