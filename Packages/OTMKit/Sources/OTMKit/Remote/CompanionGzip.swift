import Foundation
import zlib

enum CompanionGzip {
    // Level 6 shrinks a 180 KB process list to 17 KB in 1.3 ms; level 9 saves only another 1.4 KB.
    static func compress(_ data: Data, level: Int32 = 6) -> Data? {
        // Only zlib accesses this zero-initialized C stream, within this function.
        var stream = unsafe z_stream()
        // zlib initializes this stack-owned stream; it stays alive through deflateEnd.
        guard unsafe deflateInit2_(
            &stream, level, Z_DEFLATED, 31, 8, Z_DEFAULT_STRATEGY,
            ZLIB_VERSION, Int32(MemoryLayout<z_stream>.size)
        ) == Z_OK else { return nil }
        // Releases zlib's allocations on success and on every failure after initialization.
        defer { _ = unsafe deflateEnd(&stream) }

        // Input and scratch pointers stay within their borrows; all counts are bounded to those buffers.
        return unsafe data.withUnsafeBytes { source in
            var result = Data()
            var output = [UInt8](repeating: 0, count: 32_768)
            var offset = 0
            var status = Z_OK
            repeat {
                let count = min(source.count - offset, 65_536)
                // deflate only reads this byte-aligned input, borrowed in chunks fitting avail_in.
                unsafe stream.next_in = source.baseAddress.map {
                    unsafe UnsafeMutablePointer(mutating: $0.assumingMemoryBound(to: UInt8.self).advanced(by: offset))
                }
                unsafe stream.avail_in = uInt(count)
                let flush = offset + count == source.count ? Z_FINISH : Z_NO_FLUSH
                let written = output.withUnsafeMutableBufferPointer { buffer in
                    // zlib writes at most buffer.count bytes; clear its pointer before the borrow ends.
                    unsafe stream.next_out = buffer.baseAddress
                    unsafe stream.avail_out = uInt(buffer.count)
                    status = unsafe deflate(&stream, flush)
                    unsafe stream.next_out = nil
                    return unsafe buffer.count - Int(stream.avail_out)
                }
                unsafe offset += count - Int(stream.avail_in)
                unsafe stream.next_in = nil
                guard status == Z_OK || status == Z_STREAM_END else { return nil }
                result.append(contentsOf: output.prefix(written))
            } while status != Z_STREAM_END
            return result
        }
    }
}
