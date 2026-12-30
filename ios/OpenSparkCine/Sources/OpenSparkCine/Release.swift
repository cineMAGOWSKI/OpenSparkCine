import Foundation

/// The newest release on GitHub.
enum Release {
    static let page = URL(string: "https://github.com/cineMAGOWSKI/OpenSparkCine/releases/latest")!
    private static let feed = URL(string: "https://api.github.com/repos/cineMAGOWSKI/OpenSparkCine/releases/latest")!

    static func latestVersion() async -> String? {
        var request = URLRequest(url: feed, timeoutInterval: 10)
        request.setValue("OpenSparkCine", forHTTPHeaderField: "User-Agent")
        guard let (data, reply) = try? await URLSession.shared.data(for: request),
            (reply as? HTTPURLResponse)?.statusCode == 200,
            let json = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any],
            let tag = json["tag_name"] as? String
        else { return nil }
        let version = tag.hasPrefix("v") ? String(tag.dropFirst()) : tag
        guard version.wholeMatch(of: #/\d+(\.\d+)*/#) != nil else { return nil }
        return version
    }
}
