import Foundation

// State of a `state.snapshot` frame. A missing field is nil (unknown), never a guessed 0 or false.

/// Shooting parameters; the raw value is the name in `quickParams` and in /api/v1/parameters/{key}.
enum PixboomParam: String, CaseIterable, Identifiable {
    case resolution, fps, shutter, iris, iso, whiteBalance

    var id: String { rawValue }
    var title: String {
        switch self {
        case .resolution: "RES"
        case .fps: "FPS"
        case .shutter: "SHUTTER"
        case .iris: "IRIS"
        case .iso: "ISO"
        case .whiteBalance: "WB"
        }
    }
}

struct ParamOption: Equatable {
    let index: Int
    let label: String
    let disabled: Bool
}

struct ParamGroup: Equatable {
    /// The value the camera reports; it may be missing from the list (a measured white balance).
    let value: String?
    let currentIndex: Int?
    let options: [ParamOption]
    let enabled: Bool

    var current: String? { value ?? options.first { $0.index == currentIndex }?.label }
}

/// What the record button does in the current state.
struct RecordButton: Equatable {
    let label: String
    let command: String
    let recording: Bool
}

struct PixboomState: Equatable {
    var mode = "live"
    var isRecording: Bool?
    var recordPhase: String?
    var recordProfile: String?
    var canAdjustParams = false
    var params: [PixboomParam: ParamGroup] = [:]
    var reel: String?
    var voltage: Double?
    var storageFreeGb: Double?
    var storageTotalGb: Double?
    var cameraSn: String?
    var cameraId: String?
    var sensorTemp: Double?
    var socTemp: Double?
    var outputFormat: String?
    var outputPorts: String?
    var previewWidth: Int?
    var previewHeight: Int?
    var previewFps: Int?
    var previewJpegQuality: Int?
    var previewBytesPerSecond: Int?
    var cameraZoomed: Bool?
    var halfPressed: Bool?
    var recordLocked: Bool?
    var playback = Playback()
    var frameGeneration = 0

    var isPlaybackMode: Bool { mode == "playback" }

    /// Width over height of what is recorded, from the current resolution label.
    var pictureAspect: Double? {
        let shown = isPlaybackMode
            ? playback.files.first { $0.name == playback.selectedFile }?.resolution : params[.resolution]?.value
        guard let label = shown,
            let match = label.firstMatch(of: #/(\d{3,5})\s*x\s*(\d{3,5})/#),
            let width = Double(match.1), let height = Double(match.2), height > 0
        else { return nil }
        return width / height
    }

    var recordButton: RecordButton {
        let profile = recordProfile ?? "no-pre"
        let buffering = ["pre", "buf", "buffer"].contains(recordPhase ?? "")
        if isRecording == true {
            return RecordButton(label: "STOP", command: profile == "buf" ? "stop_buffer" : "stop_record", recording: true)
        }
        if buffering && profile == "pre" { return RecordButton(label: "REC", command: "start_record", recording: false) }
        if buffering && profile == "buf" { return RecordButton(label: "STOP", command: "stop_buffer", recording: true) }
        if profile == "pre" { return RecordButton(label: "PRE-REC", command: "start_pre", recording: false) }
        if profile == "buf" { return RecordButton(label: "BUFFER", command: "start_buffer", recording: false) }
        return RecordButton(label: "REC", command: "start_record", recording: false)
    }

    init() {}

    init(json: [String: Any]) {
        let recording = json["recording"] as? [String: Any] ?? [:]
        let storage = json["storage"] as? [String: Any] ?? [:]
        let info = json["info"] as? [String: Any] ?? [:]
        let quick = json["quickParams"] as? [String: Any] ?? [:]
        mode = json.text("activeMode") ?? json.text("mode") ?? "live"
        isRecording = recording.flag("isRecording") ?? json.flag("isRecording")
        recordPhase = (recording.text("phase") ?? json.text("recordState"))?.lowercased()
        // The same mode goes by two names; the app keeps the short one.
        let profile = (recording.text("profile") ?? json.text("recordProfile"))?.lowercased()
        recordProfile = profile == "pre-rec" ? "pre" : profile == "buffer" ? "buf" : profile
        canAdjustParams = json.flag("canAdjustParams") ?? false
        for param in PixboomParam.allCases {
            guard let group = quick[param.rawValue] as? [String: Any] else { continue }
            let items = group["items"] as? [[String: Any]] ?? []
            let options = items.enumerated().compactMap { position, item -> ParamOption? in
                guard let label = item.text("label") else { return nil }
                return ParamOption(
                    index: item.number("index").map(Int.init) ?? position, label: label,
                    disabled: item.flag("disabled") ?? false)
            }
            params[param] = ParamGroup(
                value: group.text("value"), currentIndex: group.number("currentIndex").map(Int.init),
                options: options, enabled: group.flag("enabled") != false && group.flag("disabled") != true)
        }
        reel = info.text("reel") ?? json.text("reel")
        voltage = json.number("voltage")
        storageFreeGb = storage.number("freeGb")
        storageTotalGb = storage.number("totalGb")
        cameraSn = json.text("cameraSn").flatMap { $0 == "UNKNOWN" ? nil : $0 }
        cameraId = json.text("cameraId")
        let thermal = json["thermal"] as? [String: Any] ?? [:]
        sensorTemp = thermal.number("sensor") ?? json.number("temperature")
        socTemp = thermal.number("soc")
        outputFormat = json.text("outputFormat")
        outputPorts = json.text("outputPorts")
        previewWidth = json.number("webVideoWidth").map(Int.init).flatMap { $0 > 0 ? $0 : nil }
        previewHeight = json.number("webVideoHeight").map(Int.init).flatMap { $0 > 0 ? $0 : nil }
        previewFps = json.number("webVideoFps").map(Int.init)
        previewJpegQuality = json.number("webVideoAdaptiveJpegQuality").map(Int.init)
        previewBytesPerSecond = json.number("webTotalBytesPerSecond").map(Int.init)
        cameraZoomed = json.flag("cameraZoomed")
        halfPressed = recording.flag("halfHeld") ?? json.flag("halfHeld")
        recordLocked = recording.flag("locked") ?? json.flag("recordLocked")
        playback = Playback(json: json["playback"] as? [String: Any] ?? [:])
        frameGeneration = json.number("playbackFrameGeneration").map(Int.init) ?? 0
    }
}

extension Dictionary where Key == String, Value == Any {
    private func isBoolean(_ number: NSNumber) -> Bool { CFGetTypeID(number) == CFBooleanGetTypeID() }

    func text(_ key: String) -> String? {
        if let text = self[key] as? String { return text.isEmpty ? nil : text }
        if let number = self[key] as? NSNumber, !isBoolean(number) { return number.stringValue }
        return nil
    }

    func number(_ key: String) -> Double? {
        guard let number = self[key] as? NSNumber, !isBoolean(number), number.doubleValue.isFinite else { return nil }
        return number.doubleValue
    }

    func flag(_ key: String) -> Bool? {
        guard let number = self[key] as? NSNumber, isBoolean(number) else { return nil }
        return number.boolValue
    }
}

/// The camera reports white balance and tint as one label, "5500K+00.0CC".
struct WhiteBalanceLabel {
    let kelvin: Int
    let tint: Double

    init?(_ label: String) {
        guard let match = label.wholeMatch(of: #/\s*(\d+)\s*[Kk]\s*(?:([+-]?\d+(?:\.\d+)?)\s*CC)?\s*/#),
            let kelvin = Int(match.1)
        else { return nil }
        self.kelvin = kelvin
        tint = match.2.flatMap { Double($0) } ?? 0
    }

    var tintText: String { tint == 0 ? "Neutral" : String(format: "%+.1f", tint) }
}

/// "4.6K 3:2 Open Gate (4608x3072)" -> "4.6K OG".
func shortResolution(_ label: String) -> String {
    let name = String(label.prefix { $0 != "(" }).trimmingCharacters(in: .whitespaces)
    let size = name.split(separator: " ").first.map(String.init) ?? name
    if name.localizedCaseInsensitiveContains("open gate") { return "\(size) OG" }
    return name.replacingOccurrences(of: " S16", with: "")
}
