package com.example

import com.example.domain.TopUpAmount
import org.junit.Assert.assertEquals
import org.junit.Test

class TopUpAmountTest {
    private val min = 100L        // ₹1
    private val max = 5_000_000L  // ₹50,000

    @Test fun smallAmountsLikeFiveAndTenRupeesAreAllowed() {
        assertEquals(TopUpAmount.Check.Ok(500), TopUpAmount.check("5", min, max))
        assertEquals(TopUpAmount.Check.Ok(1000), TopUpAmount.check("10", min, max))
        assertEquals(TopUpAmount.Check.Ok(100), TopUpAmount.check("1", min, max))
    }

    @Test fun outOfRangeExplainsTheLimit() {
        assertEquals(TopUpAmount.Check.Invalid("Minimum is ₹10"), TopUpAmount.check("5", 1000, max))
        assertEquals(TopUpAmount.Check.Invalid("Maximum is ₹50,000"), TopUpAmount.check("50001", min, max))
        assertEquals(TopUpAmount.Check.Invalid("Maximum is ₹1,00,000"), TopUpAmount.check("100001", min, 10_000_000))
    }

    @Test fun emptyAndJunkInput() {
        assertEquals(TopUpAmount.Check.Empty, TopUpAmount.check("", min, max))
        assertEquals(TopUpAmount.Check.Empty, TopUpAmount.check("000", min, max))
        assertEquals("55", TopUpAmount.clean("5.5"))
        assertEquals("3", TopUpAmount.clean("-3"))
        assertEquals("15", TopUpAmount.clean("1e5"))
        assertEquals("1234567", TopUpAmount.clean("123456789"))
        assertEquals("250", TopUpAmount.clean("₹ 0250"))
    }
}
