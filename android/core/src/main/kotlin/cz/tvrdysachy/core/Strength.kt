package cz.tvrdysachy.core

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** Engine strength settings, mapped onto Stockfish's `Skill Level`, `UCI_LimitStrength` and `UCI_Elo`. */
data class Strength(
    val limitStrength: Boolean,
    val elo: Int,
    val skillLevel: Int,
    val moveTimeMs: Int,
    val depth: Int? = null,
) {
    fun limit() = SearchLimit(depth = depth, moveTimeMs = moveTimeMs)

    companion object {
        const val MIN_ELO = 1320
        const val MAX_ELO = 3190

        val FULL = Strength(false, MAX_ELO, 20, 2000)

        /** A custom strength from the target Elo; levels above the Stockfish range are full strength. */
        fun forElo(elo: Int, moveTimeMs: Int = 1000): Strength {
            if (elo > MAX_ELO) return FULL.copy(moveTimeMs = moveTimeMs)
            val e = max(elo, MIN_ELO)
            // Skill Level is ignored by Stockfish when UCI_LimitStrength is on, but keep it in sync.
            val skill = ((e - MIN_ELO) * 20.0 / (MAX_ELO - MIN_ELO)).toInt().coerceIn(0, 20)
            return Strength(true, e, skill, moveTimeMs)
        }
    }
}

enum class Preset(val label: String, val strength: Strength) {
    BEGINNER("Začátečník", Strength.forElo(1350, 300)),
    CLUB("Klub", Strength.forElo(1700, 500)),
    ADVANCED("Pokročilý", Strength.forElo(2100, 800)),
    MASTER("Mistr", Strength.forElo(2500, 1500)),
    FULL("Plná síla", Strength.FULL),
}

/** Player rating estimate; K shrinks with games played. Used by adaptive difficulty. */
data class PlayerRating(val rating: Double = 1200.0, val games: Int = 0) {
    /** [score]: 1 win, 0.5 draw, 0 loss for the player against an opponent rated [opponentElo]. */
    fun after(opponentElo: Int, score: Double): PlayerRating {
        val expected = 1.0 / (1.0 + 10.0.pow((opponentElo - rating) / 400.0))
        val k = when {
            games < 10 -> 40.0
            games < 30 -> 24.0
            else -> 16.0
        }
        return PlayerRating(rating + k * (score - expected), games + 1)
    }

    /** Opponent strength that gives the player roughly even chances, slightly stretching them. */
    fun adaptiveStrength(moveTimeMs: Int = 800): Strength =
        Strength.forElo(min(max(rating.toInt() + 50, Strength.MIN_ELO), Strength.MAX_ELO + 1), moveTimeMs)
}
