import Foundation
import TvrdyCore

/// File-based storage in the app's Documents folder: games (JSON), experience book, player rating.
final class Store {
    private let dir: URL
    private let gamesDir: URL
    init() {
        dir = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0]
        gamesDir = dir.appendingPathComponent("games", isDirectory: true)
        try? FileManager.default.createDirectory(at: gamesDir, withIntermediateDirectories: true)
    }

    func save(_ g: SavedGame) {
        if let d = try? JSONEncoder().encode(g) { try? d.write(to: gamesDir.appendingPathComponent("\(g.id).json")) }
    }

    func games() -> [SavedGame] {
        let files = (try? FileManager.default.contentsOfDirectory(at: gamesDir, includingPropertiesForKeys: nil)) ?? []
        return files.filter { $0.pathExtension == "json" }
            .compactMap { try? JSONDecoder().decode(SavedGame.self, from: Data(contentsOf: $0)) }
            .sorted { $0.startedAt > $1.startedAt }
    }

    func loadBook() -> ExperienceBook {
        guard let s = try? String(contentsOf: dir.appendingPathComponent("book.txt"), encoding: .utf8) else { return ExperienceBook() }
        return ExperienceBook.deserialize(s)
    }
    func saveBook(_ b: ExperienceBook) { try? b.serialize().write(to: dir.appendingPathComponent("book.txt"), atomically: true, encoding: .utf8) }

    func loadRating() -> PlayerRating {
        guard let d = try? Data(contentsOf: dir.appendingPathComponent("rating.json")),
              let r = try? JSONDecoder().decode(PlayerRating.self, from: d) else { return PlayerRating() }
        return r
    }
    func saveRating(_ r: PlayerRating) {
        if let d = try? JSONEncoder().encode(r) { try? d.write(to: dir.appendingPathComponent("rating.json")) }
    }
}
