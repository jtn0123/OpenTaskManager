import Foundation
import SystemConfiguration

/// This Mac's names as its own configuration has them, asking no name server.
/// `ProcessInfo.hostName` and `Host.current()` look the Mac's addresses up in
/// DNS, which can wait half a minute on a network that doesn't answer.
public enum HostName {
    /// What others on the network reach it by: "Studio.local", or the
    /// kernel's host name where no Bonjour name is set.
    public static func network() -> String {
        choose(bonjour: SCDynamicStoreCopyLocalHostName(nil) as String?, kernel: Sysctl.string("kern.hostname"))
    }

    /// The name people gave it: "Studio in the den".
    public static func computer() -> String {
        guard let name = SCDynamicStoreCopyComputerName(nil, nil) as String?, !name.isEmpty else { return network() }
        return name
    }

    static func choose(bonjour: String?, kernel: String?) -> String {
        if let bonjour, !bonjour.isEmpty { return bonjour + ".local" }
        return kernel ?? ""
    }
}
