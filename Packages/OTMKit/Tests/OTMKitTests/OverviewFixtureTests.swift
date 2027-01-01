import Foundation
@testable import OTMKit
import Testing

struct OverviewFixtureTests {
    private static let now = Date(timeIntervalSince1970: 1_800_100_000)

    /// The figures the page is judged against.
    @Test func easyReadsAsTheDesignDoes() throws {
        let fixture = OverviewFixture(.easy, now: Self.now)
        let last = try #require(fixture.snapshots.last)
        #expect(fixture.snapshots.count == 120)
        #expect(last.timestamp == Self.now)
        #expect(Format.percent(last.cpu.usage) == "28%")
        #expect(Format.percent(last.cpu.user) == "21%")
        #expect(Format.percent(last.cpu.system) == "7%")
        #expect(Format.compactBytes(Double(last.memory.used)) == "26.9 GB")
        #expect(Format.percent(last.gpus[0].deviceUtilization ?? 0) == "22%")
        #expect(Format.rateParts(last.disks[0].readBytesPerSecond).figure == "25.6")
        #expect(Format.rateParts(last.network[0].receivedBytesPerSecond).figure == "4.6")
        let watts = try #require(last.power.systemWatts)
        #expect(abs(watts - 21.4) < 1e-9)
        #expect(fixture.sensors.hottest(.chip) == 54.2)
        #expect(SystemPressureReport(last).findings.isEmpty)
        #expect(StorageGauge.Words(last.volumes[0]).text == "588 GB used, 412 GB free of 1 TB")
    }

    /// A spike of 61%, 56 seconds back, that the compiler made most of.
    @Test func itsPeakIsTheCompilers() throws {
        let fixture = OverviewFixture(.easy, now: Self.now)
        let shares = fixture.snapshots.map(\.cpu.usage)
        let peak = try #require(LoadPeak.find(in: shares, recorded: shares.count, top: 0.75))
        #expect(peak.ago == 56)
        #expect(abs(peak.share - 0.61) < 1e-9)
        let snapshot = fixture.snapshots[shares.count - 1 - peak.ago]
        let top = try #require(snapshot.processes.max { $0.cpuPercent < $1.cpuPercent })
        #expect(LoadLeader(name: top.name, share: top.cpuPercent / 1800).attribution(ofTotal: peak.share) == "mostly swift-frontend")
    }

    /// The apps make up the CPU's load, and the cores average near it.
    @Test(arguments: OverviewFixture.Kind.allCases)
    func readingsAgree(kind: OverviewFixture.Kind) {
        let fixture = OverviewFixture(kind, now: Self.now)
        let cores = Double(fixture.topology.logicalCores)
        for snapshot in fixture.snapshots {
            let apps = snapshot.processes.reduce(0) { $0 + $1.cpuPercent } / cores / 100
            #expect(abs(apps - snapshot.cpu.usage) < 0.01)
            #expect(snapshot.cpu.coreUsage.count == fixture.topology.logicalCores)
            #expect(snapshot.cpu.coreUsage.allSatisfy { (0...1).contains($0) })
            #expect(snapshot.interval == 1)
        }
        let used = fixture.snapshots.last.map { $0.memory.app + $0.memory.wired + $0.memory.compressed } ?? 0
        #expect(abs(Double(used) - Double(fixture.snapshots.last?.memory.used ?? 0)) < 16)
    }

    @Test func theOthersShowWhatTheyreFor() throws {
        let tight = try #require(OverviewFixture(.tight, now: Self.now).snapshots.last)
        #expect(InstrumentVerdict(SystemPressureReport(tight)).words == "MEMORY TIGHT")
        #expect(Format.compactBytes(Double(tight.memory.swapUsed)) == "6.2 GB")
        #expect(InstrumentWords.memoryPressure(tight.memory) == "Pressure high, 3.9 GB left")
        let busy = try #require(OverviewFixture(.busy, now: Self.now).snapshots.last)
        #expect(Format.percent(busy.cpu.usage) == "100%")
        #expect(InstrumentVerdict(SystemPressureReport(busy)).words == "CPU BUSY")
        let bare = OverviewFixture(.bare, now: Self.now)
        #expect(bare.snapshots.count == 40)
        #expect(bare.sensors.isEmpty)
        let last = try #require(bare.snapshots.last)
        #expect(last.gpus[0].deviceUtilization == nil)
        #expect(last.power.systemWatts == nil)
        #expect(last.measuresProcessEnergy == false)
    }

    @Test func asManyVolumesAsAskedFor() throws {
        for count in 0...6 {
            #expect(OverviewFixture(.easy, now: Self.now, volumes: count).snapshots.last?.volumes.count == count)
        }
        #expect(OverviewFixture(.easy, now: Self.now, volumes: -1).snapshots.last?.volumes.isEmpty == true)
        #expect(OverviewFixture(.busy, now: Self.now).snapshots.last?.volumes.count == 2)
    }

    /// The same on every run, so two captures differ only by what changed in the app.
    @Test func itNeverVaries() {
        let (one, two) = (OverviewFixtureTraces(), OverviewFixtureTraces())
        #expect(one.cpu == two.cpu)
        #expect(one.watts == two.watts)
        var random = OverviewFixtureTraces.SeededRandom(11)
        #expect((0..<100).allSatisfy { _ in (0..<1).contains(random.next()) })
    }
}
