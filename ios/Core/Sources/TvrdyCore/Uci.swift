import Foundation

public struct EngineLine {
    public let multiPv: Int, depth: Int
    public let cp: Int?, mate: Int?
    public let pv: [String]
    /// Centipawns, with mate mapped to a large value.
    public var score: Int {
        if let m = mate { return m > 0 ? Accuracy.mateCp - m : -Accuracy.mateCp - m }
        return cp ?? 0
    }
}

public struct SearchResult { public let best: String?; public let lines: [EngineLine] }

public struct SearchLimit {
    public var depth: Int?, moveTimeMs: Int?, nodes: Int?
    public init(depth: Int? = nil, moveTimeMs: Int? = nil, nodes: Int? = nil) { self.depth = depth; self.moveTimeMs = moveTimeMs; self.nodes = nodes }
    public func command() -> String {
        var c = ["go"]
        if let d = depth { c.append("depth \(d)") }
        if let m = moveTimeMs { c.append("movetime \(m)") }
        if let n = nodes { c.append("nodes \(n)") }
        if depth == nil && moveTimeMs == nil && nodes == nil { c.append("movetime 1000") }
        return c.joined(separator: " ")
    }
}

/// Transport to an engine; the app uses the in-process Stockfish, tests use a process.
public protocol EngineIO: AnyObject {
    func send(_ line: String)
    /// Blocks until a line arrives; nil when the engine ended.
    func readLine() -> String?
    func close()
}

public enum EngineError: Error { case terminated }

/// Minimal UCI client around Stockfish. Not thread safe: use one instance per job.
public final class UciEngine {
    private let io: EngineIO
    public private(set) var name = ""
    public init(io: EngineIO) { self.io = io }

    public func start() throws {
        io.send("uci")
        try readUntil("uciok") { if $0.hasPrefix("id name ") { self.name = String($0.dropFirst(8)) } }
        try isReady()
    }

    public func setOption(_ name: String, _ value: Any) { io.send("setoption name \(name) value \(value)") }
    public func newGame() throws { io.send("ucinewgame"); try isReady() }
    public func isReady() throws { io.send("isready"); try readUntil("readyok") { _ in } }

    public func applyStrength(_ s: Strength) throws {
        let limited = s.limitStrength && s.elo >= Strength.engineMinElo
        setOption("UCI_LimitStrength", limited)
        if limited { setOption("UCI_Elo", s.elo) }
        setOption("Skill Level", s.skillLevel)
        try isReady()
    }

    /// Picks the engine's move for [moves] at strength [s]; weak levels sometimes play a weaker move.
    public func chooseMove(_ moves: [String], _ s: Strength) throws -> String? {
        if s.randomPct > 0 && Int.random(in: 0..<100) < s.randomPct {
            let g = ChessGame()
            for m in moves { g.play(m) }
            if let m = g.board.legalMoves().randomElement() { return m.uci }
        }
        try applyStrength(s)
        if s.blunderPct <= 0 { return try search(nil, moves, s.limit()).best }
        let r = try search(nil, moves, s.limit(), multiPv: 4)
        let others = r.lines.dropFirst().compactMap { $0.pv.first }
        if !others.isEmpty && Int.random(in: 0..<100) < s.blunderPct { return others.randomElement() }
        return r.best
    }

    public func search(_ fen: String?, _ moves: [String], _ limit: SearchLimit, multiPv: Int = 1) throws -> SearchResult {
        setOption("MultiPV", multiPv)
        let pos = fen == nil ? "startpos" : "fen \(fen!)"
        io.send("position \(pos)" + (moves.isEmpty ? "" : " moves \(moves.joined(separator: " "))"))
        io.send(limit.command())
        var last = [Int: EngineLine]()
        var best: String?
        try readUntil("bestmove") { l in
            if l.hasPrefix("bestmove") {
                let p = l.split(separator: " ")
                if p.count > 1, p[1] != "(none)", p[1] != "0000" { best = String(p[1]) }
            } else if let info = UciEngine.parseInfo(l) { last[info.multiPv] = info }
        }
        return SearchResult(best: best, lines: last.values.sorted { $0.multiPv < $1.multiPv })
    }

    private func readUntil(_ prefix: String, _ onLine: (String) -> Void) throws {
        while true {
            guard let line = io.readLine() else { throw EngineError.terminated }
            onLine(line)
            if line.hasPrefix(prefix) { return }
        }
    }

    public func close() { io.send("quit"); io.close() }

    /// Parses an `info ... score ... pv ...` line; nil for lines without a score or pv.
    public static func parseInfo(_ line: String) -> EngineLine? {
        guard line.hasPrefix("info ") else { return nil }
        let t = line.split(separator: " ").map(String.init)
        guard let si = t.firstIndex(of: "score"), let pi = t.firstIndex(of: "pv") else { return nil }
        func after(_ key: String) -> String? { t.firstIndex(of: key).flatMap { $0 + 1 < t.count ? t[$0 + 1] : nil } }
        guard si + 2 < t.count, let v = Int(t[si + 2]) else { return nil }
        if si + 3 < t.count, t[si + 3] == "lowerbound" || t[si + 3] == "upperbound" { return nil }
        let kind = t[si + 1]
        return EngineLine(multiPv: Int(after("multipv") ?? "") ?? 1, depth: Int(after("depth") ?? "") ?? 0,
                          cp: kind == "cp" ? v : nil, mate: kind == "mate" ? v : nil, pv: Array(t[(pi + 1)...]))
    }
}
