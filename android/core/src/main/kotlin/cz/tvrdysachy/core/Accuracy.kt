package cz.tvrdysachy.core

import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Move quality classes, by drop of the mover's win chance. */
enum class MoveClass(val symbol: String, val label: String) {
    BEST("", "Nejlepší tah"),
    GOOD("", "Dobrý tah"),
    INACCURACY("?!", "Nepřesnost"),
    MISTAKE("?", "Chyba"),
    BLUNDER("??", "Hrubá chyba"),
}

object Accuracy {
    /** Scores are clamped so that mate does not dominate averages. */
    const val MATE_CP = 10_000
    const val MAX_CP = 1_000

    /** Win chance 0..100 for the side whose centipawn score is [cp] (Lichess curve). */
    fun winPercent(cp: Int): Double {
        val c = cp.coerceIn(-MAX_CP, MAX_CP)
        return 50.0 + 50.0 * (2.0 / (1.0 + exp(-0.00368208 * c)) - 1.0)
    }

    /** Accuracy of one move from the drop in the mover's win chance (percentage points). */
    fun moveAccuracy(winDrop: Double): Double {
        val d = max(0.0, winDrop)
        return (103.1668 * exp(-0.04354 * d) - 3.1669 + 1.0).coerceIn(0.0, 100.0)
    }

    fun classify(winDrop: Double, playedBest: Boolean): MoveClass = when {
        playedBest || winDrop < 2.0 -> MoveClass.BEST
        winDrop < 10.0 -> MoveClass.GOOD
        winDrop < 20.0 -> MoveClass.INACCURACY
        winDrop < 30.0 -> MoveClass.MISTAKE
        else -> MoveClass.BLUNDER
    }

    /**
     * Accuracy of a whole game: mean of the arithmetic and the harmonic mean of move accuracies,
     * so that single blunders are punished harder than by a plain average.
     */
    fun gameAccuracy(moveAccuracies: List<Double>): Double {
        if (moveAccuracies.isEmpty()) return 100.0
        val arithmetic = moveAccuracies.average()
        val harmonic = moveAccuracies.size / moveAccuracies.sumOf { 1.0 / max(it, 1.0) }
        return min(100.0, (arithmetic + harmonic) / 2.0)
    }

    /** Standard deviation helper kept for future volatility weighting. */
    fun stdDev(xs: List<Double>): Double {
        if (xs.size < 2) return 0.0
        val m = xs.average()
        return sqrt(xs.sumOf { (it - m) * (it - m) } / xs.size)
    }
}
