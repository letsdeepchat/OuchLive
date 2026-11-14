package com.example.domain

import java.util.Calendar
import java.util.TimeZone

/**
 * Date-of-birth typing helper. The field stores only digits ("05041998"); the slashes are
 * drawn by [com.example.ui.components.DobVisualTransformation]. So the person never types a
 * "/", numeric keypads work, and backspace can never get stuck on a separator.
 */
object DobMask {
    const val DIGITS = 8

    sealed interface Check {
        data object Incomplete : Check
        data object NotADate : Check
        data object InFuture : Check
        data class TooYoung(val minAge: Int) : Check
        data class Ok(val formatted: String) : Check
    }

    /** Keeps at most eight digits from whatever was typed or pasted (pasting "05/04/1998" works too). */
    fun digits(input: String): String = input.filter { it.isDigit() }.take(DIGITS)

    /** "05041998" -> "05/04/1998"; partial input keeps the slashes typed so far ("0504" -> "05/04/"). */
    fun format(digits: String): String {
        val d = digits(digits)
        val sb = StringBuilder()
        d.forEachIndexed { i, c ->
            sb.append(c)
            if ((i == 1 || i == 3) && d.length >= i + 1) sb.append('/')
        }
        return sb.toString()
    }

    /** Where the cursor goes in the formatted text for a cursor after [offset] digits. */
    fun toFormattedOffset(offset: Int, length: Int): Int {
        var o = offset
        if (offset >= 2 && length >= 2) o++
        if (offset >= 4 && length >= 4) o++
        return o.coerceIn(0, format("0".repeat(length)).length)
    }

    /** The reverse of [toFormattedOffset]: a cursor in the formatted text back to a digit offset. */
    fun toDigitOffset(offset: Int, length: Int): Int {
        var o = offset
        if (offset >= 3 && length >= 2) o--
        if (offset >= 6 && length >= 4) o--
        return o.coerceIn(0, length)
    }

    fun check(digits: String, today: Calendar = Calendar.getInstance(), minAge: Int = AgeGate.MIN_AGE): Check {
        val d = digits(digits)
        if (d.length < DIGITS) return Check.Incomplete
        val formatted = format(d)
        val dob = AgeGate.parse(formatted) ?: return Check.NotADate
        val y = today.get(Calendar.YEAR)
        val m = today.get(Calendar.MONTH) + 1
        val day = today.get(Calendar.DAY_OF_MONTH)
        val future = dob.year > y || (dob.year == y && (dob.month > m || (dob.month == m && dob.day > day)))
        if (future) return Check.InFuture
        if (AgeGate.age(dob, y, m, day) < minAge) return Check.TooYoung(minAge)
        return Check.Ok(formatted)
    }

    fun message(check: Check): String? = when (check) {
        Check.Incomplete -> null
        Check.NotADate -> "That isn't a real date. Use DD/MM/YYYY."
        Check.InFuture -> "That date is in the future."
        is Check.TooYoung -> "You must be ${check.minAge} or older to use OuchLive."
        is Check.Ok -> null
    }

    /** A date picked in the calendar (UTC midnight millis, as Material's DatePicker gives) to digits. */
    fun fromPickerMillis(millis: Long): String {
        val c = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = millis }
        return "%02d%02d%04d".format(c.get(Calendar.DAY_OF_MONTH), c.get(Calendar.MONTH) + 1, c.get(Calendar.YEAR))
    }

    /** Digits back to UTC millis for opening the calendar on the date already typed. */
    fun toPickerMillis(digits: String): Long? {
        val dob = AgeGate.parse(format(digits(digits))) ?: return null
        return Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            clear()
            set(dob.year, dob.month - 1, dob.day)
        }.timeInMillis
    }
}
