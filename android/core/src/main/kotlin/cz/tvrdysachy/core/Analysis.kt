package cz.tvrdysachy.core

import kotlinx.serialization.Serializable
import kotlin.math.max

@Serializable
data class MoveAnalysis(
    val ply: Int,               // 1-based half-move number
    val white: Boolean,         // true if White made the move
    val uci: String,
    val san: String,
    val fenBefore: String,
    val evalBeforeCp: Int,      // from the mover's point of view
    val evalAfterCp: Int,       // from the mover's point of view
    val bestUci: String?,
    val bestSan: String?,
    val bestLine: List<String>, // principal variation in SAN
    val winBefore: Double,
    val winAfter: Double,
    val cpLoss: Int,
    val accuracy: Double,
    val cls: MoveClass,
    val depth: Int,
) {
    /** Evaluation from White's point of view after the move, in centipawns. */
    val whiteEvalAfter: Int get() = if (white) evalAfterCp else -evalAfterCp
}

@Serializable
data class SideSummary(
    val accuracy: Double,
    val acpl: Double,
    val best: Int,
    val good: Int,
    val inaccuracies: Int,
    val mistakes: Int,
    val blunders: Int,
)

@Serializable
data class GameAnalysis(val moves: List<MoveAnalysis>, val white: SideSummary, val black: SideSummary, val depth: Int) {
    fun summary(whiteSide: Boolean) = if (whiteSide) white else black
}

/** Evaluates every position of a game and rates each move against the engine's best choice. */
class GameAnalyzer(private val engine: UciEngine, private val depth: Int = 18) {

    fun analyze(
        uciMoves: List<String>,
        startFen: String? = null,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): GameAnalysis {
        var board = if (startFen == null) Board.start() else Board.fromFen(startFen)
        val boards = mutableListOf(board)
        val moves = mutableListOf<Move>()
        for (u in uciMoves) {
            val m = board.parseUci(u) ?: throw IllegalArgumentException("Illegal move $u in ${board.fen()}")
            moves += m
            board = board.play(m)
            boards += board
        }

        data class Eval(val cp: Int, val best: String?, val line: List<String>, val depth: Int)

        // Evaluation of each position from the side to move's point of view.
        val evals = boards.mapIndexed { i, b ->
            onProgress(i, boards.size)
            when {
                b.isMated() -> Eval(-Accuracy.MATE_CP, null, emptyList(), 0)
                b.isDrawByRule() || b.legalMoves().isEmpty() -> Eval(0, null, emptyList(), 0)
                else -> {
                    val r = engine.search(startFen, uciMoves.take(i), SearchLimit(depth = depth))
                    val l = r.lines.firstOrNull()
                    Eval(l?.score ?: 0, r.best, l?.pv ?: emptyList(), l?.depth ?: 0)
                }
            }
        }
        onProgress(boards.size, boards.size)

        val out = moves.mapIndexed { i, m ->
            val before = boards[i]
            val white = before.whiteToMove
            val uci = uciMoves[i]
            val san = sanOf(before, m)
            val e = evals[i]
            val playedBest = e.best == uci
            val evalAfter = -evals[i + 1].cp
            val evalBefore = e.cp
            val winBefore = Accuracy.winPercent(evalBefore)
            val winAfter = Accuracy.winPercent(evalAfter)
            val drop = if (playedBest) 0.0 else max(0.0, winBefore - winAfter)
            MoveAnalysis(
                ply = i + 1, white = white, uci = uci, san = san, fenBefore = before.fen(),
                evalBeforeCp = evalBefore, evalAfterCp = evalAfter,
                bestUci = e.best, bestSan = e.best?.let { u -> before.parseUci(u)?.let { before.san(it) } },
                bestLine = pvToSan(before, e.line),
                winBefore = winBefore, winAfter = winAfter,
                cpLoss = if (playedBest) 0 else max(0, evalBefore.coerceIn(-Accuracy.MAX_CP, Accuracy.MAX_CP) - evalAfter.coerceIn(-Accuracy.MAX_CP, Accuracy.MAX_CP)),
                accuracy = Accuracy.moveAccuracy(drop),
                cls = Accuracy.classify(drop, playedBest),
                depth = e.depth,
            )
        }
        return GameAnalysis(out, summarize(out.filter { it.white }), summarize(out.filter { !it.white }), depth)
    }

    companion object {
        fun summarize(ms: List<MoveAnalysis>) = SideSummary(
            accuracy = Accuracy.gameAccuracy(ms.map { it.accuracy }),
            acpl = if (ms.isEmpty()) 0.0 else ms.sumOf { it.cpLoss }.toDouble() / ms.size,
            best = ms.count { it.cls == MoveClass.BEST },
            good = ms.count { it.cls == MoveClass.GOOD },
            inaccuracies = ms.count { it.cls == MoveClass.INACCURACY },
            mistakes = ms.count { it.cls == MoveClass.MISTAKE },
            blunders = ms.count { it.cls == MoveClass.BLUNDER },
        )

        fun sanOf(board: Board, move: Move): String = board.san(move)

        fun pvToSan(board: Board, pv: List<String>, max: Int = 6): List<String> {
            var b = board
            val out = mutableListOf<String>()
            for (u in pv.take(max)) {
                val m = b.parseUci(u) ?: break
                out += b.san(m)
                b = b.play(m)
            }
            return out
        }
    }
}
