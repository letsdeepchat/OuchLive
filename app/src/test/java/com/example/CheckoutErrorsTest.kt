package com.example

import com.example.payments.CheckoutErrors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CheckoutErrorsTest {
    @Test fun showsRazorpaysDescriptionAndReason() {
        val raw = """{"error":{"code":"BAD_REQUEST_ERROR","description":"Payment failed","reason":"payment_timed_out","source":"customer"}}"""
        assertEquals("Payment failed (payment timed out)", CheckoutErrors.describe(raw))
    }

    @Test fun descriptionAloneOrReasonAlone() {
        assertEquals("Your bank declined it", CheckoutErrors.describe("""{"error":{"description":"Your bank declined it"}}"""))
        assertEquals("Payment cancelled", CheckoutErrors.describe("""{"error":{"description":"undefined","reason":"payment_cancelled"}}"""))
        assertEquals("Payment cancelled", CheckoutErrors.describe("""{"error":{"description":"Payment cancelled","reason":"payment_cancelled"}}"""))
    }

    @Test fun nothingUsefulGivesNull() {
        assertNull(CheckoutErrors.describe(null))
        assertNull(CheckoutErrors.describe(""))
        assertNull(CheckoutErrors.describe("""{"error":{}}"""))
        assertNull(CheckoutErrors.describe("""{"foo":1}"""))
        assertNull(CheckoutErrors.describe("""{broken json"""))
    }

    @Test fun plainTextIsPassedThrough() {
        assertEquals("Network error", CheckoutErrors.describe("Network error"))
    }
}
