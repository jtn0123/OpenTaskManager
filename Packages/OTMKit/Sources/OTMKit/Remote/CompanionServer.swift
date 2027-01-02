import Foundation
import Network
import Security

public struct CompanionServerConfiguration: Sendable {
    public let port: UInt16
    public let token: String
    public let tlsIdentity: CompanionTLSIdentity?

    public init(port: UInt16, token: String, tlsIdentity: CompanionTLSIdentity?) {
        self.port = port
        self.token = token
        self.tlsIdentity = tlsIdentity
    }
}

/// Embedded HTTPS/HTTP listener backed by `Network.framework`.
/// Runs on its own dispatch queue and delegates authenticated requests to the supplied async handler.
public final class CompanionServer: @unchecked Sendable {
    public typealias Handler = @Sendable (CompanionHTTPRequest) async -> CompanionHTTPResponse

    private struct ActiveConnection {
        let connection: NWConnection
        var timeout: DispatchWorkItem
    }

    private struct StopSnapshot {
        let listener: NWListener?
        let connections: [ActiveConnection]
        let pendingResume: (@Sendable (Result<UInt16, any Error>) -> Void)?
    }

    private struct RequestContext {
        let expectedToken: String
        let routeHandler: Handler?
        let activityCallback: (@Sendable () -> Void)?
    }

    /// For the handshake and the whole request.
    private static let requestTimeoutSeconds = 8
    /// For the answer. Sampling a process takes up to 15 s on its own.
    private static let responseTimeoutSeconds = 20

    private let queue = DispatchQueue(label: "io.github.jtn0123.OpenTaskManager.companion")
    private let lock = NSLock()
    private var listener: NWListener?
    private var token: String = ""
    private var handler: Handler?
    private var activeConnections: [ObjectIdentifier: ActiveConnection] = [:]
    private var slots = CompanionConnectionSlots<ObjectIdentifier>()
    private var pendingStartResume: (@Sendable (Result<UInt16, any Error>) -> Void)?
    private var _boundPort: UInt16?
    private var _onClientActivity: (@Sendable () -> Void)?
    private var _onListenerFailure: (@Sendable (any Error) -> Void)?

    public var boundPort: UInt16? {
        lock.withLock { _boundPort }
    }

    public var onClientActivity: (@Sendable () -> Void)? {
        get { lock.withLock { _onClientActivity } }
        set { lock.withLock { _onClientActivity = newValue } }
    }

    /// Called when a listener that had started stops by itself. A failure to
    /// start is thrown from `start` instead.
    public var onListenerFailure: (@Sendable (any Error) -> Void)? {
        get { lock.withLock { _onListenerFailure } }
        set { lock.withLock { _onListenerFailure = newValue } }
    }

    public init() {}

    public func start(configuration: CompanionServerConfiguration, handler: @escaping Handler) async throws -> UInt16 {
        stop()

        let parameters: NWParameters
        if let tlsIdentity = configuration.tlsIdentity {
            let tlsOptions = NWProtocolTLS.Options()
            guard let secId = sec_identity_create(tlsIdentity.identity) else {
                throw CompanionServerError.tlsIdentityFailed
            }
            sec_protocol_options_set_local_identity(tlsOptions.securityProtocolOptions, secId)
            sec_protocol_options_set_min_tls_protocol_version(tlsOptions.securityProtocolOptions, .TLSv12)
            parameters = NWParameters(tls: tlsOptions, tcp: NWProtocolTCP.Options())
        } else {
            parameters = NWParameters.tcp
        }
        parameters.allowLocalEndpointReuse = true

        let listener: NWListener
        if configuration.port == 0 {
            listener = try NWListener(using: parameters)
        } else if let nwPort = NWEndpoint.Port(rawValue: configuration.port) {
            listener = try NWListener(using: parameters, on: nwPort)
        } else {
            throw CompanionServerError.invalidPort
        }

        lock.withLock {
            self.token = configuration.token
            self.handler = handler
            self.listener = listener
        }

        return try await withTaskCancellationHandler {
            try await withCheckedThrowingContinuation { continuation in
                lock.withLock {
                    pendingStartResume = { result in
                        continuation.resume(with: result)
                    }
                }
                listener.stateUpdateHandler = { [weak self] state in
                    // A replaced listener's last words mustn't stop the new one.
                    guard let self, lock.withLock({ self.listener === listener }) else { return }
                    listenerChanged(to: state, port: listener.port?.rawValue ?? configuration.port)
                }
                listener.newConnectionHandler = { [weak self] connection in
                    self?.accept(connection)
                }
                listener.start(queue: queue)
                if Task.isCancelled {
                    self.stop()
                }
            }
        } onCancel: { [weak self] in
            self?.stop()
        }
    }

    public func updateToken(_ newToken: String) {
        lock.withLock { token = newToken }
    }

    public func stop() {
        let snapshot = lock.withLock { () -> StopSnapshot in
            let current = StopSnapshot(
                listener: listener,
                connections: Array(activeConnections.values),
                pendingResume: pendingStartResume
            )
            listener = nil
            _boundPort = nil
            pendingStartResume = nil
            activeConnections.removeAll()
            slots.removeAll()
            return current
        }
        snapshot.listener?.stateUpdateHandler = nil
        snapshot.listener?.newConnectionHandler = nil
        snapshot.listener?.cancel()
        for entry in snapshot.connections {
            entry.timeout.cancel()
            entry.connection.cancel()
        }
        snapshot.pendingResume?(.failure(CompanionServerError.cancelled))
    }

    func listenerChanged(to state: NWListener.State, port: UInt16) {
        switch state {
        case .ready:
            lock.withLock { _boundPort = port }
            takePendingStartResume()?(.success(port))
        case let .failed(error):
            let resume = takePendingStartResume()
            let callback = onListenerFailure
            stop()
            if let resume {
                resume(.failure(error))
            } else {
                callback?(error)
            }
        case .cancelled:
            takePendingStartResume()?(.failure(CompanionServerError.cancelled))
        default:
            break
        }
    }

    private func takePendingStartResume() -> (@Sendable (Result<UInt16, any Error>) -> Void)? {
        lock.withLock {
            let cb = pendingStartResume
            pendingStartResume = nil
            return cb
        }
    }

    private func accept(_ connection: NWConnection) {
        let id = ObjectIdentifier(connection)
        let timeout = makeTimeout(for: connection)
        var replaced: ActiveConnection?
        let accepted = lock.withLock { () -> Bool in
            switch slots.admit(id, peer: Self.peer(of: connection)) {
            case .refused: return false
            case .admitted: break
            case let .replacing(older): replaced = activeConnections.removeValue(forKey: older)
            }
            activeConnections[id] = ActiveConnection(connection: connection, timeout: timeout)
            return true
        }
        replaced?.timeout.cancel()
        replaced?.connection.cancel()
        guard accepted else {
            connection.cancel()
            return
        }
        queue.asyncAfter(deadline: .now() + .seconds(Self.requestTimeoutSeconds), execute: timeout)
        connection.stateUpdateHandler = { [weak self] state in
            switch state {
            case .failed, .cancelled:
                self?.removeConnection(id)
            default:
                break
            }
        }
        connection.start(queue: queue)
        receiveLoop(connection: connection, buffer: Data())
    }

    private static func peer(of connection: NWConnection) -> String {
        guard case let .hostPort(host, _) = connection.endpoint else { return "\(connection.endpoint)" }
        return "\(host)"
    }

    private func makeTimeout(for connection: NWConnection) -> DispatchWorkItem {
        let id = ObjectIdentifier(connection)
        return DispatchWorkItem { [weak self] in
            self?.removeConnection(id)
            connection.cancel()
        }
    }

    /// An authorized request keeps its place, with its own time to be answered.
    private func beginServing(_ connection: NWConnection) {
        let id = ObjectIdentifier(connection)
        let timeout = makeTimeout(for: connection)
        let previous = lock.withLock { () -> DispatchWorkItem? in
            guard let waiting = activeConnections[id]?.timeout else { return nil }
            activeConnections[id]?.timeout = timeout
            slots.serve(id)
            return waiting
        }
        guard let previous else { return }
        previous.cancel()
        queue.asyncAfter(deadline: .now() + .seconds(Self.responseTimeoutSeconds), execute: timeout)
    }

    private func receiveLoop(connection: NWConnection, buffer: Data) {
        connection.receive(minimumIncompleteLength: 1, maximumLength: 65_536) { [weak self] data, _, isComplete, error in
            guard let self else {
                connection.cancel()
                return
            }
            if error != nil {
                connection.cancel()
                return
            }
            var updated = buffer
            if let data { updated.append(data) }

            switch CompanionHTTPParser.parse(updated) {
            case .incomplete:
                if isComplete || updated.count > CompanionAPI.maxRequestHeaderBytes + CompanionAPI.maxRequestBodyBytes {
                    let response = CompanionHTTPResponse.errorResponse(status: 400, message: "Incomplete request.")
                    self.send(response, on: connection)
                } else {
                    self.receiveLoop(connection: connection, buffer: updated)
                }
            case let .invalid(status, message):
                self.send(CompanionHTTPResponse.errorResponse(status: status, message: message), on: connection)
            case let .parsed(request):
                self.handle(request, on: connection)
            }
        }
    }

    private func handle(_ request: CompanionHTTPRequest, on connection: NWConnection) {
        let context = lock.withLock {
            RequestContext(expectedToken: token, routeHandler: handler, activityCallback: _onClientActivity)
        }
        guard CompanionAuth.matches(expected: context.expectedToken, presented: request.bearerToken) else {
            send(CompanionHTTPResponse.errorResponse(status: 401, message: "Invalid or missing companion token."), on: connection)
            return
        }
        beginServing(connection)
        context.activityCallback?()
        guard let routeHandler = context.routeHandler else {
            send(CompanionHTTPResponse.errorResponse(status: 500, message: "Companion server not ready."), on: connection)
            return
        }
        Task { [weak self] in
            let response = await routeHandler(request)
            self?.send(response, on: connection, acceptEncoding: request.headers["accept-encoding"])
        }
    }

    private func send(_ response: CompanionHTTPResponse, on connection: NWConnection, acceptEncoding: String? = nil) {
        let id = ObjectIdentifier(connection)
        let wire = response.serialize(acceptEncoding: acceptEncoding)
        connection.send(content: wire, isComplete: true, completion: .contentProcessed { [weak self] _ in
            self?.removeConnection(id)
            connection.cancel()
        })
    }

    private func removeConnection(_ id: ObjectIdentifier) {
        let removed = lock.withLock { () -> ActiveConnection? in
            slots.remove(id)
            return activeConnections.removeValue(forKey: id)
        }
        removed?.timeout.cancel()
    }
}

public enum CompanionServerError: Error, LocalizedError, Equatable {
    case invalidPort
    case cancelled
    case tlsIdentityFailed

    public var errorDescription: String? {
        switch self {
        case .invalidPort: "Choose a port between 1024 and 65535."
        case .cancelled: "Companion server was cancelled."
        case .tlsIdentityFailed: "Could not configure TLS identity for companion server."
        }
    }
}
