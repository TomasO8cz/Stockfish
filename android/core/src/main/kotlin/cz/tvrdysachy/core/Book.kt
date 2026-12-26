package cz.tvrdysachy.core

/**
 * Experience book: positions seen in finished games together with the verified best move and moves
 * that turned out to be mistakes. Layered on top of Stockfish, which stays unchanged.
 */
class ExperienceBook {
    class Entry(
        var best: String,
        var score: Int,
        var depth: Int,
        var seen: Int = 1,
        var trouble: Int = 0,                       // how often the human player erred here
        val avoid: MutableMap<String, Int> = HashMap(), // engine moves that were mistakes here
    )

    private val entries = HashMap<String, Entry>()
    val size get() = entries.size

    /** Learn from an analysed game; [engineWhite] tells which side the engine played. */
    fun learn(analysis: GameAnalysis, engineWhite: Boolean, maxPly: Int = 60) {
        for (m in analysis.moves) {
            if (m.ply > maxPly || m.bestUci == null || m.depth == 0) continue
            val k = key(m.fenBefore)
            val e = entries[k]
            if (e == null) {
                entries[k] = Entry(m.bestUci, m.evalBeforeCp, m.depth)
            } else {
                e.seen++
                if (m.depth >= e.depth) { e.best = m.bestUci; e.score = m.evalBeforeCp; e.depth = m.depth }
            }
            val bad = m.cls == MoveClass.MISTAKE || m.cls == MoveClass.BLUNDER
            if (bad) {
                val entry = entries.getValue(k)
                if (m.white == engineWhite) entry.avoid.merge(m.uci, 1, Int::plus) else entry.trouble++
            }
        }
    }

    /** Verified book move for [fen], or null. [legal] filters moves that must be playable. */
    fun probe(fen: String, minDepth: Int = 14, legal: (String) -> Boolean = { true }): String? {
        val e = entries[key(fen)] ?: return null
        return e.best.takeIf { e.depth >= minDepth && it !in e.avoid && legal(it) }
    }

    /** Replaces a searched move that is known to be a mistake by the stored best move. */
    fun correct(fen: String, searched: String, legal: (String) -> Boolean = { true }): String {
        val e = entries[key(fen)] ?: return searched
        return if (searched in e.avoid && e.best != searched && legal(e.best)) e.best else searched
    }

    /** Positions where the human erred most often, for the training mode. */
    fun troublePositions(limit: Int = 20): List<Pair<String, Entry>> =
        entries.entries.filter { it.value.trouble > 0 }.sortedByDescending { it.value.trouble }
            .take(limit).map { it.key to it.value }

    fun serialize(): String = entries.entries.sortedBy { it.key }.joinToString("\n") { (k, e) ->
        listOf(k, e.best, e.score, e.depth, e.seen, e.trouble,
            e.avoid.entries.joinToString(",") { "${it.key}:${it.value}" }).joinToString("|")
    }

    companion object {
        /** Key without move counters, so transpositions share an entry. */
        fun key(fen: String) = fen.split(" ").take(4).joinToString(" ")

        fun deserialize(text: String): ExperienceBook {
            val book = ExperienceBook()
            for (line in text.lineSequence().filter { it.isNotBlank() }) {
                val p = line.split("|")
                if (p.size < 7) continue
                val avoid = p[6].split(",").filter { it.isNotEmpty() }
                    .associate { it.substringBefore(":") to it.substringAfter(":").toInt() }
                book.entries[p[0]] = Entry(p[1], p[2].toInt(), p[3].toInt(), p[4].toInt(), p[5].toInt(), avoid.toMutableMap())
            }
            return book
        }
    }
}
