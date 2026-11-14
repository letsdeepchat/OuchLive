package com.example.ui.components

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import com.example.domain.AgeGate
import com.example.domain.DobMask
import java.util.Calendar
import java.util.TimeZone

/** Draws "05041998" as "05/04/1998" while the field itself holds only digits. */
object DobVisualTransformation : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val digits = DobMask.digits(text.text)
        val len = digits.length
        return TransformedText(
            AnnotatedString(DobMask.format(digits)),
            object : OffsetMapping {
                override fun originalToTransformed(offset: Int) = DobMask.toFormattedOffset(offset.coerceAtMost(len), len)
                override fun transformedToOriginal(offset: Int) = DobMask.toDigitOffset(offset, len)
            }
        )
    }
}

/**
 * Date of birth as DD/MM/YYYY: type digits on the number pad (slashes appear by themselves)
 * or tap the calendar icon to pick it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DobField(digits: String, onDigits: (String) -> Unit, modifier: Modifier = Modifier) {
    var picking by rememberSaveable { mutableStateOf(false) }
    val check = DobMask.check(digits)
    val error = DobMask.message(check)
    OutlinedTextField(
        value = digits,
        onValueChange = { onDigits(DobMask.digits(it)) },
        label = { Text("Date of birth") },
        placeholder = { Text("DD/MM/YYYY") },
        singleLine = true,
        isError = error != null,
        supportingText = {
            Text(
                error ?: when (check) {
                    is DobMask.Check.Ok -> "Looks good"
                    else -> "Type the numbers, e.g. 05041998, or pick from the calendar"
                }
            )
        },
        visualTransformation = DobVisualTransformation,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
        trailingIcon = {
            IconButton(onClick = { picking = true }) { Icon(Icons.Default.CalendarMonth, contentDescription = "Pick from calendar") }
        },
        modifier = modifier
    )

    if (picking) {
        val now = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        val latestYear = now.get(Calendar.YEAR) - AgeGate.MIN_AGE
        val latest = (now.clone() as Calendar).apply { add(Calendar.YEAR, -AgeGate.MIN_AGE) }.timeInMillis
        val state = rememberDatePickerState(
            initialSelectedDateMillis = DobMask.toPickerMillis(digits),
            initialDisplayedMonthMillis = DobMask.toPickerMillis(digits) ?: latest,
            yearRange = 1900..latestYear,
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis <= latest
                override fun isSelectableYear(year: Int) = year <= latestYear
            }
        )
        DatePickerDialog(
            onDismissRequest = { picking = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        state.selectedDateMillis?.let { onDigits(DobMask.fromPickerMillis(it)) }
                        picking = false
                    },
                    enabled = state.selectedDateMillis != null
                ) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { picking = false }) { Text("Cancel") } }
        ) {
            DatePicker(state = state, showModeToggle = true)
        }
    }
}
