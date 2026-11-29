package com.example.remind.data

import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * FSRS-5 ("Free Spaced Repetition Scheduler", the algorithm Anki uses) with its published default
 * weights. Each note keeps a memory *stability* (days until recall chance drops to 90%) and a
 * *difficulty* (1..10); every review updates both, and the next gap is the day recall is expected
 * to fall to [RETENTION].
 *
 * Yaad's three buttons map to FSRS grades: Bhool gaya = Again (1), Thoda = Hard (2),
 * Yaad tha = Good (3).
 */
object Fsrs {
    private val W = doubleArrayOf(
        0.40255, 1.18385, 3.173, 15.69105, 7.1949, 0.5345, 1.4604, 0.0046, 1.54575, 0.1192,
        1.01925, 1.9395, 0.11, 0.29605, 2.2698, 0.2315, 2.9898, 0.51655, 0.6621,
    )
    private const val DECAY = -0.5
    private const val FACTOR = 19.0 / 81.0
    const val RETENTION = 0.9
    const val MAX_INTERVAL = 3650

    /** Once the next gap is a year or more the note counts as mastered. */
    const val MASTERED_DAYS = 365

    data class State(val stability: Double, val difficulty: Double, val intervalDays: Int)

    fun grade(result: ReviewResult): Int = when (result) {
        ReviewResult.FORGOT -> 1
        ReviewResult.HARD -> 2
        ReviewResult.GOOD -> 3
    }

    /** Chance of recalling a note [elapsedDays] after its last review. */
    fun retrievability(elapsedDays: Double, stability: Double): Double =
        (1 + FACTOR * elapsedDays / stability).pow(DECAY)

    fun interval(stability: Double): Int {
        val days = stability / FACTOR * (RETENTION.pow(1 / DECAY) - 1)
        return days.roundToInt().coerceIn(1, MAX_INTERVAL)
    }

    private fun initialDifficulty(grade: Int): Double =
        (W[4] - exp(W[5] * (grade - 1)) + 1).coerceIn(1.0, 10.0)

    /**
     * Memory state after a review. [stability]/[difficulty] null = first review under FSRS.
     * [elapsedDays] = whole days since the previous review.
     */
    fun next(stability: Double?, difficulty: Double?, elapsedDays: Long, result: ReviewResult): State {
        val g = grade(result)
        if (stability == null || difficulty == null || stability <= 0.0) {
            val s = W[g - 1]
            return State(s, initialDifficulty(g), interval(s))
        }
        val delta = -W[6] * (g - 3)
        val damped = difficulty + delta * (10 - difficulty) / 9
        val newDifficulty = (W[7] * initialDifficulty(4) + (1 - W[7]) * damped).coerceIn(1.0, 10.0)

        val newStability = if (elapsedDays <= 0) {
            // Reviewed again the same day.
            stability * exp(W[17] * (g - 3 + W[18]))
        } else {
            val r = retrievability(elapsedDays.toDouble(), stability)
            if (g == 1) {
                min(
                    W[11] * difficulty.pow(-W[12]) * ((stability + 1).pow(W[13]) - 1) * exp(W[14] * (1 - r)),
                    stability,
                )
            } else {
                val hardPenalty = if (g == 2) W[15] else 1.0
                stability * (exp(W[8]) * (11 - difficulty) * stability.pow(-W[9]) * (exp(W[10] * (1 - r)) - 1) * hardPenalty + 1)
            }
        }.coerceIn(0.1, MAX_INTERVAL.toDouble())

        return State(newStability, newDifficulty, interval(newStability))
    }
}
