package cz.tvrdysachy.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class SavedGame(
    val id: String,
    val startedAt: Long,
    val userWhite: Boolean,
    val engineElo: Int,
    val moves: List<String>,          // UCI
    val result: String,               // "1-0", "0-1", "1/2-1/2" or "*"
    val analysis: GameAnalysis? = null,
    val opponent: String? = null,     // name of a human opponent (phone-to-phone game); null = Stockfish
    val training: Boolean = false,    // practice game with hints: does not change the rating
) {
    /** Score for the human player: 1, 0.5, 0, or null if unfinished. */
    fun userScore(): Double? = when (result) {
        "1-0" -> if (userWhite) 1.0 else 0.0
        "0-1" -> if (userWhite) 0.0 else 1.0
        "1/2-1/2" -> 0.5
        else -> null
    }
}

object GameStore {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    fun encode(g: SavedGame) = json.encodeToString(g)
    fun decode(s: String): SavedGame = json.decodeFromString(s)

    fun pgn(g: SavedGame): String {
        var b = Board.start()
        val sb = StringBuilder()
        sb.append("[Event \"Tvrdý Šachy\"]\n[Result \"${g.result}\"]\n")
        sb.append("[White \"${if (g.userWhite) "Hráč" else g.opponent ?: "Stockfish ${g.engineElo}"}\"]\n")
        sb.append("[Black \"${if (g.userWhite) g.opponent ?: "Stockfish ${g.engineElo}" else "Hráč"}\"]\n\n")
        g.moves.forEachIndexed { i, u ->
            val m = b.parseUci(u) ?: return@forEachIndexed
            if (i % 2 == 0) sb.append("${i / 2 + 1}. ")
            sb.append(b.san(m))
            g.analysis?.moves?.getOrNull(i)?.cls?.symbol?.let { sb.append(it) }
            sb.append(' ')
            b = b.play(m)
        }
        return sb.append(g.result).append('\n').toString()
    }
}
