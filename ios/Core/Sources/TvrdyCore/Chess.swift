import Foundation

/// Piece codes: 1 pawn .. 6 king, positive for White, negative for Black. Squares: a1 = 0, h1 = 7, a8 = 56.
public enum Piece {
    public static let P = 1, N = 2, B = 3, R = 4, Q = 5, K = 6
    static let letters = Array("pnbrqk")
    static func fromChar(_ c: Character) -> Int? {
        guard let i = letters.firstIndex(of: Character(c.lowercased())) else { return nil }
        return c.isUppercase ? i + 1 : -(i + 1)
    }
    public static func toChar(_ p: Int) -> Character {
        let l = letters[abs(p) - 1]
        return p > 0 ? Character(l.uppercased()) : l
    }
}

public func squareName(_ s: Int) -> String {
    let f = Character(UnicodeScalar(UInt8(97 + s % 8)))
    return "\(f)\(s / 8 + 1)"
}
public func squareOf(_ name: String) -> Int {
    let u = Array(name.utf8)
    return Int(u[0] - 97) + Int(u[1] - 49) * 8
}

public struct Move: Hashable, Codable {
    public let from: Int, to: Int, promo: Int
    public init(from: Int, to: Int, promo: Int = 0) { self.from = from; self.to = to; self.promo = promo }
    public var uci: String {
        squareName(from) + squareName(to) + (promo != 0 ? String(Piece.letters[promo - 1]) : "")
    }
}

/// Immutable chess position with legal move generation.
public struct Board {
    private let sq: [Int]
    public let whiteToMove: Bool
    public let castling: Int   // 1 = white O-O, 2 = white O-O-O, 4 = black O-O, 8 = black O-O-O
    public let epSquare: Int   // -1 when none
    public let halfmove: Int
    public let fullmove: Int

    static let knight = [(1, 2), (2, 1), (2, -1), (1, -2), (-1, -2), (-2, -1), (-2, 1), (-1, 2)]
    static let king = [(1, 0), (1, 1), (0, 1), (-1, 1), (-1, 0), (-1, -1), (0, -1), (1, -1)]
    static let diag = [(1, 1), (-1, 1), (-1, -1), (1, -1)]
    static let ortho = [(1, 0), (-1, 0), (0, 1), (0, -1)]
    public static let startFen = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"

    private init(sq: [Int], whiteToMove: Bool, castling: Int, epSquare: Int, halfmove: Int, fullmove: Int) {
        self.sq = sq; self.whiteToMove = whiteToMove; self.castling = castling
        self.epSquare = epSquare; self.halfmove = halfmove; self.fullmove = fullmove
    }

    public func at(_ s: Int) -> Int { sq[s] }

    public static func start() -> Board { try! fromFen(startFen) }

    public static func fromFen(_ fen: String) throws -> Board {
        let p = fen.split(whereSeparator: { $0 == " " || $0 == "\t" }).map(String.init)
        guard p.count >= 4 else { throw ChessError.badFen(fen) }
        var sq = [Int](repeating: 0, count: 64)
        let rows = p[0].split(separator: "/", omittingEmptySubsequences: false)
        guard rows.count == 8 else { throw ChessError.badFen(fen) }
        for (i, row) in rows.enumerated() {
            var f = 0
            let r = 7 - i
            for ch in row {
                if let d = ch.wholeNumberValue { f += d }
                else {
                    guard f < 8, let pc = Piece.fromChar(ch) else { throw ChessError.badFen(fen) }
                    sq[r * 8 + f] = pc; f += 1
                }
            }
            guard f == 8 else { throw ChessError.badFen(fen) }
        }
        var c = 0
        for ch in p[2] {
            switch ch { case "K": c |= 1; case "Q": c |= 2; case "k": c |= 4; case "q": c |= 8; default: break }
        }
        return Board(sq: sq, whiteToMove: p[1] == "w", castling: c,
                     epSquare: p[3] == "-" ? -1 : squareOf(p[3]),
                     halfmove: p.count > 4 ? Int(p[4]) ?? 0 : 0, fullmove: p.count > 5 ? Int(p[5]) ?? 1 : 1)
    }

    // ---- FEN ----
    public func fen() -> String {
        var s = ""
        for r in stride(from: 7, through: 0, by: -1) {
            var empty = 0
            for f in 0..<8 {
                let p = sq[r * 8 + f]
                if p == 0 { empty += 1 } else {
                    if empty > 0 { s += String(empty); empty = 0 }
                    s.append(Piece.toChar(p))
                }
            }
            if empty > 0 { s += String(empty) }
            if r > 0 { s += "/" }
        }
        var c = ""
        if castling & 1 != 0 { c += "K" }; if castling & 2 != 0 { c += "Q" }
        if castling & 4 != 0 { c += "k" }; if castling & 8 != 0 { c += "q" }
        if c.isEmpty { c = "-" }
        return "\(s) \(whiteToMove ? "w" : "b") \(c) \(epSquare >= 0 ? squareName(epSquare) : "-") \(halfmove) \(fullmove)"
    }

    /// Position identity for repetition: placement, side, castling, en passant.
    public func key() -> String { fen().split(separator: " ").prefix(4).joined(separator: " ") }

    // ---- attacks ----
    private func attacked(_ target: Int, byWhite: Bool) -> Bool {
        let tf = target % 8, tr = target / 8
        let sign = byWhite ? 1 : -1
        let pr = tr + (byWhite ? -1 : 1)
        if (0...7).contains(pr) {
            for df in [-1, 1] {
                let f = tf + df
                if (0...7).contains(f) && sq[pr * 8 + f] == sign * Piece.P { return true }
            }
        }
        for (df, dr) in Board.knight {
            let f = tf + df, r = tr + dr
            if (0...7).contains(f) && (0...7).contains(r) && sq[r * 8 + f] == sign * Piece.N { return true }
        }
        for (df, dr) in Board.king {
            let f = tf + df, r = tr + dr
            if (0...7).contains(f) && (0...7).contains(r) && sq[r * 8 + f] == sign * Piece.K { return true }
        }
        for (df, dr) in Board.diag + Board.ortho {
            let isDiag = df != 0 && dr != 0
            var f = tf + df, r = tr + dr
            while (0...7).contains(f) && (0...7).contains(r) {
                let p = sq[r * 8 + f]
                if p != 0 {
                    if p * sign > 0 {
                        let t = abs(p)
                        if t == Piece.Q || (isDiag && t == Piece.B) || (!isDiag && t == Piece.R) { return true }
                    }
                    break
                }
                f += df; r += dr
            }
        }
        return false
    }

    private func kingSquare(_ white: Bool) -> Int { sq.firstIndex(of: white ? Piece.K : -Piece.K) ?? -1 }
    public func isCheck() -> Bool {
        let k = kingSquare(whiteToMove)
        return k >= 0 && attacked(k, byWhite: !whiteToMove)
    }

    // ---- move generation ----
    private func pseudoMoves() -> [Move] {
        var out = [Move](); out.reserveCapacity(48)
        let sign = whiteToMove ? 1 : -1
        for from in 0..<64 {
            let p = sq[from]
            if p * sign <= 0 { continue }
            let f0 = from % 8, r0 = from / 8
            switch abs(p) {
            case Piece.P:
                let dir = sign, startRank = whiteToMove ? 1 : 6, promoRank = whiteToMove ? 7 : 0
                let r1 = r0 + dir
                func push(_ to: Int) {
                    if to / 8 == promoRank { for pr in [Piece.Q, Piece.R, Piece.B, Piece.N] { out.append(Move(from: from, to: to, promo: pr)) } }
                    else { out.append(Move(from: from, to: to)) }
                }
                if (0...7).contains(r1) && sq[r1 * 8 + f0] == 0 {
                    push(r1 * 8 + f0)
                    if r0 == startRank && sq[(r0 + 2 * dir) * 8 + f0] == 0 { out.append(Move(from: from, to: (r0 + 2 * dir) * 8 + f0)) }
                }
                for df in [-1, 1] {
                    let f = f0 + df
                    if !(0...7).contains(f) || !(0...7).contains(r1) { continue }
                    let to = r1 * 8 + f
                    if sq[to] * sign < 0 { push(to) } else if to == epSquare { out.append(Move(from: from, to: to)) }
                }
            case Piece.N:
                for (df, dr) in Board.knight { step(from, f0 + df, r0 + dr, sign, &out) }
            case Piece.K:
                for (df, dr) in Board.king { step(from, f0 + df, r0 + dr, sign, &out) }
                castleMoves(from, &out)
            default:
                let dirs: [(Int, Int)] = abs(p) == Piece.B ? Board.diag : abs(p) == Piece.R ? Board.ortho : Board.diag + Board.ortho
                for (df, dr) in dirs {
                    var f = f0 + df, r = r0 + dr
                    while (0...7).contains(f) && (0...7).contains(r) {
                        let t = sq[r * 8 + f]
                        if t * sign > 0 { break }
                        out.append(Move(from: from, to: r * 8 + f))
                        if t != 0 { break }
                        f += df; r += dr
                    }
                }
            }
        }
        return out
    }

    private func step(_ from: Int, _ f: Int, _ r: Int, _ sign: Int, _ out: inout [Move]) {
        if !(0...7).contains(f) || !(0...7).contains(r) { return }
        if sq[r * 8 + f] * sign <= 0 { out.append(Move(from: from, to: r * 8 + f)) }
    }

    private func castleMoves(_ from: Int, _ out: inout [Move]) {
        let white = whiteToMove
        let base = white ? 0 : 56
        if from != base + 4 { return }
        let enemy = !white
        if attacked(from, byWhite: enemy) { return }
        let k = white ? 1 : 4, q = white ? 2 : 8
        let rook = white ? Piece.R : -Piece.R
        if castling & k != 0 && sq[base + 5] == 0 && sq[base + 6] == 0 && sq[base + 7] == rook &&
            !attacked(base + 5, byWhite: enemy) && !attacked(base + 6, byWhite: enemy) { out.append(Move(from: from, to: base + 6)) }
        if castling & q != 0 && sq[base + 3] == 0 && sq[base + 2] == 0 && sq[base + 1] == 0 && sq[base] == rook &&
            !attacked(base + 3, byWhite: enemy) && !attacked(base + 2, byWhite: enemy) { out.append(Move(from: from, to: base + 2)) }
    }

    public func legalMoves() -> [Move] {
        pseudoMoves().filter { m in
            let b = play(m)
            let ks = b.kingSquare(whiteToMove)
            return ks >= 0 && !b.attacked(ks, byWhite: !whiteToMove)
        }
    }

    public func play(_ m: Move) -> Board {
        var n = sq
        let p = n[m.from]
        let white = p > 0
        var cap = n[m.to] != 0
        var ep = -1
        n[m.to] = m.promo != 0 ? (white ? m.promo : -m.promo) : p
        n[m.from] = 0
        if abs(p) == Piece.P {
            if m.to == epSquare && sq[m.to] == 0 && m.from % 8 != m.to % 8 { n[m.to + (white ? -8 : 8)] = 0; cap = true }
            if abs(m.to - m.from) == 16 { ep = (m.from + m.to) / 2 }
        }
        if abs(p) == Piece.K && abs(m.to - m.from) == 2 {
            let base = white ? 0 : 56
            if m.to == base + 6 { n[base + 5] = n[base + 7]; n[base + 7] = 0 } else { n[base + 3] = n[base]; n[base] = 0 }
        }
        var c = castling
        func clear(_ s: Int) {
            switch s {
            case 4: c &= ~3; case 60: c &= ~12; case 7: c &= ~1; case 0: c &= ~2; case 63: c &= ~4; case 56: c &= ~8
            default: break
            }
        }
        clear(m.from); clear(m.to)
        return Board(sq: n, whiteToMove: !whiteToMove, castling: c, epSquare: ep,
                     halfmove: (cap || abs(p) == Piece.P) ? 0 : halfmove + 1, fullmove: whiteToMove ? fullmove : fullmove + 1)
    }

    /// The legal move matching UCI text, or nil.
    public func parseUci(_ s: String) -> Move? { legalMoves().first { $0.uci == s } }

    // ---- status ----
    public func isMated() -> Bool { isCheck() && legalMoves().isEmpty }
    public func isStalemate() -> Bool { !isCheck() && legalMoves().isEmpty }
    public func insufficientMaterial() -> Bool {
        let pieces = sq.filter { $0 != 0 && abs($0) != Piece.K }
        if pieces.isEmpty { return true }
        if pieces.count == 1 && (abs(pieces[0]) == Piece.N || abs(pieces[0]) == Piece.B) { return true }
        return false
    }
    public func isDrawByRule() -> Bool { isStalemate() || halfmove >= 100 || insufficientMaterial() }

    // ---- SAN ----
    public func san(_ m: Move) -> String {
        let p = abs(sq[m.from])
        var s = ""
        let capture = sq[m.to] != 0 || (p == Piece.P && m.from % 8 != m.to % 8)
        func fileChar(_ sqr: Int) -> String { String(Character(UnicodeScalar(UInt8(97 + sqr % 8)))) }
        if p == Piece.K && abs(m.to - m.from) == 2 {
            s += m.to % 8 == 6 ? "O-O" : "O-O-O"
        } else {
            if p == Piece.P {
                if capture { s += fileChar(m.from) }
            } else {
                s.append(Character(Piece.toChar(p).uppercased()))
                let others = legalMoves().filter { $0 != m && $0.to == m.to && abs(sq[$0.from]) == p }
                if !others.isEmpty {
                    let sameFile = others.contains { $0.from % 8 == m.from % 8 }
                    let sameRank = others.contains { $0.from / 8 == m.from / 8 }
                    if !sameFile { s += fileChar(m.from) }
                    else if !sameRank { s += String(m.from / 8 + 1) }
                    else { s += squareName(m.from) }
                }
            }
            if capture { s += "x" }
            s += squareName(m.to)
            if m.promo != 0 { s += "=" + String(Piece.toChar(m.promo).uppercased()) }
        }
        let next = play(m)
        if next.isCheck() { s += next.legalMoves().isEmpty ? "#" : "+" }
        return s
    }

    /// Number of leaf nodes at [depth]; used by tests.
    public func perft(_ depth: Int) -> Int {
        if depth == 0 { return 1 }
        let ms = legalMoves()
        if depth == 1 { return ms.count }
        return ms.reduce(0) { $0 + play($1).perft(depth - 1) }
    }
}

public enum ChessError: Error { case badFen(String) }

/// A game in progress: tracks history for threefold repetition and the final result.
public final class ChessGame {
    public let startFen: String
    private var boards: [Board]
    public private(set) var moves: [Move] = []
    public var board: Board { boards[boards.count - 1] }
    public var uciMoves: [String] { moves.map { $0.uci } }

    public init(startFen: String = Board.startFen) {
        self.startFen = startFen
        boards = [try! Board.fromFen(startFen)]
    }

    @discardableResult
    public func play(_ uci: String) -> Bool {
        guard let m = board.parseUci(uci) else { return false }
        moves.append(m); boards.append(board.play(m))
        return true
    }

    public func undo(_ plies: Int) {
        for _ in 0..<min(plies, moves.count) { moves.removeLast(); boards.removeLast() }
    }

    public func isThreefold() -> Bool { boards.filter { $0.key() == board.key() }.count >= 3 }

    /// "1-0", "0-1", "1/2-1/2" or "*" while the game goes on.
    public func result() -> String {
        if board.isMated() { return board.whiteToMove ? "0-1" : "1-0" }
        if board.isDrawByRule() || isThreefold() { return "1/2-1/2" }
        return "*"
    }
}
