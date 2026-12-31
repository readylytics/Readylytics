package app.readylytics.health.core.ui.components

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.core.model.domain.model.MetricStatus

/** Fully round label. All pills and badges in the app share this shape, size and type. */
@Composable
fun TonalPill(
    text: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    textModifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = containerColor,
        contentColor = contentColor,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMediumEmphasized,
            maxLines = 1,
            modifier =
                textModifier.padding(
                    horizontal = MaterialTheme.spacing.small,
                    vertical = MaterialTheme.spacing.extraSmall,
                ),
        )
    }
}

/** Pill coloured by [status], for use on a neutral card. */
@Composable
fun StatusPill(
    label: String,
    status: MetricStatus,
    modifier: Modifier = Modifier,
) {
    TonalPill(
        text = label,
        containerColor = status.pillContainerColor(),
        contentColor = status.onContainerColor(),
        modifier = modifier,
    )
}
