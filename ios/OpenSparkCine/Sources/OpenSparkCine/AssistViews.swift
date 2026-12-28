// The assist palette, what the tools draw over the picture, and the options behind a held chip,
// built from OpenCine MonitorUI.
import MonitorPresentation
import MonitorUI
import OpenCineMedia
import SwiftUI

/// Chips that open options when held.
let toolsWithOptions: Set<MonitorAssistTool> = [.peaking, .zebra, .guides, .desqueeze, .lut, .falseColor]

struct AssistTools: View {
    @ObservedObject var model: CineModel
    let layout: MonitorAssistPaletteLayout
    let locked: Bool
    @Binding var options: MonitorAssistTool?
    @State private var usage = MonitorToolUsage()
    @State private var expanded = false

    var body: some View {
        let items = AssistSettings.tools.map { tool in
            MonitorToolItem(
                id: tool.rawValue,
                // The framework's LUT chip is our pseudo log view: the camera sends no log or LUT.
                title: tool == .lut ? "P-LOG" : tool.chipLabel,
                enabled: model.assists.isOn(tool), hasOptions: toolsWithOptions.contains(tool), badge: badge(tool))
        }
        MonitorAssistPalette(
            tools: items,
            layout: layout,
            usage: $usage, expanded: $expanded,
            onToggle: { id in
                if let tool = MonitorAssistTool(rawValue: id), !locked { model.assists.toggle(tool) }
            },
            onOptions: { id in
                if !locked { options = MonitorAssistTool(rawValue: id) }
            },
            icon: { id in
                if let tool = MonitorAssistTool(rawValue: id) { MonitorAssistToolGlyph(tool: tool) }
            })
    }

    private func badge(_ tool: MonitorAssistTool) -> String? {
        switch tool {
        case .desqueeze: MonitorAnamorphicDesqueeze.label(model.assists.desqueeze)
        case .zebra: "\(model.assists.zebraLevel)"
        case .guides:
            model.assists.guides.max { $0.aspectRatio < $1.aspectRatio }.map {
                MonitorGuideAspect.chipLabel(
                    primary: $0, selected: model.assists.guides, custom: MonitorGuideCustomRatio.standard)
            }
        default: nil
        }
    }
}

/// The live picture with the framing tools drawn over it.
struct Picture: View {
    @ObservedObject var model: CineModel
    let rect: CGRect
    /// Bottom edge of the status row, which the label must stay clear of.
    let statusBottom: CGFloat

    var body: some View {
        if let frame = model.frame, frame.size.height > 0 {
            let assists = model.assists
            let aspect = assists.presentedAspect(frame.size.width / frame.size.height)
            let width = min(rect.width, rect.height * aspect)
            let size = CGSize(width: width, height: width / aspect)
            let feed = CGRect(origin: .zero, size: size)
            ZStack(alignment: .topLeading) {
                Image(uiImage: frame).resizable().frame(width: size.width, height: size.height)
                    .scaleEffect(x: assists.mirror ? -1 : 1)
                    .accessibilityLabel("Live view")
                if assists.grid { MonitorFeedGrid(feed: feed) }
                if assists.cross { MonitorFeedCrosshair(feed: feed) }
                if assists.guidesOn {
                    MonitorAspectGuideFrames(selectedRatios: assists.guides, maskEnabled: assists.guideMask, feed: feed)
                }
                changes(assists).padding(.horizontal, 12).frame(width: size.width)
                    .padding(.top, max(52, statusBottom + 12 - (rect.midY - size.height / 2)))
                if assists.falseColor && assists.falseColorKey { FalseColorKey(model: model, area: size) }
            }
            .frame(width: size.width, height: size.height, alignment: .topLeading)
            .position(x: rect.midX, y: rect.midY)
        }
    }

    /// What is changing the picture, spelled out, so a squeeze is never on without saying so.
    @ViewBuilder private func changes(_ assists: AssistSettings) -> some View {
        let active = [
            assists.desqueezeOn
                ? "DE-SQ \(MonitorAnamorphicDesqueeze.label(assists.desqueeze))"
                    + (assists.desqueezeVertical ? " vertical" : "")
                : nil,
            assists.pseudoLog && !assists.falseColor ? "PSEUDO LOG" : nil,
        ].compactMap { $0 }
        if !active.isEmpty {
            Text(active.joined(separator: "   "))
                .font(MonitorTheme.font(11, weight: .semibold)).foregroundStyle(MonitorTheme.text)
                .padding(.horizontal, 10).padding(.vertical, 4)
                .background(MonitorTheme.surface.opacity(0.85), in: RoundedRectangle(cornerRadius: 8))
        }
    }
}

private let falseColorLegend = MonitorFalseColorReferenceValues(
    subtitle: "IRE",
    segments: FalseColorZone.all.enumerated().map { index, zone in
        MonitorFalseColorReferenceSegment(
            id: index, lowerFraction: Double(zone.from) / 100, upperFraction: Double(min(zone.to + 1, 100)) / 100,
            red: Double(zone.red) / 255, green: Double(zone.green) / 255, blue: Double(zone.blue) / 255)
    },
    axisLabels: ["0", "25", "50", "75", "100"])

/// The key to the false colors, which can be dragged about the picture.
private struct FalseColorKey: View {
    @ObservedObject var model: CineModel
    let area: CGSize
    @State private var start: CGPoint?

    var body: some View {
        let size = MonitorFalseColorReference.panelSize
        let free = CGSize(width: max(1, area.width - size.width), height: max(1, area.height - size.height))
        MonitorFalseColorReference(values: falseColorLegend)
            .frame(width: size.width, height: size.height)
            .opacity(Double(model.assists.keyOpacity) / 100)
            .offset(x: free.width * model.assists.keyX, y: free.height * model.assists.keyY)
            .gesture(
                DragGesture(coordinateSpace: .global)
                    .onChanged { drag in
                        let from = start ?? CGPoint(x: model.assists.keyX, y: model.assists.keyY)
                        start = from
                        model.assists.keyX = min(1, max(0, from.x + drag.translation.width / free.width))
                        model.assists.keyY = min(1, max(0, from.y + drag.translation.height / free.height))
                    }
                    .onEnded { _ in start = nil })
    }
}

struct HistogramView: View {
    let bins: [Int]

    var body: some View {
        Canvas { context, size in
            // The end bins would flatten everything else when a frame is clipped.
            let peak = max(1, bins.dropFirst().dropLast().max() ?? 1)
            let step = size.width / CGFloat(bins.count)
            for (index, count) in bins.enumerated() {
                let height = size.height * min(1, CGFloat(count) / CGFloat(peak))
                context.fill(
                    Path(CGRect(x: CGFloat(index) * step, y: size.height - height, width: step, height: height)),
                    with: .color(.white.opacity(0.75)))
            }
        }
        .padding(8)
        .background(Color.black.opacity(0.55), in: RoundedRectangle(cornerRadius: 10))
        .allowsHitTesting(false)
    }
}

/// A scrolling card in the middle of the monitor with the tool's on/off switch and Done.
struct AssistOptions: View {
    @ObservedObject var model: CineModel
    let tool: MonitorAssistTool
    let height: CGFloat
    let close: () -> Void
    @State private var family = MonitorGuideFamily.film

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(spacing: 20) {
                Text(title).font(MonitorTheme.font(14, weight: .semibold)).foregroundStyle(MonitorTheme.text)
                Spacer()
                Button(model.assists.isOn(tool) ? "Turn off" : "Turn on") { model.assists.toggle(tool) }
                Button("Done", action: close)
            }
            .font(MonitorTheme.font(14, weight: .semibold)).tint(MonitorTheme.accent)
            ViewThatFits(in: .vertical) {
                content
                ScrollView { content }
            }
        }
        .padding(.horizontal, 16).padding(.vertical, 12)
        .frame(maxWidth: 460)
        .background(MonitorTheme.surface.opacity(0.96), in: RoundedRectangle(cornerRadius: 16))
        .frame(maxHeight: height - 24)
    }

    private var title: String {
        switch tool {
        case .peaking: "Focus Peaking"
        case .zebra: "Zebra"
        case .lut: "Pseudo Log"
        case .falseColor: "False Color"
        case .guides: "Frame Guides"
        default: "Anamorphic Desqueeze"
        }
    }

    /// A value of the settings; changing one of a tool's values also turns the tool on.
    private func value<T>(_ path: WritableKeyPath<AssistSettings, T>, enables: Bool = true) -> Binding<T> {
        Binding(
            get: { model.assists[keyPath: path] },
            set: { new in
                var next = model.assists
                next[keyPath: path] = new
                if enables && !next.isOn(tool) { next.toggle(tool) }
                model.assists = next
            })
    }

    @ViewBuilder private var content: some View {
        VStack(alignment: .leading, spacing: 8) {
            switch tool {
            case .peaking:
                MonitorPeakingMenu(
                    options: Binding(
                        get: {
                            MonitorPeakingOptions(
                                color: model.assists.peakingColor,
                                sensitivityPercent: model.assists.peakingSensitivity)
                        },
                        set: {
                            var next = model.assists
                            next.peakingColor = $0.color
                            next.peakingSensitivity = $0.sensitivityPercent
                            next.peaking = true
                            model.assists = next
                        }),
                    colors: MonitorPeakingColor.allCases.map {
                        MonitorSettingsColorDot(value: $0, title: $0.rawValue, color: color($0.rgb))
                    },
                    sensitivityHelp: "Higher marks finer detail.", colorHelp: "The colour of the marked edges.")
            case .zebra:
                MonitorSettingsInlineRow(
                    title: "Threshold", help: "Stripes everything at or above this level.", showTopDivider: false,
                    stacked: true
                ) {
                    MonitorSettingsPercentSlider(value: value(\.zebraLevel), range: 50...100)
                }
                MonitorSettingsInlineRow(title: "Color", stacked: true) {
                    MonitorSettingsColorDots(
                        colors: MonitorZebraPaint.allCases.map {
                            MonitorSettingsColorDot(value: $0, title: $0.rawValue, color: color($0.rgb))
                        },
                        selected: model.assists.zebraColor,
                        onSelect: { value(\.zebraColor).wrappedValue = $0 })
                }
            case .lut:
                slider("Highlights", "How early and how hard bright areas roll off.", \.logHighlights, first: true)
                slider("Shadows", "How far dark areas are lifted.", \.logShadows)
                slider("Black lift", "How grey black becomes: more is flatter.", \.logLift)
            case .falseColor:
                MonitorFalseColorReference(values: falseColorLegend)
                Text(
                    "Purple crushed black, blue near black, green mid grey, pink skin, yellow near clipping, red "
                        + "clipped. Everything else stays grey."
                )
                .font(MonitorTheme.font(11)).foregroundStyle(MonitorTheme.muted)
                MonitorSettingsInlineRow(title: "Color strength", help: "Lower lets the picture show through.", stacked: true) {
                    MonitorSettingsPercentSlider(value: value(\.falseColorStrength), range: 20...100)
                }
                MonitorSettingsInlineRow(
                    title: "Legend opacity", help: "Drag the legend on the picture to move it.", stacked: true
                ) {
                    MonitorSettingsPercentSlider(value: value(\.keyOpacity, enables: false), range: 30...100)
                }
                MonitorSettingsSwitchInlineRow(title: "Legend on picture", isOn: model.assists.falseColorKey) {
                    model.assists.falseColorKey.toggle()
                }
            case .guides:
                MonitorGuidesMenu(
                    family: $family, selected: model.assists.guides, mask: value(\.guideMask, enables: false),
                    onToggle: { aspect in
                        var next = model.assists
                        next.guides.formSymmetricDifference([aspect])
                        next.guidesOn = !next.guides.isEmpty
                        model.assists = next
                    })
            default:
                MonitorDesqueezeMenu(
                    selected: MonitorDesqueezePreset.matching(model.assists.desqueeze), custom: model.assists.desqueezeCustom,
                    factor: Binding(
                        get: { model.assists.desqueeze },
                        set: { value(\.desqueeze).wrappedValue = MonitorAnamorphicDesqueeze.snap($0) }),
                    horizontal: Binding(
                        get: { !model.assists.desqueezeVertical },
                        set: { value(\.desqueezeVertical).wrappedValue = !$0 }),
                    help: "Widens an anamorphic picture for viewing. The recording is not changed.",
                    onSelect: { preset in
                        var next = model.assists
                        next.desqueezeOn = true
                        next.desqueezeCustom = preset == nil
                        if let preset { next.desqueeze = preset.factor }
                        model.assists = next
                    },
                    onFinish: {})
            }
        }
    }

    private func slider(
        _ title: String, _ help: String, _ path: WritableKeyPath<AssistSettings, Int>, first: Bool = false
    ) -> some View {
        MonitorSettingsInlineRow(title: title, help: help, showTopDivider: !first, stacked: true) {
            MonitorSettingsPercentSlider(value: value(path), range: 0...100)
        }
    }

    private func color(_ rgb: (Double, Double, Double)) -> Color {
        Color(red: rgb.0, green: rgb.1, blue: rgb.2)
    }
}
