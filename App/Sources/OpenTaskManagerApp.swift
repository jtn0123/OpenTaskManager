import OTMKit
import SwiftUI

@main
struct OpenTaskManagerApp: App {
    @NSApplicationDelegateAdaptor(AppDelegate.self) private var appDelegate
    @State private var model = AppModel()
    @Setting(Settings.showMenuBarExtra) private var showMenuBarExtra: Bool
    @Setting(Settings.streamGraphs) private var streamGraphs: Bool

    var body: some Scene {
        Window("OpenTaskManager", id: "main") {
            ContentView()
                .samplingDemand(.window)
                .environment(model)
                .environment(\.sampleInterval, model.samplingInterval)
                .environment(\.streamsGraphs, streamGraphs)
                .frame(minWidth: WindowPlacement.minimumSize.width, minHeight: WindowPlacement.minimumSize.height)
                // Opens the window where it was left, or at a share of the
                // screen the first time, and keeps it there (`MainWindowFrame`).
                .background(MainWindowFrameKeeper())
        }
        // The size the keeper will give it, so SwiftUI's own idea of the
        // window (which it goes back to after full screen) starts out right.
        .defaultSize(MainWindowFrame.opening().size)
        .commands {
            CommandGroup(after: .windowSize) {
                Divider()
                Button("Return to Default Size") { MainWindowFrame.returnToDefault() }
            }
            CommandGroup(after: .newItem) {
                Button("Run New Task…") { RunTaskCommand.trigger() }
                    .keyboardShortcut("n")
                Button("Open Recording…") { HistoryRecordingStore.shared.chooseRecording() }
                    .keyboardShortcut("o")
            }
            // View > Hide Sidebar and Show Sidebar (⌃⌘S). A window under
            // 900 points hides it by itself (`SidebarVisibility`).
            SidebarCommands()
            PageCommands()
            MiniMonitorCommands()
            SoftwareUpdateCommands()
            CommandGroup(after: .toolbar) {
                Button(UpdateControlLabels.liveMenuTitle(paused: model.isPaused, replaying: HistoryRecordingStore.shared.replay != nil)) {
                    model.isPaused.toggle()
                }
                    .help(UpdateControlLabels.liveHelp(paused: model.isPaused, replaying: HistoryRecordingStore.shared.replay != nil))
                    .accessibilityLabel(UpdateControlLabels.liveAccessibility(paused: model.isPaused))
                    .keyboardShortcut("p", modifiers: [.command, .shift])
                Button("Refresh Now") { model.refreshNow() }
                    .keyboardShortcut("r")
            }
        }

        Window("Software Updates", id: "software-updates") {
            SoftwareUpdateWindow()
        }
        .windowResizability(.contentSize)

        Settings {
            SettingsView()
                .samplingDemand(.window)
                .environment(model)
        }
        .defaultSize(width: 540, height: 560)

        MenuBarExtra(isInserted: $showMenuBarExtra) {
            MenuBarView()
                .samplingDemand(.window)
                .environment(model)
                .environment(\.sampleInterval, model.samplingInterval)
                .environment(\.streamsGraphs, streamGraphs)
        } label: {
            MenuBarLabel()
                .environment(model)
        }
        .menuBarExtraStyle(.window)
    }
}

private struct SoftwareUpdateCommands: Commands {
    @Environment(\.openWindow) private var openWindow
    var body: some Commands {
        CommandGroup(after: .appInfo) {
            Button("Check for Updates…") { openWindow(id: "software-updates") }
        }
    }
}

/// Window › Mini Monitor, ticked while it's shown.
private struct MiniMonitorCommands: Commands {
    @Setting(Settings.miniMonitorShown) private var shown: Bool

    var body: some Commands {
        CommandGroup(before: .windowArrangement) {
            Toggle("Mini Monitor", isOn: $shown)
            Divider()
        }
    }
}

/// The pages in the View menu, the current one ticked, with ⌘1 to ⌘9 for the
/// first nine: a way between pages that doesn't need the sidebar, which a
/// window under 900 points hides.
private struct PageCommands: Commands {
    @CurrentPage private var page

    var body: some Commands {
        CommandGroup(after: .sidebar) {
            Section {
                ForEach(Page.allCases) { item in
                    Toggle(item.rawValue, isOn: Binding(get: { page == item }, set: { if $0 { page = item } }))
                        .keyboardShortcut(item.shortcut)
                }
            }
        }
    }
}

/// The toolbar's page menu, there only while the sidebar is hidden: the word
/// "Pages" with a chevron, so the hidden sidebar's replacement reads as one,
/// opening every page with the current one ticked and its keyboard shortcut.
/// Not the page's name: the title beside it already says that, and the two
/// read "Processes ⌄ Processes". Keep the separate navigation title: removing
/// it once sent the sidebar toggle to overflow permanently after showing the
/// sidebar in a narrow window on macOS 26. A title menu also did nothing there.
private struct PageSwitcher: View {
    @Binding var page: Page

    var body: some View {
        Menu {
            ForEach(Page.allCases) { item in
                Toggle(isOn: Binding(get: { page == item }, set: { if $0 { page = item } })) {
                    Label(item.rawValue, systemImage: item.symbol)
                }
                .keyboardShortcut(item.shortcut)
            }
        } label: {
            Text("Pages")
        }
        .fixedSize()
        .help("Switch pages")
        .accessibilityLabel("Pages")
        .accessibilityValue(page.rawValue)
        .accessibilityHint("Shows the list of pages, which ⌘1 to ⌘9 also switch between")
    }
}

struct ContentView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.openWindow) private var openWindow
    @CurrentPage private var page
    /// In a window under 900 points the sidebar steps aside, so the page gets
    /// the fifth of the width it took, and comes back when the window
    /// widens; the user's own show or hide wins (`SidebarVisibility` in OTMKit).
    /// It starts from the width the window opens at (its saved frame), so a
    /// window that opens narrow never shows it. Hidden only once the window
    /// was measured, it flashed by, and its list, focused by then, passed
    /// the focus on to the toolbar's sidebar button.
    @State private var sidebar = SidebarVisibilityStore()
    @State private var showsRunTask = false

    var body: some View {
        NavigationSplitView(columnVisibility: Binding(
            get: { sidebar.columnVisibility },
            // The toolbar's sidebar button and View > Hide Sidebar.
            set: { sidebar.columnVisibility = $0 }
        )) {
            Sidebar(page: $page)
            // Wide enough for the Mac's facts at its foot, and never down to
            // icons alone: such a sidebar had no room for the system's
            // toggle, which then went to the toolbar's overflow menu. A
            // narrow window hides the whole column instead.
            .navigationSplitViewColumnWidth(min: 150, ideal: 172, max: 240)
        } detail: {
            Group {
                switch page {
                case .overview: OverviewView(sidebarShown: sidebar.isShown)
                case .processes: ProcessesView()
                case .performance: PerformanceView()
                case .history: HistoryView()
                case .connections: ConnectionsView()
                case .startup: StartupView()
                case .apps: AppsView()
                case .users: UsersView()
                case .system: SystemInfoView()
                case .drivers: DriversView()
                case .storage: StorageView()
                }
            }
            // The page takes the window's height, whatever it would ask
            // for. Left to itself, a page's height ruled the split view's:
            // Storage's scanning stage asked for 912 points in a 760-point
            // window, so the split view, centred below the toolbar, began
            // 50 points above the window (Connections, 4). AppKit then gave
            // the detail column a toolbar backdrop of its own, laid out for
            // that position, which stayed 50 points down the page once the
            // scan ended and the split view moved back: a white band over
            // Storage's top cards. A page too tall for the window now
            // overflows inside the column instead (the window's minimum
            // height never followed the pages either).
            .frame(minHeight: 0, maxHeight: .infinity)
            .background(GraphColors.shared.retroWash)
            .environment(\.compactToolbar, sidebar.isNarrow == true)
        }
        .modifier(PlateToolbar())
        .instrumentLook()
        // Only crossing the breakpoint matters, not every step of a resize.
        .onGeometryChange(for: Bool.self) { SidebarVisibility.isNarrow(width: $0.size.width) } action: { narrow in
            sidebar.window(isNarrow: narrow)
        }
        // The retro look lights controls and selections in its tint too, so
        // the window reads as one display's, not only its graphs.
        .tint(GraphColors.shared.retroAccent)
        // With the sidebar hidden, the focus goes to the page's main table
        // or nowhere, not to the toolbar's sidebar button.
        .background(PageFocus(page: page, sidebarShown: sidebar.isShown))
        // With the sidebar hidden, the title still names the page, and the
        // page menu just before it (`PageSwitcher`) and the View menu (⌘1
        // to ⌘9, `PageCommands`) change it.
        .navigationTitle(AppModel.usesOverviewFixture ? "\(page.rawValue) (made-up readings)" : page.rawValue)
        .toolbar {
            ToolbarItem(placement: .navigation) {
                Button {
                    model.isPaused.toggle()
                } label: {
                    Label(UpdateControlLabels.liveTitle(paused: model.isPaused, replaying: HistoryRecordingStore.shared.replay != nil,
                                                        compact: sidebar.isNarrow == true),
                          systemImage: model.isPaused ? "play.fill" : "pause.fill")
                }
                // Just the icon in a narrow window, whether the page menu or
                // the sidebar shares it: the word pushed Startup's, Apps' and
                // Drivers' Refresh, System's Copy Summary and, with the
                // sidebar shown, Processes' End Task into the overflow menu.
                .labelStyle(showsTitle: sidebar.isNarrow != true)
                .help(UpdateControlLabels.liveHelp(paused: model.isPaused, replaying: HistoryRecordingStore.shared.replay != nil))
                .accessibilityLabel(UpdateControlLabels.liveAccessibility(paused: model.isPaused))
            }
            ToolbarItem(placement: .navigation) {
                // Toolbar items don't get the window's environment values.
                LiveBadge().instrumentLook()
            }
            ToolbarItem(placement: .navigation) {
                DataSourceHealthButton()
            }
            if !sidebar.isShown {
                // Without a glass capsule of its own, so it sits with the
                // title it changes rather than reading as one more control
                // beside the live badge's.
                ToolbarItem(placement: .navigation) {
                    PageSwitcher(page: $page)
                }
                .withoutSharedBackground()
            }
        }
        .alert("Something went wrong", isPresented: Binding(get: { model.lastError != nil }, set: { if !$0 { model.dismissError() } })) {
            Button("OK") { model.dismissError() }
        } message: {
            Text(model.lastError ?? "")
        }
        .onAppear {
            WindowOpener.openMainWindow = { openWindow(id: "main") }
            if RunTaskCommand.consumeIfPending() {
                showsRunTask = true
            }
        }
        .onReceive(NotificationCenter.default.publisher(for: .openRunNewTask)) { _ in
            if RunTaskCommand.consumeIfPending() {
                showsRunTask = true
            }
        }
        .sheet(isPresented: $showsRunTask) {
            RunTaskSheet()
        }
    }
}

/// Coordinates File → Run New Task… (⌘N) even when the main window is closed or hidden.
@MainActor
private enum RunTaskCommand {
    private static var pending = false

    static func trigger() {
        pending = true
        WindowOpener.showMainWindow()
        NotificationCenter.default.post(name: .openRunNewTask, object: nil)
    }

    static func consumeIfPending() -> Bool {
        guard pending else { return false }
        pending = false
        return true
    }
}

/// Toolbar button for the centralized Data-Source Health popover. Isolated into
/// its own view so observing `model.snapshot` does not re-evaluate `ContentView`.
private struct DataSourceHealthButton: View {
    @Environment(AppModel.self) private var model
    @State private var showsDataHealth = false

    var body: some View {
        let entries = model.dataSourceHealthEntries()
        let degradedCount = entries.filter { $0.status == .degraded }.count
        let degraded = degradedCount > 0
        let statusSummary = degraded
            ? (degradedCount == 1 ? "1 source needs attention" : "\(degradedCount) sources need attention")
            : "\(entries.count) sources checked"
        Button {
            showsDataHealth.toggle()
        } label: {
            Label {
                Text("Data-Source Health")
            } icon: {
                Image(systemName: degraded ? "exclamationmark.triangle.fill" : "heart.text.square")
                    .foregroundStyle(degraded ? AnyShapeStyle(Theme.data(.systemOrange)) : AnyShapeStyle(.secondaryText))
            }
            .labelStyle(.iconOnly)
        }
        .help("Data-source health: \(statusSummary)")
        .accessibilityLabel("Data-source health")
        .accessibilityValue(statusSummary)
        .accessibilityHint("Shows the status of each monitoring subsystem")
        .popover(isPresented: $showsDataHealth, arrowEdge: .bottom) {
            DataSourceHealthPopover()
                .environment(model)
        }
    }
}

private extension Notification.Name {
    static let openRunNewTask = Notification.Name("OpenTaskManager.openRunNewTask")
}

private extension ToolbarContent {
    /// The item drawn on the toolbar itself, out of the glass capsule macOS
    /// 26 puts toolbar items in (earlier versions have none).
    @ToolbarContentBuilder func withoutSharedBackground() -> some ToolbarContent {
        if #available(macOS 26, *) {
            sharedBackgroundVisibility(.hidden)
        } else {
            self
        }
    }
}

extension EnvironmentValues {
    /// Whether the window is narrow (under 900 points, where the page menu
    /// joins the toolbar), so the pages' toolbar items take their short
    /// forms: Startup's "Read at" goes to a tooltip, Processes folds Columns
    /// into its View menu. Without them, items went to the overflow menu.
    @Entry var compactToolbar = false
}

private extension View {
    /// The label's title and icon, or the icon alone; the title still names
    /// it to VoiceOver either way.
    @ViewBuilder func labelStyle(showsTitle: Bool) -> some View {
        if showsTitle {
            labelStyle(.titleAndIcon)
        } else {
            labelStyle(.iconOnly)
        }
    }
}

/// Says whether the metrics are moving and how often they update: "Live
/// metrics · 1 s". It speaks for the sampled figures alone; the inventory
/// pages (Startup, Apps, Drivers) say when their lists were read beside
/// their own Refresh. Clicking it opens a popover to change the update
/// speed. While the History page shows a recording file, the badge answers
/// only for this Mac's own figures: "Collecting · 1 s", or "Collecting
/// paused" in grey, so orange is the replay's alone, and the replay's badge
/// follows it in that tint. The recording's name stays in the page's
/// banner, which leaves the page's toolbar items room at 820 points.
private struct LiveBadge: View {
    @Environment(AppModel.self) private var model
    @Environment(\.instrumentLook) private var look
    @State private var isChoosing = false

    var body: some View {
        let isPaused = model.isPaused
        let replay = HistoryRecordingStore.shared.replay
        let replaying = replay != nil
        let tint = !isPaused ? look.ink.lamp.color : replaying ? Color.secondary : Color.orange
        HStack(spacing: 6) {
            Button {
                isChoosing.toggle()
            } label: {
                HStack(spacing: 5) {
                    // The lamp the sidebar's selection has.
                    tint.frame(width: 4, height: 11)
                    Text(replaying ? (isPaused ? "Collecting paused" : "Collecting") : isPaused ? "Metrics paused" : "Live metrics")
                        .fontWeight(.semibold)
                        .foregroundStyle(isPaused && !replaying ? Color.orange : Color.primary)
                    if !isPaused {
                        Text("· " + Format.timeSpan(model.samplingInterval))
                            .foregroundStyle(.secondaryText)
                            .monospacedDigit()
                    }
                    Image(systemName: "chevron.down")
                        .font(.system(size: 8, weight: .bold))
                        .foregroundStyle(.secondaryText)
                }
                .font(.callout)
                .padding(.horizontal, 9)
                .padding(.vertical, 4)
                .background(isPaused ? tint.opacity(0.13) : Color.primary.opacity(0.07), in: Capsule())
                .contentShape(Capsule())
            }
            .buttonStyle(.plain)
            .help(help(replaying: replaying))
            .popover(isPresented: $isChoosing, arrowEdge: .bottom) {
                UpdateSpeedPicker()
                    .environment(model)
            }
            if let replay {
                HistoryReplayBadge(status: replay)
            }
        }
    }

    private func help(replaying: Bool) -> String {
        let every = Format.timeSpan(model.samplingInterval)
        guard replaying else {
            let lists = "Startup, Apps and Drivers are lists read when their page opens and on Refresh, which says when."
            return model.isPaused
                ? "Metrics are frozen. Press ⇧⌘P to resume. \(lists)"
                : "Metrics (CPU, memory, GPU, disk, network, power) update \(Self.every(model.samplingInterval)). "
                    + "\(lists) Click to change the speed."
        }
        return model.isPaused
            ? "Collecting this Mac's own figures is paused, so its history gains nothing; the recording replays on its own. "
                + "Press ⇧⌘P to resume."
            : "This Mac's own figures are still collected every \(every), and its history kept, while the recording replays. "
                + "Click to change the speed. Pause Live stops collecting; Pause Replay stops the replay."
    }

    /// "every second", "every 2 s".
    private static func every(_ seconds: Double) -> String {
        seconds == 1 ? "every second" : "every \(Format.timeSpan(seconds))"
    }
}

/// The badge's popover: the update speed and the pause switch in one place.
private struct UpdateSpeedPicker: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        @Bindable var model = model
        VStack(alignment: .leading, spacing: 10) {
            Text("Update metrics every").font(.headline)
            Picker("Update metrics every", selection: $model.updateSpeed) {
                ForEach(UpdateSpeed.allCases) { Text(Format.timeSpan($0.rawValue)).tag($0) }
            }
            .pickerStyle(.segmented)
            .labelsHidden()
            Text("Graphs hold the last \(AppModel.graphSpan) updates, so slower speeds show a longer stretch and use less CPU.")
                .font(.explanation)
                .foregroundStyle(.secondaryText)
                .fixedSize(horizontal: false, vertical: true)
            Divider()
            Toggle("Pause updates", isOn: $model.isPaused)
                .toggleStyle(.switch)
                .controlSize(.small)
        }
        .padding(14)
        .frame(width: 270)
    }
}

// MARK: - Menu bar

struct MenuBarLabel: View {
    @Environment(AppModel.self) private var model
    @Environment(\.openWindow) private var openWindow

    @State private var tracksIcon = false

    private var diskDescription: String {
        guard model.diskLights.enabled else { return "" }
        let lights = model.diskLights.lights
        if model.diskLights.paused { return "; disk activity paused" }
        if lights.isEmpty { return "; no selected physical disks connected" }
        return "; read \(lights.contains(where: \.reading) ? "active" : "idle"), "
            + "write \(lights.contains(where: \.writing) ? "active" : "idle") during the last sample · "
            + lights.map(\.name).joined(separator: ", ")
    }

    var body: some View {
        Image(nsImage: MenuBarIcon.image(model.menuBarIcon.drawing, disks: model.diskLights.enabled ? model.diskLights.lights : nil))
            .accessibilityLabel("CPU \(model.menuBarIcon.drawing.text)" + diskDescription)
            .help("CPU · latest sample, icon refreshed every 2 s or at the chosen slower update speed" + diskDescription)
            .onAppear {
                WindowOpener.openMainWindow = { openWindow(id: "main") }
                if !tracksIcon { model.samplingDemand.add(.menuBarIcon) }
                tracksIcon = true
            }
            .onDisappear {
                if tracksIcon { model.samplingDemand.remove(.menuBarIcon) }
                tracksIcon = false
            }
    }
}

struct MenuBarView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.openWindow) private var openWindow
    @Setting(Settings.miniMonitorShown) private var miniMonitorShown: Bool

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            if model.diskLights.enabled {
                DiskActivityMenuRows(store: model.diskLights)
                Divider()
            }
            if let snapshot = model.snapshot {
                meter("CPU", Format.percent(snapshot.cpu.usage), model.cpuHistory.values, Theme.cpu, 1)
                meter("Memory", "\(Format.bytes(snapshot.memory.used)) · \(snapshot.memory.pressure.rawValue)",
                      model.memoryHistory.values, Theme.memory, 1)
                if let gpu = snapshot.gpus.first {
                    meter("GPU", gpu.deviceUtilization.map { Format.percent($0) } ?? Unavailable.gpuUtilization,
                          model.gpuHistory[gpu.id]?.values ?? [], Theme.gpu, 1)
                }
                if let watts = snapshot.power.systemWatts {
                    meter("Power", Format.watts(watts), model.powerHistory.values, Theme.power, nil)
                }

                Divider()
                SystemPressureSummary()
                Divider()
                Text("Top processes").font(.subheadline).foregroundStyle(.secondary)
                ForEach(snapshot.processes.sorted { $0.cpuPercent > $1.cpuPercent }.prefix(5), id: \.pid) { process in
                    HStack(spacing: 6) {
                        Image(nsImage: IconCache.icon(for: process, app: model.regularApps[process.pid]))
                            .resizable().frame(width: 14, height: 14)
                        Text(model.displayName(for: process)).lineLimit(1)
                        Spacer()
                        Text(model.cpuScale.format(process.cpuPercent)).monospacedDigit().foregroundStyle(.secondary)
                    }
                    .font(.callout)
                }
            } else {
                ProgressView()
            }

            Divider()
            // A row of its own: beside the two buttons its title didn't fit.
            HStack {
                Text("Mini monitor").font(.callout)
                Spacer()
                Toggle("Mini monitor", isOn: $miniMonitorShown)
                    .labelsHidden()
                    .toggleStyle(.switch)
                    .controlSize(.small)
            }
            HStack {
                Button("Open OpenTaskManager") {
                    openWindow(id: "main")
                    NSApp.activate(ignoringOtherApps: true)
                }
                Spacer()
                Button("Quit") { NSApp.terminate(nil) }
            }
        }
        .padding(14)
        .frame(width: 300)
    }

    private func meter(_ title: String, _ value: String, _ values: [Double], _ color: Color, _ max: Double?) -> some View {
        HStack(spacing: 10) {
            VStack(alignment: .leading, spacing: 1) {
                Text(title).font(.subheadline).foregroundStyle(.secondary)
                Text(value).font(.callout.weight(.medium)).monospacedDigit().lineLimit(1)
            }
            Spacer()
            Sparkline(values: values, color: color, maxValue: max, capacity: 60)
                .frame(width: 120, height: 30)
        }
    }
}

// MARK: - Settings

struct SettingsView: View {
    @Environment(AppModel.self) private var model
    @Setting(Settings.showMenuBarExtra) private var showMenuBarExtra: Bool
    @Setting(Settings.globalHotKeyEnabled) private var globalHotKeyEnabled: Bool
    @Setting(Settings.heatmap) private var heatmap: Bool
    @Setting(Settings.streamGraphs) private var streamGraphs: Bool
    @Setting(Settings.dockGraphMode) private var dockGraphMode: DockGraphMode

    var body: some View {
        @Bindable var model = model
        TabView {
            Form {
                Section("Updates") {
                    Picker("Update speed", selection: $model.updateSpeed) {
                        ForEach(UpdateSpeed.allCases) { Text($0.label).tag($0) }
                    }
                    Toggle("Scroll graphs smoothly between updates", isOn: $streamGraphs)
                }
                Section("Access") {
                    Toggle("Show in menu bar", isOn: $showMenuBarExtra)
                    Toggle("Open with ⌃⇧⎋ from anywhere", isOn: $globalHotKeyEnabled)
                }
                SoftwareUpdateSettings()
            }
            .formStyle(.grouped)
            .tabItem { Label("General", systemImage: "gearshape") }

            Form {
                Section("Dock icon") {
                    Picker("Show", selection: $dockGraphMode) {
                        ForEach(DockGraphMode.allCases) { Text($0.title).tag($0) }
                    }
                    Text("Two minutes of whole-CPU use or used physical memory. Updates at most every two seconds, "
                         + "or at your slower update speed. Keeps running when the main window closes.")
                        .font(.explanation).foregroundStyle(.secondaryText)
                }
                DiskActivitySettings()
                MiniMonitorSettings()
                Section("Processes") {
                    Toggle("Include system and other users' processes", isOn: $model.includeSystemProcesses)
                    Toggle("Meter bars behind busy values", isOn: $heatmap)
                    Picker("Process CPU", selection: $model.cpuRelativeToSystem) {
                        Text("Share of the whole CPU (max 100%)").tag(true)
                        Text("100% per core, like Activity Monitor").tag(false)
                    }
                }
            }
            .formStyle(.grouped)
            .tabItem { Label("Monitoring", systemImage: "gauge.with.dots.needle.67percent") }

            Form {
                PercentageGraphSettings()
                GraphColorSettings()
                RetroDisplaySettings()
            }
            .formStyle(.grouped)
            .tabItem { Label("Appearance", systemImage: "paintbrush") }

            Form {
                Section("Flight Recorder Health") {
                    recorderHealthRow
                }
                SpikeCaptureSettings()
                StorageScheduleSettings()
            }
            .formStyle(.grouped)
            .tabItem { Label("Recording", systemImage: "waveform.path.ecg") }

            Form {
                CompanionSettings()
            }
            .formStyle(.grouped)
            .tabItem { Label("Phone", systemImage: "iphone") }
        }
        .tint(GraphColors.shared.retroAccent)
        .frame(width: 540, height: 560)
    }

    private var recorderHealthRow: some View {
        let health = model.recorderHealth
        let isHealthy = model.recorder != nil && health.lastFailure == nil
        let rawTint: Color = isHealthy ? .green : .orange
        let labelTint: Color = isHealthy ? Theme.data(.systemGreen) : Theme.data(.systemOrange)
        let badgeText = model.recorder == nil ? "Unavailable" : health.lastFailure != nil ? "Write Error" : "Healthy"

        return HStack(alignment: .center, spacing: 10) {
            HStack(spacing: 5) {
                Circle()
                    .fill(rawTint)
                    .frame(width: 7, height: 7)
                    .accessibilityHidden(true)
                Text(badgeText)
                    .font(.metadata.weight(.semibold))
                    .foregroundStyle(labelTint)
            }
            .padding(.horizontal, 8)
            .padding(.vertical, 3)
            .background(rawTint.opacity(0.13), in: Capsule())
            .overlay(Capsule().strokeBorder(rawTint.opacity(0.28), lineWidth: 0.75))
            .fixedSize()

            Group {
                if model.recorder == nil {
                    Text("History database unavailable.")
                } else if let failure = health.lastFailure {
                    Text("Last write failed: \(failure)")
                } else if let last = health.lastSuccessAt {
                    Text("Last saved \(last, style: .relative) ago")
                        .monospacedDigit()
                } else {
                    Text("Waiting for next 10 s history record")
                }
            }
            .font(.explanation)
            .foregroundStyle(.secondaryText)
            .fixedSize(horizontal: false, vertical: true)
        }
        .accessibilityElement(children: .combine)
    }
}
