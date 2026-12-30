// Settings page built from OpenCine MonitorUI page and settings components. It opens with or
// without a camera: controls that need one are dimmed until we hold it.
import MonitorPresentation
import MonitorUI
import SwiftUI

struct SettingsScreen: View {
    @ObservedObject var model: CineModel
    let safeArea: EdgeInsets
    let close: () -> Void
    @State private var tab = "camera"

    private var canConfigure: Bool { model.link == .controlling && model.state?.isRecording == false }

    var body: some View {
        MonitorPage(
            safeArea: safeArea, heading: MonitorPageHeading(brand: "Settings", title: "Operator setup"),
            backLabel: "Back to live view", back: close
        ) { portrait in
            MonitorMediaNavigation(
                categories: [
                    MonitorMediaNavigationCategory(id: "camera", title: "Camera"),
                    MonitorMediaNavigationCategory(id: "app", title: "App"),
                    MonitorMediaNavigationCategory(id: "about", title: "About"),
                ], selectedID: tab, vertical: !portrait, onSelect: { tab = $0 })
        } detail: { _ in
            ScrollView {
                VStack(spacing: 10) {
                    if tab == "camera" { camera } else if tab == "app" { app } else { about }
                }
            }
        }
        .ignoresSafeArea()
    }

    @ViewBuilder private var camera: some View {
        let state = model.state
        MonitorSettingsRowCard(title: "Connection") {
            fact("Camera", "Pixboom Spark")
            fact("Status", status)
            fact("Firmware", model.firmware)
            if model.link != .controlling {
                HStack {
                    Text("Wi-Fi: swipe down from the top right corner and hold the Wi-Fi button.")
                        .font(MonitorTheme.font(12)).foregroundStyle(MonitorTheme.muted)
                    Spacer()
                    MonitorSettingsActionPill(title: "Reconnect") { model.retry() }
                }
            }
        }
        recording
        MonitorSettingsRowCard(title: "Record timer") {
            row("File playback rate", help: "Used for the FILE time of the timer on the monitor.") {
                choices(ProjectRate.allCases, model.assists.timerRate, title: \.rawValue) { model.assists.timerRate = $0 }
            }
        }
        videoOutput
        MonitorSettingsRowCard(title: "Preview") {
            fact("Frame rate", state?.previewFps.map { "\($0) fps" })
            fact("Resolution", state?.previewWidth.map { "\($0) x \(state?.previewHeight ?? 0)" })
            fact("JPEG quality", state?.previewJpegQuality.map { "\($0)" })
            fact("Data rate", state?.previewBytesPerSecond.map { "\($0 / 1000) kB/s" })
        }
        MonitorSettingsRowCard(title: "Body") {
            fact(
                "Free storage",
                state?.storageFreeGb.map { "\(Int($0)) of \(state?.storageTotalGb.map { "\(Int($0))" } ?? "--") GB" })
            fact("Voltage", state?.voltage.map { String(format: "%.1f V", $0) })
            fact("Sensor temperature", state?.sensorTemp.map { "\(Int($0)) °C" })
            fact("SoC temperature", state?.socTemp.map { "\(Int($0)) °C" })
            fact("Camera screen zoom", state?.cameraZoomed.map { $0 ? "On" : "Off" })
            fact("HALF button", state?.halfPressed.map { $0 ? "Held" : "Released" })
            fact("Recording lock", state?.recordLocked.map { $0 ? "Locked" : "Unlocked" })
        }
    }

    private var status: String {
        switch model.link {
        case .controlling: "Connected"
        case .connecting: "Connecting"
        case .occupied: "In use by another device"
        case .disconnected: "Disconnected"
        case .stopped: "Not responding"
        }
    }

    private var recording: some View {
        let id = model.state?.cameraId.flatMap { $0.count == 1 ? $0.unicodeScalars.first?.value : nil }
        return MonitorSettingsRowCard(title: "Recording") {
            row("Record mode") {
                choices(
                    RecordMode.allCases, RecordMode.allCases.first { $0.profile == model.state?.recordProfile },
                    title: \.title, choose: model.setRecordMode)
            }
            .configurable(canConfigure)
            MonitorSettingsInlineRow(title: "Camera ID", help: "The letter that starts reel and clip names.") {
                HStack(spacing: 8) {
                    MonitorSettingsActionPill(title: "<") { step(id, -1) }
                    MonitorSettingsValueText(value: model.state?.cameraId ?? "--")
                    MonitorSettingsActionPill(title: ">") { step(id, 1) }
                }
                .configurable(canConfigure)
            }
            MonitorSettingsInlineRow(title: "Reel") { MonitorSettingsValueText(value: model.state?.reel ?? "--") }
        }
    }

    private func step(_ id: UInt32?, _ by: Int) {
        guard let id, let next = UnicodeScalar(Int(id) + by), ("A"..."Z").contains(Character(next)) else { return }
        model.setCameraId(String(Character(next)))
    }

    private var videoOutput: some View {
        let ports = model.state?.outputPorts.flatMap(OutputPorts.init(rawValue:))
        let formats = ports.flatMap { model.outputFormats[$0] } ?? []
        let current = formats.first { $0.label == model.state?.outputFormat }
        let size = current?.size ?? formats.first?.size ?? ""
        return MonitorSettingsRowCard(title: "Video output") {
            row("Outputs") {
                choices(OutputPorts.allCases, ports, title: \.title, choose: model.setOutputPorts)
            }
            .configurable(canConfigure)
            if formats.isEmpty {
                MonitorSettingsInlineRow(title: "Format") {
                    MonitorSettingsValueText(value: model.state?.outputFormat ?? "--")
                }
            } else {
                var seen = Set<String>()
                let sizes = formats.map(\.size).filter { seen.insert($0).inserted }
                row("Resolution") {
                    choices(sizes, current?.size, title: \.self) { wanted in
                        let same = formats.filter { $0.size == wanted }
                        if let format = same.first(where: { $0.rate == current?.rate }) ?? same.first {
                            model.setOutputFormat(format)
                        }
                    }
                }
                .configurable(canConfigure)
                row("Frame rate") {
                    choices(formats.filter { $0.size == size }.map(\.rate), current?.rate, title: \.self) { rate in
                        if let format = formats.first(where: { $0.size == size && $0.rate == rate }) {
                            model.setOutputFormat(format)
                        }
                    }
                }
                .configurable(canConfigure)
            }
        }
    }

    @Environment(\.openURL) private var openURL

    @ViewBuilder private var app: some View {
        thumbnails
        updates
        MonitorSettingsRowCard(title: "Interface") {
            row("UI scale", help: "Smaller leaves more room for the picture.") {
                let sizes = [70, 80, 90, 100, 110, 120]
                MonitorSegmentedControl<Int>(
                    options: sizes,
                    selection: Binding(
                        get: { model.assists.uiScale ?? 100 }, set: { model.assists.uiScale = $0 }),
                    title: { "\($0)%" })
            }
        }
    }

    private var thumbnails: some View {
        // Read again when one has been stored or the cache cleared.
        let _ = model.thumbnailRevision
        let usage = model.thumbnailUsage()
        let size = ByteCountFormatter.string(fromByteCount: Int64(usage.bytes), countStyle: .file)
        return MonitorSettingsRowCard(title: "Thumbnails") {
            MonitorSettingsSwitchInlineRow(
                title: "Make automatically",
                help: "While Media is open, plays each clip without a thumbnail on the camera, about a second each.",
                isOn: model.autoThumbnails, action: { model.autoThumbnails.toggle() })
            MonitorSettingsInlineRow(title: "Cache") {
                HStack(spacing: 8) {
                    MonitorSettingsValueText(value: usage.count == 0 ? "Empty" : "\(usage.count) pictures, \(size)")
                    MonitorSettingsActionPill(title: "Clear") { model.clearThumbnails() }
                        .configurable(usage.count > 0 && model.thumbnailRun == nil)
                }
            }
        }
    }

    private var updates: some View {
        let version = Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "--"
        return MonitorSettingsRowCard(title: "Updates") {
            MonitorSettingsSwitchInlineRow(
                title: "Check for updates",
                help: "Looks on GitHub for a newer release. Needs internet. A new version is installed by hand.",
                isOn: model.checkUpdates, action: { model.checkUpdates.toggle() })
            MonitorSettingsInlineRow(title: "Version \(version)") {
                HStack(spacing: 8) {
                    MonitorSettingsValueText(value: model.updateStatus)
                    if model.updateAvailable {
                        MonitorSettingsActionPill(title: "Open page") { openURL(Release.page) }
                    } else {
                        MonitorSettingsActionPill(title: "Check now") { model.checkForUpdate() }
                    }
                }
            }
        }
    }

    @ViewBuilder private var about: some View {
        MonitorSettingsRowCard(title: "About") {
            entry("OpenSparkCine", "Created by cineMAGOWSKI.")
            entry("Framework", "OpenCine by Erik Sutton. github.com/erik-sutton95/OpenCine")
            entry("OpenCine contributors", "erik-sutton95, p-janik, 0047ol")
            entry(
                "OpenPocketCine contributors",
                "erik-sutton95, p-janik, muhammedaksam, Mattufia, KonradIT, 0047ol, pingyen-captain")
            entry("Automated contributors", "dependabot[bot], github-actions[bot]")
            entry(
                "Licence",
                "OpenCine and OpenPocketCine: Apache License 2.0, Copyright 2026 Erik Sutton and their contributors.")
            entry(
                "Third-party",
                "Sora font, The Sora Project Authors (SIL OFL 1.1). Lucide icons, Lucide contributors (ISC; "
                    + "Feather-derived glyphs MIT, Cole Bemis). Tabler-derived glyphs, Paweł Kuna (MIT).")
            entry("Trademarks", "Not affiliated with or endorsed by Pixboom. Names are used for identification only.")
        }
        MonitorSettingsRowCard(title: "OpenSparkCine") {
            fact("Version", Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String)
            fact("Interface", "OpenCine MonitorUI (Apache-2.0)")
        }
    }

    private func entry(_ title: String, _ text: String) -> some View {
        row(title) { Text(text).font(MonitorTheme.font(12)).foregroundStyle(MonitorTheme.muted) }
    }

    private func row(_ title: String, help: String? = nil, @ViewBuilder content: () -> some View) -> some View {
        MonitorSettingsInlineRow(title: title, help: help, stacked: true, trailing: content)
    }

    private func choices<Value: Hashable>(
        _ options: [Value], _ selected: Value?, title: KeyPath<Value, String>, choose: @escaping (Value) -> Void
    ) -> some View {
        ScrollView(.horizontal, showsIndicators: false) {
            // Optional values, so that nothing is marked while the camera's choice is unknown.
            MonitorSegmentedControl<Value?>(
                options: options.map { $0 },
                selection: Binding(get: { selected }, set: { if let new = $0, new != selected { choose(new) } }),
                title: { $0?[keyPath: title] ?? "" })
        }
    }

    private func fact(_ label: String, _ value: String?) -> some View {
        HStack {
            Text(label).foregroundStyle(MonitorTheme.muted)
            Spacer()
            Text(value ?? "--").foregroundStyle(MonitorTheme.text)
        }
        .font(MonitorTheme.font(14))
    }
}

private extension View {
    func configurable(_ enabled: Bool) -> some View {
        disabled(!enabled).opacity(enabled ? 1 : 0.45)
    }
}
