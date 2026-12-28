// The parts of the protocol behind the settings page and the clip library.
import Foundation

enum RecordMode: String, CaseIterable {
    case normal = "no-pre"
    case preRecord = "pre-rec"
    case buffer = "buf"

    /// What the state reports for this mode.
    var profile: String { self == .preRecord ? "pre" : rawValue }
    var title: String {
        switch self {
        case .normal: "Normal"
        case .preRecord: "Pre-record"
        case .buffer: "Buffer"
        }
    }
}

/// Monitor outputs; the raw value is the camera's name for the combination.
enum OutputPorts: String, CaseIterable {
    case off, hdmi, sdi
    case both = "hdmi&sdi"

    var title: String {
        switch self {
        case .off: "Off"
        case .hdmi: "HDMI"
        case .sdi: "SDI"
        case .both: "HDMI + SDI"
        }
    }
}

/// One signal format a port combination offers, "1920x1080@59.94Hz"; `index` selects it.
struct OutputFormat: Equatable, Hashable {
    let index: Int
    let label: String

    var size: String {
        let size = String(label.prefix { $0 != "@" })
        return size == "3840x2160" ? "UHD" : size == "1920x1080" ? "HD" : size
    }
    var rate: String {
        label.split(separator: "@").dropFirst().first.map { $0.replacingOccurrences(of: "Hz", with: "") } ?? ""
    }
}

struct Clip: Equatable, Identifiable {
    let index: Int
    let name: String
    let recordTime: String?
    let fps: String?
    let resolution: String?
    let shutter: String?
    let iso: String?
    let whiteBalance: String?
    let fileSize: String?
    let durationSeconds: Double?
    let totalFrames: Int?

    var id: String { name }
    /// "M0001C136_261222_071807GD_SPARK.pxbc" -> "M0001C136".
    var title: String { String(name.prefix { $0 != "_" && $0 != "." }) }
    var detail: String {
        [resolution, fps.map { "\($0)p" }, iso.map { "ISO \($0)" }, fileSize].compactMap { $0 }.joined(separator: " · ")
    }
}

struct Playback: Equatable {
    var selectedFile: String?
    var state: String?
    var currentFrames = 0
    var totalFrames = 0
    var files: [Clip] = []

    var isPlaying: Bool { state?.lowercased() == "playing" }

    init() {}

    init(json: [String: Any]) {
        selectedFile = json.text("selectedFile")
        state = json.text("state")
        currentFrames = json.number("currentFrames").map(Int.init) ?? 0
        totalFrames = json.number("totalFrames").map(Int.init) ?? 0
        let items = json["files"] as? [[String: Any]] ?? []
        files = items.enumerated().compactMap { position, file in
            guard let name = file.text("name") else { return nil }
            return Clip(
                index: file.number("index").map(Int.init) ?? position, name: name,
                recordTime: file.text("recordTime"), fps: file.text("fps"), resolution: file.text("resolution"),
                shutter: file.text("shutter"), iso: file.text("iso") ?? file.text("ei"),
                whiteBalance: file.text("whiteBalance"), fileSize: file.text("fileSize"),
                durationSeconds: file.number("durationSeconds"), totalFrames: file.number("totalFrames").map(Int.init))
        }
    }
}

/// Clips play back at 24 frames a second whatever rate they were shot at (firmware 1.3.9).
let playbackFps = 24.0

/// Frame rates a take can be played back at, as exact fractions so long takes do not drift.
enum ProjectRate: String, CaseIterable, Codable {
    case filmNtsc = "23.976", film = "24", pal = "25", ntsc = "29.97", r30 = "30", pal50 = "50", ntsc60 = "59.94",
        r60 = "60"

    var framesPerSecond: Double {
        switch self {
        case .filmNtsc: 24_000.0 / 1_001
        case .ntsc: 30_000.0 / 1_001
        case .ntsc60: 60_000.0 / 1_001
        default: Double(rawValue) ?? 24
        }
    }
}

enum TimerMode: String, Codable {
    case real, frames, file

    var next: TimerMode { self == .real ? .frames : self == .frames ? .file : .real }
}

/// "00:03.250", or "1:00:03.250" from an hour on.
func takeText(_ seconds: Double) -> String {
    let total = max(0, Int(seconds * 1000))
    let rest = String(format: "%02d:%02d.%03d", total / 60_000 % 60, total / 1000 % 60, total % 1000)
    return total >= 3_600_000 ? "\(total / 3_600_000):\(rest)" : rest
}

/// One take as this device saw it: `ended` is nil while the camera records.
struct Take: Equatable {
    let started: Date
    var ended: Date?
    var captureFps: Double?
    /// The start or the end was not seen, so the numbers are only rough.
    var partial = false
}

extension PixboomClient {
    func setMode(playback: Bool) async throws { try await post("mode", ["mode": playback ? "playback" : "live"]) }

    func playback(_ command: String, _ extra: [String: Any] = [:]) async throws {
        var body = extra
        body["command"] = command
        try await post("playback/commands", body)
    }

    func setRecordMode(_ mode: RecordMode) async throws { try await post("recording/mode", ["mode": mode.rawValue]) }

    func setCameraId(_ id: String) async throws { try await post("settings/camera-id", ["cameraId": id]) }

    /// The camera refuses to switch outputs on without a format, so one is needed except for off.
    func setOutputPorts(_ ports: OutputPorts, format: Int?) async throws {
        var body: [String: Any] = ["ports": ports.rawValue]
        if let format { body["optionIndex"] = format }
        try await post("settings/output-format", body)
    }

    func setOutputFormat(_ index: Int) async throws {
        try await post("settings/output-format", ["optionIndex": index])
    }

    private func json(_ url: String) async -> [String: Any]? {
        guard let url = URL(string: url), let reply = try? await session.data(from: url) else { return nil }
        return (try? JSONSerialization.jsonObject(with: reply.0)) as? [String: Any]
    }

    /// Firmware version and build date; nil when the camera does not answer.
    func firmware() async -> String? {
        guard let health = await json("http://\(Self.host)/api/v1/health"),
            let version = health.text("firmwareVersion")
        else { return nil }
        let built = health.text("buildDate").map { ", built \($0.prefix { $0 != " " })" } ?? ""
        return version + built
    }

    /// Signal formats per port combination; empty when the camera does not answer.
    func outputFormats() async -> [OutputPorts: [OutputFormat]] {
        let reply = await json("http://\(Self.host)/api/v1/settings/output-format")
        // The list also holds the "off" group serialised as arrays; only objects describe formats.
        let groups = (reply?["data"] as? [String: Any])?["groups"] as? [Any] ?? []
        var result: [OutputPorts: [OutputFormat]] = [:]
        for case let group as [String: Any] in groups {
            guard let ports = group.text("ports").flatMap(OutputPorts.init(rawValue:)),
                let items = group["items"] as? [Any]
            else { continue }
            result[ports] = items.enumerated().compactMap { position, item in
                guard let item = item as? [String: Any], let label = item.text("value") else { return nil }
                return OutputFormat(index: item.number("index").map(Int.init) ?? position, label: label)
            }
        }
        return result
    }

    /// The picture of a paused clip, which the stream does not send.
    func snapshot(frame: Int, generation: Int) async -> Data? {
        let reload = Int64(Date().timeIntervalSince1970 * 1000)
        let address = "http://\(Self.host):18081/api/v1/streams/snapshot.jpeg?clientId=\(clientId)"
            + "&reload=\(reload)&generation=\(generation)&frame=\(frame)"
        guard let url = URL(string: address), let (data, reply) = try? await session.data(from: url),
            (reply as? HTTPURLResponse)?.statusCode == 200
        else { return nil }
        return data
    }
}
