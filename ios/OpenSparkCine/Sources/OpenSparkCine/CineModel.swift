import SwiftUI
import UIKit

/// The state of the operator screen.
@MainActor
final class CineModel: ObservableObject {
    @Published private(set) var link = PixboomClient.Link.connecting
    @Published private(set) var state: PixboomState?
    @Published private(set) var frame: UIImage?
    @Published private(set) var message: String?
    @Published private(set) var recordBusy = false
    /// The take being recorded, or the last one.
    @Published private(set) var take: Take?
    @Published private(set) var firmware: String?
    @Published private(set) var outputFormats: [OutputPorts: [OutputFormat]] = [:]
    @Published var favorites = Set(UserDefaults.standard.stringArray(forKey: "favorites") ?? []) {
        didSet { UserDefaults.standard.set(Array(favorites), forKey: "favorites") }
    }
    @Published var openedClip: String?
    /// Grows when a clip gets its thumbnail, so the library draws it.
    @Published private(set) var thumbnailRevision = 0
    /// The operator sets the iris on the lens; the camera cannot tell us.
    @Published var irisRing = UserDefaults.standard.bool(forKey: "irisRing") {
        didSet { UserDefaults.standard.set(irisRing, forKey: "irisRing") }
    }

    @Published var assists = AssistSettings.load() {
        didSet {
            assists.save()
            // Redraw at once, also when no new frame is coming.
            if frame != nil, let jpeg = lastJpeg { Task { await show(jpeg) } }
        }
    }
    @Published private(set) var histogram: [Int]?
    /// Preview frames received in the last second.
    @Published private(set) var previewFps: Int?

    private var lastJpeg: Data?
    private let client = PixboomClient()
    private var preview: Task<Void, Never>?
    private var reload: Int64 = 0
    private var busy = false

    init() {
        client.onLink = { [weak self] link in
            self?.link = link
            self?.runPreview(link == .controlling)
            if link == .controlling { self?.readCameraFacts() }
        }
        client.onState = { [weak self] state in
            guard let self else { return }
            follow(self.state, state)
            // Leaving playback, also from the camera body, closes the player.
            if let state, !state.isPlaybackMode { openedClip = nil }
            let paused = state.map { $0.isPlaybackMode && !$0.playback.isPlaying } ?? false
            let moved = paused
                && (state?.playback.currentFrames != self.state?.playback.currentFrames
                    || state?.frameGeneration != self.state?.frameGeneration
                    || self.state?.playback.isPlaying == true)
            if self.state != state { self.state = state }
            if moved, let state { showPaused(state) }
        }
    }

    func start() {
        UIApplication.shared.isIdleTimerDisabled = true
        client.start()
    }

    /// In the background the camera is released, so another device can take it.
    func stop() {
        UIApplication.shared.isIdleTimerDisabled = false
        client.close()
    }

    func retry() { client.retry() }

    /// The stream stays open for as long as we control the camera and is reopened if it breaks.
    private func runPreview(_ active: Bool) {
        preview?.cancel()
        preview = nil
        frame = nil
        histogram = nil
        lastJpeg = nil
        previewFps = nil
        guard active else { return }
        preview = Task { [weak self] in
            var failures = 0
            while !Task.isCancelled, failures < PixboomClient.maxAttempts {
                guard let self else { return }
                // The camera refuses a `reload` that is not larger than the last one.
                reload = max(Int64(Date().timeIntervalSince1970 * 1000), reload + 1)
                var received = false
                var frames = 0
                var since = Date()
                let patience: TimeInterval = state?.isPlaybackMode == true ? 3600 : 5
                for await jpeg in MjpegStream.frames(clientId: client.clientId, reload: reload, patience: patience) {
                    received = true
                    lastJpeg = jpeg
                    frames += 1
                    let elapsed = Date().timeIntervalSince(since)
                    if elapsed >= 1 {
                        previewFps = Int((Double(frames) / elapsed).rounded())
                        frames = 0
                        since = Date()
                    }
                    await show(jpeg)
                    if Task.isCancelled { return }
                }
                if Task.isCancelled { return }
                // A frozen picture would pass for a live one.
                frame = nil
                histogram = nil
                previewFps = nil
                failures = received ? 1 : failures + 1
                try? await Task.sleep(for: .seconds(reconnectDelay(failures)))
            }
        }
    }

    private func show(_ jpeg: Data) async {
        let settings = assists
        let aspect = state?.pictureAspect
        let rendered = await Task.detached { FrameRenderer.render(jpeg, aspect: aspect, settings: settings) }.value
        guard let rendered, lastJpeg != nil else { return }
        frame = rendered.image
        histogram = rendered.histogram
        picture(jpeg, aspect)
    }

    /// The stream sends nothing for a paused clip; its picture is asked for.
    private func showPaused(_ state: PixboomState) {
        Task {
            for _ in 0..<20 {
                if let jpeg = await client.snapshot(
                    frame: state.playback.currentFrames, generation: state.frameGeneration)
                {
                    lastJpeg = jpeg
                    await show(jpeg)
                    return
                }
                try? await Task.sleep(for: .milliseconds(150))
            }
        }
    }

    // MARK: thumbnails

    private var watched: (clip: String, since: Date)?

    static func thumbnailURL(_ clip: String) -> URL {
        URL.cachesDirectory.appending(path: "thumb-\(clip).jpg")
    }

    /// The camera serves no thumbnails: one is kept from the first settled frame of each clip played.
    private func picture(_ jpeg: Data, _ aspect: Double?) {
        guard let state, state.isPlaybackMode, let clip = state.playback.selectedFile else { return }
        if watched?.clip != clip { watched = (clip, Date()) }
        // The wait keeps a late frame of the previous clip out.
        guard Date().timeIntervalSince(watched!.since) > 0.7 else { return }
        let url = Self.thumbnailURL(clip)
        guard !FileManager.default.fileExists(atPath: url.path()),
            let image = FrameRenderer.render(jpeg, aspect: aspect, settings: AssistSettings())?.image,
            let small = image.preparingThumbnail(of: CGSize(width: 320, height: 320 * image.size.height / image.size.width)),
            let data = small.jpegData(compressionQuality: 0.7)
        else { return }
        try? data.write(to: url)
        thumbnailRevision += 1
    }

    // MARK: takes

    private func follow(_ before: PixboomState?, _ after: PixboomState?) {
        let running = take?.ended == nil && take != nil
        switch after?.isRecording {
        // The link dropped mid take: keep counting, but no longer claim to be exact.
        case nil: if running { take?.partial = true }
        case true?:
            if !running {
                let fps = after?.params[.fps]?.current.flatMap { Double($0.prefix { c in c.isNumber || c == "." }) }
                take = Take(started: Date(), captureFps: fps, partial: before?.isRecording != false)
            }
        case false?: if running { take?.ended = Date() }
        }
    }

    // MARK: settings

    private func readCameraFacts() {
        Task {
            firmware = await client.firmware()
            outputFormats = await client.outputFormats()
        }
    }

    func setRecordMode(_ mode: RecordMode) { command { try await self.client.setRecordMode(mode) } }

    func setCameraId(_ id: String) { command { try await self.client.setCameraId(id) } }

    func setOutputPorts(_ ports: OutputPorts) {
        // Keep the current signal format if these outputs offer it, else take their first one.
        let offered = outputFormats[ports] ?? []
        let format = offered.first { $0.label == state?.outputFormat } ?? offered.first
        if ports != .off && format == nil { return flash("The camera did not list any formats") }
        command { try await self.client.setOutputPorts(ports, format: format?.index) }
    }

    func setOutputFormat(_ format: OutputFormat) { command { try await self.client.setOutputFormat(format.index) } }

    // MARK: playback

    func setMode(playback: Bool) {
        if state?.isPlaybackMode == playback { return }
        command { try await self.client.setMode(playback: playback) }
    }

    /// Loads a clip and plays it: the camera draws no picture for a clip loaded while paused.
    func openClip(_ clip: Clip) {
        openedClip = clip.name
        command {
            try await self.client.playback("load_clip", ["index": clip.index])
            for _ in 0..<30 {
                if self.state?.playback.selectedFile == clip.name { break }
                try await Task.sleep(for: .milliseconds(100))
            }
            if self.state?.playback.selectedFile == clip.name && self.state?.playback.isPlaying == false {
                try await self.client.playback("play")
            }
        }
    }

    func setPlaying(_ playing: Bool) { command { try await self.client.playback(playing ? "play" : "pause") } }

    func seek(_ frame: Int) {
        guard let total = state?.playback.totalFrames, total > 0 else { return }
        let percent = Int((Double(frame) * 100 / Double(total)).rounded())
        command { try await self.client.playback("seek", ["frame": max(0, frame - 1), "percent": percent]) }
    }

    func setParameter(_ param: PixboomParam, label: String) {
        guard let option = state?.params[param]?.options.first(where: { $0.label == label && !$0.disabled }),
            option.index != state?.params[param]?.currentIndex
        else { return }
        command { try await self.client.setParameter(param, optionIndex: option.index) }
    }

    func autoWhiteBalance() {
        command { try await self.client.autoWhiteBalance() }
    }

    /// Record and stop have their own gate: a setting still waiting for the camera must not hold them.
    func toggleRecord() {
        guard let state, !state.isPlaybackMode, !recordBusy else { return }
        recordBusy = true
        let button = state.recordButton
        Task {
            await run { try await self.client.record(button.command) }
            recordBusy = false
        }
    }

    private func command(_ block: @escaping () async throws -> Void) {
        guard !busy else { return flash("Camera is busy, try again") }
        busy = true
        Task {
            await run(block)
            busy = false
        }
    }

    private func run(_ block: () async throws -> Void) async {
        do {
            try await block()
        } catch let refused as PixboomClient.Refused {
            flash(errorText(refused))
        } catch {
            flash("Connection error: \(error.localizedDescription)")
        }
    }

    private func flash(_ text: String) {
        message = text
        Task {
            try? await Task.sleep(for: .seconds(3))
            if message == text { message = nil }
        }
    }

    private func errorText(_ refused: PixboomClient.Refused) -> String {
        switch refused.code {
        case "NO_CONTROL": "No control of the camera"
        case "RECORDING_LOCKED": "Stop recording first"
        case "PARAMETER_LOCKED": "Setting is locked"
        case "PARAMETER_UNAVAILABLE", "OPTION_UNAVAILABLE": "Option not available"
        case "RECORD_START_FAILED": "Could not start recording"
        case "RECORD_STOP_FAILED": "Could not stop recording"
        case "CAMERA_TRANSITION_BUSY": "Camera is switching views, try again"
        case "HALF_PRESS_ACTIVE": "Release the HALF button on the camera"
        case "CLIENT_LIMIT_REACHED": "Another device is controlling the camera"
        default: "Camera: \(refused.message)"
        }
    }
}
