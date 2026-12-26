import Testing
@testable import OTMKit

struct StorageBandTests {
    @Test func oneVolumeKeepsItsLine() {
        for count in [-1, 0, 1] {
            let band = StorageBand(volumes: count, columns: 4)
            #expect(band.isLine && band.height == StorageBand.lineHeight && band.rest == 0)
        }
    }

    @Test func moreStandUnderTheResources() {
        for count in 2...4 {
            let band = StorageBand(volumes: count, columns: 4)
            #expect(!band.isLine && band.shown == count && band.cells == count && band.rest == 0)
            #expect(band.height == 74, "one band, however many")
        }
        #expect(StorageBand(volumes: 2, columns: 2).height == 74)
        #expect(StorageBand(volumes: 3, columns: 2).height == 136)
    }

    @Test func pastFourTheLastColumnAddsUpTheRest() {
        let band = StorageBand(volumes: 9, columns: 4)
        #expect(band.shown == 3 && band.rest == 6 && band.cells == 4 && band.height == 74)
        #expect(StorageBand(volumes: 9, columns: 2).height == 136)
        #expect(StorageBand(volumes: 3, columns: 0).columns == 1)
    }

    private func volume(_ name: String, used: UInt64, total: UInt64) -> VolumeInfo {
        VolumeInfo(name: name, mountPoint: "/Volumes/\(name)", fileSystem: "apfs", totalBytes: total, availableBytes: total - used,
                   freeBytes: total - used, isInternal: false, isRemovable: true, isRoot: false, physicalDisk: nil)
    }

    @Test func theRestAreAddedUp() throws {
        #expect(StorageBand.Rest([VolumeInfo]()) == nil)
        let two = try #require(StorageBand.Rest([volume("A", used: 950, total: 1_000), volume("B", used: 10, total: 3_000)]))
        #expect(two.name == "2 more volumes" && two.used == 960 && two.total == 4_000 && two.available == 3_040 && two.low == 1)
        #expect(StorageBand.Rest([volume("A", used: 1, total: 2)])?.name == "1 more volume")
    }
}

struct HostNameTests {
    @Test func theBonjourNameComesFirst() {
        #expect(HostName.choose(bonjour: "Studio", kernel: "studio.example.com") == "Studio.local")
        #expect(HostName.choose(bonjour: nil, kernel: "studio.example.com") == "studio.example.com")
        #expect(HostName.choose(bonjour: "", kernel: nil).isEmpty)
    }

    /// Read from this Mac's configuration, so both are there and neither waits for a name server.
    @Test func thisMacHasBoth() {
        let clock = ContinuousClock()
        let time = clock.measure { #expect(!HostName.network().isEmpty && !HostName.computer().isEmpty) }
        #expect(time < .seconds(2))
    }
}
