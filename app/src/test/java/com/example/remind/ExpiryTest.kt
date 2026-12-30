package com.example.remind

import com.example.remind.data.Expiry
import com.example.remind.data.Note
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class ExpiryTest {
    private val expiry = Instant.parse("2026-12-30T06:30:00Z").toEpochMilli()

    @Test
    fun readsTheServersDateInAnyOffset() {
        assertEquals(expiry, Expiry.parse("2026-12-30T06:30:00Z"))
        assertEquals(expiry, Expiry.parse("2026-12-30T12:00:00+05:30"))
        assertEquals(expiry + 123, Expiry.parse("2026-12-30T12:00:00.123456+05:30"))
    }

    @Test
    fun anythingThatIsNotADateMeansNever() {
        listOf(null, "", "null", "0", "soon", "2026-12-30", "2026-12-30T06:30:00").forEach {
            assertNull("$it", Expiry.parse(it))
        }
    }

    @Test
    fun notesAreOrdinaryUnlessToldOtherwise() {
        assertNull(Note(title = "Mine", subject = "Temporary", nextDueDay = 0).expiresAt)
    }

    @Test
    fun anOrdinaryNoteNeverBecomesTemporary() {
        assertNull(Expiry.afterUpdate(current = null, incoming = expiry))
        assertNull(Expiry.afterUpdate(current = null, incoming = null))
    }

    @Test
    fun aTemporaryNoteFollowsTheServer() {
        assertEquals(expiry, Expiry.afterUpdate(current = 1L, incoming = expiry))
        assertNull(Expiry.afterUpdate(current = 1L, incoming = null))
    }
}
