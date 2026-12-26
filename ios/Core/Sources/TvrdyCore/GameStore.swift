import Foundation

public struct SavedGame: Codable, Identifiable {
    public var id: String
    public var startedAt: Double          // ms since 1970
    public var userWhite: Bool
    public var engineElo: Int
    public var moves: [String]
    public var result: String
    public var analysis: GameAnalysis?
    public var training: Bool

    public init(id: String, startedAt: Double, userWhite: Bool, engineElo: Int, moves: [String], result: String, analysis: GameAnalysis? = nil, training: Bool = false) {
        self.id = id; self.startedAt = startedAt; self.userWhite = userWhite; self.engineElo = engineElo
        self.moves = moves; self.result = result; self.analysis = analysis; self.training = training
    }

    /// Score for the human player: 1, 0.5, 0, or nil if unfinished.
    public var userScore: Double? {
        switch result {
        case "1-0": return userWhite ? 1 : 0
        case "0-1": return userWhite ? 0 : 1
        case "1/2-1/2": return 0.5
        default: return nil
        }
    }

    public func pgn() -> String {
        var b = Board.start()
        let engine = "Stockfish \(engineElo)"
        var s = "[Event \"Tvrdý Šachy\"]\n[Result \"\(result)\"]\n[White \"\(userWhite ? "Hráč" : engine)\"]\n[Black \"\(userWhite ? engine : "Hráč")\"]\n\n"
        for (i, u) in moves.enumerated() {
            guard let m = b.parseUci(u) else { continue }
            if i % 2 == 0 { s += "\(i / 2 + 1). " }
            s += b.san(m)
            if let c = analysis?.moves[safe: i]?.cls { s += c.symbol }
            s += " "
            b = b.play(m)
        }
        return s + result + "\n"
    }
}

extension Array {
    subscript(safe i: Int) -> Element? { indices.contains(i) ? self[i] : nil }
}
