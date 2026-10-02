package com.example

import com.example.data.AiCompanions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiCompanionsTest {
    @Test fun idsAreUnique() {
        assertEquals(AiCompanions.all.size, AiCompanions.all.map { it.id }.toSet().size)
    }

    @Test fun categoriesAreKnownAndEveryOneIsUsed() {
        val used = AiCompanions.all.map { it.category }.toSet()
        assertTrue(AiCompanions.categories.containsAll(used))
        assertTrue(used.containsAll(AiCompanions.categories - AiCompanions.ALL))
    }

    @Test fun everyCompanionDisclosesItIsAi() {
        AiCompanions.all.forEach { assertTrue(it.name, it.greeting.contains("AI")) }
    }

    @Test fun lookupById() {
        assertNotNull(AiCompanions.byId("maya"))
        assertNull(AiCompanions.byId("missing"))
    }
}
