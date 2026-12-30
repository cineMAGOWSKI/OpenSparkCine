// Media library and player built from OpenCine MonitorUI page and playback components.
import MonitorPresentation
import MonitorUI
import OpenCineMedia
import SwiftUI

private let allClips = "all"

private func clock(_ seconds: Double) -> String {
    let total = max(0, Int(seconds))
    return String(format: "%02d:%02d", total / 60, total % 60)
}

struct MediaScreen: View {
    @ObservedObject var model: CineModel
    let safeArea: EdgeInsets
    @State private var category = allClips

    var body: some View {
        let files = model.state?.playback.files ?? []
        if let clip = files.first(where: { $0.name == model.openedClip }) {
            Player(model: model, clip: clip)
        } else {
            library(files)
        }
    }

    private func library(_ files: [Clip]) -> some View {
        let reels = Array(Set(files.map { String($0.name.prefix(5)) })).sorted()
        let categories =
            [MonitorMediaNavigationCategory(id: allClips, title: "All Clips", count: files.count)]
            + reels.map { reel in
                MonitorMediaNavigationCategory(
                    id: reel, title: "Reel \(reel)", count: files.filter { $0.name.hasPrefix(reel) }.count)
            }
        let shown = files.filter { category == allClips || $0.name.hasPrefix(category) }
            .sorted { ($0.recordTime ?? "") > ($1.recordTime ?? "") }
        let free = model.state?.storageFreeGb.map { "\(Int($0)) GB free" } ?? "Camera"
        return MonitorPage(
            safeArea: safeArea, heading: MonitorPageHeading(brand: "Media", title: free),
            backLabel: "Back to live view", back: { model.setMode(playback: false) }
        ) { portrait in
            MonitorMediaNavigation(
                categories: categories, selectedID: category, vertical: !portrait, onSelect: { category = $0 })
        } detail: { _ in
            if shown.isEmpty {
                Text("No clips on camera").font(MonitorTheme.font(14)).foregroundStyle(MonitorTheme.muted)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
            } else {
                VStack(alignment: .leading, spacing: 8) {
                    HStack(spacing: 12) {
                        Text("\(shown.count) clips").font(MonitorTheme.font(12, weight: .medium))
                            .foregroundStyle(MonitorTheme.muted)
                        Spacer()
                        thumbnailControl
                    }
                    ScrollView {
                        LazyVGrid(columns: [GridItem(.adaptive(minimum: 240), spacing: 10)], spacing: 10) {
                            ForEach(shown) { card($0) }
                        }
                    }
                }
            }
        }
        .ignoresSafeArea()
        // Looks again every so often: the camera may be busy now, and the list can grow.
        .task(id: model.autoThumbnails) {
            while model.autoThumbnails && !Task.isCancelled {
                model.autoMakeThumbnails()
                try? await Task.sleep(for: .milliseconds(1500))
            }
        }
    }

    /// The camera sends no thumbnails: this plays the clips that lack one, or stops doing so.
    @ViewBuilder private var thumbnailControl: some View {
        if let run = model.thumbnailRun {
            Text("Thumbnails \(run.done + 1) of \(run.total)").font(MonitorTheme.font(12, weight: .medium))
                .foregroundStyle(MonitorTheme.muted)
            MonitorSettingsActionPill(title: "Stop") { model.stopThumbnails() }
        } else {
            // Read again when one has been stored or the cache cleared.
            let _ = model.thumbnailRevision
            let missing = model.missingThumbnails().count
            if missing > 0 {
                MonitorSettingsActionPill(title: "Make \(missing) thumbnails") { model.makeThumbnails() }
            }
        }
    }

    private func card(_ clip: Clip) -> some View {
        MonitorMediaCell(
            clip: MonitorClipValue(
                id: clip.name, title: clip.title, detail: clip.detail,
                duration: clip.totalFrames.map { clock(Double($0) / playbackFps) }, source: clip.recordTime,
                favorite: model.favorites.contains(clip.name)),
            layout: .grid, tablet: true, selecting: false, selected: false,
            onOpen: { model.openClip(clip) }, onSelect: {}, artworkAspect: 16.0 / 9
        ) {
            // Read again when a new one has been stored.
            let _ = model.thumbnailRevision
            if let image = UIImage(contentsOfFile: CineModel.thumbnailURL(clip.name).path()) {
                Image(uiImage: image).resizable().aspectRatio(contentMode: .fill)
            } else {
                MonitorIcon.film.frame(width: 34, height: 34).foregroundStyle(MonitorTheme.muted)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
            }
        }
    }
}

private struct Player: View {
    @ObservedObject var model: CineModel
    let clip: Clip
    @State private var owner = UUID()
    @State private var scrub: Double?

    var body: some View {
        let playback = model.state?.playback ?? Playback()
        let loaded = playback.selectedFile == clip.name
        let total = loaded ? playback.totalFrames : clip.totalFrames ?? 0
        let duration = Double(total) / playbackFps
        let position = scrub ?? (loaded ? Double(playback.currentFrames) / playbackFps : 0)
        let files = playback.files.sorted { ($0.recordTime ?? "") > ($1.recordTime ?? "") }
        let index = files.firstIndex { $0.name == clip.name } ?? -1
        // The camera acts on whatever it has selected, so never seek or play before this clip is loaded.
        let seek = { (seconds: Double) in
            if loaded { model.seek(min(total, max(0, Int(seconds * playbackFps)))) }
        }

        let value = MonitorPlaybackPresentation(
            item: MonitorPlaybackItemToken(owner: owner, revision: UInt64(max(0, clip.index))),
            title: clip.title, subtitle: clip.detail, source: "Camera", metadata: metadata,
            aspect: model.assists.presentedAspect(model.state?.pictureAspect ?? 16 / 9),
            ready: loaded && model.frame != nil, position: position, duration: duration,
            positionLabel: clock(position), durationLabel: clock(duration),
            // The camera repeats a clip by itself, so playback never ends.
            playing: loaded && playback.isPlaying, reachedEnd: false, scrubbing: scrub != nil, muted: true,
            looping: true, previous: index > 0, next: index >= 0 && index < files.count - 1,
            favorite: model.favorites.contains(clip.name), conform: MonitorConformPreview.Source(),
            conformTarget: nil, haptics: false, loopAvailable: false, shareEnabled: false)

        let actions = MonitorPlaybackActions(
            back: {
                if playback.isPlaying { model.setPlaying(false) }
                model.openedClip = nil
            },
            play: { _, play in
                if !loaded { model.openClip(clip) } else if play != playback.isPlaying { model.setPlaying(play) }
            },
            restart: { _ in seek(0) },
            seekBy: { _, seconds in seek(position + seconds) },
            mute: { _, _ in }, loop: { _, _ in }, conform: { _, _ in },
            adjacent: { _, delta in
                if files.indices.contains(index + delta) { model.openClip(files[index + delta]) }
            },
            favorite: { _ in model.favorites.formSymmetricDifference([clip.name]) },
            share: { _ in },
            beginScrub: { item in
                scrub = position
                return MonitorPlaybackScrubToken(item: item)
            },
            updateScrub: { _, seconds in scrub = seconds },
            updateFrameScrub: { _, seconds, _ in scrub = seconds },
            commitScrub: { _ in
                if let scrub { seek(scrub) }
                scrub = nil
            },
            cancelScrub: { _, _ in scrub = nil })

        MonitorPlaybackScreen(
            value: value, actions: actions,
            picture: {
                if loaded, let frame = model.frame {
                    // Desqueeze applies to playback as well as to the live view.
                    Image(uiImage: frame).resizable()
                        .aspectRatio(model.assists.presentedAspect(frame.size.width / frame.size.height), contentMode: .fit)
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                }
            },
            feedAssists: { _ in EmptyView() },
            canvasAssists: { _, _ in EmptyView() },
            tools: { _ in EmptyView() })
    }

    private var metadata: [MonitorMetadataRow] {
        let balance = clip.whiteBalance.flatMap { WhiteBalanceLabel($0) }
        let rows: [(String, String?)] = [
            ("File", clip.name), ("Recorded", clip.recordTime), ("Resolution", clip.resolution),
            ("Frame rate", clip.fps), ("Shutter", clip.shutter), ("ISO", clip.iso),
            ("White balance", balance.map { "\($0.kelvin)K" } ?? clip.whiteBalance), ("Tint", balance?.tintText),
            ("Size", clip.fileSize), ("Frames", clip.totalFrames.map { "\($0)" }),
            ("Shot over", clip.durationSeconds.map { String(format: "%.2f s", $0) }),
        ]
        return rows.compactMap { label, value in value.map { MonitorMetadataRow(label, $0) } }
    }
}
