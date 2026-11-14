package com.example

import com.example.domain.DobMask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class DobMaskTest {
    private fun day(y: Int, m: Int, d: Int): Calendar = Calendar.getInstance().apply { clear(); set(y, m - 1, d) }
    private val today = day(2026, 11, 14)

    @Test fun typingDigitsInsertsSlashes() {
        assertEquals("05/04/1998", DobMask.format("05041998"))
        assertEquals("0", DobMask.format("0"))
        assertEquals("05/", DobMask.format("05"))
        assertEquals("05/0", DobMask.format("050"))
        assertEquals("05/04/", DobMask.format("0504"))
        assertEquals("05/04/19", DobMask.format("050419"))
        assertEquals("", DobMask.format(""))
    }

    @Test fun onlyDigitsAreKeptAndAtMostEight() {
        assertEquals("05041998", DobMask.digits("05/04/1998"))
        assertEquals("05041998", DobMask.digits("05-04-1998 extra 77"))
        assertEquals("", DobMask.digits("ab/cd"))
        assertEquals("12345678", DobMask.digits("1234567890"))
    }

    @Test fun backspaceRemovesADigitNotASlash() {
        // The field stores digits; deleting one from "05/04/" leaves "05/0", never stuck on "/".
        val digits = "0504"
        assertEquals("05/0", DobMask.format(digits.dropLast(1)))
        assertEquals("05/", DobMask.format("05"))
        assertEquals("0", DobMask.format("05".dropLast(1)))
    }

    @Test fun cursorMappingRoundTrips() {
        for (len in 0..8) {
            for (o in 0..len) {
                val t = DobMask.toFormattedOffset(o, len)
                assertTrue("offset $t within ${DobMask.format("1".repeat(len))}", t in 0..DobMask.format("1".repeat(len)).length)
                assertEquals("len=$len o=$o", o, DobMask.toDigitOffset(t, len))
            }
        }
        assertEquals(10, DobMask.toFormattedOffset(8, 8))
        assertEquals(3, DobMask.toFormattedOffset(2, 2))
    }

    @Test fun validatesRealDatesAndAge() {
        assertEquals(DobMask.Check.Incomplete, DobMask.check("0504", today))
        assertEquals(DobMask.Check.NotADate, DobMask.check("31022000", today))
        assertEquals(DobMask.Check.NotADate, DobMask.check("29022001", today))
        assertEquals(DobMask.Check.NotADate, DobMask.check("01131990", today))
        assertEquals(DobMask.Check.InFuture, DobMask.check("01012030", today))
        assertEquals(DobMask.Check.TooYoung(18), DobMask.check("15112008", today))
        assertEquals(DobMask.Check.Ok("14/11/2008"), DobMask.check("14112008", today))
        assertEquals(DobMask.Check.Ok("29/02/2000"), DobMask.check("29022000", today))
        assertEquals(DobMask.Check.Ok("05/04/1998"), DobMask.check("05041998", today))
    }

    @Test fun messagesOnlyForProblems() {
        assertNull(DobMask.message(DobMask.Check.Incomplete))
        assertNull(DobMask.message(DobMask.Check.Ok("01/01/1990")))
        assertTrue(DobMask.message(DobMask.Check.TooYoung(18))!!.contains("18"))
        assertTrue(DobMask.message(DobMask.Check.NotADate)!!.contains("DD/MM/YYYY"))
    }

    @Test fun datePickerMillisRoundTrip() {
        val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { clear(); set(1998, 3, 5) }.timeInMillis
        assertEquals("05041998", DobMask.fromPickerMillis(utc))
        assertEquals(utc, DobMask.toPickerMillis("05041998"))
        assertNull(DobMask.toPickerMillis("3102"))
    }
}
