package com.example.domain

/** Checks a recharge amount typed in rupees against the server's limits (given in paise). */
object TopUpAmount {
    sealed interface Check {
        data class Ok(val paise: Long) : Check
        data class Invalid(val message: String) : Check
        data object Empty : Check
    }

    /** Keeps only digits and caps the length, so the field can never hold "5.5", "-3" or "1e5". */
    fun clean(input: String): String = input.filter { it.isDigit() }.trimStart('0').take(7)

    fun check(input: String, minPaise: Long, maxPaise: Long): Check {
        val digits = clean(input)
        if (digits.isEmpty()) return Check.Empty
        val rupees = digits.toLong()
        val paise = rupees * 100
        return when {
            paise < minPaise -> Check.Invalid("Minimum is ${rupeesText(minPaise)}")
            paise > maxPaise -> Check.Invalid("Maximum is ${rupeesText(maxPaise)}")
            else -> Check.Ok(paise)
        }
    }

    private fun rupeesText(paise: Long): String {
        val r = paise / 100
        val s = r.toString()
        // Indian grouping: 50000 -> 50,000; 100000 -> 1,00,000
        if (s.length <= 3) return "₹$s"
        val last3 = s.takeLast(3)
        val rest = s.dropLast(3).reversed().chunked(2).joinToString(",").reversed()
        return "₹$rest,$last3"
    }
}
