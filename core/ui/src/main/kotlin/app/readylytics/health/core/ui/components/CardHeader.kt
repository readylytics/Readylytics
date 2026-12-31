package app.readylytics.health.core.ui.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import app.readylytics.health.core.designsystem.dimens
import app.readylytics.health.core.designsystem.spacing

/**
 * Title of a wide card with an optional action at the end. As tall as the action's visible circle, so
 * cards with and without an action start their content at the same height.
 */
@Composable
fun CardHeader(
    title: String,
    modifier: Modifier = Modifier,
    action: @Composable RowScope.() -> Unit = {},
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(min = MaterialTheme.dimens.iconContainerLarge)
                .semantics { heading() },
    ) {
        CardTitle(
            text = title,
            modifier = Modifier.weight(1f).padding(end = MaterialTheme.spacing.extraSmall),
        )
        action()
    }
}
