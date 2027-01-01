import OTMKit
import SwiftUI

extension DriversFilter {
    /// Whether rows can differ in publisher. Under Apple or Third party the
    /// column would say the same thing on every row, so it gives its room to Name.
    var showsPublisher: Bool { self == .all }
}

/// What's been added to macOS below the app level: system extensions (network
/// filters and VPNs, DriverKit drivers, endpoint security), the kernel
/// extensions loaded into the kernel, and the copies of either on disk that
/// macOS hasn't registered or loaded (in /Library/Extensions and the apps).
///
/// Like the Startup page, it reads once off the main actor when the page
/// opens and again on Refresh. It never follows the sampling tick, and reads
/// nothing from `AppModel`, so it costs nothing while it sits open.
struct DriversView: View {
    @Setting(Settings.driversFilter) private var filter: DriversFilter
    @Setting(Settings.showDriversInspector) private var showInspector: Bool
    @State private var scan: ExtensionScan?
    @State private var scannedAt: Date?
    @State private var isScanning = false
    /// The columns' widths from what the last scan found, measured once per scan.
    @State private var columnWidths: DriverTable.Widths?
    @State private var search = ""
    @State private var status: DriversStatusFilter = .all
    @State private var summaryFilter: DriverSummaryFilter?
    /// The vendor a summary card widened, put back when the card is turned off.
    @State private var vendorBeforeSummary: DriversFilter?
    @State private var selection: ExtensionItem.ID?
    @State private var openedRequest = false
    /// A row to bring into view once, for `-openDriver`.
    @State private var scrollTarget: ExtensionItem.ID?
    /// The window is too narrow for the table and the details side by side.
    @State private var isNarrow = false
    /// In a narrow window, the details cover the table.
    @State private var showsFullDetail = false
    @FocusState private var tableFocused: Bool
    @State private var sortOrder = [
        KeyPathComparator(\ExtensionItem.publisher), KeyPathComparator(\ExtensionItem.category), KeyPathComparator(\ExtensionItem.name),
    ]

    var body: some View {
        Group {
            if let scan {
                page(scan)
            } else {
                ProgressView("Reading extensions…")
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
            }
        }
        .toolbar {
            ToolbarItem {
                InventoryRefresh(readAt: scannedAt, isReading: isScanning,
                                 help: "Ask the kernel and systemextensionsctl again, and look for extensions on disk") {
                    Task { await rescan() }
                }
            }
            ToolbarItem {
                Button(action: toggleDetails) {
                    Label("Inspector", systemImage: "sidebar.trailing")
                }
                .help(isNarrow ? (showsFullDetail ? "Back to the list" : "Show the selected extension's details")
                    : "Show details for the selected extension")
            }
        }
        .searchable(text: $search, placement: .toolbar, prompt: "Name, bundle ID or team")
        .task {
            if scan == nil { await rescan() }
        }
        .onChange(of: DriverFilterChoice(vendor: filter, status: status, summary: summaryFilter)) {
            // Drop a selection the filter hides, so its details go with it.
            guard let scan else { return }
            if !visibleRows(scan.items).contains(where: { $0.id == selection }) { selection = nil }
        }
    }

    private func page(_ scan: ExtensionScan) -> some View {
        let rows = visibleRows(scan.items)
        return VStack(spacing: 0) {
            VStack(alignment: .leading, spacing: 12) {
                DriverSummaryCards(scan: scan, selected: summaryFilter, apply: applySummary)
                FlowRow(spacing: 16, lineSpacing: 8, spreads: false, centresRows: true, balancesRows: false) {
                    // Each with its count, so a narrowed table says how much it leaves out.
                    Picker("Vendor", selection: Binding(get: { filter }, set: {
                        summaryFilter = nil
                        vendorBeforeSummary = nil
                        filter = $0
                    })) {
                        ForEach(DriversFilter.allCases) { Text($0.title(in: scan.items)).tag($0) }
                    }
                    .fixedSize()
                    Picker("Status", selection: Binding(get: { status }, set: {
                        summaryFilter = nil
                        vendorBeforeSummary = nil
                        status = $0
                    })) {
                        ForEach(DriversStatusFilter.allCases) { Text($0.rawValue).tag($0) }
                    }
                    .fixedSize()
                    FilteredCount(shown: rows.count, total: scan.items.count, noun: "extensions", showAll: showAll)
                }
                .pickerStyle(.segmented)
            }
            .padding(.horizontal, 16)
            .padding(.top, 14)
            .padding(.bottom, 10)

            // A pane beside the table, as on the Startup page, rather than an
            // inspector column, which the toolbar's search field pushes past
            // the window's edges. With nothing to list, both give way to a note.
            if rows.isEmpty {
                PlateCut()
                emptyState(scan)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
            } else {
                content(rows, scan: scan)
            }
            PlateCut()
            DriversStatusBar(scan: scan, scannedAt: scannedAt, isScanning: isScanning)
        }
    }

    private func content(_ rows: [ExtensionItem], scan: ExtensionScan) -> some View {
        let selected = rows.first { $0.id == selection }
        return InspectorSplit(
            listMinimum: DriverTable.minimumWidth(showsPublisher: filter.showsPublisher),
            // Like the Processes inspector, the details take room only once
            // something is selected.
            wantsInspector: showInspector && selected != nil,
            coversList: $showsFullDetail,
            isNarrow: $isNarrow,
            widthKey: Settings.driversInspectorWidth,
            backTitle: "Drivers"
        ) {
            VStack(spacing: 0) {
                // Only as tall as its rows, so a short list (the third-party
                // ones, those not in use) isn't followed by empty stripes.
                DriverTable(rows: rows, widths: columnWidths ?? DriverTable.Widths(scan.items), showsPublisher: filter.showsPublisher,
                            selection: $selection, sortOrder: $sortOrder, scrollTarget: $scrollTarget, focus: $tableFocused,
                            open: openDetails)
                    .fitsTableToRows(rows.count)
                    .glassTable(inset: 16)
                    .layoutPriority(1)
                Spacer(minLength: 0)
            }
        } detail: {
            if let selected {
                DriverDetail(item: selected, scan: scan)
            } else {
                ContentUnavailableView("No extension selected", systemImage: "info.circle",
                                       description: Text("Select an extension to see what it does and where it came from."))
            }
        }
    }

    /// Double-click: the pane in a wide window, the full-width details in a narrow one.
    private func openDetails() {
        showInspector = true
        if isNarrow { showsFullDetail = true }
    }

    private func toggleDetails() {
        if isNarrow {
            if showsFullDetail { showsFullDetail = false } else { openDetails() }
        } else {
            showInspector.toggle()
        }
    }

    @ViewBuilder
    private func emptyState(_ scan: ExtensionScan) -> some View {
        if !search.trimmingCharacters(in: .whitespaces).isEmpty {
            ContentUnavailableView.search(text: search)
        } else if status != .all || summaryFilter != nil {
            EmptyNote(symbol: "line.3.horizontal.decrease.circle", tint: Theme.other, title: "No matching extensions",
                      detail: "No extensions match the selected vendor and status.") {
                Button("Show All Statuses") {
                    status = .all
                    summaryFilter = nil
                }
            }
        } else if filter == .thirdParty {
            let apple = scan.items.filter { $0.publisher == .apple }.count
            EmptyNote(symbol: "checkmark.seal.fill", tint: Theme.disk,
                      title: "No third-party drivers or extensions are loaded",
                      detail: apple > 0
                          ? "Everything loaded on this Mac comes with macOS, including \(apple) of Apple's kernel extensions."
                          : "Nothing from another developer runs in the kernel or as a system extension.") {
                if apple > 0 {
                    Button("Show Apple's Extensions") { filter = .apple }
                }
            }
        } else {
            EmptyNote(symbol: "puzzlepiece.extension", tint: Theme.other, title: "Nothing to show",
                      detail: "No extensions could be read on this Mac.") { EmptyView() }
        }
    }

    private func visibleRows(_ items: [ExtensionItem]) -> [ExtensionItem] {
        items.filter {
            filter.includes($0) && status.includes($0.status) && (summaryFilter?.includes($0) ?? true) && $0.matches(search)
        }.sorted(using: sortOrder)
    }

    /// Every extension again: the cards, filters and search cleared.
    private func showAll() {
        summaryFilter = nil
        vendorBeforeSummary = nil
        filter = .all
        status = .all
        search = ""
    }

    /// A card lists the rows its count counts, widening the vendor if it has
    /// to (most count Apple's too); turning it off puts the vendor back.
    private func applySummary(_ summary: DriverSummaryFilter) {
        if summaryFilter == summary {
            summaryFilter = nil
            status = .all
            if let before = vendorBeforeSummary { filter = before }
            vendorBeforeSummary = nil
        } else {
            summaryFilter = summary
            status = summary.status
            if !filter.covers(summary.vendor) {
                vendorBeforeSummary = vendorBeforeSummary ?? filter
                filter = summary.vendor
            }
        }
    }

    private func rescan() async {
        isScanning = true
        let scanned = await Task.detached(priority: .userInitiated) { Extensions.scan() }.value
        // Before the rows, so a first table starts at these widths.
        columnWidths = DriverTable.Widths(scanned.items)
        scan = scanned
        scannedAt = .now
        isScanning = false
        if let selection, !scanned.items.contains(where: { $0.id == selection }) { self.selection = nil }
        // `--args -openDriver <text>` picks the first extension whose name or bundle ID
        // contains it, once, switching the filter if it hides it, for screenshots.
        guard !openedRequest, let query = LaunchArgument.string("openDriver") else { return }
        openedRequest = true
        if let requested = scanned.items.sorted(using: sortOrder).first(where: {
            $0.name.localizedCaseInsensitiveContains(query) || $0.bundleID.localizedCaseInsensitiveContains(query)
        }) {
            // The filter first, since it can swap tables.
            if !filter.includes(requested) { filter = requested.publisher == .apple ? .apple : .thirdParty }
            if !status.includes(requested.status) || !(summaryFilter?.includes(requested) ?? true) {
                status = .all
                summaryFilter = nil
            }
            await LaunchArgument.afterTableLayout()
            selection = requested.id
            scrollTarget = requested.id
            openDetails()
            // As a click would: the row shows the selection's colour, not
            // the grey of a table without the focus.
            Task { tableFocused = true }
        }
    }
}

// MARK: - Summary

private struct DriverSummaryCards: View {
    var scan: ExtensionScan
    var selected: DriverSummaryFilter?
    var apply: (DriverSummaryFilter) -> Void

    /// Five fit one row of the narrowest window (820 points, sidebar hidden).
    var body: some View {
        let summary = scan.summary
        FillGrid(minimum: 140, spacing: 12) {
            DriverSummaryCard(title: "System extensions", value: summary.systemExtensions, symbol: "puzzlepiece.extension",
                              tint: Theme.gpu, detail: systemDetail,
                              explanation: "Network filters and VPNs, DriverKit drivers and security tools that apps installed "
                                  + "and macOS allowed. They run outside the kernel.",
                              isSelected: selected == .system, action: { apply(.system) })
            DriverSummaryCard(title: "Third-party kernel extensions", value: summary.thirdPartyKernelExtensions, symbol: "shippingbox",
                              tint: Theme.memory,
                              detail: summary.thirdPartyKernelExtensions == 0 ? "None loaded" : "In the kernel now",
                              explanation: "Kernel extensions from developers other than Apple, loaded now. They run inside the "
                                  + "kernel with full access to the Mac.",
                              isSelected: selected == .thirdPartyKernel, action: { apply(.thirdPartyKernel) })
            DriverSummaryCard(title: "Loaded kernel extensions", value: summary.loadedKernelExtensions, symbol: "cpu",
                              tint: Theme.cpu, detail: wiredDetail,
                              explanation: "Every kernel extension loaded now, Apple's included, and the memory their code keeps wired.",
                              isSelected: selected == .kernel, action: { apply(.kernel) })
            // Neutral and never glowing: a copy that doesn't run isn't a problem.
            DriverSummaryCard(title: "Not in use", value: summary.notInUse, symbol: "archivebox", tint: Theme.other,
                              detail: notInUseDetail,
                              explanation: "Extensions on disk that macOS hasn't registered or loaded, so they don't run: kernel extensions (kexts) "
                                  + "in /Library/Extensions or an app, and system extensions an app carries. Often they're left "
                                  + "from an old install or wait for hardware; that alone isn't a problem. Copies whose use "
                                  + "couldn't be told are listed as Unknown and not counted.",
                              isSelected: selected == .notInUse, action: { apply(.notInUse) })
            DriverSummaryCard(title: "Needs attention", value: summary.needsAttention, symbol: "exclamationmark.triangle",
                              tint: summary.needsAttention > 0 ? .orange : Theme.disk,
                              glow: summary.needsAttention > 0 ? 0.35 : 0,
                              detail: summary.needsAttention > 0 ? "Waiting for your approval" : "Nothing waiting",
                              explanation: "System extensions macOS won't run until someone allows them in System Settings.",
                              isSelected: selected == .attention, action: { apply(.attention) })
        }
    }

    /// "2 kexts · 1 system", with any whose use is unknown, or "None on disk".
    private var notInUseDetail: String {
        let copies = scan.items.filter { $0.status == .notInUse }
        let kexts = copies.filter { $0.category == .kernel }.count
        let unknown = scan.summary.useUnknown
        let parts = [
            kexts > 0 ? "\(kexts) \(kexts == 1 ? "kext" : "kexts")" : nil,
            copies.count > kexts ? "\(copies.count - kexts) system" : nil,
            unknown > 0 ? "\(unknown) unknown" : nil,
        ]
        let text = parts.compactMap(\.self).joined(separator: " · ")
        return text.isEmpty ? "None on disk" : text
    }

    /// "1 network · 1 driver", or why there's no count.
    private var systemDetail: String {
        guard scan.readSystemExtensions else { return "Couldn't be read" }
        let system = scan.items.filter { $0.systemExtension != nil }
        guard !system.isEmpty else { return "None installed" }
        let counts: [(ExtensionCategory, String)] = [
            (.network, "network"), (.driver, "driver"), (.endpointSecurity, "security"), (.otherSystem, "other"),
        ]
        return counts.compactMap { category, word in
            let count = system.filter { $0.category == category }.count
            return count > 0 ? "\(count) \(word)" : nil
        }
        .joined(separator: " · ")
    }

    private var wiredDetail: String {
        guard scan.readKernelExtensions else { return "Couldn't be read" }
        let wired = scan.items.compactMap(\.kernelExtension).reduce(UInt64(0)) { $0 + $1.wiredSize }
        return "\(Format.bytes(wired)) wired"
    }
}

private struct DriverSummaryCard: View {
    private static let valueFont = NSFont.numeric(size: 24, weight: .semibold, rounded: true)

    var title: String
    var value: Int
    var symbol: String
    var tint: Color
    var glow = 0.0
    var detail: String
    var explanation: String
    var isSelected: Bool
    var action: () -> Void

    var body: some View {
        Button(action: action) {
            card
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(isSelected ? .isSelected : [])
        .help(explanation)
    }

    private var card: some View {
        let onGlass = GraphColors.shared.retro.isGlass
        return Card(tint: tint, glow: glow) {
            VStack(alignment: .leading, spacing: 6) {
                Label {
                    Text(title).lineLimit(2)
                } icon: {
                    Image(systemName: symbol).foregroundStyle(tint)
                }
                .font(.metadata.weight(.medium))
                .foregroundStyle(.secondaryText)
                VStack(alignment: .leading, spacing: 1) {
                    AnimatedNumber(value: Double(value), format: { Format.fixed($0, 0) }, font: Self.valueFont,
                                   color: onGlass ? tint : nil)
                    Text(detail)
                        .font(.callout)
                        .foregroundStyle(.secondaryText)
                        .lineLimit(1)
                }
            }
        }
        .overlay {
            RoundedRectangle(cornerRadius: onGlass ? 8 : 12)
                .strokeBorder(isSelected ? (onGlass ? tint : Color.accentColor) : .clear, lineWidth: 2)
        }
    }
}

private struct DriverFilterChoice: Equatable {
    let vendor: DriversFilter
    let status: DriversStatusFilter
    let summary: DriverSummaryFilter?
}

/// What the page says when the filter leaves nothing to list. Smaller than
/// `ContentUnavailableView`, so the sentence stays on one line.
private struct EmptyNote<Actions: View>: View {
    var symbol: String
    var tint: Color
    var title: String
    var detail: String
    @ViewBuilder var actions: Actions

    var body: some View {
        VStack(spacing: 8) {
            Image(systemName: symbol)
                .font(.system(size: 34))
                .foregroundStyle(tint)
                .padding(.bottom, 4)
            Text(title)
                .font(.title3.weight(.semibold))
            Text(detail)
                .font(.callout)
                .foregroundStyle(.secondaryText)
            actions
                .padding(.top, 6)
        }
        .multilineTextAlignment(.center)
        .padding(24)
    }
}

// MARK: - Table

private struct DriverTable: View {
    typealias Column = TableColumnContent<ExtensionItem, KeyPathComparator<ExtensionItem>>

    /// Widths from what a scan found: each column stops where its values (or
    /// its title) end, so room left over goes after the last column, not
    /// into a gap after the names.
    struct Widths: Equatable {
        var name: CGFloat
        var kind: CGFloat
        var publisher: CGFloat
        var version: CGFloat

        @MainActor init(_ items: [ExtensionItem]) {
            // The icon and its gap.
            name = ColumnContent.fitting(items.map(\.name), title: "Name", floor: Minimum.name, extra: 22)
            kind = ColumnContent.fitting(items.map(\.kind), title: "Kind", floor: Minimum.kind, cap: 140)
            publisher = ColumnContent.fitting(items.map(\.publisher.title), title: "Publisher", floor: Minimum.publisher, cap: 100)
            version = ColumnContent.fitting(items.map { $0.version.isEmpty ? "—" : $0.version }, title: "Version",
                                            floor: Minimum.version, cap: 120)
        }
    }

    var rows: [ExtensionItem]
    var widths: Widths
    /// Off while the filter leaves one publisher, as every row would say it.
    var showsPublisher: Bool
    @Binding var selection: ExtensionItem.ID?
    @Binding var sortOrder: [KeyPathComparator<ExtensionItem>]
    /// A row to bring into view (`-openDriver`), cleared once it's scrolled to.
    @Binding var scrollTarget: ExtensionItem.ID?
    var focus: FocusState<Bool>.Binding
    var open: () -> Void

    /// Narrowest each column gets: room for its usual values (a version
    /// like "2811.160.7"), so Name is the one that gives way. All five fit
    /// the narrowest window.
    private enum Minimum {
        static let name: CGFloat = 121
        static let kind: CGFloat = 115
        static let status: CGFloat = 115
        static let publisher: CGFloat = 70
        static let version: CGFloat = 84
    }

    /// The columns at their narrowest, the gaps between them, and the
    /// table's own insets and scroller.
    static func minimumWidth(showsPublisher: Bool) -> CGFloat {
        let columns = Minimum.name + Minimum.kind + Minimum.status + Minimum.version + (showsPublisher ? Minimum.publisher : 0)
        return columns + (showsPublisher ? 5 : 4) * 17 + 32
    }

    var body: some View {
        ScrollViewReader { proxy in
            table
                .onChange(of: scrollTarget, initial: true) { _, target in
                    guard let target else { return }
                    // Leading, not centre: centring also scrolled the columns
                    // sideways, cutting off the names in a narrow window.
                    proxy.scrollTo(target, anchor: .leading)
                    scrollTarget = nil
                }
        }
    }

    /// The other columns hold short values that repeat down the table, so they
    /// start at the width those need and stop soon after; Name takes the rest.
    private var table: some View {
        Group {
            // Two tables rather than a conditional column, which needs macOS 14.4.
            if showsPublisher {
                Table(rows, selection: $selection, sortOrder: $sortOrder) {
                    nameColumn
                    kindColumn
                    statusColumn
                    publisherColumn
                    versionColumn
                }
            } else {
                Table(rows, selection: $selection, sortOrder: $sortOrder) {
                    nameColumn
                    kindColumn
                    statusColumn
                    versionColumn
                }
            }
        }
        .focused(focus)
        .contextMenu(forSelectionType: ExtensionItem.ID.self) { ids in
            if let id = ids.first, let item = rows.first(where: { $0.id == id }) {
                if let path = DriverActions.revealablePath(item) {
                    Button("Reveal in Finder") { DriverActions.reveal(path) }
                }
                if item.systemExtension != nil {
                    Button("Open Login Items & Extensions Settings") { DriverActions.openSettings() }
                }
                Divider()
                if !item.bundleID.isEmpty {
                    Button("Copy Bundle ID") { DriverActions.copy(item.bundleID) }
                }
                if let path = item.diskPath {
                    Button("Copy Path") { DriverActions.copy(path) }
                }
            }
        } primaryAction: { _ in
            open()
        }
    }

    private var nameColumn: some Column {
        TableColumn("Name", value: \.name) { item in
            HStack(spacing: 6) {
                ExtensionIcon(item: item, size: 16)
                Text(item.name).lineLimit(1)
            }
            // The whole name, for when the column cuts it short, and where a
            // copy on disk is.
            .help([item.name, item.bundleID, item.status.isDiskCopy ? item.diskPath ?? "" : ""]
                .filter { !$0.isEmpty }.joined(separator: "\n"))
        }
        .width(min: Minimum.name, ideal: min(260, widths.name), max: widths.name)
    }

    private var kindColumn: some Column {
        TableColumn("Kind", value: \.category) { item in
            Text(item.kind).lineLimit(1).help(item.kind)
        }
        .width(min: Minimum.kind, ideal: min(120, widths.kind), max: widths.kind)
    }

    /// Wide enough for "Installed, not in use", which says "Not in use"
    /// when the column is narrower.
    private var statusColumn: some Column {
        TableColumn("Status", value: \.status) { item in
            ExtensionStatusLabel(status: item.status, shortensToFit: true)
                .help(item.status.isDiskCopy ? "\(item.status.title). \(item.statusExplanation)" : item.status.title)
        }
        .width(min: Minimum.status, ideal: 150, max: 175)
    }

    private var publisherColumn: some Column {
        TableColumn("Publisher", value: \.publisher) { item in
            Text(item.publisher.title)
                .foregroundStyle(item.publisher == .apple ? AnyShapeStyle(.secondaryText) : AnyShapeStyle(.primary))
        }
        .width(min: Minimum.publisher, ideal: min(75, widths.publisher), max: widths.publisher)
    }

    private var versionColumn: some Column {
        TableColumn("Version", value: \.version) { item in
            Text(item.version.isEmpty ? "—" : item.version)
                .foregroundStyle(.secondaryText)
                .lineLimit(1)
                .help(item.version)
        }
        .width(min: Minimum.version, ideal: min(90, widths.version), max: widths.version)
    }
}

/// The icon of the app an extension came with, or a symbol for its kind.
struct ExtensionIcon: View {
    var item: ExtensionItem
    var size: CGFloat
    @Environment(\.backgroundProminence) private var prominence

    var body: some View {
        // An extension can outlive its app until the next restart.
        if let app = item.appPath, FileManager.default.fileExists(atPath: app) {
            Image(nsImage: IconCache.icon(forBundle: app))
                .resizable()
                .frame(width: size, height: size)
        } else {
            Image(systemName: item.category.symbol)
                .font(.system(size: size * 0.75))
                // On a selected row it turns white like the row's text: the tint
                // all but vanished into the selection's blue.
                .foregroundStyle(prominence == .increased ? AnyShapeStyle(.primary)
                    : AnyShapeStyle(item.isKernelInterface ? Theme.other : item.category.tint))
                .frame(width: size, height: size)
        }
    }
}

/// A coloured dot and the status, like the Startup page's state label. A
/// copy on disk that macOS doesn't report gets a ring: nothing is running.
struct ExtensionStatusLabel: View {
    var status: ExtensionStatus
    /// In a table cell: the short title where the whole one doesn't fit.
    var shortensToFit = false

    var body: some View {
        if shortensToFit, status.shortTitle != status.title {
            // The Drivers page never follows the tick, so this is measured
            // only when the table lays out.
            ViewThatFits(in: .horizontal) {
                label(status.title)
                label(status.shortTitle)
            }
        } else {
            label(status.title)
        }
    }

    private func label(_ title: String) -> some View {
        HStack(spacing: 6) {
            Group {
                if status.isDiskCopy {
                    Circle().strokeBorder(status.color, lineWidth: 1.5)
                } else {
                    Circle().fill(status.color)
                }
            }
            .frame(width: 7, height: 7)
            Text(title)
                .fontWeight(status.needsAttention ? .semibold : .regular)
        }
        .lineLimit(1)
    }
}

extension ExtensionStatus {
    var color: Color {
        switch self {
        case .needsApproval: .orange
        case .active, .loaded: Theme.disk
        case .notStarted, .enabled: Theme.cpu
        case .disabled: Theme.other
        case .uninstalling: Theme.swap
        case .other: Theme.power
        // Grey, as it isn't running and isn't a problem.
        case .notInUse, .useUnknown: Theme.other
        }
    }
}

extension ExtensionCategory {
    var symbol: String {
        switch self {
        case .network: "network"
        case .driver: "cable.connector"
        case .endpointSecurity: "lock.shield"
        case .otherSystem: "puzzlepiece.extension"
        case .kernel: "puzzlepiece"
        }
    }

    var tint: Color {
        switch self {
        case .network: Theme.network
        case .driver: Theme.gpu
        case .endpointSecurity: Theme.disk
        case .otherSystem: Theme.memory
        case .kernel: Theme.cpu
        }
    }
}

// MARK: - Status bar

/// All the extensions read; how many the filters leave is over the table (`FilteredCount`).
private struct DriversStatusBar: View {
    var scan: ExtensionScan
    var scannedAt: Date?
    var isScanning: Bool

    var body: some View {
        let total = scan.items.count
        HStack(spacing: 12) {
            Text("\(total) extensions")
            if isScanning {
                Text("Reading…")
            } else if let scannedAt {
                Text("Read at \(scannedAt.formatted(date: .omitted, time: .shortened))")
            }
            Spacer()
            if !scan.readSystemExtensions {
                Label("System extensions couldn't be read", systemImage: "exclamationmark.triangle")
                    .help("systemextensionsctl didn't answer, so system extensions are unknown rather than absent.")
            }
            if !scan.readKernelExtensions {
                Label("Kernel extensions couldn't be read", systemImage: "exclamationmark.triangle")
                    .help("Neither the kernel nor kmutil answered, so kernel extensions are unknown rather than absent.")
            }
        }
        .font(.metadata)
        .monospacedDigit()
        .foregroundStyle(.secondaryText)
        .lineLimit(1)
        .padding(.horizontal, 12)
        .padding(.vertical, 5)
    }
}

/// Shared by the context menu and the detail pane.
@MainActor
enum DriverActions {
    static let extensionsSettings = URL(string: "x-apple.systempreferences:com.apple.LoginItems-Settings.extension")

    /// The extension's copy on disk (inside its app, for one an app carries),
    /// else the installing app of a system extension, while it's still there.
    static func revealablePath(_ item: ExtensionItem) -> String? {
        [item.diskPath, item.appPath].lazy.compactMap(\.self).first { FileManager.default.fileExists(atPath: $0) }
    }

    static func reveal(_ path: String) {
        NSWorkspace.shared.activateFileViewerSelecting([URL(fileURLWithPath: path)])
    }

    static func openSettings() {
        if let url = extensionsSettings { NSWorkspace.shared.open(url) }
    }

    static func copy(_ text: String) {
        NSPasteboard.general.clearContents()
        NSPasteboard.general.setString(text, forType: .string)
    }
}
