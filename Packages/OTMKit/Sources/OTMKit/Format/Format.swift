import Foundation

/// Compact, allocation-light formatters for values that refresh every tick.
public enum Format {
    private static let byteUnits = ["B", "KB", "MB", "GB", "TB", "PB"]

    /// Binary-scaled sizes ("1.5 GB"), matching what Finder and Activity Monitor show for memory.
    public static func bytes(_ value: UInt64) -> String {
        bytes(Double(value))
    }

    public static func bytes(_ value: Double) -> String {
        guard value.isFinite, value >= 0 else { return "—" }
        var scaled = value
        var unit = 0
        while scaled >= 1024, unit < byteUnits.count - 1 {
            scaled /= 1024
            unit += 1
        }
        if unit == 0 { return "\(Int(scaled)) B" }
        let digits = scaled >= 100 ? 0 : scaled >= 10 ? 1 : 2
        return "\(fixed(scaled, digits)) \(byteUnits[unit])"
    }

    /// Sizes at a glance, for figures set large: "26.9 GB", "3.8 GB",
    /// "488 MB". One decimal from gigabytes up, where it says something, and
    /// under 10 of a smaller unit; three digits at most, 1,000 of a unit
    /// reading as one of the next. `trimsWhole` drops a decimal of zero,
    /// for sizes that are round by nature ("48 GB", "1 TB").
    public static func compactBytes(_ value: Double, trimsWhole: Bool = false) -> String {
        guard value.isFinite, value >= 0 else { return "—" }
        let (scaled, unit) = compactScale(value, from: 0)
        let whole = unit == 0 || scaled >= 99.95 || unit < 3 && scaled >= 9.95
        let digits = whole || trimsWhole && fixed(scaled, 1).hasSuffix(".0") ? 0 : 1
        return "\(fixed(scaled, digits)) \(byteUnits[unit])"
    }

    /// `value` in the first unit, from `unit` up, that holds it in three digits.
    static func compactScale(_ value: Double, from unit: Int) -> (scaled: Double, unit: Int) {
        var scaled = value
        for _ in 0..<unit { scaled /= 1024 }
        var unit = unit
        while scaled >= 999.5, unit < byteUnits.count - 1 {
            scaled /= 1024
            unit += 1
        }
        return (scaled, unit)
    }

    /// A rate as a figure and its unit, apart, for a readout that draws the
    /// figure in dots and the unit in type: "25.6" and "MB/s". Never under
    /// kilobytes, so an idle link reads "0.0 KB/s" and not "0 B/s" one
    /// second and "312 B/s" the next.
    public static func rateParts(_ bytesPerSecond: Double) -> (figure: String, unit: String) {
        guard bytesPerSecond.isFinite, bytesPerSecond >= 0 else { return ("—", "") }
        let (scaled, unit) = compactScale(bytesPerSecond, from: 1)
        return (fixed(scaled, scaled >= 99.95 ? 0 : 1), byteUnits[unit] + "/s")
    }

    /// A figure on its way to `target`, in the target's unit, whose name
    /// already stands beside it: from 900 KB/s to 2 MB/s it counts "0.9" to
    /// "2.0", never "900" of the new unit. `whole` leaves the decimal off
    /// from 10 up, where there's no room for it.
    public static func rateFigure(_ bytesPerSecond: Double, toward target: Double, whole: Bool = false) -> String {
        guard bytesPerSecond.isFinite, bytesPerSecond >= 0, target.isFinite, target >= 0 else { return "—" }
        let unit = compactScale(target, from: 1).unit
        let scaled = min(bytesPerSecond / pow(1024, Double(unit)), 999)
        return fixed(scaled, scaled >= (whole ? 9.95 : 99.95) ? 0 : 1)
    }

    /// One part of a rate beside the whole: "3.9" and " of 5.7 MB/s", both in
    /// the whole's unit. The two can be read a moment apart, so a part larger
    /// than its whole stands alone, in its own unit.
    public static func rateShare(_ part: Double, of whole: Double) -> (part: String, whole: String) {
        let alone = rateParts(part), inItsOwnUnit = (alone.figure, alone.unit.isEmpty ? "" : " " + alone.unit)
        guard part.isFinite, part >= 0, whole.isFinite, whole >= part else { return inItsOwnUnit }
        let (scaled, unit) = compactScale(whole, from: 1)
        let share = part / pow(1024, Double(unit)), digits = scaled >= 99.95 ? 0 : 1
        // "0 of 133 MB/s" would say it moved nothing.
        guard part == 0 || share > (digits == 0 ? 0.5 : 0.05) else { return inItsOwnUnit }
        return (fixed(share, digits), " of \(fixed(scaled, digits)) \(byteUnits[unit])/s")
    }

    public static func bytesPerSecond(_ value: Double) -> String {
        "\(bytes(value))/s"
    }

    /// Decimal bits per second ("12.4 Mbps"), the convention for network links.
    public static func bitsPerSecond(_ bytesPerSecond: Double) -> String {
        let bits = bytesPerSecond * 8
        guard bits.isFinite, bits >= 0 else { return "—" }
        let units = ["bps", "Kbps", "Mbps", "Gbps", "Tbps"]
        var scaled = bits
        var unit = 0
        while scaled >= 1000, unit < units.count - 1 {
            scaled /= 1000
            unit += 1
        }
        let digits = unit == 0 || scaled >= 100 ? 0 : 1
        return "\(fixed(scaled, digits)) \(units[unit])"
    }

    /// Formats a 0...1 fraction as a percentage.
    public static func percent(_ fraction: Double, digits: Int = 0) -> String {
        guard fraction.isFinite else { return "—" }
        return "\(fixed(fraction * 100, digits))%"
    }

    public static func watts(_ value: Double) -> String {
        guard value.isFinite else { return "—" }
        if value < 0.0005 { return "0 W" }
        if value < 1 { return "\(Int((value * 1000).rounded())) mW" }
        return "\(fixed(value, value >= 10 ? 1 : 2)) W"
    }

    /// "338 MHz", "4.51 GHz".
    public static func frequency(megahertz value: Double) -> String {
        guard value.isFinite, value >= 0 else { return "—" }
        if value.rounded() < 1000 { return "\(Int(value.rounded())) MHz" }
        return "\(fixed(value / 1000, 2)) GHz"
    }

    /// "3d 4h", "2h 05m", "4m 12s".
    public static func duration(_ seconds: TimeInterval) -> String {
        guard seconds.isFinite, seconds >= 0 else { return "—" }
        let total = Int(seconds)
        let days = total / 86_400, hours = total % 86_400 / 3600, minutes = total % 3600 / 60, secs = total % 60
        if days > 0 { return "\(days)d \(hours)h" }
        if hours > 0 { return "\(hours)h \(pad(minutes))m" }
        if minutes > 0 { return "\(minutes)m \(pad(secs))s" }
        return "\(secs)s"
    }

    /// "62 °C".
    public static func celsius(_ value: Double) -> String {
        value.isFinite ? "\(fixed(value, 0)) °C" : "—"
    }

    /// "1,357 rpm".
    public static func rpm(_ value: Double) -> String {
        value.isFinite ? "\(Int(value.rounded()).formatted()) rpm" : "—"
    }

    /// A graph's time span for its axis: "30 s", "5 min", "2 min 30 s", "1 h".
    public static func timeSpan(_ seconds: TimeInterval) -> String {
        guard seconds.isFinite, seconds >= 0 else { return "—" }
        if seconds < 10, seconds != seconds.rounded() { return "\(fixed(seconds, 1)) s" }
        let total = Int(seconds.rounded())
        if total < 60 { return "\(total) s" }
        if total < 3600 {
            let secs = total % 60
            return secs == 0 ? "\(total / 60) min" : "\(total / 60) min \(secs) s"
        }
        let minutes = total % 3600 / 60
        return minutes == 0 ? "\(total / 3600) h" : "\(total / 3600) h \(minutes) min"
    }

    /// A length of time rounded for reading at a glance: "45 s", "17 min",
    /// "5 h 40 min", "2 days 3 h".
    public static func roughDuration(_ seconds: TimeInterval) -> String {
        guard seconds.isFinite, seconds >= 0 else { return "—" }
        let whole = Int(seconds.rounded())
        if whole < 60 { return "\(whole) s" }
        let minutes = Int((seconds / 60).rounded())
        if minutes < 60 { return "\(minutes) min" }
        if minutes < 24 * 60 {
            return minutes % 60 == 0 ? "\(minutes / 60) h" : "\(minutes / 60) h \(minutes % 60) min"
        }
        let hours = Int((seconds / 3600).rounded())
        let days = hours / 24 == 1 ? "1 day" : "\(hours / 24) days"
        return hours % 24 == 0 ? days : "\(days) \(hours % 24) h"
    }

    /// How long ago something happened, in one whole unit, for a label
    /// beside a saved result: "just now", "5 min ago", "2 h ago", "3 days ago".
    /// A time in the future (a clock set back) reads as just now.
    public static func ago(_ seconds: TimeInterval) -> String {
        guard seconds.isFinite else { return "—" }
        let whole = Int(max(seconds, 0))
        if whole < 60 { return "just now" }
        if whole < 3600 { return "\(whole / 60) min ago" }
        if whole < 86_400 { return "\(whole / 3600) h ago" }
        let days = whole / 86_400
        return days == 1 ? "1 day ago" : "\(days) days ago"
    }

    /// CPU time as `h:mm:ss.cc`, the way `ps` and Activity Monitor show it.
    public static func cpuTime(_ seconds: Double) -> String {
        guard seconds.isFinite, seconds >= 0 else { return "—" }
        let hundredths = Int((seconds * 100).rounded())
        let hours = hundredths / 360_000
        let minutes = hundredths / 6000 % 60
        let secs = hundredths / 100 % 60
        let fraction = hundredths % 100
        let clock = "\(pad(minutes)):\(pad(secs)).\(pad(fraction))"
        return hours > 0 ? "\(hours):\(clock)" : clock
    }

    public static func fixed(_ value: Double, _ digits: Int) -> String {
        // The numeric format specifiers match the arguments passed to Foundation's C formatting API.
        unsafe String(format: "%.\(max(digits, 0))f", value)
    }

    /// Hex digits for a color component or device ID, padded to its display width.
    static func hexadecimal(_ value: Int, width: Int, uppercase: Bool = false) -> String {
        // These fields use the low 32 bits, as the C %x conversion did.
        let digits = String(UInt32(truncatingIfNeeded: value), radix: 16, uppercase: uppercase)
        return String(repeating: "0", count: width > digits.count ? width - digits.count : 0) + digits
    }

    private static func pad(_ value: Int) -> String {
        value < 10 ? "0\(value)" : "\(value)"
    }
}
