package com.example

import com.example.domain.AgeGate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AgeGateTest {
    @Test fun parsesValidDate() {
        assertEquals(AgeGate.Dob(2000, 2, 29), AgeGate.parse("29/02/2000"))
    }

    @Test fun rejectsMalformedAndImpossibleDates() {
        listOf("", "1/1/2000", "31/04/2000", "29/02/2001", "00/01/2000", "10/13/2000", "10/10/1899", "2000-01-01")
            .forEach { assertNull(it, AgeGate.parse(it)) }
    }

    @Test fun adultOnEighteenthBirthday() {
        val dob = AgeGate.parse("15/06/2008")!!
        assertTrue(AgeGate.isAdult(dob, 2026, 6, 15))
    }

    @Test fun minorTheDayBeforeEighteenthBirthday() {
        val dob = AgeGate.parse("15/06/2008")!!
        assertFalse(AgeGate.isAdult(dob, 2026, 6, 14))
        assertEquals(17, AgeGate.age(dob, 2026, 6, 14))
    }

    @Test fun futureBirthDateIsNotAdult() {
        val dob = AgeGate.parse("01/01/2030")!!
        assertFalse(AgeGate.isAdult(dob, 2026, 10, 2))
        assertNotNull(dob)
    }

    @Test fun trimsWhitespace() {
        assertNotNull(AgeGate.parse(" 01/01/1990 "))
    }
}
