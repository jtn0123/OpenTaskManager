import CryptoKit
import Foundation
import Security

public struct CompanionPairingLink: Sendable, Equatable {
    public let urlString: String
    public let host: String
    public let port: Int
    public let token: String
    public let certificateSHA256: String?
    public let isHTTPS: Bool

    public init(host: String, port: Int, token: String, certificateSHA256: String?, isHTTPS: Bool = true) {
        self.host = host
        self.port = port
        self.token = token
        self.certificateSHA256 = certificateSHA256?.lowercased().replacingOccurrences(of: ":", with: "")
        self.isHTTPS = isHTTPS

        let scheme = isHTTPS ? "https" : "http"
        let formattedHost = host.contains(":") && !host.hasPrefix("[") ? "[\(host)]" : host
        var query = "t=\(Self.percentEncode(token))"
        if let sha = self.certificateSHA256, !sha.isEmpty {
            query += "&ca=\(sha)"
        }
        urlString = "\(scheme)://\(formattedHost):\(port)/?\(query)"
    }

    /// Formats a 64-character hex SHA-256 into colon-separated pairs for human comparison.
    public static func formattedFingerprint(_ hex: String) -> String {
        let clean = hex.uppercased().replacingOccurrences(of: ":", with: "")
        var pairs: [String] = []
        var index = clean.startIndex
        while index < clean.endIndex {
            let next = clean.index(index, offsetBy: 2, limitedBy: clean.endIndex) ?? clean.endIndex
            pairs.append(String(clean[index..<next]))
            index = next
        }
        return pairs.joined(separator: ":")
    }

    private static func percentEncode(_ value: String) -> String {
        var allowed = CharacterSet.alphanumerics
        allowed.insert(charactersIn: "-._~")
        return value.addingPercentEncoding(withAllowedCharacters: allowed) ?? value
    }
}

public enum CompanionToken {
    /// Generates a 32-byte URL-safe random token using the system CSPRNG.
    public static func generate() -> String {
        var rng = SystemRandomNumberGenerator()
        var bytes = [UInt8](repeating: 0, count: 32)
        for index in bytes.indices {
            bytes[index] = UInt8.random(in: 0...255, using: &rng)
        }
        return Data(bytes).base64EncodedString()
            .replacingOccurrences(of: "+", with: "-")
            .replacingOccurrences(of: "/", with: "_")
            .replacingOccurrences(of: "=", with: "")
    }

    /// Loads or creates the persisted companion token with owner-only `0600` permissions.
    public static func loadOrCreate(in directory: URL) throws -> String {
        try ensureSecureDirectory(directory)
        let url = directory.appendingPathComponent("companion-token")
        if let existing = try? String(contentsOf: url, encoding: .utf8)
            .trimmingCharacters(in: .whitespacesAndNewlines),
           existing.count >= 24 {
            return existing
        }
        return try rotate(in: directory)
    }

    @discardableResult
    public static func rotate(in directory: URL) throws -> String {
        try ensureSecureDirectory(directory)
        let url = directory.appendingPathComponent("companion-token")
        let token = generate()
        try writeSecureFile(Data(token.utf8), to: url)
        return token
    }

    static func ensureSecureDirectory(_ directory: URL) throws {
        try FileManager.default.createDirectory(
            at: directory,
            withIntermediateDirectories: true,
            attributes: [.posixPermissions: 0o700]
        )
        try? FileManager.default.setAttributes([.posixPermissions: 0o700], ofItemAtPath: directory.path)
    }

    static func writeSecureFile(_ data: Data, to url: URL) throws {
        try data.write(to: url, options: .atomic)
        try FileManager.default.setAttributes([.posixPermissions: 0o600], ofItemAtPath: url.path)
    }
}

public enum CompanionTLSError: Error, LocalizedError, Equatable {
    case openSSLFailed(String)
    case missingCertificate
    case importFailed(OSStatus)
    case missingIdentity

    public var errorDescription: String? {
        switch self {
        case let .openSSLFailed(detail): "Could not generate TLS certificate: \(detail)"
        case .missingCertificate: "TLS certificate file is missing."
        case let .importFailed(status): "Could not load TLS identity (OSStatus \(status))."
        case .missingIdentity: "Loaded PKCS#12 bundle did not contain a TLS identity."
        }
    }
}

/// Manages a self-signed TLS identity stored with `0600` permissions in Application Support.
public struct CompanionTLSIdentity: @unchecked Sendable {
    public let identity: SecIdentity
    public let certificateDER: Data
    public let sha256Hex: String

    public var formattedFingerprint: String {
        CompanionPairingLink.formattedFingerprint(sha256Hex)
    }

    public static func loadOrCreate(in directory: URL, hostNames: [String] = [], ipAddresses: [String] = []) throws -> CompanionTLSIdentity {
        try CompanionToken.ensureSecureDirectory(directory)
        let p12URL = directory.appendingPathComponent("companion-identity.p12")
        let passURL = directory.appendingPathComponent("companion-p12.pass")

        if FileManager.default.fileExists(atPath: p12URL.path),
           let pass = try? String(contentsOf: passURL, encoding: .utf8).trimmingCharacters(in: .whitespacesAndNewlines),
           !pass.isEmpty,
           let loaded = try? load(p12URL: p12URL, passphrase: pass) {
            return loaded
        }
        return try regenerate(in: directory, hostNames: hostNames, ipAddresses: ipAddresses)
    }

    public static func regenerate(in directory: URL, hostNames: [String] = [], ipAddresses: [String] = []) throws -> CompanionTLSIdentity {
        try CompanionToken.ensureSecureDirectory(directory)
        let keyURL = directory.appendingPathComponent("companion-key.pem")
        let pemURL = directory.appendingPathComponent("companion-cert.pem")
        let certURL = directory.appendingPathComponent("companion-cert.der")
        let p12URL = directory.appendingPathComponent("companion-identity.p12")
        let passURL = directory.appendingPathComponent("companion-p12.pass")
        defer {
            try? FileManager.default.removeItem(at: keyURL)
            try? FileManager.default.removeItem(at: pemURL)
        }

        let passphrase = CompanionToken.generate()
        try CompanionToken.writeSecureFile(Data((passphrase + "\n").utf8), to: passURL)
        let sanEntries = buildSANList(hostNames: hostNames, ipAddresses: ipAddresses)

        let reqResult = CommandRunner.execute(
            "/usr/bin/openssl",
            [
                "req", "-x509", "-newkey", "rsa:2048",
                "-nodes", "-days", "825",
                "-subj", "/CN=OpenTaskManager",
                "-addext", "subjectAltName=\(sanEntries)",
                "-addext", "keyUsage=digitalSignature,keyEncipherment",
                "-addext", "extendedKeyUsage=serverAuth",
                "-keyout", keyURL.path,
                "-out", pemURL.path,
            ],
            capture: .both,
            timeout: 10
        )
        guard let reqResult, reqResult.status == 0 else {
            throw CompanionTLSError.openSSLFailed(reqResult?.text ?? "openssl req failed")
        }
        try? FileManager.default.setAttributes([.posixPermissions: 0o600], ofItemAtPath: keyURL.path)

        let p12Result = CommandRunner.execute(
            "/usr/bin/openssl",
            [
                "pkcs12", "-export",
                "-keypbe", "PBE-SHA1-3DES",
                "-certpbe", "PBE-SHA1-3DES",
                "-macalg", "sha1",
                "-inkey", keyURL.path,
                "-in", pemURL.path,
                "-out", p12URL.path,
                "-passout", "file:\(passURL.path)",
            ],
            capture: .both,
            timeout: 5
        )
        guard let p12Result, p12Result.status == 0 else {
            throw CompanionTLSError.openSSLFailed(p12Result?.text ?? "openssl pkcs12 failed")
        }

        try? FileManager.default.setAttributes([.posixPermissions: 0o600], ofItemAtPath: p12URL.path)
        let loaded = try load(p12URL: p12URL, passphrase: passphrase)
        try? CompanionToken.writeSecureFile(loaded.certificateDER, to: certURL)
        return loaded
    }

    private static let hexDigits = Array("0123456789abcdef")

    public static func sha256Hex(of der: Data) -> String {
        var result = ""
        result.reserveCapacity(64)
        for byte in SHA256.hash(data: der) {
            result.append(hexDigits[Int(byte >> 4)])
            result.append(hexDigits[Int(byte & 0x0F)])
        }
        return result
    }

    private static func load(p12URL: URL, passphrase: String) throws -> CompanionTLSIdentity {
        let p12Data = try Data(contentsOf: p12URL)
        var rawItems: CFArray?
        var options: [String: Any] = [kSecImportExportPassphrase as String: passphrase]
        // The identity's own file is its store. Without this, every launch adds
        // or finds a copy in the login keychain. macOS 14 has no such option.
        if #available(macOS 15, *) { options[kSecImportToMemoryOnly as String] = true }
        let status = unsafe SecPKCS12Import(p12Data as CFData, options as CFDictionary, &rawItems)
        guard status == errSecSuccess else {
            throw CompanionTLSError.importFailed(status)
        }
        guard let items = rawItems as? [[String: Any]],
              let first = items.first,
              let secValue = first[kSecImportItemIdentity as String],
              CFGetTypeID(secValue as CFTypeRef) == SecIdentityGetTypeID() else {
            throw CompanionTLSError.missingIdentity
        }
        // CoreFoundation type ID verified against SecIdentityGetTypeID() directly above.
        let identity = unsafe unsafeBitCast(secValue as CFTypeRef, to: SecIdentity.self)
        var certificate: SecCertificate?
        // SecIdentityCopyCertificate writes a retained SecCertificate into our local stack slot.
        let certStatus = unsafe SecIdentityCopyCertificate(identity, &certificate)
        guard certStatus == errSecSuccess, let certificate else {
            throw CompanionTLSError.missingCertificate
        }
        let certDER = SecCertificateCopyData(certificate) as Data
        return CompanionTLSIdentity(identity: identity, certificateDER: certDER, sha256Hex: sha256Hex(of: certDER))
    }

    private static func buildSANList(hostNames: [String], ipAddresses: [String]) -> String {
        var dnsNames = ["localhost"]
        let localHost = HostName.network()
        if !localHost.isEmpty { dnsNames.append(localHost) }
        dnsNames.append(contentsOf: hostNames)

        var ips = ["127.0.0.1", "::1"]
        ips.append(contentsOf: ipAddresses)

        let uniqueDNS = Array(NSOrderedSet(array: dnsNames.filter { !$0.isEmpty })).compactMap { $0 as? String }
        let uniqueIPs = Array(NSOrderedSet(array: ips.filter { !$0.isEmpty })).compactMap { $0 as? String }
        return (uniqueDNS.map { "DNS:\($0)" } + uniqueIPs.map { "IP:\($0)" }).joined(separator: ",")
    }
}

public enum CompanionAddressPicker {
    /// Picks the best reachable LAN address from sampled network interfaces (prefers Wi-Fi/Ethernet IPv4).
    public static func preferredHosts(from interfaces: [NetworkInterfaceSample], hostName: String = HostName.network()) -> [String] {
        var candidates: [String] = []
        let ranked = interfaces
            .filter { $0.isUp && $0.kind != .loopback }
            .sorted { left, right in
                priority(left.kind) < priority(right.kind)
            }
        for iface in ranked {
            for address in iface.addresses where isUsableIPv4(address) && !candidates.contains(address) {
                candidates.append(address)
            }
        }
        if !hostName.isEmpty, !candidates.contains(hostName) {
            candidates.append(hostName)
        }
        if candidates.isEmpty {
            candidates.append("127.0.0.1")
        }
        return candidates
    }

    private static func priority(_ kind: NetworkInterfaceKind) -> Int {
        switch kind {
        case .ethernet: 0
        case .wifi: 1
        case .vpn: 2
        case .bridge: 3
        case .cellular: 4
        case .other: 5
        case .loopback: 6
        }
    }

    /// Returns true if `value` is a literal IPv4 or IPv6 address (and not a hostname/FQDN).
    public static func isIPAddress(_ value: String) -> Bool {
        let trimmed = value.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return false }
        let parts = trimmed.split(separator: ".", omittingEmptySubsequences: false)
        if parts.count == 4, parts.allSatisfy({ UInt8($0) != nil }) {
            return true
        }
        let unbracketed = trimmed.hasPrefix("[") && trimmed.hasSuffix("]")
            ? String(trimmed.dropFirst().dropLast())
            : trimmed
        let bare = unbracketed.split(separator: "%", maxSplits: 1).first.map(String.init) ?? unbracketed
        guard bare.contains(":") else { return false }
        return bare.allSatisfy { $0.isHexDigit || $0 == ":" || $0 == "." }
    }

    private static func isUsableIPv4(_ address: String) -> Bool {
        let parts = address.split(separator: ".", omittingEmptySubsequences: false)
        guard parts.count == 4, parts.allSatisfy({ UInt8($0) != nil }) else { return false }
        return !address.hasPrefix("127.") && !address.hasPrefix("169.254.")
    }
}

public enum CompanionProcessSampler {
    /// Captures a bounded `/usr/bin/sample` text trace for `pid` on a background thread.
    public static func capture(pid: Int32, durationSeconds: Int, maxCharacters: Int = 64_000) -> Result<String, CompanionSampleError> {
        let clamped = min(max(durationSeconds, 1), 5)
        let tempFile = FileManager.default.temporaryDirectory
            .appendingPathComponent("otm-remote-sample-\(pid)-\(UUID().uuidString).txt")
        defer { try? FileManager.default.removeItem(at: tempFile) }

        let result = CommandRunner.execute(
            "/usr/bin/sample",
            [String(pid), String(clamped), "-file", tempFile.path],
            capture: .both,
            timeout: TimeInterval(clamped + 10)
        )
        guard let result, result.status == 0,
              let text = try? String(contentsOf: tempFile, encoding: .utf8) else {
            let detail = result?.text.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            return .failure(CompanionSampleError(message: detail.isEmpty ? "Could not sample PID \(pid)." : detail))
        }
        let trimmed = text.count > maxCharacters ? String(text.prefix(maxCharacters)) + "\n… (truncated)" : text
        return .success(trimmed)
    }
}

public struct CompanionSampleError: Error, Sendable {
    public let message: String

    public init(message: String) {
        self.message = message
    }
}
