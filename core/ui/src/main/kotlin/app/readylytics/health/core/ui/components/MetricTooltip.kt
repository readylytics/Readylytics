package app.readylytics.health.core.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RichTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import app.readylytics.health.core.ui.R
import kotlinx.coroutines.launch

/** Info button that explains a metric or setting in a tooltip until the user taps elsewhere. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MetricTooltip(
    description: String,
    modifier: Modifier = Modifier,
    iconTint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    val tooltipState = rememberTooltipState(isPersistent = true)
    val scope = rememberCoroutineScope()

    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
        tooltip = { RichTooltip { Text(description) } },
        state = tooltipState,
    ) {
        TonalIconAction(
            icon = Icons.Outlined.Info,
            contentDescription = stringResource(R.string.accessibility_more_information),
            onClick = { scope.launch { tooltipState.show() } },
            contentColor = iconTint,
            modifier = modifier,
        )
    }
}
