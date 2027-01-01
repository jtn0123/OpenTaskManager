import AppKit
import CoreImage
import CoreImage.CIFilterBuiltins
import Observation
import OTMKit

/// Baked-in local HTTPS companion server for paired Android clients.
/// Off by default; reuses `AppModel`'s existing samples and activates a short
/// sampling lease only while a phone is actively polling.
@Observable
@MainActor
final class CompanionStore {
    struct HostInfo {
        let hostName: String
        let modelName: String
        let osVersion: String
    }

    private struct CachedQR {
        let url: String
        let size: CGFloat
        let image: NSImage
    }

    private static let qrContext = CIContext()

    private(set) var isRunning = false
    private(set) var boundPort: Int?
    private(set) var lastError: String?
    private(set) var lastClientSeen: Date?
    private(set) var certificateFingerprint = ""
    private(set) var pairingURL = ""
    private(set) var availableHosts: [String] = []
    var selectedHost = "" {
        didSet { rebuildPairingLink() }
    }

    var enabled: Bool {
        didSet {
            Settings.companionEnabled.set(enabled)
            syncServerState()
        }
    }

    var port: Int {
        didSet {
            let clamped = min(max(port, 1024), 65535)
            if port != clamped {
                port = clamped
                return
            }
            Settings.companionPort.set(clamped)
            if clamped != oldValue, enabled { restartServer() }
        }
    }

    var allowControls: Bool {
        didSet { Settings.companionAllowControls.set(allowControls) }
    }

    @ObservationIgnored weak var model: AppModel?
    @ObservationIgnored private let server = CompanionServer()
    @ObservationIgnored private let storageDirectory: URL
    @ObservationIgnored private var token = ""
    @ObservationIgnored private var tlsIdentity: CompanionTLSIdentity?
    @ObservationIgnored var cachedSystemInfo: SystemInfo?
    @ObservationIgnored private var startTask: Task<Void, Never>?
    @ObservationIgnored private var leaseTask: Task<Void, Never>?
    @ObservationIgnored private var retryTask: Task<Void, Never>?
    /// Failures since the listener last started, for the wait before the next try.
    @ObservationIgnored private var listenerFailures = 0
    @ObservationIgnored private var hasSamplingLease = false
    @ObservationIgnored private var cachedQR: CachedQR?

    init(storageDirectory: URL? = nil) {
        self.storageDirectory = storageDirectory ?? Self.defaultStorageDirectory()
        enabled = Settings.companionEnabled.get()
        port = min(max(Settings.companionPort.get(), 1024), 65535)
        allowControls = Settings.companionAllowControls.get()
    }

    func attach(to model: AppModel) {
        self.model = model
        let topology = model.topology
        Task { [weak self] in
            let loaded = await Task.detached(priority: .utility) { SystemInfoReader.read(topology: topology) }.value
            self?.cachedSystemInfo = loaded
        }
        server.onClientActivity = { [weak self] in
            Task { @MainActor [weak self] in self?.noteClientActivity() }
        }
        server.onListenerFailure = { [weak self] error in
            Task { @MainActor [weak self] in
                // Turned off or started again in the meantime: nothing to report.
                guard let self, enabled, server.boundPort == nil else { return }
                listenerFailed(error)
            }
        }
        if enabled {
            startServer()
        }
    }

    func stop() {
        startTask?.cancel()
        startTask = nil
        retryTask?.cancel()
        retryTask = nil
        listenerFailures = 0
        server.stop()
        isRunning = false
        boundPort = nil
        releaseSamplingLease()
    }

    func rotateToken() {
        do {
            token = try CompanionToken.rotate(in: storageDirectory)
            server.updateToken(token)
            rebuildPairingLink()
            lastError = nil
        } catch {
            lastError = error.localizedDescription
        }
    }

    func regenerateCertificate() {
        refreshAvailableHosts()
        let hosts = availableHosts
        let dir = storageDirectory
        startTask?.cancel()
        startTask = Task { [weak self] in
            let result = await Task.detached(priority: .utility) { () -> Result<CompanionTLSIdentity, any Error> in
                Result {
                    let ips = hosts.filter { CompanionAddressPicker.isIPAddress($0) }
                    let names = hosts.filter { !CompanionAddressPicker.isIPAddress($0) }
                    return try CompanionTLSIdentity.regenerate(in: dir, hostNames: names, ipAddresses: ips)
                }
            }.value
            guard let self, !Task.isCancelled else { return }
            switch result {
            case let .success(identity):
                tlsIdentity = identity
                certificateFingerprint = identity.formattedFingerprint
                rebuildPairingLink()
                if enabled { restartServer() }
            case let .failure(error):
                lastError = error.localizedDescription
            }
        }
    }

    /// Reads the addresses to pair by. Done when the server starts and when its
    /// settings show, not at launch.
    func refreshAvailableHosts() {
        let interfaces = model?.snapshot?.network ?? []
        let hosts = CompanionAddressPicker.preferredHosts(from: interfaces)
        availableHosts = hosts
        if selectedHost.isEmpty || !hosts.contains(selectedHost) {
            selectedHost = hosts.first ?? "127.0.0.1"
        }
        rebuildPairingLink()
    }

    /// Generates (and caches) a crisp QR code image for the current pairing link.
    func qrImage(size: CGFloat = 200) -> NSImage? {
        guard !pairingURL.isEmpty else { return nil }
        if let cachedQR, cachedQR.url == pairingURL, cachedQR.size == size {
            return cachedQR.image
        }
        let filter = CIFilter.qrCodeGenerator()
        filter.message = Data(pairingURL.utf8)
        filter.correctionLevel = "M"
        guard let output = filter.outputImage else { return nil }
        let scale = max(1, floor(size / max(output.extent.width, 1)))
        let scaled = output.transformed(by: CGAffineTransform(scaleX: scale, y: scale))
        guard let cgImage = Self.qrContext.createCGImage(scaled, from: scaled.extent) else { return nil }
        let image = NSImage(cgImage: cgImage, size: NSSize(width: size, height: size))
        cachedQR = CachedQR(url: pairingURL, size: size, image: image)
        return image
    }

    // MARK: - Lifecycle

    private func syncServerState() {
        if enabled {
            startServer()
        } else {
            stop()
            lastError = nil
        }
    }

    private func restartServer() {
        stop()
        if enabled { startServer() }
    }

    /// The listener couldn't start, or stopped by itself. Says so, and tries
    /// again after a wait for as long as the server is meant to be on.
    private func listenerFailed(_ error: any Error) {
        isRunning = false
        boundPort = nil
        lastError = error.localizedDescription
        releaseSamplingLease()
        guard enabled else { return }
        let delay = CompanionListenerRetry.delay(attempt: listenerFailures)
        listenerFailures += 1
        retryTask?.cancel()
        retryTask = Task { [weak self] in
            try? await Task.sleep(for: .seconds(delay))
            guard let self, !Task.isCancelled, enabled, !isRunning else { return }
            startServer()
        }
    }

    private func startServer() {
        startTask?.cancel()
        // While retrying, the reason stays up until the listener is back.
        if listenerFailures == 0 { lastError = nil }
        refreshAvailableHosts()
        let dir = storageDirectory
        let targetPort = UInt16(min(max(port, 1024), 65535))
        let hosts = availableHosts

        startTask = Task { [weak self] in
            let prepared = await Task.detached(priority: .utility) { () -> Result<(String, CompanionTLSIdentity), any Error> in
                Result {
                    let tok = try CompanionToken.loadOrCreate(in: dir)
                    let ips = hosts.filter { CompanionAddressPicker.isIPAddress($0) }
                    let names = hosts.filter { !CompanionAddressPicker.isIPAddress($0) }
                    let identity = try CompanionTLSIdentity.loadOrCreate(in: dir, hostNames: names, ipAddresses: ips)
                    return (tok, identity)
                }
            }.value
            guard let self, !Task.isCancelled, self.enabled else { return }
            switch prepared {
            case let .failure(error):
                lastError = error.localizedDescription
                isRunning = false
            case let .success((tok, identity)):
                token = tok
                tlsIdentity = identity
                certificateFingerprint = identity.formattedFingerprint
                do {
                    let actualPort = try await server.start(
                        configuration: CompanionServerConfiguration(port: targetPort, token: tok, tlsIdentity: identity)
                    ) { [weak self] request in
                        guard let self else {
                            return .errorResponse(status: 500, message: "Companion store deallocated.")
                        }
                        return await self.route(request)
                    }
                    guard !Task.isCancelled else {
                        server.stop()
                        return
                    }
                    // Nil once it has failed again, which `listenerFailed` handles.
                    guard server.boundPort != nil else { return }
                    boundPort = Int(actualPort)
                    isRunning = true
                    lastError = nil
                    listenerFailures = 0
                    rebuildPairingLink()
                } catch {
                    // Whoever cancelled this start has already set the state.
                    guard !Task.isCancelled else { return }
                    listenerFailed(error)
                }
            }
        }
    }

    private func rebuildPairingLink() {
        guard !token.isEmpty else {
            pairingURL = ""
            return
        }
        let host = selectedHost.isEmpty ? (availableHosts.first ?? "127.0.0.1") : selectedHost
        let activePort = boundPort ?? port
        let link = CompanionPairingLink(
            host: host,
            port: activePort,
            token: token,
            certificateSHA256: tlsIdentity?.sha256Hex,
            isHTTPS: tlsIdentity != nil
        )
        pairingURL = link.urlString
    }

    /// Holds live sampling for 30 s from the latest request.
    func noteClientActivity() {
        lastClientSeen = Date()
        if !hasSamplingLease {
            hasSamplingLease = true
            model?.samplingDemand.add(.companion)
        }
        leaseTask?.cancel()
        leaseTask = Task { [weak self] in
            try? await Task.sleep(for: .seconds(30))
            guard let self, !Task.isCancelled else { return }
            self.releaseSamplingLease()
        }
    }

    private func releaseSamplingLease() {
        leaseTask?.cancel()
        leaseTask = nil
        if hasSamplingLease {
            hasSamplingLease = false
            model?.samplingDemand.remove(.companion)
        }
    }

    private static func defaultStorageDirectory() -> URL {
        let base = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first
            ?? FileManager.default.homeDirectoryForCurrentUser.appendingPathComponent("Library/Application Support")
        return base.appendingPathComponent("OpenTaskManager/Remote", isDirectory: true)
    }
}
