import Foundation
import Network
import Security
import Testing
@testable import OTMKit

/// The rules behind the phone's requests (`CompanionRules`), and the server's
/// own limits and failures.
@Suite struct CompanionRulesTests {
    // MARK: - Fresh samples

    @Test func onlyASampleOlderThanOneMissedUpdateIsStale() {
        #expect(!CompanionFreshness.isStale(age: 2.9, interval: 1))
        #expect(CompanionFreshness.isStale(age: 3.1, interval: 1))
        #expect(!CompanionFreshness.isStale(age: 10, interval: 5))
        #expect(CompanionFreshness.isStale(age: 3_600, interval: 5))

        let now = Date(timeIntervalSince1970: 1_766_600_000)
        #expect(CompanionFreshness.age(of: now.addingTimeInterval(-90), now: now) == 90)
        #expect(CompanionFreshness.age(of: now.addingTimeInterval(5), now: now) == 0)
    }

    // MARK: - Process identity

    @Test func aProcessIsMatchedOnlyByAStartTimeBothSidesKnow() {
        let live = ProcessIdentity(pid: 42, startTime: Date(timeIntervalSince1970: 1_766_600_000.25))
        #expect(CompanionProcessCheck(live: live, startTimeMs: 1_766_600_000_250) == .same(live))
        // `ps` gives whole seconds.
        #expect(CompanionProcessCheck(live: live, startTimeMs: 1_766_600_000_000) == .same(live))
        #expect(CompanionProcessCheck(live: live, startTimeMs: 1_766_599_990_000) == .gone)
        #expect(CompanionProcessCheck(live: live, startTimeMs: .min) == .gone)
        #expect(CompanionProcessCheck(live: nil, startTimeMs: 1_766_600_000_250) == .gone)

        #expect(CompanionProcessCheck(live: live, startTimeMs: nil) == .unverified)
        let undated = ProcessIdentity(pid: 42, startTime: nil)
        #expect(CompanionProcessCheck(live: undated, startTimeMs: 1_766_600_000_250) == .unverified)
        #expect(CompanionProcessCheck.unverified.refusal(pid: 42).contains("start time"))
    }

    // MARK: - History events

    @Test func anEndingActionReachesThePhoneInWords() {
        let time = Date(timeIntervalSince1970: 1_766_600_000)
        let action = ProcessEndAction(identity: ProcessIdentity(pid: 812, startTime: time), path: "/bin/sleep", signal: SIGKILL)
        let ended = CompanionHistoryEvent(HistoryEvent.endedByApp(time: time, name: "sleep", action: action))
        #expect(ended.detail == "PID 812 · Ended by OpenTaskManager (Force Quit)")
        #expect(ended.timestampMs == 1_766_600_000_000)

        let unreadable = CompanionHistoryEvent(HistoryEvent(time: time, kind: .endedByApp, name: "sleep", detail: "{\"future\":1}"))
        #expect(unreadable.detail.isEmpty)

        let network = CompanionHistoryEvent(HistoryEvent(time: time, kind: .networkChanged, name: "Wi-Fi", detail: "192.168.1.9"))
        #expect(network.detail == "192.168.1.9")
    }

    // MARK: - Connections

    @Test func aFullPeerGivesUpItsOwnLongestWaitingConnection() {
        var slots = CompanionConnectionSlots<Int>(total: 4, perPeer: 2)
        #expect(slots.admit(1, peer: "a") == .admitted)
        #expect(slots.admit(2, peer: "b") == .admitted)
        #expect(slots.admit(3, peer: "b") == .admitted)
        #expect(slots.admit(4, peer: "b") == .replacing(2))
        slots.serve(3)
        #expect(slots.admit(5, peer: "b") == .replacing(4))
        slots.serve(5)
        #expect(slots.admit(6, peer: "b") == .refused)
        #expect(slots.count == 3)
    }

    @Test func aFullServerGivesUpTheLongestWaitingConnection() {
        var slots = CompanionConnectionSlots<Int>(total: 3, perPeer: 2)
        #expect(slots.admit(1, peer: "a") == .admitted)
        #expect(slots.admit(2, peer: "b") == .admitted)
        #expect(slots.admit(3, peer: "c") == .admitted)
        slots.serve(1)
        #expect(slots.admit(4, peer: "d") == .replacing(2))
        slots.serve(3)
        slots.serve(4)
        #expect(slots.admit(5, peer: "e") == .refused)
        slots.remove(1)
        #expect(slots.admit(5, peer: "e") == .admitted)
    }

    @Test func idleConnectionsDontLockOutARequest() async throws {
        let server = CompanionServer()
        let port = try await server.start(
            configuration: CompanionServerConfiguration(port: 0, token: "token", tlsIdentity: nil)
        ) { _ in .json(CompanionActionResponse(ok: true, message: "here")) }
        defer { server.stop() }

        let queue = DispatchQueue(label: "idle")
        let endpoint = try #require(NWEndpoint.Port(rawValue: port))
        let idle = (0..<40).map { _ in NWConnection(host: "127.0.0.1", port: endpoint, using: .tcp) }
        defer { idle.forEach { $0.cancel() } }
        for connection in idle {
            await withCheckedContinuation { (ready: CheckedContinuation<Void, Never>) in
                connection.stateUpdateHandler = { [weak connection] state in
                    guard case .ready = state else { return }
                    connection?.stateUpdateHandler = nil
                    ready.resume()
                }
                connection.start(queue: queue)
            }
        }

        var request = URLRequest(url: try #require(URL(string: "http://127.0.0.1:\(port)/api/v1/ping")))
        request.setValue("Bearer token", forHTTPHeaderField: "Authorization")
        let (_, response) = try await URLSession.shared.data(for: request)
        #expect((response as? HTTPURLResponse)?.statusCode == 200)
    }

    // MARK: - Listener

    @Test func theWaitBeforeListeningAgainGrowsToAMinute() {
        #expect((0..<7).map(CompanionListenerRetry.delay) == [2, 5, 15, 30, 60, 60, 60])
        #expect(CompanionListenerRetry.delay(attempt: -1) == 2)
    }

    @Test func aListenerThatFailsAfterStartingSaysSo() async throws {
        let server = CompanionServer()
        let configuration = CompanionServerConfiguration(port: 0, token: "token", tlsIdentity: nil)
        let (failures, report) = AsyncStream.makeStream(of: String.self)
        server.onListenerFailure = { report.yield("\($0)") }
        let port = try await server.start(configuration: configuration) { _ in .errorResponse(status: 404, message: "") }
        #expect(server.boundPort == port)

        server.listenerChanged(to: .failed(.posix(.ENETDOWN)), port: port)
        #expect(server.boundPort == nil)
        var reported = failures.makeAsyncIterator()
        #expect(await reported.next()?.isEmpty == false)

        // It can start again afterwards, and stopping it isn't a failure.
        _ = try await server.start(configuration: configuration) { _ in .errorResponse(status: 404, message: "") }
        #expect(server.boundPort != nil)
        server.stop()
        report.finish()
        #expect(await reported.next() == nil)
    }

    // MARK: - TLS

    @Test func servesOverTLSWithAnIdentityKeptOutOfTheKeychain() async throws {
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent("otm-tls-\(UUID().uuidString)")
        defer { try? FileManager.default.removeItem(at: dir) }
        let identity = try CompanionTLSIdentity.loadOrCreate(in: dir)

        let server = CompanionServer()
        let port = try await server.start(
            configuration: CompanionServerConfiguration(port: 0, token: "token", tlsIdentity: identity)
        ) { _ in .json(CompanionActionResponse(ok: true, message: "secure")) }
        defer { server.stop() }

        let pin = PinnedCertificate(sha256Hex: identity.sha256Hex)
        let session = URLSession(configuration: .ephemeral, delegate: pin, delegateQueue: nil)
        defer { session.invalidateAndCancel() }
        var request = URLRequest(url: try #require(URL(string: "https://127.0.0.1:\(port)/")))
        request.setValue("Bearer token", forHTTPHeaderField: "Authorization")
        let (data, response) = try await session.data(for: request)
        #expect((response as? HTTPURLResponse)?.statusCode == 200)
        #expect(try JSONDecoder().decode(CompanionActionResponse.self, from: data).message == "secure")

        // macOS 14 can only import into the keychain.
        if #available(macOS 15, *) { #expect(!keychainHolds(identity.certificateDER)) }
    }

    private func keychainHolds(_ certificate: Data) -> Bool {
        let query: [String: Any] = [
            kSecClass as String: kSecClassCertificate, kSecAttrLabel as String: "OpenTaskManager",
            kSecMatchLimit as String: kSecMatchLimitAll, kSecReturnData as String: true,
        ]
        var found: CFTypeRef?
        // Writes a retained array into the local above, which outlives the call.
        guard unsafe SecItemCopyMatching(query as CFDictionary, &found) == errSecSuccess else { return false }
        return (found as? [Data])?.contains(certificate) == true
    }
}

/// Trusts one certificate by its fingerprint, as the phone does.
private final class PinnedCertificate: NSObject, URLSessionDelegate {
    private let sha256Hex: String

    init(sha256Hex: String) {
        self.sha256Hex = sha256Hex
    }

    func urlSession(_ session: URLSession,
                    didReceive challenge: URLAuthenticationChallenge) async -> (URLSession.AuthChallengeDisposition, URLCredential?) {
        guard let trust = challenge.protectionSpace.serverTrust,
              let chain = SecTrustCopyCertificateChain(trust) as? [SecCertificate], let leaf = chain.first,
              CompanionTLSIdentity.sha256Hex(of: SecCertificateCopyData(leaf) as Data) == sha256Hex else {
            return (.cancelAuthenticationChallenge, nil)
        }
        return (.useCredential, URLCredential(trust: trust))
    }
}
