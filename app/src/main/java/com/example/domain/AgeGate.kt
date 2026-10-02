package com.example.domain

object AgeGate {
    const val MIN_AGE = 18

    data class Dob(val year: Int, val month: Int, val day: Int)

    private val pattern = Regex("""^(\d{2})/(\d{2})/(\d{4})$""")

    fun parse(input: String): Dob? {
        val m = pattern.matchEntire(input.trim()) ?: return null
        val day = m.groupValues[1].toInt()
        val month = m.groupValues[2].toInt()
        val year = m.groupValues[3].toInt()
        if (year < 1900 || month !in 1..12 || day !in 1..daysInMonth(month, year)) return null
        return Dob(year, month, day)
    }

    fun age(dob: Dob, year: Int, month: Int, day: Int): Int {
        val birthdayPassed = month > dob.month || (month == dob.month && day >= dob.day)
        return year - dob.year - if (birthdayPassed) 0 else 1
    }

    fun isAdult(dob: Dob, year: Int, month: Int, day: Int): Boolean =
        age(dob, year, month, day) >= MIN_AGE

    private fun daysInMonth(month: Int, year: Int): Int = when (month) {
        2 -> if (isLeap(year)) 29 else 28
        4, 6, 9, 11 -> 30
        else -> 31
    }

    private fun isLeap(year: Int) = (year % 4 == 0 && year % 100 != 0) || year % 400 == 0
}
