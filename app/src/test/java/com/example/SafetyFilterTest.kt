package com.example

import com.example.domain.SafetyFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SafetyFilterTest {
    @Test fun detectsCrisisPhrasesCaseInsensitively() {
        assertTrue(SafetyFilter.isCrisis("I want to KILL MYSELF"))
        assertTrue(SafetyFilter.isCrisis("sometimes i feel suicidal"))
        assertTrue(SafetyFilter.isCrisis("khudkushi ke baare mein soch raha hoon"))
    }

    @Test fun ignoresOrdinaryText() {
        assertFalse(SafetyFilter.isCrisis("I killed it at my interview today"))
        assertFalse(SafetyFilter.isCrisis("hello there"))
    }

    @Test fun sanitizeTrimsAndCapsLength() {
        assertEquals("hi", SafetyFilter.sanitizeInput("  hi \n"))
        assertEquals(SafetyFilter.MAX_INPUT_LENGTH, SafetyFilter.sanitizeInput("a".repeat(2000)).length)
    }

    @Test fun crisisReplyListsHelplines() {
        assertTrue(SafetyFilter.CRISIS_REPLY.contains("14416"))
        assertTrue(SafetyFilter.CRISIS_REPLY.contains("112"))
    }
}
