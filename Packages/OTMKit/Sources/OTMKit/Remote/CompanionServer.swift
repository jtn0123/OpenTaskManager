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
        let timeout: DispatchWorkItem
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

    private static let maxActiveConnections = 32
    private static let requestTimeoutSeconds = 15

    private let queue = DispatchQueue(label: "io.github.jtn0123.OpenTaskManager.companion")
    private let lock = NSLock()
    private var listener: NWListener?
    private var token: String = ""
    private var handler: Handler?
    private var activeConnections: [ObjectIdentifier: ActiveConnection] = [:]
    private var pendingStartResume: (@Sendable (Result<UInt16, any Error>) -> Void)?
    private var _boundPort: UInt16?
    private var _onClientActivity: (@Sendable () -> Void)?

    public var boundPort: UInt16? {
        lock.withLock { _boundPort }
    }

    public var onClientActivity: (@Sendable () -> Void)? {
        get { lock.withLock { _onClientActivity } }
        set { lock.withLock { _onClientActivity = newValue } }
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
                    guard let self else { return }
                    switch state {
                    case .ready:
                        let actualPort = listener.port?.rawValue ?? configuration.port
                        let resume = self.lock.withLock { () -> (@Sendable (Result<UInt16, any Error>) -> Void)? in
                            self._boundPort = actualPort
                            let cb = self.pendingStartResume
                            self.pendingStartResume = nil
                            return cb
                        }
                        resume?(.success(actualPort))
                    case let .failed(error):
                        let resume = self.takePendingStartResume()
                        self.stop()
                        resume?(.failure(error))
                    case .cancelled:
                        let resume = self.takePendingStartResume()
                        resume?(.failure(CompanionServerError.cancelled))
                    default:
                        break
                    }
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

    private func takePendingStartResume() -> (@Sendable (Result<UInt16, any Error>) -> Void)? {
        lock.withLock {
            let cb = pendingStartResume
            pendingStartResume = nil
            return cb
        }
    }

    private func accept(_ connection: NWConnection) {
        let id = ObjectIdentifier(connection)
        let timeout = DispatchWorkItem { [weak self] in
            self?.removeConnection(id)
            connection.cancel()
        }
        let accepted = lock.withLock { () -> Bool in
            guard activeConnections.count < Self.maxActiveConnections else { return false }
            activeConnections[id] = ActiveConnection(connection: connection, timeout: timeout)
            return true
        }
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
        context.activityCallback?()
        guard let routeHandler = context.routeHandler else {
            send(CompanionHTTPResponse.errorResponse(status: 500, message: "Companion server not ready."), on: connection)
            return
        }
        Task { [weak self] in
            let response = await routeHandler(request)
            self?.send(response, on: connection)
        }
    }

    private func send(_ response: CompanionHTTPResponse, on connection: NWConnection) {
        let id = ObjectIdentifier(connection)
        let wire = response.serialize()
        connection.send(content: wire, isComplete: true, completion: .contentProcessed { [weak self] _ in
            self?.removeConnection(id)
            connection.cancel()
        })
    }

    private func removeConnection(_ id: ObjectIdentifier) {
        let removed = lock.withLock { activeConnections.removeValue(forKey: id) }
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
