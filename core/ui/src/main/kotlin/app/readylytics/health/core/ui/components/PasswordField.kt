package app.readylytics.health.core.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import app.readylytics.health.core.ui.R

/** Password input. Pass [onVisibilityToggle] to show the button that reveals the text. */
@Composable
fun PasswordField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    isVisible: Boolean,
    modifier: Modifier = Modifier,
    onVisibilityToggle: (() -> Unit)? = null,
    enabled: Boolean = true,
    isError: Boolean = false,
    imeAction: ImeAction = ImeAction.Done,
    onDone: (() -> Unit)? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        modifier = modifier.fillMaxWidth(),
        enabled = enabled,
        isError = isError,
        singleLine = true,
        visualTransformation = if (isVisible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions =
            KeyboardOptions(
                keyboardType = KeyboardType.Password,
                autoCorrectEnabled = false,
                imeAction = imeAction,
            ),
        keyboardActions = onDone?.let { action -> KeyboardActions(onDone = { action() }) } ?: KeyboardActions.Default,
        trailingIcon = onVisibilityToggle?.let { toggle -> { VisibilityButton(isVisible, toggle) } },
    )
}

@Composable
private fun VisibilityButton(
    isVisible: Boolean,
    onClick: () -> Unit,
) {
    val descriptionRes =
        if (isVisible) R.string.accessibility_password_hide else R.string.accessibility_password_show
    IconButton(onClick = onClick, shapes = IconButtonDefaults.shapes()) {
        Icon(
            imageVector = if (isVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
            contentDescription = stringResource(descriptionRes),
        )
    }
}
