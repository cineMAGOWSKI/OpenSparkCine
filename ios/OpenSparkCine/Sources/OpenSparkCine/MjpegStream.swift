import Foundation
import Network

/// The camera's multipart/x-mixed-replace preview, read over a plain TCP connection so every part
/// is framed by its Content-Length exactly as the camera sends it.
final class MjpegStream: @unchecked Sendable {
    private let connection: NWConnection
    private let request: Data
    private let queue = DispatchQueue(label: "mjpeg")
    private var buffer = Data()
    private var body = Data()
    private var headersSeen = false
    private var chunked = false
    private var lastFrame = Date()
    private var finished = false
    private var patience: TimeInterval = 5
    private var onFrame: (Data) -> Void = { _ in }
    private var onEnd: () -> Void = {}

    private static let maxFrame = 8 * 1024 * 1024

    init(clientId: String, reload: Int64) {
        let path = "/api/v1/streams/live.mjpeg?clientId=\(clientId)&reload=\(reload)"
        request = Data("GET \(path) HTTP/1.1\r\nHost: \(PixboomClient.host):18081\r\nConnection: close\r\n\r\n".utf8)
        let parameters = NWParameters.tcp
        parameters.preferNoProxies = true
        connection = NWConnection(host: NWEndpoint.Host(PixboomClient.host), port: 18081, using: parameters)
    }

    /// Frames until the stream breaks or stalls; ends when the task reading it is cancelled.
    static func frames(clientId: String, reload: Int64, patience: TimeInterval = 5) -> AsyncStream<Data> {
        AsyncStream(bufferingPolicy: .bufferingNewest(1)) { continuation in
            let stream = MjpegStream(clientId: clientId, reload: reload)
            stream.patience = patience
            continuation.onTermination = { _ in stream.stop() }
            stream.run(onFrame: { continuation.yield($0) }, onEnd: { continuation.finish() })
        }
    }

    private func run(onFrame: @escaping (Data) -> Void, onEnd: @escaping () -> Void) {
        self.onFrame = onFrame
        self.onEnd = onEnd
        connection.stateUpdateHandler = { [weak self] state in
            switch state {
            case .ready:
                self?.connection.send(content: self?.request, completion: .contentProcessed { _ in })
                self?.receive()
            case .failed, .cancelled: self?.end()
            default: break
            }
        }
        connection.start(queue: queue)
        watch()
    }

    private func stop() {
        queue.async { self.end() }
    }

    private func end() {
        guard !finished else { return }
        finished = true
        connection.cancel()
        onEnd()
    }

    /// A blocked read never fails by itself when the camera stops sending.
    private func watch() {
        queue.asyncAfter(deadline: .now() + 1) { [weak self] in
            guard let self, !finished else { return }
            if Date().timeIntervalSince(lastFrame) > patience { end() } else { watch() }
        }
    }

    private func receive() {
        connection.receive(minimumIncompleteLength: 1, maximumLength: 256 * 1024) { [weak self] data, _, done, error in
            guard let self, !finished else { return }
            if let data { consume(data) }
            if done || error != nil { end() } else { receive() }
        }
    }

    private func consume(_ data: Data) {
        buffer.append(data)
        let blank = Data("\r\n\r\n".utf8)
        if !headersSeen {
            guard let range = buffer.range(of: blank) else { return }
            let head = String(decoding: buffer[buffer.startIndex..<range.lowerBound], as: UTF8.self).lowercased()
            guard head.split(separator: "\r\n").first?.contains(" 200") == true else { return end() }
            chunked = head.contains("transfer-encoding: chunked")
            headersSeen = true
            buffer = Data(buffer[range.upperBound...])
        }
        if chunked { dechunk() } else { body.append(buffer); buffer = Data() }
        parts()
    }

    private func dechunk() {
        while let line = buffer.range(of: Data("\r\n".utf8)) {
            let text = String(decoding: buffer[buffer.startIndex..<line.lowerBound], as: UTF8.self)
            guard let size = Int(text.prefix { $0 != ";" }, radix: 16), size > 0, size <= Self.maxFrame else {
                return end()
            }
            guard buffer.endIndex - line.upperBound >= size + 2 else { return }
            body.append(buffer[line.upperBound..<(line.upperBound + size)])
            buffer = Data(buffer[(line.upperBound + size + 2)...])
        }
    }

    private func parts() {
        let blank = Data("\r\n\r\n".utf8)
        while !finished, let range = body.range(of: blank) {
            let head = String(decoding: body[body.startIndex..<range.lowerBound], as: UTF8.self)
            let length = head.split(whereSeparator: \.isNewline)
                .first { $0.lowercased().hasPrefix("content-length:") }
                .flatMap { Int($0.dropFirst("content-length:".count).trimmingCharacters(in: .whitespaces)) }
            guard let length, length > 0, length <= Self.maxFrame else { return end() }
            guard body.endIndex - range.upperBound >= length else { return }
            lastFrame = Date()
            onFrame(Data(body[range.upperBound..<(range.upperBound + length)]))
            body = Data(body[(range.upperBound + length)...])
        }
    }
}
