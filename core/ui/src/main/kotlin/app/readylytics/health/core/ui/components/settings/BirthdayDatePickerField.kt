package app.readylytics.health.core.ui.components.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.readylytics.health.core.model.domain.validation.BirthdayBounds
import app.readylytics.health.core.ui.R
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BirthdayDatePickerField(
    birthDate: LocalDate?,
    bounds: BirthdayBounds,
    onFieldClick: () -> Unit,
    onDateSelected: (LocalDate) -> Unit,
    showDialog: Boolean,
    onDialogDismiss: () -> Unit,
    enabled: Boolean = true,
) {
    val dateFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy")
    val displayText = birthDate?.format(dateFormatter) ?: stringResource(R.string.label_not_set)

    Box(modifier = Modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = displayText,
            onValueChange = {},
            readOnly = true,
            enabled = enabled,
            label = { Text(stringResource(R.string.label_date_of_birth)) },
            modifier = Modifier.fillMaxWidth(),
        )
        Box(
            modifier =
                Modifier
                    .matchParentSize()
                    .clickable(enabled = enabled, onClick = onFieldClick),
        )
    }

    if (showDialog) {
        val datePickerState =
            rememberDatePickerState(
                initialSelectedDateMillis = birthDate?.atStartOfDay(ZoneId.of("UTC"))?.toInstant()?.toEpochMilli(),
                yearRange = bounds.yearRange,
                selectableDates =
                    object : SelectableDates {
                        override fun isSelectableDate(utcTimeMillis: Long): Boolean =
                            bounds.isSelectableUtcMillis(utcTimeMillis)

                        override fun isSelectableYear(year: Int): Boolean = bounds.isSelectableYear(year)
                    },
            )

        DatePickerDialog(
            onDismissRequest = onDialogDismiss,
            confirmButton = {
                Button(
                    onClick = {
                        datePickerState.selectedDateMillis?.let { millis ->
                            val instant = Instant.ofEpochMilli(millis)
                            val date = instant.atZone(ZoneId.of("UTC")).toLocalDate()
                            onDateSelected(date)
                            onDialogDismiss()
                        }
                    },
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Text(stringResource(R.string.action_ok))
                }
            },
            dismissButton = {
                TextButton(onClick = onDialogDismiss, shapes = ButtonDefaults.shapes()) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        ) {
            DatePicker(state = datePickerState)
        }
    }
}
