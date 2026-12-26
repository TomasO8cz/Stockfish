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
    /** Below Stockfish's own minimum (UCI_Elo 1320) strength is lowered by shallow search and random weaker moves. */
    val blunderPct: Int = 0,
    /** Chance (percent) that a uniformly random legal move is played; only the very weakest levels. */
    val randomPct: Int = 0,
) {
    fun limit() = SearchLimit(depth = depth, moveTimeMs = moveTimeMs)

    companion object {
        /** Lowest Elo the engine can limit itself to; weaker levels use [blunderPct]. */
        const val ENGINE_MIN_ELO = 1320
        const val MIN_ELO = 100
        const val MAX_ELO = 3190

        val FULL = Strength(false, MAX_ELO, 20, 2000)

        /** A custom strength from the target Elo; levels above the Stockfish range are full strength. */
        fun forElo(elo: Int, moveTimeMs: Int = 1000): Strength {
            if (elo > MAX_ELO) return FULL.copy(moveTimeMs = moveTimeMs)
            val e = max(elo, MIN_ELO)
            if (e < ENGINE_MIN_ELO) {
                // Below Stockfish's own range: 1320 -> 15 % weaker moves, 600 and lower -> 70 %;
                // under 800 also uniformly random legal moves (800 -> 0 %, 100 -> 90 %); shallow search.
                val pct = (15 + (ENGINE_MIN_ELO - max(e, 600)) * 55.0 / (ENGINE_MIN_ELO - 600)).toInt()
                val rnd = if (e < 800) ((800 - e) * 90.0 / 700).toInt() else 0
                return Strength(true, e, 0, minOf(moveTimeMs, 150), depth = if (e < 900) 1 else 2, blunderPct = pct, randomPct = rnd)
            }
            // Skill Level is ignored by Stockfish when UCI_LimitStrength is on, but keep it in sync.
            val skill = ((e - ENGINE_MIN_ELO) * 20.0 / (MAX_ELO - ENGINE_MIN_ELO)).toInt().coerceIn(0, 20)
            return Strength(true, e, skill, moveTimeMs)
        }
    }
}

enum class Preset(val label: String, val strength: Strength) {
    BEGINNER("Začátečník", Strength.forElo(100, 100)),
    NOVICE("Nováček", Strength.forElo(400, 100)),
    CASUAL("Rekreační hráč", Strength.forElo(700, 100)),
    INTERMEDIATE("Mírně pokročilý", Strength.forElo(1000, 150)),
    CLUB("Klub", Strength.forElo(1400, 300)),
    ADVANCED("Pokročilý", Strength.forElo(1800, 600)),
    EXPERT("Expert", Strength.forElo(2100, 900)),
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
