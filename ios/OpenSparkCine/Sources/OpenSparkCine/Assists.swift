import MonitorPresentation
import OpenCineMedia
import UIKit

// Exposure and focus tools computed from preview frames. They read the JPEG the camera sends to a
// remote, so they are estimates, not a measurement from the sensor or the raw recording. They only
// change this app; the camera does not know about them.

struct AssistSettings: Codable, Equatable {
    var falseColor = false
    var peaking = false
    var zebra = false
    var histogram = false
    var guidesOn = false
    var grid = false
    var cross = false
    var desqueezeOn = false
    var mirror = false
    var pseudoLog = false
    var guides: Set<MonitorGuideAspect> = [.cinema]
    var guideMask = true
    var desqueeze = 1.33
    var desqueezeCustom = false
    var desqueezeVertical = false
    var zebraLevel = 95
    var zebraColor = MonitorZebraPaint.amber
    var peakingSensitivity = 85
    var peakingColor = MonitorPeakingColor.red
    var logHighlights = 50
    var logShadows = 50
    var logLift = 50
    var falseColorKey = true
    var falseColorStrength = 100
    var keyOpacity = 80
    /// Where the false color key sits, as a part of the free space over the picture.
    var keyX = 0.5
    var keyY = 0.12
    var timerMode = TimerMode.real
    var timerRate = ProjectRate.film
    // Optional, so that settings saved before these were added still load.
    /// Size of the whole interface, in percent.
    var uiScale: Int?
    /// A dark strip behind the buttons at the sides of the monitor.
    var sideShade: Bool?

    static let tools: [MonitorAssistTool] = [
        .falseColor, .peaking, .zebra, .histogram, .guides, .grid, .crosshair, .desqueeze, .mirror, .lut,
    ]

    func isOn(_ tool: MonitorAssistTool) -> Bool {
        self[keyPath: Self.path(tool)]
    }

    mutating func toggle(_ tool: MonitorAssistTool) {
        self[keyPath: Self.path(tool)].toggle()
    }

    private static func path(_ tool: MonitorAssistTool) -> WritableKeyPath<AssistSettings, Bool> {
        switch tool {
        case .falseColor: \.falseColor
        case .peaking: \.peaking
        case .zebra: \.zebra
        case .histogram: \.histogram
        case .guides: \.guidesOn
        case .grid: \.grid
        case .crosshair: \.cross
        case .desqueeze: \.desqueezeOn
        case .mirror: \.mirror
        default: \.pseudoLog
        }
    }

    /// The shape the picture is shown in, from the shape the camera sends.
    func presentedAspect(_ source: Double) -> Double {
        guard desqueezeOn, source > 0 else { return source }
        return desqueezeVertical ? source / desqueeze : source * desqueeze
    }

    static func load() -> AssistSettings {
        guard let data = UserDefaults.standard.data(forKey: "assists"),
            let saved = try? JSONDecoder().decode(AssistSettings.self, from: data)
        else { return AssistSettings() }
        return saved
    }

    func save() {
        if let data = try? JSONEncoder().encode(self) { UserDefaults.standard.set(data, forKey: "assists") }
    }
}

/// Exposure from `from` to `to` IRE and its colour; the legend is drawn from the same list.
struct FalseColorZone {
    let from: Int, to: Int
    let red: Int, green: Int, blue: Int

    static let all = [
        FalseColorZone(from: 0, to: 2, red: 128, green: 0, blue: 160),
        FalseColorZone(from: 3, to: 8, red: 0, green: 80, blue: 220),
        FalseColorZone(from: 38, to: 46, red: 40, green: 180, blue: 60),
        FalseColorZone(from: 52, to: 58, red: 240, green: 120, blue: 160),
        FalseColorZone(from: 94, to: 98, red: 250, green: 220, blue: 30),
        FalseColorZone(from: 99, to: 100, red: 230, green: 30, blue: 30),
    ]
}

struct RenderedFrame: @unchecked Sendable {
    let image: UIImage
    let histogram: [Int]?
}

/// JPEG preview frame to the picture on screen. Pixels are only read when a tool has to look at them.
enum FrameRenderer {
    private static let bitmapInfo = CGImageAlphaInfo.noneSkipFirst.rawValue | CGBitmapInfo.byteOrder32Little.rawValue

    static func render(_ jpeg: Data, aspect: Double?, settings: AssistSettings) -> RenderedFrame? {
        guard let decoded = UIImage(data: jpeg)?.cgImage else { return nil }
        let picture = decoded.cropping(to: pictureArea(decoded.width, decoded.height, aspect)) ?? decoded
        let paints = settings.pseudoLog || settings.falseColor || settings.zebra || settings.peaking
        guard paints || settings.histogram else {
            let image = UIImage(cgImage: picture)
            return RenderedFrame(image: image.preparingForDisplay() ?? image, histogram: nil)
        }
        let width = picture.width, height = picture.height
        var source = [UInt32](repeating: 0, count: width * height)
        let space = CGColorSpaceCreateDeviceRGB()
        let drawn = source.withUnsafeMutableBytes { bytes -> Bool in
            guard
                let context = CGContext(
                    data: bytes.baseAddress, width: width, height: height, bitsPerComponent: 8,
                    bytesPerRow: width * 4, space: space, bitmapInfo: bitmapInfo)
            else { return false }
            context.draw(picture, in: CGRect(x: 0, y: 0, width: width, height: height))
            return true
        }
        guard drawn else { return nil }
        let histogram = settings.histogram ? bins(source) : nil
        var pixels = source
        // False color reads the camera's levels, so it replaces the log view; zebra and peaking read them too.
        if settings.falseColor {
            falseColor(&pixels, strength: settings.falseColorStrength)
        } else if settings.pseudoLog {
            pseudoLog(&pixels, settings)
        }
        if settings.zebra { zebra(&pixels, source, width: width, settings) }
        if settings.peaking { peaking(&pixels, source, width: width, settings) }
        let data = pixels.withUnsafeBytes { Data($0) }
        guard let provider = CGDataProvider(data: data as CFData),
            let image = CGImage(
                width: width, height: height, bitsPerComponent: 8, bitsPerPixel: 32, bytesPerRow: width * 4,
                space: space, bitmapInfo: CGBitmapInfo(rawValue: bitmapInfo), provider: provider, decode: nil,
                shouldInterpolate: true, intent: .defaultIntent)
        else { return nil }
        return RenderedFrame(image: UIImage(cgImage: image), histogram: histogram)
    }

    /// The camera letterboxes the picture into its preview frame.
    private static func pictureArea(_ frameWidth: Int, _ frameHeight: Int, _ aspect: Double?) -> CGRect {
        var width = frameWidth, height = frameHeight
        if let aspect, aspect.isFinite, aspect > 0 {
            let w = max(1, min(frameWidth, Int((Double(frameHeight) * aspect).rounded())))
            let h = max(1, min(frameHeight, Int((Double(frameWidth) / aspect).rounded())))
            // A few pixels of difference is rounding, not a bar.
            if frameWidth - w > 4 { width = w }
            if frameHeight - h > 4 { height = h }
        }
        return CGRect(x: (frameWidth - width) / 2, y: (frameHeight - height) / 2, width: width, height: height)
    }

    @inline(__always) private static func luma(_ pixel: UInt32) -> Int {
        Int(((pixel >> 16 & 0xFF) * 54 + (pixel >> 8 & 0xFF) * 183 + (pixel & 0xFF) * 19) >> 8)
    }

    @inline(__always) private static func rgb(_ r: Int, _ g: Int, _ b: Int) -> UInt32 {
        0xFF00_0000 | UInt32(r) << 16 | UInt32(g) << 8 | UInt32(b)
    }

    private static func rgb(_ color: (Double, Double, Double)) -> UInt32 {
        rgb(Int(color.0 * 255), Int(color.1 * 255), Int(color.2 * 255))
    }

    private static func bins(_ pixels: [UInt32]) -> [Int] {
        var bins = [Int](repeating: 0, count: 256)
        for pixel in pixels { bins[luma(pixel)] += 1 }
        return bins
    }

    private static func falseColor(_ pixels: inout [UInt32], strength: Int) {
        // One colour per luma level, so the zones are looked up once, not per pixel.
        let zones: [FalseColorZone?] = (0..<256).map { value in
            let ire = value * 100 / 255
            return FalseColorZone.all.first { ire >= $0.from && ire <= $0.to }
        }
        let keep = max(0, min(100, strength))
        for index in pixels.indices {
            let pixel = pixels[index]
            let value = luma(pixel)
            let zone = zones[value]
            var r = zone?.red ?? value, g = zone?.green ?? value, b = zone?.blue ?? value
            if keep < 100 {
                r = (Int(pixel >> 16 & 0xFF) * (100 - keep) + r * keep) / 100
                g = (Int(pixel >> 8 & 0xFF) * (100 - keep) + g * keep) / 100
                b = (Int(pixel & 0xFF) * (100 - keep) + b * keep) / 100
            }
            pixels[index] = rgb(r, g, b)
        }
    }

    /// A flatter, log-like view: shadows lifted, contrast lowered, highlights rolled off. It only
    /// reshapes the preview, so detail already clipped there stays clipped.
    private static func pseudoLog(_ pixels: inout [UInt32], _ settings: AssistSettings) {
        let gamma = 1.0 - 0.4 * Double(settings.logShadows) / 100
        let knee = 0.9 - 0.6 * Double(settings.logHighlights) / 100
        let shoulder = 0.6 * Double(settings.logHighlights) / 100
        let black = 0.1 * Double(settings.logLift) / 100
        let curve: [Int] = (0..<256).map { value in
            let lifted = pow(Double(value) / 255, gamma)
            let rolled =
                lifted <= knee || shoulder <= 0 ? lifted : knee + shoulder * (1 - exp(-(lifted - knee) / shoulder))
            return max(0, min(255, Int(((black + (1 - black) * rolled) * 255).rounded())))
        }
        for index in pixels.indices {
            let pixel = pixels[index]
            pixels[index] = rgb(
                curve[Int(pixel >> 16 & 0xFF)], curve[Int(pixel >> 8 & 0xFF)], curve[Int(pixel & 0xFF)])
        }
    }

    /// Diagonal stripes where the level is at or above the threshold.
    private static func zebra(_ pixels: inout [UInt32], _ source: [UInt32], width: Int, _ settings: AssistSettings) {
        let threshold = settings.zebraLevel * 255 / 100
        let color = rgb(settings.zebraColor.rgb)
        for index in pixels.indices
        where ((index % width + index / width) / 4) % 2 == 0 && luma(source[index]) >= threshold {
            pixels[index] = color
        }
    }

    /// Edges with more contrast than the sensitivity asks for.
    private static func peaking(_ pixels: inout [UInt32], _ source: [UInt32], width: Int, _ settings: AssistSettings) {
        guard width > 1, source.count > width else { return }
        let threshold = max(8, min(105, Int((28 + Double(85 - settings.peakingSensitivity) * 0.9).rounded())))
        let color = rgb(settings.peakingColor.rgb)
        for index in 0..<(source.count - width) where index % width != width - 1 {
            let here = luma(source[index])
            if abs(here - luma(source[index + 1])) + abs(here - luma(source[index + width])) > threshold {
                pixels[index] = color
            }
        }
    }
}
