package app.readylytics.health.feature.settings.physiologyprofile

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.readylytics.health.core.model.data.preferences.Gender
import app.readylytics.health.feature.settings.R
import app.readylytics.health.core.ui.R as CoreUiR

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GenderSelector(
    selectedGender: Gender?,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onGenderSelected: (Gender?) -> Unit,
    enabled: Boolean = true,
) {
    val genders = Gender.entries

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { if (enabled) onExpandedChange(it) },
        modifier = Modifier.fillMaxWidth(),
    ) {
        OutlinedTextField(
            value =
                selectedGender?.let { stringResource(it.labelRes()) }
                    ?: stringResource(app.readylytics.health.core.ui.R.string.label_not_set),
            onValueChange = {},
            readOnly = true,
            enabled = enabled,
            label = { Text(stringResource(CoreUiR.string.label_gender)) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
            modifier =
                Modifier
                    .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                    .fillMaxWidth(),
        )
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { onExpandedChange(false) },
            modifier = Modifier.exposedDropdownSize(),
        ) {
            genders.forEach { gender ->
                DropdownMenuItem(
                    text = { Text(stringResource(gender.labelRes())) },
                    onClick =
                        {
                            onGenderSelected(gender)
                            onExpandedChange(false)
                        },
                )
            }
            DropdownMenuItem(
                text = { Text(stringResource(R.string.accessibility_clear)) },
                onClick = {
                    onGenderSelected(null)
                    onExpandedChange(false)
                },
            )
        }
    }
}

@StringRes
private fun Gender.labelRes(): Int =
    when (this) {
        Gender.MALE -> CoreUiR.string.gender_male
        Gender.FEMALE -> CoreUiR.string.gender_female
        Gender.OTHER -> CoreUiR.string.gender_other
        Gender.PREFER_NOT_TO_SAY -> CoreUiR.string.gender_prefer_not_to_say
    }
