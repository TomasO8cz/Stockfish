package cz.tvrdysachy.core

import kotlin.math.abs

/** Piece codes: 1 pawn .. 6 king, positive for White, negative for Black. Squares: a1 = 0, h1 = 7, a8 = 56. */
object Piece {
    const val P = 1; const val N = 2; const val B = 3; const val R = 4; const val Q = 5; const val K = 6
    private const val LETTERS = "pnbrqk"
    fun fromChar(c: Char): Int {
        val i = LETTERS.indexOf(c.lowercaseChar()) + 1
        require(i > 0) { "Bad piece '$c'" }
        return if (c.isUpperCase()) i else -i
    }
    fun toChar(p: Int): Char = LETTERS[abs(p) - 1].let { if (p > 0) it.uppercaseChar() else it }
}

fun squareName(s: Int) = "${'a' + s % 8}${'1' + s / 8}"
fun squareOf(name: String) = (name[0] - 'a') + (name[1] - '1') * 8

data class Move(val from: Int, val to: Int, val promo: Int = 0) {
    val uci: String get() = squareName(from) + squareName(to) + if (promo != 0) "pnbrqk"[promo - 1].toString() else ""
    override fun toString() = uci
}

/** Immutable chess position with legal move generation. */
class Board private constructor(
    private val sq: IntArray,
    val whiteToMove: Boolean,
    val castling: Int,       // 1 = white O-O, 2 = white O-O-O, 4 = black O-O, 8 = black O-O-O
    val epSquare: Int,       // -1 when none
    val halfmove: Int,
    val fullmove: Int,
) {
    fun at(s: Int) = sq[s]

    // ---- FEN ----
    fun fen(): String {
        val sb = StringBuilder()
        for (r in 7 downTo 0) {
            var empty = 0
            for (f in 0..7) {
                val p = sq[r * 8 + f]
                if (p == 0) empty++ else { if (empty > 0) { sb.append(empty); empty = 0 }; sb.append(Piece.toChar(p)) }
            }
            if (empty > 0) sb.append(empty)
            if (r > 0) sb.append('/')
        }
        val c = buildString {
            if (castling and 1 != 0) append('K'); if (castling and 2 != 0) append('Q')
            if (castling and 4 != 0) append('k'); if (castling and 8 != 0) append('q')
        }.ifEmpty { "-" }
        return "$sb ${if (whiteToMove) "w" else "b"} $c ${if (epSquare >= 0) squareName(epSquare) else "-"} $halfmove $fullmove"
    }

    /** Position identity for repetition: placement, side, castling, en passant. */
    fun key(): String = fen().split(" ").take(4).joinToString(" ")

    // ---- attacks ----
    private fun attacked(target: Int, byWhite: Boolean): Boolean {
        val tf = target % 8; val tr = target / 8
        val sign = if (byWhite) 1 else -1
        // pawns
        val pr = tr + (if (byWhite) -1 else 1)
        if (pr in 0..7) for (df in intArrayOf(-1, 1)) {
            val f = tf + df
            if (f in 0..7 && sq[pr * 8 + f] == sign * Piece.P) return true
        }
        for ((df, dr) in KNIGHT) {
            val f = tf + df; val r = tr + dr
            if (f in 0..7 && r in 0..7 && sq[r * 8 + f] == sign * Piece.N) return true
        }
        for ((df, dr) in KING) {
            val f = tf + df; val r = tr + dr
            if (f in 0..7 && r in 0..7 && sq[r * 8 + f] == sign * Piece.K) return true
        }
        for ((df, dr) in DIAG + ORTHO) {
            val diag = df != 0 && dr != 0
            var f = tf + df; var r = tr + dr
            while (f in 0..7 && r in 0..7) {
                val p = sq[r * 8 + f]
                if (p != 0) {
                    if (p * sign > 0) {
                        val t = abs(p)
                        if (t == Piece.Q || (diag && t == Piece.B) || (!diag && t == Piece.R)) return true
                    }
                    break
                }
                f += df; r += dr
            }
        }
        return false
    }

    private fun kingSquare(white: Boolean) = sq.indexOf(if (white) Piece.K else -Piece.K)
    fun isCheck() = kingSquare(whiteToMove).let { it >= 0 && attacked(it, !whiteToMove) }

    // ---- move generation ----
    private fun pseudoMoves(): List<Move> {
        val out = ArrayList<Move>(48)
        val sign = if (whiteToMove) 1 else -1
        fun add(from: Int, to: Int) = out.add(Move(from, to))
        for (from in 0..63) {
            val p = sq[from]
            if (p * sign <= 0) continue
            val f0 = from % 8; val r0 = from / 8
            when (abs(p)) {
                Piece.P -> {
                    val dir = sign; val startRank = if (whiteToMove) 1 else 6; val promoRank = if (whiteToMove) 7 else 0
                    val r1 = r0 + dir
                    fun push(to: Int) {
                        if (to / 8 == promoRank) for (pr in intArrayOf(Piece.Q, Piece.R, Piece.B, Piece.N)) out.add(Move(from, to, pr))
                        else add(from, to)
                    }
                    if (r1 in 0..7 && sq[r1 * 8 + f0] == 0) {
                        push(r1 * 8 + f0)
                        if (r0 == startRank && sq[(r0 + 2 * dir) * 8 + f0] == 0) add(from, (r0 + 2 * dir) * 8 + f0)
                    }
                    for (df in intArrayOf(-1, 1)) {
                        val f = f0 + df
                        if (f !in 0..7 || r1 !in 0..7) continue
                        val to = r1 * 8 + f
                        if (sq[to] * sign < 0) push(to) else if (to == epSquare) add(from, to)
                    }
                }
                Piece.N -> for ((df, dr) in KNIGHT) step(from, f0 + df, r0 + dr, sign, out)
                Piece.K -> {
                    for ((df, dr) in KING) step(from, f0 + df, r0 + dr, sign, out)
                    castleMoves(from, out)
                }
                else -> {
                    val dirs = when (abs(p)) { Piece.B -> DIAG; Piece.R -> ORTHO; else -> DIAG + ORTHO }
                    for ((df, dr) in dirs) {
                        var f = f0 + df; var r = r0 + dr
                        while (f in 0..7 && r in 0..7) {
                            val t = sq[r * 8 + f]
                            if (t * sign > 0) break
                            add(from, r * 8 + f)
                            if (t != 0) break
                            f += df; r += dr
                        }
                    }
                }
            }
        }
        return out
    }

    private fun step(from: Int, f: Int, r: Int, sign: Int, out: MutableList<Move>) {
        if (f !in 0..7 || r !in 0..7) return
        if (sq[r * 8 + f] * sign <= 0) out.add(Move(from, r * 8 + f))
    }

    private fun castleMoves(from: Int, out: MutableList<Move>) {
        val white = whiteToMove
        val base = if (white) 0 else 56
        if (from != base + 4) return
        val enemy = !white
        if (attacked(from, enemy)) return
        val k = if (white) 1 else 4; val q = if (white) 2 else 8
        val rook = if (white) Piece.R else -Piece.R
        if (castling and k != 0 && sq[base + 5] == 0 && sq[base + 6] == 0 && sq[base + 7] == rook &&
            !attacked(base + 5, enemy) && !attacked(base + 6, enemy)) out.add(Move(from, base + 6))
        if (castling and q != 0 && sq[base + 3] == 0 && sq[base + 2] == 0 && sq[base + 1] == 0 && sq[base] == rook &&
            !attacked(base + 3, enemy) && !attacked(base + 2, enemy)) out.add(Move(from, base + 2))
    }

    fun legalMoves(): List<Move> = pseudoMoves().filter { m ->
        val b = play(m)
        val ks = b.kingSquare(whiteToMove)
        ks >= 0 && !b.attacked(ks, !whiteToMove)
    }

    fun play(m: Move): Board {
        val n = sq.copyOf()
        val p = n[m.from]
        val white = p > 0
        var cap = n[m.to] != 0
        var ep = -1
        n[m.to] = if (m.promo != 0) (if (white) m.promo else -m.promo) else p
        n[m.from] = 0
        if (abs(p) == Piece.P) {
            if (m.to == epSquare && sq[m.to] == 0 && m.from % 8 != m.to % 8) { n[m.to + if (white) -8 else 8] = 0; cap = true }
            if (abs(m.to - m.from) == 16) ep = (m.from + m.to) / 2
        }
        if (abs(p) == Piece.K && abs(m.to - m.from) == 2) {
            val base = if (white) 0 else 56
            if (m.to == base + 6) { n[base + 5] = n[base + 7]; n[base + 7] = 0 } else { n[base + 3] = n[base]; n[base] = 0 }
        }
        var c = castling
        fun clear(s: Int) {
            when (s) { 4 -> c = c and 3.inv(); 60 -> c = c and 12.inv(); 7 -> c = c and 1.inv(); 0 -> c = c and 2.inv(); 63 -> c = c and 4.inv(); 56 -> c = c and 8.inv() }
        }
        clear(m.from); clear(m.to)
        return Board(n, !whiteToMove, c, ep, if (cap || abs(p) == Piece.P) 0 else halfmove + 1, if (whiteToMove) fullmove else fullmove + 1)
    }

    /** The legal move matching UCI text, or null. */
    fun parseUci(s: String): Move? = legalMoves().firstOrNull { it.uci == s }

    // ---- status ----
    fun isMated() = isCheck() && legalMoves().isEmpty()
    fun isStalemate() = !isCheck() && legalMoves().isEmpty()
    fun insufficientMaterial(): Boolean {
        val pieces = sq.filter { it != 0 && abs(it) != Piece.K }
        if (pieces.isEmpty()) return true
        if (pieces.size == 1 && abs(pieces[0]) in intArrayOf(Piece.N, Piece.B)) return true
        return false
    }
    /** Draw by rule without history: stalemate, 50 moves, insufficient material. */
    fun isDrawByRule() = isStalemate() || halfmove >= 100 || insufficientMaterial()

    // ---- SAN ----
    fun san(m: Move): String {
        val p = abs(sq[m.from])
        val sb = StringBuilder()
        val capture = sq[m.to] != 0 || (p == Piece.P && m.from % 8 != m.to % 8)
        if (p == Piece.K && abs(m.to - m.from) == 2) sb.append(if (m.to % 8 == 6) "O-O" else "O-O-O")
        else {
            if (p == Piece.P) { if (capture) sb.append('a' + m.from % 8) }
            else {
                sb.append(Piece.toChar(p).uppercaseChar())
                val others = legalMoves().filter { it != m && it.to == m.to && abs(sq[it.from]) == p }
                if (others.isNotEmpty()) {
                    val sameFile = others.any { it.from % 8 == m.from % 8 }
                    val sameRank = others.any { it.from / 8 == m.from / 8 }
                    if (!sameFile) sb.append('a' + m.from % 8)
                    else if (!sameRank) sb.append('1' + m.from / 8)
                    else sb.append(squareName(m.from))
                }
            }
            if (capture) sb.append('x')
            sb.append(squareName(m.to))
            if (m.promo != 0) sb.append('=').append(Piece.toChar(m.promo).uppercaseChar())
        }
        val next = play(m)
        if (next.isCheck()) sb.append(if (next.legalMoves().isEmpty()) '#' else '+')
        return sb.toString()
    }

    companion object {
        const val START_FEN = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"
        private val KNIGHT = listOf(1 to 2, 2 to 1, 2 to -1, 1 to -2, -1 to -2, -2 to -1, -2 to 1, -1 to 2)
        private val KING = listOf(1 to 0, 1 to 1, 0 to 1, -1 to 1, -1 to 0, -1 to -1, 0 to -1, 1 to -1)
        private val DIAG = listOf(1 to 1, -1 to 1, -1 to -1, 1 to -1)
        private val ORTHO = listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)

        fun start() = fromFen(START_FEN)

        fun fromFen(fen: String): Board {
            val p = fen.trim().split(Regex("\\s+"))
            require(p.size >= 4) { "Bad FEN: $fen" }
            val sq = IntArray(64)
            val rows = p[0].split("/")
            require(rows.size == 8) { "Bad FEN: $fen" }
            for ((i, row) in rows.withIndex()) {
                var f = 0
                val r = 7 - i
                for (ch in row) {
                    if (ch.isDigit()) f += ch - '0' else { sq[r * 8 + f] = Piece.fromChar(ch); f++ }
                }
                require(f == 8) { "Bad FEN row: $row" }
            }
            var c = 0
            for (ch in p[2]) when (ch) { 'K' -> c = c or 1; 'Q' -> c = c or 2; 'k' -> c = c or 4; 'q' -> c = c or 8 }
            return Board(sq, p[1] == "w", c, if (p[3] == "-") -1 else squareOf(p[3]),
                p.getOrNull(4)?.toIntOrNull() ?: 0, p.getOrNull(5)?.toIntOrNull() ?: 1)
        }
    }
}

/** A game in progress: tracks history for threefold repetition and the final result. */
class ChessGame(val startFen: String = Board.START_FEN) {
    private val boards = mutableListOf(Board.fromFen(startFen))
    val moves = mutableListOf<Move>()
    val board: Board get() = boards.last()
    val uciMoves: List<String> get() = moves.map { it.uci }

    /** Plays a legal move; returns false when it is illegal. */
    fun play(uci: String): Boolean {
        val m = board.parseUci(uci) ?: return false
        moves += m
        boards += board.play(m)
        return true
    }

    /** Takes back the last [plies] half-moves (as many as exist). */
    fun undo(plies: Int) {
        repeat(minOf(plies, moves.size)) { moves.removeAt(moves.lastIndex); boards.removeAt(boards.lastIndex) }
    }

    fun isThreefold(): Boolean = boards.count { it.key() == board.key() } >= 3

    /** "1-0", "0-1", "1/2-1/2" or "*" while the game goes on. */
    fun result(): String = when {
        board.isMated() -> if (board.whiteToMove) "0-1" else "1-0"
        board.isDrawByRule() || isThreefold() -> "1/2-1/2"
        else -> "*"
    }
}
