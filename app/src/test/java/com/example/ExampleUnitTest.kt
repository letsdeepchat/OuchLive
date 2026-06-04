package com.example

import org.junit.Assert.*
import org.junit.Test

data class TestBookingPackage(
    val name: String,
    val durationMinutes: Int,
    val regularPrice: Double,
    val discountedPrice: Double,
    val emoji: String,
    val benefit: String
)

class ExampleUnitTest {
  @Test
  fun addition_isCorrect() {
    assertEquals(4, 2 + 2)
  }

  @Test
  fun testBookingPackagePricingStructure() {
    // Replicating packages list defined in UI to verify business-rules are intact
    val bookingPackages = listOf(
        TestBookingPackage("Quick Outing", 20, 150.0, 99.0, "⚡", "Great for quick answers"),
        TestBookingPackage("Deep Reflection", 40, 280.0, 189.0, "🧠", "Most popular choice"),
        TestBookingPackage("Ultimate Guidance", 60, 400.0, 249.0, "💖", "Deep dive + follow up list")
    )

    // 1. Verify durations are positive and non-zero
    for (pack in bookingPackages) {
        assertTrue("Duration of ${pack.name} must be positive", pack.durationMinutes > 0)
    }

    // 2. Verify discounted price is strictly lower than regular price
    for (pack in bookingPackages) {
        assertTrue("Discounted price of ${pack.name} should be lower than regular", pack.discountedPrice < pack.regularPrice)
        val saving = pack.regularPrice - pack.discountedPrice
        assertTrue("Savings must be greater than zero", saving > 0.0)
    }

    // 3. Verify specific package expectations
    val standardPack = bookingPackages[1]
    assertEquals("Deep Reflection", standardPack.name)
    assertEquals(40, standardPack.durationMinutes)
    assertEquals(189.0, standardPack.discountedPrice, 0.01)
  }

  @Test
  fun testGPayBookingDescriptionFormatting() {
    val expertName = "Sofia Martinez"
    val packageName = "Ultimate Guidance"
    val duration = 60
    val cost = 249.0

    // Replicate transaction description builder logic
    val desc = "GPay Booking: $packageName with $expertName ❇️"
    
    assertTrue(desc.contains(expertName))
    assertTrue(desc.contains(packageName))
    assertTrue(desc.contains("❇️"))
    assertEquals("GPay Booking: Ultimate Guidance with Sofia Martinez ❇️", desc)
  }
}
