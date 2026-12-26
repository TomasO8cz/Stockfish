import Foundation

public enum MoveClass: String, Codable {
    case best, good, inaccuracy, mistake, blunder
    public var symbol: String {
        switch self { case .best, .good: return ""; case .inaccuracy: return "?!"; case .mistake: return "?"; case .blunder: return "??" }
    }
    public var label: String {
        switch self {
        case .best: return "Nejlepší tah"; case .good: return "Dobrý tah"; case .inaccuracy: return "Nepřesnost"
        case .mistake: return "Chyba"; case .blunder: return "Hrubá chyba"
        }
    }
}

public enum Accuracy {
    public static let mateCp = 10_000
    public static let maxCp = 1_000

    /// Win chance 0..100 for the side whose centipawn score is [cp] (Lichess curve).
    public static func winPercent(_ cp: Int) -> Double {
        let c = Double(min(max(cp, -maxCp), maxCp))
        return 50.0 + 50.0 * (2.0 / (1.0 + exp(-0.00368208 * c)) - 1.0)
    }

    public static func moveAccuracy(_ winDrop: Double) -> Double {
        let d = max(0.0, winDrop)
        return min(max(103.1668 * exp(-0.04354 * d) - 3.1669 + 1.0, 0.0), 100.0)
    }

    public static func classify(_ winDrop: Double, playedBest: Bool) -> MoveClass {
        if playedBest || winDrop < 2.0 { return .best }
        if winDrop < 10.0 { return .good }
        if winDrop < 20.0 { return .inaccuracy }
        if winDrop < 30.0 { return .mistake }
        return .blunder
    }

    public static func gameAccuracy(_ xs: [Double]) -> Double {
        if xs.isEmpty { return 100.0 }
        let arithmetic = xs.reduce(0, +) / Double(xs.count)
        let harmonic = Double(xs.count) / xs.reduce(0.0) { $0 + 1.0 / max($1, 1.0) }
        return min(100.0, (arithmetic + harmonic) / 2.0)
    }
}
