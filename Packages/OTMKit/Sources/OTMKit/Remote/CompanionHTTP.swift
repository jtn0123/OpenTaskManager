import Foundation

public struct CompanionHTTPRequest: Sendable, Equatable {
    public let method: String
    public let path: String
    public let query: [String: String]
    public let headers: [String: String]
    public let body: Data

    public init(method: String, path: String, query: [String: String] = [:],
                headers: [String: String] = [:], body: Data = Data()) {
        self.method = method
        self.path = path
        self.query = query
        self.headers = headers
        self.body = body
    }

    /// Reads the bearer token from `Authorization: Bearer ...` or `?t=...`.
    public var bearerToken: String? {
        if let auth = headers["authorization"] {
            let prefix = "bearer "
            if auth.lowercased().hasPrefix(prefix) {
                let value = String(auth.dropFirst(prefix.count)).trimmingCharacters(in: .whitespaces)
                if !value.isEmpty { return value }
            }
        }
        return query["t"]
    }
}

public struct CompanionHTTPResponse: Sendable, Equatable {
    public let status: Int
    public let reason: String
    public let contentType: String
    public let body: Data

    public init(status: Int, reason: String? = nil, contentType: String = "application/json; charset=utf-8", body: Data) {
        self.status = status
        self.reason = reason ?? Self.defaultReason(for: status)
        self.contentType = contentType
        self.body = body
    }

    public static func json<T: Encodable>(_ value: T, status: Int = 200) -> CompanionHTTPResponse {
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.sortedKeys]
        do {
            let data = try encoder.encode(value)
            return CompanionHTTPResponse(status: status, body: data)
        } catch {
            return errorResponse(status: 500, message: "Failed to encode response.")
        }
    }

    public static func errorResponse(status: Int, message: String) -> CompanionHTTPResponse {
        let payload = CompanionActionResponse(ok: false, message: message)
        let data = (try? JSONEncoder().encode(payload)) ?? Data("{\"ok\":false,\"message\":\"Error\"}".utf8)
        return CompanionHTTPResponse(status: status, body: data)
    }

    public func serialize(acceptEncoding: String? = nil) -> Data {
        let compressed = body.count > 1_024 && Self.acceptsGzip(acceptEncoding) ? CompanionGzip.compress(body) : nil
        let gzip = compressed.flatMap { $0.count < body.count ? $0 : nil }
        let payload = gzip ?? body
        var header = "HTTP/1.1 \(status) \(reason)\r\n"
        header += "Content-Type: \(contentType)\r\n"
        header += "Content-Length: \(payload.count)\r\n"
        if gzip != nil {
            header += "Content-Encoding: gzip\r\n"
            header += "Vary: Accept-Encoding\r\n"
        }
        header += "Cache-Control: no-store\r\n"
        header += "Connection: close\r\n\r\n"
        var data = Data(header.utf8)
        data.append(payload)
        return data
    }

    private static func acceptsGzip(_ header: String?) -> Bool {
        guard let header else { return false }
        var gzip: Bool?
        var wildcard: Bool?
        for entry in header.split(separator: ",") {
            let parts = entry.split(separator: ";", omittingEmptySubsequences: false)
            let coding = parts[0].trimmingCharacters(in: .whitespaces).lowercased()
            guard coding == "gzip" || coding == "*" else { continue }
            let allowed = quality(parts.dropFirst()) > 0
            if coding == "gzip" {
                gzip = (gzip ?? true) && allowed
            } else {
                wildcard = (wildcard ?? true) && allowed
            }
        }
        return gzip ?? wildcard ?? false
    }

    private static func quality(_ parameters: ArraySlice<Substring>) -> Double {
        guard !parameters.isEmpty else { return 1 }
        guard parameters.count == 1, let parameter = parameters.first else { return 0 }
        let pair = parameter.split(separator: "=", maxSplits: 1, omittingEmptySubsequences: false)
        guard pair.count == 2, pair[0].trimmingCharacters(in: .whitespaces).lowercased() == "q" else { return 0 }
        let value = pair[1].trimmingCharacters(in: .whitespaces)
        let digits = value.split(separator: ".", omittingEmptySubsequences: false)
        guard digits.count <= 2, digits[0] == "0" || digits[0] == "1" else { return 0 }
        if digits.count == 2 {
            guard digits[1].count <= 3,
                  digits[1].allSatisfy({ $0 >= "0" && $0 <= "9" }),
                  digits[0] != "1" || digits[1].allSatisfy({ $0 == "0" }) else { return 0 }
        }
        return Double(value) ?? 0
    }

    private static func defaultReason(for status: Int) -> String {
        switch status {
        case 200: "OK"
        case 202: "Accepted"
        case 400: "Bad Request"
        case 401: "Unauthorized"
        case 403: "Forbidden"
        case 404: "Not Found"
        case 405: "Method Not Allowed"
        case 409: "Conflict"
        case 413: "Payload Too Large"
        case 503: "Service Unavailable"
        default: "Internal Server Error"
        }
    }
}

public enum CompanionHTTPParseResult: Sendable, Equatable {
    case incomplete
    case parsed(CompanionHTTPRequest)
    case invalid(status: Int, message: String)
}

public enum CompanionHTTPParser {
    private static let headerTerminator = Data("\r\n\r\n".utf8)

    public static func parse(_ buffer: Data) -> CompanionHTTPParseResult {
        guard let range = buffer.range(of: headerTerminator) else {
            if buffer.count > CompanionAPI.maxRequestHeaderBytes {
                return .invalid(status: 413, message: "Request headers too large.")
            }
            return .incomplete
        }
        let headerBytes = buffer[..<range.lowerBound]
        if headerBytes.count > CompanionAPI.maxRequestHeaderBytes {
            return .invalid(status: 413, message: "Request headers too large.")
        }
        guard let headerText = String(data: headerBytes, encoding: .utf8) else {
            return .invalid(status: 400, message: "Invalid header encoding.")
        }
        let lines = headerText.components(separatedBy: "\r\n")
        guard let requestLine = lines.first else {
            return .invalid(status: 400, message: "Missing request line.")
        }
        let parts = requestLine.split(separator: " ", omittingEmptySubsequences: false)
        guard parts.count == 3, parts[2].hasPrefix("HTTP/1.") else {
            return .invalid(status: 400, message: "Malformed HTTP request line.")
        }
        let method = String(parts[0]).uppercased()
        let rawTarget = String(parts[1])
        let (path, query) = splitTarget(rawTarget)

        var headers: [String: String] = [:]
        for line in lines.dropFirst() where !line.isEmpty {
            guard let colon = line.firstIndex(of: ":") else {
                return .invalid(status: 400, message: "Malformed header.")
            }
            let key = line[..<colon].trimmingCharacters(in: .whitespaces).lowercased()
            let value = line[line.index(after: colon)...].trimmingCharacters(in: .whitespaces)
            if key == "accept-encoding", let previous = headers[key] {
                headers[key] = previous + "," + value
            } else {
                headers[key] = value
            }
        }

        let contentLength: Int
        if let rawLength = headers["content-length"] {
            guard let parsed = Int(rawLength), parsed >= 0 else {
                return .invalid(status: 400, message: "Invalid Content-Length.")
            }
            if parsed > CompanionAPI.maxRequestBodyBytes {
                return .invalid(status: 413, message: "Request body too large.")
            }
            contentLength = parsed
        } else {
            contentLength = 0
        }

        let bodyStart = range.upperBound
        let availableBody = buffer.endIndex - bodyStart
        if availableBody < contentLength {
            return .incomplete
        }
        let body = contentLength == 0 ? Data() : Data(buffer[bodyStart..<(bodyStart + contentLength)])
        return .parsed(CompanionHTTPRequest(method: method, path: path, query: query, headers: headers, body: body))
    }

    private static func splitTarget(_ target: String) -> (String, [String: String]) {
        guard let components = URLComponents(string: "http://localhost" + (target.hasPrefix("/") ? target : "/\(target)")) else {
            return (target, [:])
        }
        var query: [String: String] = [:]
        for item in components.queryItems ?? [] {
            query[item.name] = item.value ?? ""
        }
        return (components.path, query)
    }
}

public enum CompanionAuth {
    /// Constant-time comparison so timing doesn't leak token bytes.
    public static func matches(expected: String, presented: String?) -> Bool {
        guard !expected.isEmpty, let presented, !presented.isEmpty else { return false }
        let lhs = Array(expected.utf8)
        let rhs = Array(presented.utf8)
        var diff = lhs.count ^ rhs.count
        let count = max(lhs.count, rhs.count)
        for index in 0..<count {
            let left = index < lhs.count ? lhs[index] : 0
            let right = index < rhs.count ? rhs[index] : 0
            diff |= Int(left ^ right)
        }
        return diff == 0
    }
}
