import Foundation

/// Experience book: verified best moves from analysed games, and engine moves that turned out to be mistakes.
public final class ExperienceBook {
    public final class Entry {
        public var best: String; public var score: Int; public var depth: Int
        public var seen = 1; public var trouble = 0
        public var avoid: [String: Int] = [:]
        init(best: String, score: Int, depth: Int) { self.best = best; self.score = score; self.depth = depth }
    }
    private var entries = [String: Entry]()
    public init() {}
    public var size: Int { entries.count }

    public static func key(_ fen: String) -> String { fen.split(separator: " ").prefix(4).joined(separator: " ") }

    public func learn(_ analysis: GameAnalysis, engineWhite: Bool, maxPly: Int = 60) {
        for m in analysis.moves {
            guard m.ply <= maxPly, let best = m.bestUci, m.depth != 0 else { continue }
            let k = ExperienceBook.key(m.fenBefore)
            if let e = entries[k] {
                e.seen += 1
                if m.depth >= e.depth { e.best = best; e.score = m.evalBeforeCp; e.depth = m.depth }
            } else { entries[k] = Entry(best: best, score: m.evalBeforeCp, depth: m.depth) }
            if m.cls == .mistake || m.cls == .blunder {
                let e = entries[k]!
                if m.white == engineWhite { e.avoid[m.uci, default: 0] += 1 } else { e.trouble += 1 }
            }
        }
    }

    public func probe(_ fen: String, minDepth: Int = 14, legal: (String) -> Bool = { _ in true }) -> String? {
        guard let e = entries[ExperienceBook.key(fen)] else { return nil }
        return (e.depth >= minDepth && e.avoid[e.best] == nil && legal(e.best)) ? e.best : nil
    }

    public func correct(_ fen: String, searched: String, legal: (String) -> Bool = { _ in true }) -> String {
        guard let e = entries[ExperienceBook.key(fen)] else { return searched }
        return (e.avoid[searched] != nil && e.best != searched && legal(e.best)) ? e.best : searched
    }

    public func serialize() -> String {
        entries.keys.sorted().map { k in
            let e = entries[k]!
            let avoid = e.avoid.sorted { $0.key < $1.key }.map { "\($0.key):\($0.value)" }.joined(separator: ",")
            return [k, e.best, String(e.score), String(e.depth), String(e.seen), String(e.trouble), avoid].joined(separator: "|")
        }.joined(separator: "\n")
    }

    public static func deserialize(_ text: String) -> ExperienceBook {
        let book = ExperienceBook()
        for line in text.split(separator: "\n") {
            let p = line.split(separator: "|", omittingEmptySubsequences: false).map(String.init)
            guard p.count >= 7, let sc = Int(p[2]), let d = Int(p[3]) else { continue }
            let e = Entry(best: p[1], score: sc, depth: d)
            e.seen = Int(p[4]) ?? 1; e.trouble = Int(p[5]) ?? 0
            for kv in p[6].split(separator: ",") {
                let a = kv.split(separator: ":")
                if a.count == 2, let n = Int(a[1]) { e.avoid[String(a[0])] = n }
            }
            book.entries[p[0]] = e
        }
        return book
    }
}
