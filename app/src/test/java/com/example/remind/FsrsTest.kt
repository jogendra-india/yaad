package com.example.remind

import com.example.remind.data.Fsrs
import com.example.remind.data.ReviewResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FsrsTest {
    @Test
    fun firstReviewUsesInitialStability() {
        val good = Fsrs.next(null, null, 0, ReviewResult.GOOD)
        val forgot = Fsrs.next(null, null, 0, ReviewResult.FORGOT)
        assertEquals(3.173, good.stability, 1e-9)
        assertEquals(3, good.intervalDays)
        assertEquals(1, forgot.intervalDays)
        assertTrue(forgot.difficulty > good.difficulty)
    }

    @Test
    fun rememberingOnTimeGrowsTheGap() {
        val first = Fsrs.next(null, null, 0, ReviewResult.GOOD)
        val second = Fsrs.next(first.stability, first.difficulty, first.intervalDays.toLong(), ReviewResult.GOOD)
        assertTrue(second.intervalDays > first.intervalDays)
    }

    @Test
    fun forgettingNeverRaisesStability() {
        val s = 20.0
        val after = Fsrs.next(s, 5.0, 20, ReviewResult.FORGOT)
        assertTrue(after.stability <= s)
    }

    @Test
    fun hardGrowsLessThanGood() {
        val hard = Fsrs.next(10.0, 5.0, 10, ReviewResult.HARD)
        val good = Fsrs.next(10.0, 5.0, 10, ReviewResult.GOOD)
        assertTrue(hard.stability < good.stability)
    }

    @Test
    fun intervalEqualsStabilityAtNinetyPercent() {
        assertEquals(10, Fsrs.interval(10.0))
        assertEquals(1, Fsrs.interval(0.2))
        assertEquals(Fsrs.MAX_INTERVAL, Fsrs.interval(1e9))
    }
}
