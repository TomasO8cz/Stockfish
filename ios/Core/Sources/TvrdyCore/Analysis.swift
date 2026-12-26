import Foundation

public struct MoveAnalysis: Codable {
    public let ply: Int
    public let white: Bool
    public let uci: String
    public let san: String
    public let fenBefore: String
    public let evalBeforeCp: Int
    public let evalAfterCp: Int
    public let bestUci: String?
    public let bestSan: String?
    public let bestLine: [String]
    public let winBefore: Double
    public let winAfter: Double
    public let cpLoss: Int
    public let accuracy: Double
    public let cls: MoveClass
    public let depth: Int
    public var whiteEvalAfter: Int { white ? evalAfterCp : -evalAfterCp }
}

public struct SideSummary: Codable {
    public let accuracy: Double, acpl: Double
    public let best: Int, good: Int, inaccuracies: Int, mistakes: Int, blunders: Int
}

public struct GameAnalysis: Codable {
    public let moves: [MoveAnalysis]
    public let white: SideSummary, black: SideSummary
    public let depth: Int
    public func summary(whiteSide: Bool) -> SideSummary { whiteSide ? white : black }
}

/// Evaluates every position of a game and rates each move against the engine's best choice.
public final class GameAnalyzer {
    private let engine: UciEngine
    private let depth: Int
    public init(engine: UciEngine, depth: Int = 18) { self.engine = engine; self.depth = depth }

    struct Eval { let cp: Int; let best: String?; let line: [String]; let depth: Int }

    public func analyze(_ uciMoves: [String], startFen: String? = nil, onProgress: (Int, Int) -> Void = { _, _ in }) throws -> GameAnalysis {
        var board = startFen == nil ? Board.start() : try Board.fromFen(startFen!)
        var boards = [board]
        var moves = [Move]()
        for u in uciMoves {
            guard let m = board.parseUci(u) else { throw ChessError.badFen("Illegal move \(u)") }
            moves.append(m); board = board.play(m); boards.append(board)
        }
        var evals = [Eval]()
        for (i, b) in boards.enumerated() {
            onProgress(i, boards.count)
            if b.isMated() { evals.append(Eval(cp: -Accuracy.mateCp, best: nil, line: [], depth: 0)) }
            else if b.isDrawByRule() || b.legalMoves().isEmpty { evals.append(Eval(cp: 0, best: nil, line: [], depth: 0)) }
            else {
                let r = try engine.search(startFen, Array(uciMoves.prefix(i)), SearchLimit(depth: depth))
                let l = r.lines.first
                evals.append(Eval(cp: l?.score ?? 0, best: r.best, line: l?.pv ?? [], depth: l?.depth ?? 0))
            }
        }
        onProgress(boards.count, boards.count)

        var out = [MoveAnalysis]()
        for (i, m) in moves.enumerated() {
            let before = boards[i]
            let uci = uciMoves[i]
            let e = evals[i]
            let playedBest = e.best == uci
            let evalAfter = -evals[i + 1].cp
            let evalBefore = e.cp
            let winBefore = Accuracy.winPercent(evalBefore), winAfter = Accuracy.winPercent(evalAfter)
            let drop = playedBest ? 0.0 : max(0.0, winBefore - winAfter)
            func clamp(_ v: Int) -> Int { min(max(v, -Accuracy.maxCp), Accuracy.maxCp) }
            out.append(MoveAnalysis(
                ply: i + 1, white: before.whiteToMove, uci: uci, san: before.san(m), fenBefore: before.fen(),
                evalBeforeCp: evalBefore, evalAfterCp: evalAfter, bestUci: e.best,
                bestSan: e.best.flatMap { u in before.parseUci(u).map { before.san($0) } },
                bestLine: GameAnalyzer.pvToSan(before, e.line),
                winBefore: winBefore, winAfter: winAfter,
                cpLoss: playedBest ? 0 : max(0, clamp(evalBefore) - clamp(evalAfter)),
                accuracy: Accuracy.moveAccuracy(drop), cls: Accuracy.classify(drop, playedBest: playedBest), depth: e.depth))
        }
        return GameAnalysis(moves: out, white: GameAnalyzer.summarize(out.filter { $0.white }),
                            black: GameAnalyzer.summarize(out.filter { !$0.white }), depth: depth)
    }

    public static func summarize(_ ms: [MoveAnalysis]) -> SideSummary {
        SideSummary(accuracy: Accuracy.gameAccuracy(ms.map { $0.accuracy }),
                    acpl: ms.isEmpty ? 0 : Double(ms.reduce(0) { $0 + $1.cpLoss }) / Double(ms.count),
                    best: ms.filter { $0.cls == .best }.count, good: ms.filter { $0.cls == .good }.count,
                    inaccuracies: ms.filter { $0.cls == .inaccuracy }.count, mistakes: ms.filter { $0.cls == .mistake }.count,
                    blunders: ms.filter { $0.cls == .blunder }.count)
    }

    public static func pvToSan(_ board: Board, _ pv: [String], max: Int = 6) -> [String] {
        var b = board
        var out = [String]()
        for u in pv.prefix(max) {
            guard let m = b.parseUci(u) else { break }
            out.append(b.san(m)); b = b.play(m)
        }
        return out
    }
}
