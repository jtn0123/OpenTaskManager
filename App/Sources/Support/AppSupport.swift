import AppKit
import Carbon.HIToolbox
import OTMKit
import SwiftUI

/// Caches file icons by path. `NSWorkspace.icon(forFile:)` hits the disk, and
/// the process list asks for hundreds of icons every refresh.
@MainActor
enum IconCache {
    private static var icons: [String: NSImage] = [:]
    /// For bare executables, and processes not in the latest snapshot yet.
    static let generic: NSImage = {
        let image = NSWorkspace.shared.icon(for: .unixExecutable)
        image.size = NSSize(width: 16, height: 16)
        return image
    }()

    static func icon(for process: ProcessSample, app: NSRunningApplication?) -> NSImage {
        // `NSRunningApplication.icon` makes a new image on every call, and a
        // new image redraws the row's icon from full size every refresh.
        if let app, let bundle = app.bundleURL?.path {
            if let cached = icons[bundle] { return cached }
            if let icon = app.icon {
                icon.size = NSSize(width: 16, height: 16)
                icons[bundle] = icon
                return icon
            }
        }
        if let icon = app?.icon { return icon }
        guard let path = process.bundlePath ?? process.executablePath else { return generic }
        if let cached = icons[path] { return cached }
        // Only bundles have meaningful icons; bare executables all look alike.
        let image = process.bundlePath != nil ? NSWorkspace.shared.icon(forFile: path) : generic
        image.size = NSSize(width: 16, height: 16)
        icons[path] = image
        return image
    }

    /// An app bundle's icon, or the generic executable icon without one.
    static func icon(forBundle path: String?) -> NSImage {
        guard let path else { return generic }
        if let cached = icons[path] { return cached }
        let image = NSWorkspace.shared.icon(forFile: path)
        image.size = NSSize(width: 16, height: 16)
        icons[path] = image
        return image
    }
}

/// The menu bar item: a bar graph of recent CPU load beside the current
/// figure, drawn as a template so it follows the menu bar's appearance.
@MainActor
enum MenuBarIcon {
    private static let bars = MenuBarDrawing.bars
    private static let barWidth: CGFloat = 2
    private static let gap: CGFloat = 1
    private static let font = NSFont.monospacedDigitSystemFont(ofSize: 12, weight: .medium)
    private static var lastDrawing: MenuBarDrawing?
    private static var lastImage: NSImage?
    private static var lastDisks: [DiskActivityLight]?

    static func image(_ drawing: MenuBarDrawing, disks: [DiskActivityLight]? = nil) -> NSImage {
        if lastDrawing == drawing, lastDisks == disks, let lastImage { return lastImage }
        let height: CGFloat = 16
        let heights = drawing.heights.map { CGFloat($0) }
        let label = drawing.text
        let graphWidth = CGFloat(bars) * (barWidth + gap) - gap
        let text = label as NSString
        let attributes: [NSAttributedString.Key: Any] = [.font: font, .foregroundColor: NSColor.black]
        // Reserve room for "99%" so the item doesn't jiggle as the number changes.
        let textWidth = ceil(max(text.size(withAttributes: attributes).width, ("99%" as NSString).size(withAttributes: attributes).width))
        let cpuWidth = graphWidth + 4 + textWidth
        let size = NSSize(width: cpuWidth + (disks == nil ? 0 : 52), height: height)

        let image = NSImage(size: size, flipped: false) { _ in
            NSColor.black.withAlphaComponent(0.3).setFill()
            NSRect(x: 0, y: 1, width: graphWidth, height: 1).fill()
            NSColor.black.setFill()
            for (index, barHeight) in heights.enumerated() {
                let x = CGFloat(bars - heights.count + index) * (barWidth + gap)
                NSBezierPath(roundedRect: NSRect(x: x, y: 1, width: barWidth, height: barHeight), xRadius: 0.5, yRadius: 0.5).fill()
            }
            let textSize = text.size(withAttributes: attributes)
            text.draw(at: NSPoint(x: cpuWidth - textSize.width, y: (height - textSize.height) / 2), withAttributes: attributes)
            if let disks {
                let attributes: [NSAttributedString.Key: Any] = [
                    .font: NSFont.systemFont(ofSize: 10, weight: .medium), .foregroundColor: NSColor.black
                ]
                let states = [disks.contains(where: \.reading), disks.contains(where: \.writing)]
                for (index, letter) in ["R", "W"].enumerated() {
                    let x = cpuWidth + 7 + CGFloat(index) * 25
                    (letter as NSString).draw(at: NSPoint(x: x, y: 2), withAttributes: attributes)
                    let circle = NSBezierPath(ovalIn: NSRect(x: x + 10, y: 5, width: 5, height: 5))
                    circle.lineWidth = 1
                    if states[index] { circle.fill() } else { circle.stroke() }
                }
            }
            return true
        }
        image.isTemplate = true
        lastDrawing = drawing
        lastDisks = disks
        lastImage = image
        return image
    }
}

/// Lets AppKit code (the global hot key, the Dock menu) open SwiftUI windows.
@MainActor
enum WindowOpener {
    static var openMainWindow: (() -> Void)?

    static func showMainWindow() {
        NSApp.activate(ignoringOtherApps: true)
        if let window = NSApp.windows.first(where: { $0.identifier?.rawValue.hasPrefix("main") == true }) {
            window.makeKeyAndOrderFront(nil)
        } else if let openMainWindow {
            openMainWindow()
        } else if let menu = NSApp.windowsMenu, let index = menu.items.firstIndex(where: { $0.title == "OpenTaskManager" }) {
            // Neither the window nor the menu bar item has shown this run, so
            // SwiftUI hasn't handed over its opener; the Window menu still lists it.
            menu.performActionForItem(at: index)
        }
    }
}

/// System-wide hot key via Carbon's RegisterEventHotKey, which (unlike an
/// NSEvent monitor) needs no Accessibility permission.
@MainActor
final class GlobalHotKey {
    private var hotKey: EventHotKeyRef?
    private var handler: EventHandlerRef?
    private let action: @MainActor () -> Void

    init?(keyCode: Int, modifiers: Int, action: @escaping @MainActor () -> Void) {
        self.action = action
        var eventType = EventTypeSpec(eventClass: OSType(kEventClassKeyboard), eventKind: UInt32(kEventHotKeyPressed))
        let context = Unmanaged.passUnretained(self).toOpaque()
        let status = InstallEventHandler(GetApplicationEventTarget(), { _, _, context in
            guard let context else { return noErr }
            let hotKey = Unmanaged<GlobalHotKey>.fromOpaque(context).takeUnretainedValue()
            MainActor.assumeIsolated { hotKey.action() }
            return noErr
        }, 1, &eventType, context, &handler)
        guard status == noErr else { return nil }

        let id = EventHotKeyID(signature: OSType(0x4F_54_4D_31), id: 1) // "OTM1"
        guard RegisterEventHotKey(UInt32(keyCode), UInt32(modifiers), id, GetApplicationEventTarget(), 0, &hotKey) == noErr else {
            RemoveEventHandler(handler)
            return nil
        }
    }

    func unregister() {
        if let hotKey { UnregisterEventHotKey(hotKey) }
        if let handler { RemoveEventHandler(handler) }
        hotKey = nil
        handler = nil
    }
}

@MainActor
final class AppDelegate: NSObject, NSApplicationDelegate {
    func applicationShouldTerminate(_ sender: NSApplication) -> NSApplication.TerminateReply {
        Task {
            await ConnectionStore.shared.finishHistory()
            sender.reply(toApplicationShouldTerminate: true)
        }
        return .terminateLater
    }

    private var hotKey: GlobalHotKey?

    /// Before any window opens: the main window's frame is the app's own
    /// (`MainWindowFrame`), so neither AppKit's autosaved copy nor window
    /// state macOS saved for an earlier run gets to place it.
    func applicationWillFinishLaunching(_ notification: Notification) {
        MainWindowFrame.ignoreSavedWindowState()
    }

    func applicationDidFinishLaunching(_ notification: Notification) {
        updateHotKey()
        checkForUpdate()
        if !AppModel.recordsNothing { StorageScheduler.shared.start() }
        HistoryRecordingStore.shared.handleLaunchArguments()
        NotificationCenter.default.addObserver(forName: UserDefaults.didChangeNotification, object: nil, queue: .main) { [weak self] _ in
            MainActor.assumeIsolated { self?.updateHotKey() }
        }
    }

    func applicationDidBecomeActive(_ notification: Notification) {
        checkForUpdate()
    }

    /// The check saves when it last ran, which a run on made-up readings leaves alone.
    private func checkForUpdate() {
        guard !AppModel.usesOverviewFixture else { return }
        Task { await UpdateCheckStore.shared.check(automatic: true) }
    }

    /// Closing the main window quits, as SwiftUI has a lone Window scene do;
    /// but a mini monitor, live Dock icon, disk lights or companion server keep the app running.
    func applicationShouldTerminateAfterLastWindowClosed(_ sender: NSApplication) -> Bool {
        !Settings.miniMonitorShown.get() && Settings.dockGraphMode.get() == .off
            && !(Settings.diskActivityLights.get() && Settings.showMenuBarExtra.get())
            && !Settings.companionEnabled.get()
    }

    func applicationShouldHandleReopen(_ sender: NSApplication, hasVisibleWindows: Bool) -> Bool {
        // The mini monitor is a window too, but not one the Dock icon should stop at.
        if !hasVisibleWindows || !sender.windows.contains(where: { $0.isVisible && $0.canBecomeMain }) {
            WindowOpener.showMainWindow()
        }
        return true
    }

    /// A recording file double-clicked in the Finder, or dropped on the
    /// app's icon, opens on the History page.
    func application(_ application: NSApplication, open urls: [URL]) {
        guard let url = urls.first(where: { $0.pathExtension == RecordingFile.fileExtension }) else { return }
        HistoryRecordingStore.shared.open(url)
        WindowOpener.showMainWindow()
    }

    /// ⌃⇧⎋, the shortcut Windows users already have in their fingers.
    private func updateHotKey() {
        let enabled = Settings.globalHotKeyEnabled.get()
        if enabled, hotKey == nil {
            hotKey = GlobalHotKey(keyCode: kVK_Escape, modifiers: controlKey | shiftKey) {
                WindowOpener.showMainWindow()
            }
        } else if !enabled, let current = hotKey {
            current.unregister()
            hotKey = nil
        }
    }
}
