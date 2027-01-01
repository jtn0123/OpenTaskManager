import Foundation
import Testing
@testable import OTMKit

@Suite struct CompanionTests {
    @Test func parsesGetRequestWithBearerAndQuery() {
        let raw = "GET /api/v1/processes?sort=cpu&limit=25 HTTP/1.1\r\nHost: mac.local:8847\r\nAuthorization: Bearer secret-tok\r\n\r\n"
        let result = CompanionHTTPParser.parse(Data(raw.utf8))
        guard case let .parsed(req) = result else {
            Issue.record("Expected parsed request, got \(result)")
            return
        }
        #expect(req.method == "GET")
        #expect(req.path == "/api/v1/processes")
        #expect(req.query["sort"] == "cpu")
        #expect(req.query["limit"] == "25")
        #expect(req.bearerToken == "secret-tok")
        #expect(req.body.isEmpty)
    }

    @Test func parsesPostRequestWithJsonBody() {
        let body = "{\"pid\":42,\"action\":\"quit\"}"
        let raw = "POST /api/v1/processes/action HTTP/1.1\r\nContent-Length: \(body.utf8.count)\r\nAuthorization: Bearer abc\r\n\r\n\(body)"
        let result = CompanionHTTPParser.parse(Data(raw.utf8))
        guard case let .parsed(req) = result else {
            Issue.record("Expected parsed POST request, got \(result)")
            return
        }
        #expect(req.method == "POST")
        #expect(req.body == Data(body.utf8))
    }

    @Test func detectsIncompleteAndOversizedRequests() {
        let partial = "POST /api/v1/test HTTP/1.1\r\nContent-Length: 50\r\n\r\nshort"
        #expect(CompanionHTTPParser.parse(Data(partial.utf8)) == .incomplete)

        let huge = "POST /api/v1/test HTTP/1.1\r\nContent-Length: 9999999\r\n\r\n"
        if case let .invalid(status, _) = CompanionHTTPParser.parse(Data(huge.utf8)) {
            #expect(status == 413)
        } else {
            Issue.record("Expected 413 invalid result")
        }
    }

    @Test func constantTimeAuthMatchesOnlyExactTokens() {
        #expect(CompanionAuth.matches(expected: "token-1234", presented: "token-1234"))
        #expect(!CompanionAuth.matches(expected: "token-1234", presented: "token-1235"))
        #expect(!CompanionAuth.matches(expected: "token-1234", presented: "token-123"))
        #expect(!CompanionAuth.matches(expected: "token-1234", presented: nil))
        #expect(!CompanionAuth.matches(expected: "", presented: ""))
    }

    @Test func pairingLinkBuildsExpectedFormatAndFingerprint() {
        let link = CompanionPairingLink(
            host: "192.168.1.50",
            port: 8847,
            token: "abc_123-XYZ",
            certificateSHA256: "AA:BB:CC:DD"
        )
        #expect(link.urlString == "https://192.168.1.50:8847/?t=abc_123-XYZ&ca=aabbccdd")
        #expect(CompanionPairingLink.formattedFingerprint("aabbccdd") == "AA:BB:CC:DD")
    }

    @Test func tokenPersistsAndRotatesInTempDirectory() throws {
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent("otm-token-\(UUID().uuidString)")
        defer { try? FileManager.default.removeItem(at: dir) }

        let first = try CompanionToken.loadOrCreate(in: dir)
        let loaded = try CompanionToken.loadOrCreate(in: dir)
        #expect(first.count >= 32)
        #expect(first == loaded)

        let rotated = try CompanionToken.rotate(in: dir)
        #expect(rotated != first)
        #expect(try CompanionToken.loadOrCreate(in: dir) == rotated)
    }

    @Test func tlsIdentityGeneratesLoadsAndHashesCertificate() throws {
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent("otm-tls-\(UUID().uuidString)")
        defer { try? FileManager.default.removeItem(at: dir) }

        let identity = try CompanionTLSIdentity.loadOrCreate(in: dir, hostNames: ["test.local"], ipAddresses: ["127.0.0.1"])
        #expect(identity.sha256Hex.count == 64)
        #expect(!identity.certificateDER.isEmpty)

        let reloaded = try CompanionTLSIdentity.loadOrCreate(in: dir)
        #expect(reloaded.sha256Hex == identity.sha256Hex)
    }

    @Test func serverRejectsUnauthorizedAndServesAuthenticatedLoopback() async throws {
        let server = CompanionServer()
        let token = "test-companion-token-1234567890"
        let port = try await server.start(
            configuration: CompanionServerConfiguration(port: 0, token: token, tlsIdentity: nil)
        ) { request in
            if request.path == "/api/v1/ping" {
                let ping = CompanionPing(
                    appVersion: "0.1.0", hostName: "TestMac", modelName: "Mac",
                    chipName: "Apple Silicon", osVersion: "15.0", controlsAllowed: false, isPaused: false
                )
                return .json(ping)
            }
            return .errorResponse(status: 404, message: "Not found")
        }
        defer { server.stop() }

        let url = URL(string: "http://127.0.0.1:\(port)/api/v1/ping")!

        // Unauthorized request -> 401
        let (_, unauthResponse) = try await URLSession.shared.data(from: url)
        #expect((unauthResponse as? HTTPURLResponse)?.statusCode == 401)

        // Authorized request -> 200 with valid JSON payload
        var authorized = URLRequest(url: url)
        authorized.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        let (data, authResponse) = try await URLSession.shared.data(for: authorized)
        #expect((authResponse as? HTTPURLResponse)?.statusCode == 200)
        let decoded = try JSONDecoder().decode(CompanionPing.self, from: data)
        #expect(decoded.hostName == "TestMac")
        #expect(decoded.apiVersion == CompanionAPI.version)
    }

    @Test func healthEvaluationReflectsPressureAndPause() {
        let snapshot = SystemSnapshot(
            timestamp: Date(), interval: 1.0, uptime: 3600,
            cpu: CPUSample(usage: 0.96, user: 0.80, system: 0.16, coreUsage: [0.96], loadAverage: [4, 3, 2]),
            memory: MemorySample(
                physical: 16_000_000_000, used: 14_000_000_000, app: 10_000_000_000, wired: 2_000_000_000,
                compressed: 2_000_000_000, cached: 1_000_000_000, free: 1_000_000_000,
                swapUsed: 0, swapTotal: 0, pressure: .warning, availablePercent: 12,
                pageIns: 0, pageOuts: 0, swapIns: 0, swapOuts: 0,
                pageInRate: 0, pageOutRate: 0, swapInRate: 0, swapOutRate: 0,
                compressionRate: 0, decompressionRate: 0
            ),
            disks: [], volumes: [], network: [], gpus: [],
            power: PowerSample(systemWatts: 25, battery: nil, isLowPowerMode: false, thermalState: .serious, adapter: nil, systemWattsSource: nil),
            processes: []
        )
        let hot = CompanionHealth.evaluate(snapshot: snapshot, isPaused: false)
        #expect(hot.level == .problem)
        #expect(hot.findings.count >= 2)

        let paused = CompanionHealth.evaluate(snapshot: snapshot, isPaused: true)
        #expect(paused.level == .ok)
        #expect(paused.findings.isEmpty)

        // Non-finite figures must never trap when building the headline.
        let nonFinite = SystemSnapshot(
            timestamp: Date(), interval: 1.0, uptime: 10,
            cpu: CPUSample(usage: .nan, user: 0, system: 0, coreUsage: [], loadAverage: [0, 0, 0]),
            memory: MemorySample(
                physical: 0, used: 0, app: 0, wired: 0, compressed: 0, cached: 0, free: 0,
                swapUsed: 0, swapTotal: 0, pressure: .normal, availablePercent: nil,
                pageIns: 0, pageOuts: 0, swapIns: 0, swapOuts: 0,
                pageInRate: 0, pageOutRate: 0, swapInRate: 0, swapOutRate: 0,
                compressionRate: 0, decompressionRate: 0
            ),
            disks: [], volumes: [], network: [], gpus: [],
            power: PowerSample(systemWatts: nil, battery: nil, isLowPowerMode: false, thermalState: .nominal, adapter: nil, systemWattsSource: nil),
            processes: []
        )
        let safe = CompanionHealth.evaluate(snapshot: nonFinite, isPaused: false)
        #expect(safe.level == .ok)
        #expect(safe.headline.contains("CPU 0%"))
    }

    @Test func addressPickerDistinguishesIPsFromFourLabelFQDNs() {
        #expect(CompanionAddressPicker.isIPAddress("192.168.1.42"))
        #expect(CompanionAddressPicker.isIPAddress("10.0.0.1"))
        #expect(CompanionAddressPicker.isIPAddress("fe80::1%en0"))
        #expect(CompanionAddressPicker.isIPAddress("[::1]"))
        #expect(!CompanionAddressPicker.isIPAddress("mac.home.corp.local"))
        #expect(!CompanionAddressPicker.isIPAddress("justins-macbook.local"))
        #expect(!CompanionAddressPicker.isIPAddress("999.1.2.3"))
    }

    @Test func http503ReasonAndRecentEventsOrder() async throws {
        let resp = CompanionHTTPResponse(status: 503, body: Data())
        #expect(resp.reason == "Service Unavailable")

        let dir = FileManager.default.temporaryDirectory.appendingPathComponent("otm-recent-\(UUID().uuidString)")
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: dir) }

        let recorder = try FlightRecorder(url: dir.appendingPathComponent("history.sqlite"))
        let base = Date(timeIntervalSince1970: 1_766_600_000)
        for index in 0..<5 {
            try await recorder.append([HistoryEvent(
                time: base.addingTimeInterval(Double(index) * 60),
                kind: .appLaunched,
                name: "App\(index)",
                detail: "test"
            )])
        }
        let recent = try await recorder.recentEvents(from: base.addingTimeInterval(-10), to: base.addingTimeInterval(600), limit: 2)
        #expect(recent.map(\.name) == ["App4", "App3"])
    }
}
