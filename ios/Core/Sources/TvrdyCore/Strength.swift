import Foundation

/// Engine strength settings, mapped onto Stockfish's `Skill Level`, `UCI_LimitStrength` and `UCI_Elo`.
/// Mirrors android/core Strength.kt (v0.8).
public struct Strength: Equatable, Codable {
    public var limitStrength: Bool
    public var elo: Int
    public var skillLevel: Int
    public var moveTimeMs: Int
    public var depth: Int?
    /// Below Stockfish's own minimum (1320) strength is lowered by shallow search and weaker moves.
    public var blunderPct: Int
    /// Chance (percent) that a uniformly random legal move is played.
    public var randomPct: Int

    public init(limitStrength: Bool, elo: Int, skillLevel: Int, moveTimeMs: Int, depth: Int? = nil, blunderPct: Int = 0, randomPct: Int = 0) {
        self.limitStrength = limitStrength; self.elo = elo; self.skillLevel = skillLevel
        self.moveTimeMs = moveTimeMs; self.depth = depth; self.blunderPct = blunderPct; self.randomPct = randomPct
    }

    public func limit() -> SearchLimit { SearchLimit(depth: depth, moveTimeMs: moveTimeMs) }

    public static let engineMinElo = 1320
    public static let minElo = 100
    public static let maxElo = 3190
    public static let full = Strength(limitStrength: false, elo: maxElo, skillLevel: 20, moveTimeMs: 2000)

    public static func forElo(_ elo: Int, moveTimeMs: Int = 1000) -> Strength {
        if elo > maxElo { var f = full; f.moveTimeMs = moveTimeMs; return f }
        let e = max(elo, minElo)
        if e < engineMinElo {
            let pct = Int(15.0 + Double(engineMinElo - max(e, 600)) * 55.0 / Double(engineMinElo - 600))
            let rnd = e < 800 ? Int(Double(800 - e) * 90.0 / 700.0) : 0
            return Strength(limitStrength: true, elo: e, skillLevel: 0, moveTimeMs: min(moveTimeMs, 150),
                            depth: e < 900 ? 1 : 2, blunderPct: pct, randomPct: rnd)
        }
        let skill = min(max(Int(Double(e - engineMinElo) * 20.0 / Double(maxElo - engineMinElo)), 0), 20)
        return Strength(limitStrength: true, elo: e, skillLevel: skill, moveTimeMs: moveTimeMs)
    }
}

public enum Preset: String, CaseIterable, Identifiable {
    case beginner, novice, casual, intermediate, club, advanced, expert, master, full
    public var id: String { rawValue }
    public var label: String {
        switch self {
        case .beginner: return "Začátečník"
        case .novice: return "Nováček"
        case .casual: return "Rekreační hráč"
        case .intermediate: return "Mírně pokročilý"
        case .club: return "Klub"
        case .advanced: return "Pokročilý"
        case .expert: return "Expert"
        case .master: return "Mistr"
        case .full: return "Plná síla"
        }
    }
    public var strength: Strength {
        switch self {
        case .beginner: return .forElo(100, moveTimeMs: 100)
        case .novice: return .forElo(400, moveTimeMs: 100)
        case .casual: return .forElo(700, moveTimeMs: 100)
        case .intermediate: return .forElo(1000, moveTimeMs: 150)
        case .club: return .forElo(1400, moveTimeMs: 300)
        case .advanced: return .forElo(1800, moveTimeMs: 600)
        case .expert: return .forElo(2100, moveTimeMs: 900)
        case .master: return .forElo(2500, moveTimeMs: 1500)
        case .full: return .full
        }
    }
}

/// Player rating estimate; K shrinks with games played. Used by adaptive difficulty.
public struct PlayerRating: Codable, Equatable {
    public var rating: Double
    public var games: Int
    public init(rating: Double = 1200.0, games: Int = 0) { self.rating = rating; self.games = games }

    public func after(opponentElo: Int, score: Double) -> PlayerRating {
        let expected = 1.0 / (1.0 + pow(10.0, (Double(opponentElo) - rating) / 400.0))
        let k: Double = games < 10 ? 40 : games < 30 ? 24 : 16
        return PlayerRating(rating: rating + k * (score - expected), games: games + 1)
    }

    public func adaptiveStrength(moveTimeMs: Int = 800) -> Strength {
        Strength.forElo(min(max(Int(rating) + 50, Strength.minElo), Strength.maxElo + 1), moveTimeMs: moveTimeMs)
    }
}
