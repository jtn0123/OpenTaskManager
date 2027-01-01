import AppKit
import OTMKit
import SwiftUI

/// Columns of the process table. The raw value doubles as the column
/// identifier and, where sortable, the `ProcessSortKey`.
extension ProcessColumn {
    var title: String {
        switch self {
        case .name: "Name"
        case .pid: "PID"
        case .cpu: "CPU"
        case .memory: "Memory"
        case .power: "Power"
        case .gpu: "GPU"
        case .neuralMemory: "ANE memory"
        case .disk: "Disk"
        case .threads: "Threads"
        case .topTier: "Fast cores"
        case .wakeups: "Wakeups/s"
        case .user: "User"
        case .kind: "Kind"
        }
    }

    /// Starting width: room for the longest usual value ("1023 KB/s",
    /// "100.0%") and for the header's name in bold beside the sort chevron.
    /// Name's is its width where there's room, until the user drags it
    /// (`Settings.processNameWidth`).
    var width: CGFloat {
        switch self {
        case .name: CGFloat(Settings.processNameWidth.defaultValue)
        case .pid: 54
        case .cpu: 68
        case .memory, .threads: 72
        case .power: 64
        case .gpu: 58
        case .neuralMemory: 86
        case .disk: 80
        case .topTier: 70
        case .wakeups: 76
        // Service accounts' names whole: "_windowserver", "_softwareupdate".
        case .user: 116
        case .kind: 56
        }
    }

    /// Narrowest a column can be dragged: its header's name and total stay
    /// whole. Name's is room for an app's name, icon and child count at the
    /// first level of the outline: columns give way before Name goes below it.
    var minWidth: CGFloat {
        switch self {
        case .name: 220
        case .disk: 76
        case .user: 56
        default: 48
        }
    }

    /// When the table runs short of room, columns give way lowest priority
    /// first (`ColumnFit`), so the ones that say which process a row is and
    /// what it costs stay. Nil for Name, PID, CPU and Memory, which always stay.
    /// User ranks low: on most Macs it says the same thing on every row. ANE
    /// memory is lower still: most rows have none.
    var priority: Int? {
        switch self {
        case .name, .pid, .cpu, .memory: nil
        case .disk: 9
        case .power: 8
        case .gpu: 7
        case .user: 6
        case .neuralMemory: 5
        case .threads: 4
        case .wakeups: 3
        case .topTier: 2
        case .kind: 1
        }
    }

    /// Off until switched on from the Columns menu. Threads is here too so
    /// the rest fit beside the inspector in the default window.
    var hiddenByDefault: Bool {
        self == .threads || self == .wakeups || self == .kind || self == .topTier
    }

    /// The column's line in the Columns menus, saying why it's hidden when
    /// the user didn't hide it: this Mac doesn't report it, or it's on but
    /// hidden for now because the table is too narrow.
    func menuTitle(hiddenToFit: Bool, unreported: Bool = false) -> String {
        if unreported { return "\(title) (\(unreportedReason))" }
        return hiddenToFit ? "\(title) (hidden to fit)" : title
    }

    /// Why an unreported column has nothing to show. macOS 15 and later
    /// report Neural Engine memory for every process, so when none has any,
    /// nothing is using it (a virtual machine has no Neural Engine).
    private var unreportedReason: String {
        self == .neuralMemory && ProcessSample.systemReportsNeuralMemory ? "none in use" : "not reported on this Mac"
    }

    /// Columns this Mac has no figures for, which start hidden: Power when
    /// it doesn't measure energy per process (a virtual machine), GPU when no
    /// process has any GPU time, and ANE memory when no process has held any
    /// (both `ProcessFigureReporting`), where every row would read "—". nil
    /// is unknown yet, and counts as reported.
    static func unreported(measuresEnergy: Bool?, reportsGPU: Bool?, reportsNeuralMemory: Bool?) -> Set<ProcessColumn> {
        var columns: Set<ProcessColumn> = []
        if measuresEnergy == false { columns.insert(.power) }
        if reportsGPU == false { columns.insert(.gpu) }
        if reportsNeuralMemory == false { columns.insert(.neuralMemory) }
        return columns
    }

    /// The header's tooltip, for columns whose name alone doesn't say what they measure.
    var headerHelp: String? {
        switch self {
        case .memory: MemoryMeasure.column
        case .gpu: "GPU: each process's GPU time ÷ elapsed time (10% is 0.1 s of GPU work each second). "
            + "\"—\" for a process that hasn't used the GPU."
        case .neuralMemory: MemoryMeasure.neuralColumn
        default: nil
        }
    }

    /// Closes the Columns menus while a column is hidden to fit.
    static let hiddenToFitNote = "Columns hidden to fit come back when there's room"

    var sortKey: ProcessSortKey? {
        switch self {
        case .kind: nil
        default: ProcessSortKey(rawValue: rawValue)
        }
    }

    var isNumeric: Bool {
        self != .name && self != .user && self != .kind
    }

    /// Resource palette role for this column's header figure and meter bar.
    var paletteRole: GraphPalette.Role? {
        switch self {
        case .cpu: .cpu
        case .memory: .memory
        case .power: .power
        case .gpu: .gpu
        case .disk: .disk
        case .wakeups: .network
        default: nil
        }
    }

    /// Colour of the whole-system figure in the column header, matching the
    /// resource's lit ink on glass and contrast-deepened ink by day.
    var headerColor: NSColor? {
        paletteRole.map { GraphColors.shared.nsColor($0) }
    }

    /// Colour of the meter bar behind busy values, matching the Performance
    /// page. The meters sit behind the numbers, so they keep the pastel fill
    /// shade; a palette change shows at the next restyle.
    var meterColor: NSColor? {
        paletteRole.map { GraphColors.shared.fill($0) }
    }

    /// Gap between columns, narrower than AppKit's 17 so every default
    /// column fits beside the inspector in the default window.
    static let spacing: CGFloat = 8

    /// Width the table needs for the columns that always stay, Name at its
    /// narrowest, until the table measures its own. The 4 is the table's edge insets.
    static let defaultTableMinimum: CGFloat = allCases.filter { $0.priority == nil }.reduce(4) { width, column in
        width + (column == .name ? column.minWidth : column.width) + spacing
    }
}

/// What the process memory figures measure, for the table's Memory header
/// and the inspector, which shows two of them side by side.
enum MemoryMeasure {
    static let footprint = "Memory footprint: what macOS charges to this process. It counts the memory the process has "
        + "written to, compressed pages included, but not shared libraries or files it can read back from disk. "
        + "The table's Memory column shows it, as Activity Monitor's does."
    static let byApp = "Each app's footprint, what macOS charges to its processes. Pages it has compressed or moved to swap count "
        + "at their full size, so the apps can add up to more than the memory this Mac has."
    static let resident = "Real memory: the pages this process has in RAM right now, shared libraries and mapped files "
        + "included. A page shared with other processes counts in each of them, so it's usually more than the footprint "
        + "and doesn't add up across processes."
    static let restricted = "Resident memory: the pages this process has in RAM, shared ones included. macOS reveals only "
        + "this of other users' and system processes, so the table shows it for them too."
    static let column = "Memory: each process's footprint, what macOS charges to it, as in Activity Monitor. A collapsed "
        + "row adds up the processes under it. System processes show their resident size, the most macOS reveals of them."
    static let neuralColumn = "ANE memory: what each process holds for the Neural Engine (ANE) now, such as models it has "
        + "loaded. macOS keeps it apart from the footprint in the Memory column. It's memory, not how busy the Neural Engine "
        + "is. \"—\" for a process that hasn't used the Neural Engine, and for system processes, which macOS doesn't reveal."
    static let neural = "Neural Engine memory: what this process holds for the Neural Engine now, such as models it has "
        + "loaded, and the most it has held. macOS keeps it apart from the footprint. It's memory, not how busy the Neural "
        + "Engine is."
}
