import Foundation
import Network
import Testing
import zlib
@testable import OTMKit

@Suite struct CompanionCompressionTests {
    private static let body = Data(String(repeating: "{\"name\":\"Example Process 🛠\",\"cpuPercent\":2.5},", count: 4_000).utf8)

    @Test(arguments: [
        "gzip", "GZip", "br, gzip, deflate", " gzip ; q=0.125 ", "br;q=1, GZIP;Q=1.000",
        "*", "br, *;q=0.2", "*;q=0, gzip;q=1", "gzip;q=1, *;q=0",
    ])
    func acceptedEncodingsHaveAnExactGzipBody(encoding: String) throws {
        let wire = CompanionHTTPResponse(status: 200, body: Self.body).serialize(acceptEncoding: encoding)
        let (header, payload) = try Self.split(wire)
        #expect(header.contains("Content-Encoding: gzip\r\n"))
        #expect(header.contains("Vary: Accept-Encoding\r\n"))
        #expect(header.contains("Content-Length: \(payload.count)\r\n"))
        #expect(header.hasSuffix("Connection: close\r\n\r\n"))
        #expect(payload.count < Self.body.count)
        #expect(payload.prefix(3) == Data([0x1f, 0x8b, 0x08]))
        #expect(try Self.inflate(payload, expectedSize: Self.body.count) == Self.body)
    }

    @Test(arguments: [
        nil, "", "identity", "br", "xgzip", "gzip2", "gzip;q=0", "gzip;q=0.0", "gzip;q=0.000",
        "br, GZIP ; Q = 0.00", "*;q=0", "gzip;q=0, *", "*;q=1, gzip;q=0.000",
        "gzip;q=-1", "gzip;q=1.1", "gzip;q=NaN", "gzip;q=1e-3", "gzip;q=", "gzip;q=0.0001",
        "gzip;q=0;q=1", "gzip;q=0, gzip;q=1",
    ] as [String?])
    func refusedOrMissingEncodingsStayByteForBytePlain(encoding: String?) throws {
        let response = CompanionHTTPResponse(status: 200, body: Self.body)
        let wire = response.serialize(acceptEncoding: encoding)
        #expect(wire == response.serialize())
        let (header, payload) = try Self.split(wire)
        #expect(payload == Self.body)
        #expect(header.contains("Content-Length: \(Self.body.count)\r\n"))
        #expect(!header.contains("Content-Encoding:"))
    }

    @Test(arguments: [0, 1, 1_024])
    func smallRepliesStayPlain(count: Int) {
        let response = CompanionHTTPResponse(status: 200, body: Data(repeating: 65, count: count))
        #expect(response.serialize(acceptEncoding: "gzip") == response.serialize())
    }

    @Test func anUnhelpfulCompressionStaysPlain() throws {
        let body = Self.noise(count: 262_144)
        let compressed = try #require(CompanionGzip.compress(body))
        #expect(compressed.count > body.count)
        #expect(try Self.inflate(compressed, expectedSize: body.count) == body)
        let response = CompanionHTTPResponse(status: 200, body: body)
        #expect(response.serialize(acceptEncoding: "gzip") == response.serialize())
    }

    @Test(arguments: [0, 1, 65_535, 65_536, 65_537, 1_048_576])
    func gzipHandlesEmptyAndMultipleInputChunks(count: Int) throws {
        let body = Data(repeating: 65, count: count)
        let compressed = try #require(CompanionGzip.compress(body))
        #expect(try Self.inflate(compressed, expectedSize: count) == body)
    }

    @Test func gzipInitializationFailureReturnsNil() {
        #expect(CompanionGzip.compress(Self.body, level: 100) == nil)
    }

    @Test(arguments: ["gzip;q=0\r\nAccept-Encoding: *", "*\r\nAccept-Encoding: gzip;q=0"])
    func repeatedHeaderLinesKeepAnExplicitGzipRefusal(encoding: String) throws {
        let raw = "GET / HTTP/1.1\r\nAccept-Encoding: \(encoding)\r\n\r\n"
        guard case let .parsed(request) = CompanionHTTPParser.parse(Data(raw.utf8)) else {
            Issue.record("Expected a parsed request")
            return
        }
        let response = CompanionHTTPResponse(status: 200, body: Self.body)
        #expect(response.serialize(acceptEncoding: request.headers["accept-encoding"]) == response.serialize())
    }

    @Test(arguments: [nil, "gzip", "identity", "gzip;q=0", "br, GZIP;q=0.5", "*;q=0, gzip"] as [String?])
    func loopbackNegotiatesTheWireEncoding(encoding: String?) async throws {
        let server = CompanionServer()
        let port = try await server.start(configuration: .init(port: 0, token: "test-token", tlsIdentity: nil)) { _ in
            CompanionHTTPResponse(status: 200, body: Self.body)
        }
        defer { server.stop() }
        var request = "GET /api/v1/processes HTTP/1.1\r\nHost: localhost\r\nAuthorization: Bearer test-token\r\n"
        if let encoding { request += "aCcEpT-EnCoDiNg: \(encoding)\r\n" }
        request += "\r\n"
        let wire = try await Self.roundTrip(request, port: port)
        let (header, payload) = try Self.split(wire)
        #expect(header.hasPrefix("HTTP/1.1 200 OK\r\n"))
        #expect(header.contains("Content-Length: \(payload.count)\r\n"))
        #expect(header.hasSuffix("Connection: close\r\n\r\n"))
        if let encoding, encoding != "identity", encoding != "gzip;q=0" {
            #expect(header.contains("Content-Encoding: gzip\r\n"))
            #expect(header.contains("Vary: Accept-Encoding\r\n"))
            #expect(try Self.inflate(payload, expectedSize: Self.body.count) == Self.body)
        } else {
            #expect(wire == CompanionHTTPResponse(status: 200, body: Self.body).serialize())
        }
    }

    @Test(arguments: [
        "GET / HTTP/1.1\r\nAccept-Encoding: gzip\r\n\r\n",
        "invalid\r\nAccept-Encoding: gzip\r\n\r\n",
        "POST / HTTP/1.1\r\nAccept-Encoding: gzip\r\nContent-Length: 9999999\r\n\r\n",
    ])
    func unauthorizedAndUnparsedRequestsStayPlain(request: String) async throws {
        let server = CompanionServer()
        let port = try await server.start(configuration: .init(port: 0, token: "test-token", tlsIdentity: nil)) { _ in
            Issue.record("Unauthorized or unparsed request reached the handler")
            return CompanionHTTPResponse(status: 200, body: Self.body)
        }
        defer { server.stop() }
        let (header, payload) = try Self.split(await Self.roundTrip(request, port: port))
        let status = request.hasPrefix("invalid") ? 400 : request.hasPrefix("POST") ? 413 : 401
        #expect(header.hasPrefix("HTTP/1.1 \(status) "))
        #expect(!header.contains("Content-Encoding:"))
        #expect(header.contains("Content-Length: \(payload.count)\r\n"))
        #expect(try JSONDecoder().decode(CompanionActionResponse.self, from: payload).ok == false)
    }

    private static func split(_ wire: Data) throws -> (String, Data) {
        let separator = try #require(wire.range(of: Data("\r\n\r\n".utf8)))
        let header = try #require(String(data: wire[..<separator.upperBound], encoding: .utf8))
        return (header, Data(wire[separator.upperBound...]))
    }

    private static func noise(count: Int) -> Data {
        var state: UInt64 = 42
        return Data((0..<count).map { _ in
            state = state &* 6_364_136_223_846_793_005 &+ 1
            return UInt8(truncatingIfNeeded: state >> 32)
        })
    }

    private static func inflate(_ data: Data, expectedSize: Int) throws -> Data {
        // Independent gzip decoder: one output buffer also leaves room to finish an empty stream.
        var stream = unsafe z_stream()
        let initialized = unsafe inflateInit2_(&stream, 31, ZLIB_VERSION, Int32(MemoryLayout<z_stream>.size))
        try #require(initialized == Z_OK)
        defer { _ = unsafe inflateEnd(&stream) }
        var output = [UInt8](repeating: 0, count: expectedSize + 1)
        let status = data.withUnsafeBytes { source in
            output.withUnsafeMutableBufferPointer { destination in
                // Both byte-aligned buffers outlive inflate, with their exact sizes in avail_in/out.
                unsafe stream.next_in = UnsafeMutablePointer(mutating: source.bindMemory(to: UInt8.self).baseAddress)
                stream.avail_in = uInt(source.count)
                stream.next_out = destination.baseAddress
                stream.avail_out = uInt(destination.count)
                let status = unsafe zlib.inflate(&stream, Z_FINISH)
                stream.next_in = nil
                stream.next_out = nil
                return status
            }
        }
        try #require(status == Z_STREAM_END)
        #expect(stream.avail_in == 0)
        #expect(Int(stream.total_out) == expectedSize)
        return Data(output.prefix(Int(stream.total_out)))
    }

    private static func roundTrip(_ request: String, port: UInt16) async throws -> Data {
        let endpoint = try #require(NWEndpoint.Port(rawValue: port))
        let connection = NWConnection(host: "127.0.0.1", port: endpoint, using: .tcp)
        defer { connection.cancel() }
        return try await withCheckedThrowingContinuation { continuation in
            connection.start(queue: DispatchQueue(label: "companion-compression-test"))
            connection.send(content: Data(request.utf8), completion: .contentProcessed { _ in })
            receive(connection, buffer: Data(), continuation: continuation)
        }
    }

    private static func receive(_ connection: NWConnection, buffer: Data, continuation: CheckedContinuation<Data, any Error>) {
        connection.receive(minimumIncompleteLength: 1, maximumLength: 65_536) { data, _, complete, error in
            if let error {
                continuation.resume(throwing: error)
                return
            }
            var buffer = buffer
            if let data { buffer.append(data) }
            if complete {
                continuation.resume(returning: buffer)
            } else {
                receive(connection, buffer: buffer, continuation: continuation)
            }
        }
    }
}
