import Foundation
import Testing
@testable import OTMKit

@Suite struct ReliabilityFixesTests {
    @Test func privilegedCommandsGuardProcessIdentityBeforeActing() {
        let start = Date(timeIntervalSince1970: 1_766_678_400)
        let identity = ProcessIdentity(pid: 4242, startTime: start)
        let expectedDate = ProcessControl.expectedLstart(for: start)

        let killCmd = ProcessControl.shellCommand(for: .terminate, identities: [identity])
        #expect(killCmd.contains("/bin/ps -p 4242 -o lstart="))
        #expect(killCmd.contains(expectedDate))
        #expect(killCmd.contains("/bin/kill -15 4242"))

        let niceCmd = ProcessControl.shellCommand(nice: -5, identity: identity)
        #expect(niceCmd.contains("/bin/ps -p 4242 -o lstart="))
        #expect(niceCmd.contains(expectedDate))
        #expect(niceCmd.contains("/usr/bin/renice -5 -p 4242"))
    }

    @Test func identityGuardMatchesCurrentProcessAndRejectsMismatchedStartTime() {
        let pid = getpid()
        guard let identity = ProcessDetailReader.identity(of: pid), let start = identity.startTime else {
            Issue.record("Expected live identity for current test process")
            return
        }
        let expected = ProcessControl.expectedLstart(for: start)
        let psExpr = "TZ=UTC0 LC_ALL=C /bin/ps -p \(pid) -o lstart= 2>/dev/null | /usr/bin/tr -s ' ' | /usr/bin/sed 's/^ //;s/ $//'"
        let checkLive = CommandRunner.execute(
            "/bin/sh",
            ["-c", "if [ \"$(\(psExpr))\" = \"\(expected)\" ]; then echo MATCH; else echo MISS; fi"],
            capture: .output,
            timeout: 5
        )
        #expect(checkLive?.text.trimmingCharacters(in: .whitespacesAndNewlines) == "MATCH")

        let stale = ProcessControl.expectedLstart(for: start.addingTimeInterval(-3600))
        let checkStale = CommandRunner.execute(
            "/bin/sh",
            ["-c", "if [ \"$(\(psExpr))\" = \"\(stale)\" ]; then echo MATCH; else echo MISS; fi"],
            capture: .output,
            timeout: 5
        )
        #expect(checkStale?.text.trimmingCharacters(in: .whitespacesAndNewlines) == "MISS")

        #expect(throws: ProcessControlError.permissionDenied) {
            try ProcessControl.setNice(5, for: 0)
        }
        #expect(throws: ProcessControlError.permissionDenied) {
            try ProcessControl.setNice(5, for: -1)
        }
    }

    @Test func flightRecorderCheckedSteppingThrowsOnErrorInsteadOfReturningEmpty() async throws {
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent("otm-b2-\(UUID().uuidString)")
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: dir) }

        let dbURL = dir.appendingPathComponent("history.sqlite")
        let recorder = try FlightRecorder(url: dbURL)
        let now = Date()
        var values = HistoryValues()
        values.cpu = 0.25
        try await recorder.append(HistoryRecord(time: now, values: values))

        let validPoints = try await recorder.points(from: now.addingTimeInterval(-60), to: now.addingTimeInterval(60), bucket: 10)
        #expect(!validPoints.isEmpty)

        // Corrupt the database file on disk after opening and verify normal reads still work or throw cleanly without silent truncation.
        // Force a deterministic SQLite error via an invalid SQL query check on stepRows/stepSingleRow indirectly by dropping the records table externally.
        let drop = CommandRunner.execute("/usr/bin/sqlite3", [dbURL.path, "DROP TABLE records;"], capture: .both, timeout: 5)
        #expect(drop?.status == 0)

        var threw = false
        do {
            _ = try await recorder.points(from: now.addingTimeInterval(-60), to: now.addingTimeInterval(60), bucket: 10)
        } catch {
            threw = true
        }
        #expect(threw)
    }

    @Test func recordingImportRejectsOversizedPayloadsAndRecordCounts() throws {
        let now = Date()
        let session = RecordingSession(start: now.addingTimeInterval(-30), end: now, note: "Test")
        let machine = RecordingMachine(
            modelIdentifier: "Mac16,1", modelName: "Mac", chip: "Apple M4",
            memory: 16_000_000_000, macOSVersion: "15.0", macOSBuild: "24A1"
        )
        let records = (0..<5).map { idx in
            HistoryRecord(time: now.addingTimeInterval(Double(idx) * 10), values: HistoryValues())
        }
        let file = RecordingFile(session: session, machine: machine, generator: "test", exported: now, records: records)
        let data = try file.encoded()

        // Tight byte limit -> rejected
        let tinyBytes = RecordingFile.Limits(maxFileBytes: 32, maxRecords: 100, maxEvents: 100, maxHardwareSeries: 16)
        #expect(throws: RecordingFileError.self) {
            _ = try RecordingFile.decode(data, limits: tinyBytes)
        }

        // Tight record limit -> rejected
        let tinyRecords = RecordingFile.Limits(maxFileBytes: 1_000_000, maxRecords: 2, maxEvents: 100, maxHardwareSeries: 16)
        #expect(throws: RecordingFileError.self) {
            _ = try RecordingFile.decode(data, limits: tinyRecords)
        }

        // Generous limits -> accepted cleanly
        let decoded = try RecordingFile.decode(data)
        #expect(decoded.records.count == 5)
    }

    /// A week is the longest recording the app exports, so it must open again,
    /// even from a Mac with many cores and sensors.
    @Test func recordingImportHasRoomForAWholeWeek() throws {
        let now = Date(timeIntervalSince1970: 1_766_600_000.123)
        let series = (0..<40).map {
            HistoryHardwareSeries(id: "temperature.sensor\($0)", kind: .temperature, unit: .celsius, label: "Sensor \($0)",
                                  source: "HID sensors, hottest", rank: $0)
        }
        let apps = (0..<5).map { HistoryApp(name: "A fairly long app name \($0)", value: 1e9 / 7) }
        let third = 1.0 / 3
        let records = (0..<50).map { index in
            var values = HistoryValues()
            values.cpu = third
            values.cpuPeak = third
            values.memory = third
            values.memoryPressure = third
            values.swapUsed = 1e10 / 7
            values.gpu = third
            values.systemWatts = 100.0 / 7
            values.cpuWatts = 100.0 / 7
            values.gpuWatts = 100.0 / 7
            values.diskRead = 1e9 / 7
            values.diskWrite = 1e9 / 7
            values.networkIn = 1e9 / 7
            values.networkOut = 1e9 / 7
            values.chipCelsius = 400.0 / 7
            values.hardware = Dictionary(uniqueKeysWithValues: series.map { ($0.id, 400.0 / 7) })
            values.coreLoads = [Double?](repeating: third, count: 32)
            return HistoryRecord(time: now.addingTimeInterval(Double(index) * FlightRecorder.span), values: values,
                                 topCPU: apps, topMemory: apps, hardwareSeries: series)
        }
        let machine = RecordingMachine(modelIdentifier: "Mac15,14", modelName: "Mac Studio", chip: "Apple M3 Ultra",
                                       memory: 512_000_000_000, macOSVersion: "15.0", macOSBuild: "24A1")
        func size(_ records: [HistoryRecord]) throws -> Int {
            let session = RecordingSession(start: now, end: now.addingTimeInterval(500), note: "Week")
            return try RecordingFile(session: session, machine: machine, generator: "test", exported: now, records: records).encoded().count
        }
        let perRecord = try (size(records) - size([])) / records.count
        let week = Int(FlightRecorder.retention / FlightRecorder.span)
        let limits = RecordingFile.Limits.default
        #expect(perRecord > 2_500, "Every figure, app and core should be in the sample record")
        #expect(week <= limits.maxRecords)
        #expect(week * perRecord < limits.maxFileBytes)
    }

    @Test func deviceHistoryRetentionExpiresDepartedDevicesAfterGracePeriod() {
        var retention = DeviceHistoryRetention(graceTicks: 2)
        #expect(retention.advance(activeIDs: ["disk0", "disk1"]).isEmpty)
        #expect(retention.advance(activeIDs: ["disk0"]).isEmpty)
        #expect(retention.advance(activeIDs: ["disk0"]).isEmpty)
        // On tick 4, disk1 was last seen at tick 1 -> age 3 > 2 -> expires
        #expect(retention.advance(activeIDs: ["disk0"]) == ["disk1"])
        // Subsequent ticks do not re-expire disk1
        #expect(retention.advance(activeIDs: ["disk0"]).isEmpty)
    }

    @Test func dataSourceHealthReportsHealthyDegradedAndPausedStates() {
        let degraded = DataSourceHealth.evaluate(DataSourceHealthInput(
            hasSnapshot: true, isPaused: false, hasGPUUtilization: false, hasGPUDevice: true,
            measuresProcessEnergy: false, sensorCount: 0, recorderAvailable: true,
            recorderFailure: "disk full", recorderLastWrite: nil, companionEnabled: true,
            companionRunning: false, companionPort: nil, companionError: "port in use"
        ))
        #expect(degraded.first(where: { $0.id == "sampler" })?.status == .healthy)
        #expect(degraded.first(where: { $0.id == "gpu" })?.status == .unavailable)
        #expect(degraded.first(where: { $0.id == "recorder" })?.status == .degraded)
        #expect(degraded.first(where: { $0.id == "companion" })?.status == .degraded)

        let paused = DataSourceHealth.evaluate(DataSourceHealthInput(
            hasSnapshot: true, isPaused: true, hasGPUUtilization: true, hasGPUDevice: true,
            measuresProcessEnergy: true, sensorCount: 12, recorderAvailable: true,
            recorderFailure: nil, recorderLastWrite: Date(), companionEnabled: true,
            companionRunning: true, companionPort: 8847, companionError: nil
        ))
        #expect(paused.first(where: { $0.id == "sampler" })?.status == .paused)
        #expect(paused.first(where: { $0.id == "sensors" })?.status == .healthy)
        #expect(paused.first(where: { $0.id == "companion" })?.status == .healthy)
    }
}
