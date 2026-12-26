package cz.tvrdysachy.core

import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter

/** One line of engine analysis, from the point of view of the side to move. */
data class EngineLine(val multiPv: Int, val depth: Int, val cp: Int?, val mate: Int?, val pv: List<String>) {
    /** Centipawns, with mate mapped to a large value. */
    val score: Int
        get() = mate?.let { if (it > 0) Accuracy.MATE_CP - it else -Accuracy.MATE_CP - it } ?: (cp ?: 0)
}

data class SearchResult(val best: String?, val lines: List<EngineLine>)

data class SearchLimit(val depth: Int? = null, val moveTimeMs: Int? = null, val nodes: Long? = null) {
    fun command(): String = buildList {
        add("go")
        depth?.let { add("depth $it") }
        moveTimeMs?.let { add("movetime $it") }
        nodes?.let { add("nodes $it") }
        if (depth == null && moveTimeMs == null && nodes == null) add("movetime 1000")
    }.joinToString(" ")
}

/** Transport to an engine; real one is a process, tests use a fake. */
interface EngineIo : AutoCloseable {
    fun send(line: String)
    fun readLine(): String?
}

class ProcessEngineIo(command: List<String>) : EngineIo {
    private val process = ProcessBuilder(command).redirectErrorStream(true).start()
    private val reader = BufferedReader(InputStreamReader(process.inputStream))
    private val writer = BufferedWriter(OutputStreamWriter(process.outputStream))
    override fun send(line: String) { writer.write(line); writer.newLine(); writer.flush() }
    override fun readLine(): String? = reader.readLine()
    override fun close() {
        runCatching { send("quit") }
        process.destroy()
    }
}

/** Minimal UCI client around a Stockfish process. Not thread safe: use one instance per job. */
class UciEngine(private val io: EngineIo) : AutoCloseable {
    var name: String = ""
        private set

    fun start() {
        io.send("uci")
        readUntil("uciok") { if (it.startsWith("id name ")) name = it.removePrefix("id name ") }
        isReady()
    }

    fun setOption(name: String, value: Any) = io.send("setoption name $name value $value")

    fun newGame() { io.send("ucinewgame"); isReady() }

    fun isReady() { io.send("isready"); readUntil("readyok") {} }

    fun applyStrength(s: Strength) {
        val uciLimited = s.limitStrength && s.elo >= Strength.ENGINE_MIN_ELO
        setOption("UCI_LimitStrength", uciLimited)
        if (uciLimited) setOption("UCI_Elo", s.elo)
        setOption("Skill Level", s.skillLevel)
        isReady()
    }

    /** Picks the engine's move for [moves] at strength [s]; weak levels sometimes play one of the next-best moves. */
    fun chooseMove(moves: List<String>, s: Strength, rnd: kotlin.random.Random = kotlin.random.Random.Default): String? {
        if (s.randomPct > 0 && rnd.nextInt(100) < s.randomPct) {
            val g = ChessGame()
            moves.forEach { g.play(it) }
            g.board.legalMoves().randomOrNull(rnd)?.let { return it.uci }
        }
        applyStrength(s)
        if (s.blunderPct <= 0) return search(null, moves, s.limit()).best
        val r = search(null, moves, s.limit(), multiPv = 4)
        val others = r.lines.drop(1).mapNotNull { it.pv.firstOrNull() }
        return if (others.isNotEmpty() && rnd.nextInt(100) < s.blunderPct) others.random(rnd) else r.best
    }

    /** Search the position [fen] (+ [moves] in UCI notation) and return the best move and final lines. */
    fun search(fen: String?, moves: List<String>, limit: SearchLimit, multiPv: Int = 1): SearchResult {
        setOption("MultiPV", multiPv)
        val pos = if (fen == null) "startpos" else "fen $fen"
        io.send("position $pos" + if (moves.isEmpty()) "" else " moves ${moves.joinToString(" ")}")
        io.send(limit.command())
        val last = HashMap<Int, EngineLine>()
        var best: String? = null
        readUntil("bestmove") { l ->
            if (l.startsWith("bestmove")) {
                best = l.split(" ").getOrNull(1)?.takeIf { it != "(none)" && it != "0000" }
            } else parseInfo(l)?.let { last[it.multiPv] = it }
        }
        return SearchResult(best, last.values.sortedBy { it.multiPv })
    }

    private fun readUntil(prefix: String, onLine: (String) -> Unit) {
        while (true) {
            val line = io.readLine() ?: error("Engine terminated unexpectedly")
            onLine(line)
            if (line.startsWith(prefix)) return
        }
    }

    override fun close() = io.close()

    companion object {
        /** Parses an `info ... score ... pv ...` line; returns null for lines without a score or pv. */
        fun parseInfo(line: String): EngineLine? {
            if (!line.startsWith("info ") || " score " !in line || " pv " !in line) return null
            val t = line.split(" ")
            fun after(key: String) = t.indexOf(key).takeIf { it >= 0 }?.let { t.getOrNull(it + 1) }
            val si = t.indexOf("score")
            val kind = t.getOrNull(si + 1)
            val v = t.getOrNull(si + 2)?.toIntOrNull() ?: return null
            if (t.getOrNull(si + 3) == "lowerbound" || t.getOrNull(si + 3) == "upperbound") return null
            return EngineLine(
                multiPv = after("multipv")?.toIntOrNull() ?: 1,
                depth = after("depth")?.toIntOrNull() ?: 0,
                cp = if (kind == "cp") v else null,
                mate = if (kind == "mate") v else null,
                pv = t.drop(t.indexOf("pv") + 1),
            )
        }
    }
}
