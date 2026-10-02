package com.example.domain

object SafetyFilter {
    private val crisisPatterns = listOf(
        "suicide", "suicidal", "kill myself", "end my life", "end it all",
        "want to die", "self harm", "self-harm", "hurt myself", "cut myself",
        "khudkushi", "mar jaana chahta", "mar jaana chahti", "jeena nahi chahta", "jeena nahi chahti"
    )

    const val MAX_INPUT_LENGTH = 500

    const val CRISIS_REPLY =
        "I'm really sorry you're going through this. You deserve support from a real person right now. " +
            "In India you can call Tele-MANAS at 14416 or KIRAN at 1800-599-0019 (free, 24x7). " +
            "If you are in immediate danger, call 112. Please also reach out to someone you trust."

    fun isCrisis(text: String): Boolean {
        val lower = text.lowercase()
        return crisisPatterns.any { lower.contains(it) }
    }

    fun sanitizeInput(raw: String): String = raw.trim().take(MAX_INPUT_LENGTH)
}
