package app.readylytics.health.core.ui.components

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import app.readylytics.health.core.designsystem.dimens
import app.readylytics.health.core.designsystem.spacing

/** Primary action that shows a spinner beside its label while the work runs. */
@Composable
fun ProgressButton(
    text: String,
    onClick: () -> Unit,
    enabled: Boolean,
    isInProgress: Boolean,
    modifier: Modifier = Modifier,
) {
    Button(onClick = onClick, shapes = ButtonDefaults.shapes(), enabled = enabled, modifier = modifier) {
        if (isInProgress) {
            CircularProgressIndicator(
                modifier = Modifier.size(MaterialTheme.dimens.iconSmall),
                strokeWidth = MaterialTheme.dimens.progressStrokeWidth,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(modifier = Modifier.width(MaterialTheme.spacing.small))
        }
        Text(text)
    }
}
