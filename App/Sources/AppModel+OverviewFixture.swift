import Foundation
import OTMKit

/// `-overviewFixture easy|tight|busy|bare` (debug builds): two minutes of
/// made-up readings in place of this Mac's, for judging the Overview against
/// its design. They go through the same ingestion as real ones, once, at
/// launch. The sampler never runs, and the run saves nothing: no history,
/// captures or schedules (`recordsNothing`), and no figures in Settings.
/// `-overviewFixtureVolumes 3` mounts that many volumes instead of its own.
extension AppModel {
    #if DEBUG
    private static let overviewFixture = LaunchArgument.string("overviewFixture").flatMap(OverviewFixture.Kind.init)
        .map { OverviewFixture($0, now: Date(), volumes: fixtureVolumes, bundlePath: fixtureBundle) }
    private static let fixtureVolumes = LaunchArgument.string("overviewFixtureVolumes").flatMap(Int.init)

    static var usesOverviewFixture: Bool { overviewFixture != nil }
    static var fixtureTopology: CPUTopology? { overviewFixture?.topology }

    func showOverviewFixture() {
        guard let fixture = Self.overviewFixture else { return }
        // This Mac's record, which the made-up draw has nothing to do with.
        peakSystemWatts = 0
        for snapshot in fixture.snapshots { publish(snapshot, sensors: fixture.sensors) }
        networkActivity.ingest(fixture.network, model: self)
    }

    /// The app whose icon a made-up one borrows: itself where it's
    /// installed, otherwise one of macOS's own. Command line tools and
    /// daemons have none, as on a real Mac.
    nonisolated private static func fixtureBundle(_ name: String) -> String? {
        let candidates: [String] = switch name {
        case "Xcode": ["/Applications/Xcode.app", "/Applications/Xcode-beta.app", "/System/Applications/Utilities/Script Editor.app"]
        case "Android Emulator": ["/Applications/Android Studio.app", "/System/Applications/Utilities/Terminal.app"]
        case "Safari": ["/Applications/Safari.app", "/System/Applications/Mail.app"]
        case "Spotlight": ["/System/Library/CoreServices/Spotlight.app"]
        case "OpenTaskManager": [Bundle.main.bundlePath]
        case "Example Professional Video Editor 2027 (Background Rendering)": ["/System/Applications/QuickTime Player.app"]
        case "Integrated Development Environment Preview": ["/System/Applications/Utilities/Script Editor.app"]
        case "Example Cloud Storage Synchronisation Helper": ["/System/Applications/Photos.app"]
        default: []
        }
        // Safari is a link into the system volume, and a link's icon wears an alias's arrow.
        return candidates.first(where: FileManager.default.fileExists(atPath:))
            .map { URL(fileURLWithPath: $0).resolvingSymlinksInPath().path }
    }
    #else
    static var usesOverviewFixture: Bool { false }
    static var fixtureTopology: CPUTopology? { nil }

    func showOverviewFixture() {}
    #endif
}
