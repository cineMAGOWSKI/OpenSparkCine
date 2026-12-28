// The operator screen is composed from OpenCine MonitorUI components and laid out by its
// Field Monitor geometry.
import MonitorPresentation
import MonitorUI
import SwiftUI

struct LiveScreen: View {
    @ObservedObject var model: CineModel
    @State private var open: PixboomParam?
    @State private var locked = false
    @State private var clean = false
    @State private var tool: MonitorAssistTool?
    @State private var settings = false
    /// The operator put the connection card away to work without a camera.
    @State private var noticeHidden = false
    /// A value being drummed by holding or dragging its readout.
    @State private var drum: MonitorReadoutValue<PixboomParam>?
    @State private var ownership = MonitorReadoutOwnership()

    private var connected: Bool { model.link == .controlling && model.state != nil }

    var body: some View {
        GeometryReader { outer in
            let insets = outer.safeAreaInsets
            GeometryReader { proxy in
                // Laid out in a larger or smaller space and then scaled, so every control follows.
                let scale = CGFloat(model.assists.uiScale ?? 100) / 100
                let size = CGSize(width: proxy.size.width / scale, height: proxy.size.height / scale)
                let inner = EdgeInsets(
                    top: insets.top / scale, leading: insets.leading / scale, bottom: insets.bottom / scale,
                    trailing: insets.trailing / scale)
                Group {
                    if model.state?.isPlaybackMode == true {
                        MediaScreen(model: model, safeArea: inner)
                    } else if settings {
                        SettingsScreen(model: model, safeArea: inner) { settings = false }
                    } else {
                        monitor(size: size, insets: inner)
                    }
                }
                .frame(width: size.width, height: size.height)
                .scaleEffect(scale)
                .frame(width: proxy.size.width, height: proxy.size.height)
            }
            .ignoresSafeArea()
        }
        .background(Color.black.ignoresSafeArea())
        // Over every page: a refused command must be seen wherever it was sent from.
        .overlay(alignment: .top) {
            if let message = model.message {
                Text(message).font(MonitorTheme.font(13, weight: .medium)).foregroundStyle(MonitorTheme.text)
                    .padding(.horizontal, 16).padding(.vertical, 10)
                    .background(MonitorTheme.raised, in: RoundedRectangle(cornerRadius: 10))
                    .padding(.top, 70)
            }
        }
        .onChange(of: model.link) { _, link in if link == .controlling { noticeHidden = false } }
    }

    private func monitor(size: CGSize, insets: EdgeInsets) -> some View {
        let layout = LiveMonitorLayout.fieldMonitor(
            size: size, safeArea: insets, sourceAspect: model.state?.pictureAspect ?? 16 / 9,
            fill: false, showsValues: true, showsBottomBars: true)
        return ZStack(alignment: .topLeading) {
            Picture(model: model, rect: layout.picture, statusBottom: layout.topDeck.maxY)
            if model.assists.sideShade ?? false { sideShade(layout, size: size) }
            if let presentation = layout.presentation {
                if !clean {
                    // The status row positions its parts relative to its own rectangle.
                    status(presentation)
                        .frame(
                            width: presentation.status.width, height: presentation.status.height, alignment: .topLeading)
                        .position(x: presentation.status.midX, y: presentation.status.midY)
                    values.opacity(open != nil ? 0 : locked ? 0.4 : 1)
                        .frame(width: layout.capture.width, height: max(layout.capture.height, 44), alignment: .bottom)
                        .position(x: layout.capture.midX, y: layout.capture.maxY - max(layout.capture.height, 44) / 2)
                    telemetry.placed(layout.battery)
                    if model.assists.histogram, let bins = model.histogram {
                        let top = max(layout.topDeck.maxY + 8, min(layout.capture.minY, layout.assist.minY) - 108)
                        HistogramView(bins: bins)
                            .placed(CGRect(x: layout.capture.minX + 8, y: top, width: 220, height: 92))
                    }
                }
                systemControls(presentation, layout: layout)
                if !clean {
                    // The palette opens up and to the right of its corner, so it gets that room, not
                    // only the rectangle it takes while closed.
                    let palette = MonitorAssistPaletteLayout.fieldMonitor(
                        presentation, toolCount: AssistSettings.tools.count, safeTop: insets.top)
                    AssistTools(model: model, layout: palette.layout, locked: locked, options: $tool)
                        .frame(width: palette.frame.width, height: palette.frame.height, alignment: .bottomLeading)
                        .position(x: palette.frame.midX, y: palette.frame.midY)
                }
            }
            MonitorRecordingBorder().opacity(model.state?.isRecording == true ? 1 : 0)
                .allowsHitTesting(false)
            if clean && model.state?.isRecording == true {
                RecordStatus(model: model).position(x: size.width / 2, y: 28)
            }
            if !noticeHidden { linkNotice.frame(width: size.width, height: size.height) }
            if let open, !locked {
                // Outside taps close the panel.
                Color.black.opacity(0.001).onTapGesture { self.open = nil }
                panel(open)
                    .frame(maxWidth: min(size.width - 32, 640))
                    .padding(.bottom, 16)
                    .frame(width: size.width, height: size.height, alignment: .bottom)
            }
            if let drum {
                VStack(spacing: 4) {
                    Text(drum.snapshot.title).font(MonitorTheme.font(14, weight: .semibold))
                        .foregroundStyle(MonitorTheme.text)
                    MonitorValueDrum(
                        options: drum.snapshot.options, selection: .constant(drum.snapshot.selection),
                        previewPosition: drum.position)
                }
                .padding(.horizontal, 16).padding(.vertical, 10)
                .background(MonitorTheme.surface.opacity(0.96), in: RoundedRectangle(cornerRadius: 16))
                .frame(maxWidth: min(size.width - 32, 640))
                .position(x: size.width / 2, y: layout.capture.minY - 70)
                .allowsHitTesting(false)
            }
            if let shown = tool, !locked {
                Color.black.opacity(0.001).onTapGesture { tool = nil }
                AssistOptions(model: model, tool: shown, height: size.height) { tool = nil }
                    .frame(width: size.width, height: size.height)
            }
        }
        .frame(width: size.width, height: size.height, alignment: .topLeading)
    }

    private func status(_ presentation: FieldMonitorLayout) -> some View {
        MonitorStatusChrome(
            layout: presentation, status: MonitorStatusPresentation(recording: model.state?.isRecording),
            showsTimecode: false, showsRecording: false,
            storage: {
                HStack(spacing: 20) {
                    readout(model.state?.storageFreeGb.map { "\(Int($0)) GB" } ?? "--", symbol: "sdcard")
                    if let reel = model.state?.reel { readout(reel) }
                    if let voltage = model.state?.voltage { BatteryReadout(voltage: voltage) }
                    if presentation.portrait { RecordStatus(model: model) }
                }
            },
            format: { EmptyView() }, color: { EmptyView() }, mode: { EmptyView() }, link: { EmptyView() },
            corner: { RecordStatus(model: model) })
    }

    private func readout(_ value: String, symbol: String? = nil) -> some View {
        HStack(spacing: 5) {
            if let symbol {
                Image(systemName: symbol).font(.system(size: 12)).foregroundStyle(MonitorTheme.muted)
            }
            Text(value).font(MonitorTheme.font(13, weight: .medium)).monospacedDigit()
                .foregroundStyle(MonitorTheme.text).lineLimit(1)
        }
        .monitorReadoutShadow()
    }

    private func isRing(_ param: PixboomParam) -> Bool { param == .iris && model.irisRing }

    private var values: some View {
        HStack(spacing: 8) {
            ForEach(PixboomParam.allCases) { param in
                let group = model.state?.params[param]
                let ring = isRing(param)
                MonitorReadout(param == .resolution ? "RES" : param.title) {
                    Text(ring ? "RING" : group?.current.map { short(param, $0) } ?? "--")
                }
                .opacity(ring || group?.enabled != true ? 0.5 : 1)
                // A tap opens the panel; holding or dragging drums the value in place.
                .modifier(
                    MonitorReadoutGesture(
                        snapshot: snapshot(param), sourceIdentity: param, isEnabled: connected && !locked,
                        ownership: $ownership, presentationOwner: { drum?.id }, onEvent: drummed))
            }
        }
    }

    private func snapshot(_ param: PixboomParam) -> MonitorReadoutSnapshot? {
        guard let group = model.state?.params[param], group.enabled, model.state?.canAdjustParams == true,
            !isRing(param)
        else { return nil }
        var seen = Set<String>()
        let options = group.options.filter { !$0.disabled && seen.insert($0.label).inserted }.map(\.label)
        guard !options.isEmpty else { return nil }
        let selected = group.options.first { $0.index == group.currentIndex }?.label ?? group.value ?? ""
        return MonitorReadoutSnapshot(title: param.title, options: options, selection: selected)
    }

    private func drummed(_ event: MonitorReadoutEvent<PixboomParam>) {
        switch event {
        case .open(let param): open = param
        case .preview(let value): drum = value
        case .commit(let value, _):
            drum = nil
            if let label = value.changedValue { model.setParameter(value.sourceIdentity, label: label) }
        case .cancel(let id):
            if drum?.id == id { drum = nil }
        }
    }

    /// The link to the camera: its bars and the frame rate of the preview arriving here.
    private var telemetry: some View {
        VStack(spacing: 4) {
            HStack(alignment: .bottom, spacing: 2) {
                ForEach(0..<4, id: \.self) { bar in
                    Capsule().fill(connected ? MonitorTheme.text : MonitorTheme.muted.opacity(0.4))
                        .frame(width: 3, height: CGFloat(4 + bar * 3))
                }
            }
            Text(model.previewFps.map { "\($0) fps" } ?? "-- fps")
                .font(MonitorTheme.font(10, weight: .semibold)).monospacedDigit()
                .foregroundStyle(MonitorTheme.text).fixedSize()
        }
        .monitorReadoutShadow()
        .allowsHitTesting(false)
    }

    private func short(_ param: PixboomParam, _ label: String) -> String {
        switch param {
        case .whiteBalance: WhiteBalanceLabel(label).map { "\($0.kelvin)K" } ?? label
        case .resolution: shortResolution(label)
        default: label
        }
    }

    private func systemControls(_ presentation: FieldMonitorLayout, layout: LiveMonitorLayout) -> some View {
        MonitorSystemControls(
            layout: presentation,
            // A cleared screen keeps only record and DISP.
            visibility: MonitorSystemControlsVisibility(lock: !clean, settings: !clean, media: !clean),
            lock: {
                MonitorLockButton(
                    locked: Binding(get: { locked }, set: { locked = $0; open = nil }), side: layout.lock.width)
            },
            settings: {
                chrome(
                    "Settings", .settings, side: layout.lock.width,
                    enabled: !locked && model.state?.isRecording != true
                ) {
                    open = nil
                    settings = true
                }
            },
            media: {
                chrome(
                    "Media", .film, side: layout.lock.width,
                    enabled: connected && !locked && model.state?.isRecording != true
                ) {
                    open = nil
                    model.setMode(playback: true)
                }
            },
            record: {
                Button {
                    model.toggleRecord()
                } label: {
                    MonitorRecordLamp(
                        diameter: layout.record.width, recording: model.state?.recordButton.recording == true)
                }
                .buttonStyle(.plain)
                .opacity(connected && !locked ? 1 : 0.4)
                .disabled(!connected || locked || model.recordBusy)
                .accessibilityLabel(model.state?.recordButton.label ?? "Record")
            },
            display: {
                MonitorDisplayButton(clean: clean, size: layout.disp.size, enabled: !locked) {
                    clean.toggle()
                    open = nil
                }
            })
    }

    /// Keeps the side buttons legible over a bright picture.
    @ViewBuilder private func sideShade(_ layout: LiveMonitorLayout, size: CGSize) -> some View {
        let shade = Color.black.opacity(0.6)
        let from = min(layout.record.minX, size.width - layout.lock.maxX) - 8
        if !clean {
            shade.placed(CGRect(x: 0, y: 0, width: layout.lock.maxX + 8, height: size.height))
        }
        shade.placed(CGRect(x: from, y: 0, width: max(0, size.width - from), height: size.height))
    }

    private func chrome(
        _ title: String, _ icon: MonitorIcon, side: CGFloat, enabled: Bool, action: @escaping () -> Void
    ) -> some View {
        MonitorChromeButton(title, size: CGSize(width: side, height: side), action: action) {
            icon.frame(width: side * 29 / 54, height: side * 29 / 54)
        }
        .opacity(enabled ? 1 : 0.4)
        .disabled(!enabled)
    }

    @ViewBuilder private var linkNotice: some View {
        let text: (String, String)? =
            switch model.link {
            case .connecting: ("Connecting to camera…", "Join the Pixboom Spark Wi-Fi network.")
            case .disconnected: ("Camera disconnected", "Reconnecting automatically.")
            case .occupied: ("Camera in use", "Another device is controlling the camera.")
            case .stopped: ("Camera not responding", "Stopped trying, so the camera is not flooded.")
            case .controlling: nil
            }
        if let text {
            VStack(spacing: 8) {
                Text(text.0).font(MonitorTheme.font(18, weight: .semibold)).foregroundStyle(MonitorTheme.text)
                Text(text.1).font(MonitorTheme.font(13)).foregroundStyle(MonitorTheme.muted)
                if model.link != .occupied {
                    Text("The camera is probably connected to another device. It accepts one at a time.")
                        .font(MonitorTheme.font(13)).foregroundStyle(MonitorTheme.muted)
                }
                HStack(spacing: 24) {
                    if model.link == .occupied || model.link == .stopped {
                        Button(model.link == .occupied ? "Try again" : "Reconnect") { model.retry() }
                    }
                    Button("Settings") { settings = true }
                    Button("Hide") { noticeHidden = true }
                }
                .font(MonitorTheme.font(14, weight: .semibold)).tint(MonitorTheme.accent)
                .padding(.vertical, 4)
                // iPadOS gives apps no way to open the Wi-Fi list itself.
                Text("Wi-Fi: swipe down from the top right corner and hold the Wi-Fi button.")
                    .font(MonitorTheme.font(12)).foregroundStyle(MonitorTheme.muted)
            }
            .multilineTextAlignment(.center)
            .padding(.horizontal, 24).padding(.vertical, 16)
            .frame(maxWidth: 420)
            .background(MonitorTheme.surface.opacity(0.94), in: RoundedRectangle(cornerRadius: 16))
        }
    }

    private func panel(_ param: PixboomParam) -> some View {
        let group = model.state?.params[param]
        // The camera's own labels, so white balance shows its tint the way the camera records it.
        var seen = Set<String>()
        let options = (group?.options ?? []).filter { !$0.disabled && seen.insert($0.label).inserted }.map(\.label)
        let selected = group?.options.first { $0.index == group?.currentIndex }?.label ?? group?.value ?? ""
        let editable = group?.enabled == true && model.state?.canAdjustParams == true
        let whiteBalance = param == .whiteBalance
        let tint = group?.current.flatMap { WhiteBalanceLabel($0) }?.tintText ?? "--"
        return VStack(alignment: .leading, spacing: 8) {
            HStack(spacing: 20) {
                Text(whiteBalance ? "WB  ·  TINT \(tint)" : param.title)
                    .font(MonitorTheme.font(14, weight: .semibold)).foregroundStyle(MonitorTheme.text)
                Spacer()
                if whiteBalance {
                    Button("Auto WB") { model.autoWhiteBalance() }.disabled(model.state?.canAdjustParams != true)
                }
                Button("Done") { open = nil }
            }
            .font(MonitorTheme.font(14, weight: .semibold)).tint(MonitorTheme.accent)
            if !options.isEmpty && !isRing(param) {
                MonitorValueDrum(
                    options: options,
                    selection: Binding(get: { selected }, set: { model.setParameter(param, label: $0) }),
                    isInteractive: editable,
                    interactionIdentity: { AnyHashable(param) })
            }
            if param == .resolution {
                note("Resolutions come from the camera. For a custom one, add it in the camera's menu first.")
            }
            if param == .iris {
                Toggle("Lens ring (manual iris)", isOn: $model.irisRing)
                    .font(MonitorTheme.font(13)).foregroundStyle(MonitorTheme.text).tint(MonitorTheme.accent)
                note(
                    "The camera does not report a lens set to manual: it takes the new value, but the picture does "
                        + "not change. Switch this on to show RING instead.")
            }
            if whiteBalance {
                note(
                    "Tint comes with the camera's white balance presets. To control it from here, set up the preset "
                        + "with that tint on the camera first.")
            }
        }
        .padding(.horizontal, 16).padding(.vertical, 12)
        .background(MonitorTheme.surface.opacity(0.96), in: RoundedRectangle(cornerRadius: 16))
    }

    private func note(_ text: String) -> some View {
        Text(text).font(MonitorTheme.font(11)).foregroundStyle(MonitorTheme.muted)
    }
}

/// STBY or REC with the running time of the take, at a fixed width. A tap changes what is counted.
struct RecordStatus: View {
    @ObservedObject var model: CineModel

    var body: some View {
        let recording = model.state?.isRecording
        TimelineView(.periodic(from: .now, by: 0.05)) { context in
            HStack(spacing: 8) {
                Circle().fill(recording == true ? MonitorTheme.recording : MonitorTheme.muted)
                    .frame(width: 9, height: 9)
                Text(recording == true ? "REC" : recording == false ? "STBY" : "--")
                    .foregroundStyle(recording == true ? MonitorTheme.recording : MonitorTheme.text)
                Text(value(context.date)).monospacedDigit().foregroundStyle(MonitorTheme.text)
            }
            .font(MonitorTheme.font(13, weight: .semibold))
            .lineLimit(1)
            .frame(width: 208)
            .monitorReadoutShadow()
        }
        .contentShape(Rectangle())
        .onTapGesture { model.assists.timerMode = model.assists.timerMode.next }
    }

    private func value(_ now: Date) -> String {
        let take = model.take
        let elapsed = take.map { max(0, ($0.ended ?? now).timeIntervalSince($0.started)) } ?? 0
        let frames = take == nil ? 0 : take?.captureFps.map { Int(elapsed * $0) }
        let rate = model.assists.timerRate
        let text =
            switch model.assists.timerMode {
            case .real: takeText(elapsed)
            case .frames: "\(frames.map(String.init) ?? "--") FR"
            case .file: (frames.map { takeText(Double($0) / rate.framesPerSecond) } ?? "--") + " @\(rate.rawValue)"
            }
        return (take?.partial == true ? "≈ " : "") + text
    }
}

/// An upright battery beside the volts. The camera reports volts only, so the fill, from 12.0 V to a
/// full 4-cell pack at 16.8 V, is an estimate.
struct BatteryReadout: View {
    let voltage: Double
    @State private var dim = false

    var body: some View {
        // Compare what is shown: 12.04 reads "12.0 V" and counts as 12.0.
        let volts = (voltage * 10).rounded() / 10
        let empty = volts <= 12.0
        let color =
            empty
            ? MonitorTheme.recording
            : volts <= 12.5 ? Color(red: 0.914, green: 0.674, blue: 0.208) : Color(red: 0.18, green: 0.78, blue: 0.42)
        let level = min(1, max(0.18, (volts - 12.0) / 4.8))
        HStack(spacing: 5) {
            VStack(spacing: 0) {
                Rectangle().fill(color).frame(width: 3.5, height: 1.6)
                ZStack(alignment: .bottom) {
                    RoundedRectangle(cornerRadius: 1.8).strokeBorder(color, lineWidth: 1.2)
                    Rectangle().fill(color).frame(width: 4.4, height: 8.8 * level).padding(.bottom, 1.8)
                }
                .frame(width: 8, height: 12.4)
            }
            .accessibilityLabel("Camera battery")
            Text(String(format: "%.1f V", voltage)).font(MonitorTheme.font(13, weight: .medium)).monospacedDigit()
                .foregroundStyle(empty ? color : MonitorTheme.text).lineLimit(1)
        }
        .opacity(empty && dim ? 0.25 : 1)
        .monitorReadoutShadow()
        .onAppear { withAnimation(.easeInOut(duration: 0.6).repeatForever()) { dim = true } }
    }
}

extension View {
    /// At an absolute rectangle of the monitor layout.
    func placed(_ rect: CGRect) -> some View {
        frame(width: rect.width, height: rect.height).position(x: rect.midX, y: rect.midY)
    }
}
