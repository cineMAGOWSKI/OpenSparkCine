import Foundation

/// The Pixboom Spark web-remote protocol (firmware 1.3.9): state and control over a WebSocket,
/// commands over HTTP. The live preview is in `MjpegStream`.
@MainActor
final class PixboomClient {
    enum Link: Equatable {
        case connecting, controlling
        /// Another device controls the camera (the Spark accepts one at a time).
        case occupied
        case disconnected
        /// Gave up after several failures, so the camera is not flooded.
        case stopped
    }

    struct Refused: Error { let code: String; let message: String }

    static let host = "192.168.1.1"
    static let maxAttempts = 5

    let clientId = "opc-" + UUID().uuidString.lowercased().replacingOccurrences(of: "-", with: "")
    var onLink: (Link) -> Void = { _ in }
    var onState: (PixboomState?) -> Void = { _ in }

    private(set) var link = Link.disconnected { didSet { if link != oldValue { onLink(link) } } }
    private var loop: Task<Void, Never>?
    private var socket: URLSessionWebSocketTask?
    private var lastMessage = Date.distantPast

    let session: URLSession = {
        let configuration = URLSessionConfiguration.ephemeral
        configuration.connectionProxyDictionary = [:]
        configuration.timeoutIntervalForRequest = 13
        return URLSession(configuration: configuration)
    }()

    func start() {
        guard loop == nil else { return }
        loop = Task { [weak self] in
            var failures = 0
            while failures < Self.maxAttempts, !Task.isCancelled {
                guard let self else { return }
                link = .connecting
                let started = Date()
                let answered = await runSocket()
                if Task.isCancelled { return }
                link = .disconnected
                onState(nil)
                // Only a link that lasted counts as recovered.
                failures = answered && Date().timeIntervalSince(started) > 30 ? 1 : failures + 1
                if failures < Self.maxAttempts {
                    try? await Task.sleep(for: .seconds(reconnectDelay(failures)))
                }
            }
            if !Task.isCancelled { self?.link = .stopped }
        }
    }

    /// Closes the link. Never sends a command, so a recording goes on.
    func close() {
        loop?.cancel()
        loop = nil
        socket?.cancel(with: .normalClosure, reason: nil)
        socket = nil
        link = .disconnected
        onState(nil)
    }

    /// Asks for control again, or starts a fresh round of attempts.
    func retry() {
        if link == .occupied {
            send(hello)
        } else if link != .controlling {
            close()
            start()
        }
    }

    private var hello: String {
        let message: [String: Any] = [
            "type": "hello", "clientId": clientId, "deviceName": "OpenSparkCine",
            "deviceInfo": ["userAgent": "OpenSparkCine", "platform": "iPad"],
        ]
        return String(data: (try? JSONSerialization.data(withJSONObject: message)) ?? Data(), encoding: .utf8) ?? ""
    }

    private func send(_ text: String) {
        socket?.send(.string(text)) { _ in }
    }

    /// One life of the WebSocket. True if the camera ever answered.
    private func runSocket() async -> Bool {
        let task = session.webSocketTask(with: URL(string: "ws://\(Self.host)/api/v1/events")!)
        task.maximumMessageSize = 8 * 1024 * 1024
        socket = task
        task.resume()
        send(hello)
        lastMessage = Date()
        let ping = Task { [weak self] in
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(1))
                guard let self else { return }
                // The camera answers a ping every second; 12 s of silence means a dead link.
                if Date().timeIntervalSince(lastMessage) > 12 {
                    task.cancel()
                    return
                }
                send(#"{"type":"ping"}"#)
            }
        }
        var answered = false
        defer {
            ping.cancel()
            task.cancel()
            if socket === task { socket = nil }
        }
        while !Task.isCancelled {
            guard let message = try? await task.receive() else { break }
            guard case .string(let text) = message else { continue }
            answered = true
            lastMessage = Date()
            if !handle(text) { break }
        }
        return answered
    }

    /// False closes this connection and makes a new one.
    private func handle(_ text: String) -> Bool {
        guard let message = (try? JSONSerialization.jsonObject(with: Data(text.utf8))) as? [String: Any] else {
            return true
        }
        switch message["type"] as? String {
        case "control.granted": link = .controlling
        case "control.denied": link = .occupied
        case "control.available": if link == .occupied { send(hello) }
        case "control.revoked", "wifi.off": return false
        case "state.snapshot": publish(message["data"])
        case "command.result": publish(message["state"])
        default: break
        }
        return true
    }

    private func publish(_ data: Any?) {
        if let json = data as? [String: Any] { onState(PixboomState(json: json)) }
    }

    // MARK: commands

    func setParameter(_ param: PixboomParam, optionIndex: Int) async throws {
        try await post("parameters/\(param.rawValue)", ["optionIndex": optionIndex])
    }

    func autoWhiteBalance() async throws { try await post("awb", [:]) }

    func record(_ command: String) async throws { try await post("recording/commands", ["command": command]) }

    func post(_ path: String, _ body: [String: Any]) async throws {
        guard link == .controlling else { throw Refused(code: "NO_CONTROL", message: "No control of the camera") }
        // The camera refuses a command unless this client asked /health just before.
        let health = URL(string: "http://\(Self.host)/api/v1/health?clientId=\(clientId)")!
        let (_, healthReply) = try await session.data(from: health)
        guard (healthReply as? HTTPURLResponse)?.statusCode == 200 else {
            throw Refused(code: "HEALTH_CHECK_FAILED", message: "Camera health check failed")
        }
        var request = URLRequest(url: URL(string: "http://\(Self.host)/api/v1/\(path)")!)
        request.httpMethod = "POST"
        // text/plain, as the camera's own page sends it; the body is parsed as JSON.
        request.setValue("text/plain;charset=UTF-8", forHTTPHeaderField: "Content-Type")
        var payload = body
        payload["clientId"] = clientId
        request.httpBody = try JSONSerialization.data(withJSONObject: payload)
        let (data, reply) = try await session.data(for: request)
        let status = (reply as? HTTPURLResponse)?.statusCode ?? 0
        let json = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any] ?? [:]
        guard (200..<300).contains(status), json.flag("ok") != false else {
            let error = json["error"] as? [String: Any] ?? [:]
            let code = error.text("code") ?? json.text("error") ?? "HTTP_\(status)"
            throw Refused(code: code, message: error.text("message") ?? json.text("message") ?? code)
        }
    }
}

/// Pause after the nth failure in a row: 2, 4, 8, then 15 s.
func reconnectDelay(_ failures: Int) -> Double {
    min(15, Double(1 << min(4, max(1, failures))))
}
