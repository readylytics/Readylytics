package app.readylytics.health.core.ui.components

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.readylytics.health.core.designsystem.dimens
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.core.model.domain.model.MetricStatus
import app.readylytics.health.core.ui.R

private val LEGEND_ITEMS =
    listOf(
        MetricStatus.OPTIMAL to R.string.metric_status_optimal,
        MetricStatus.NEUTRAL to R.string.metric_status_neutral,
        MetricStatus.WARNING to R.string.metric_status_warning,
        MetricStatus.POOR to R.string.metric_status_poor,
    )

/** Collapsible key to the status colours, shown in the same pills and tints that the cards use. */
@Composable
fun StatusLegend(modifier: Modifier = Modifier) {
    var isExpanded by rememberSaveable { mutableStateOf(value = false) }

    NeutralCard(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(
                    horizontal = MaterialTheme.spacing.pageHorizontal,
                    vertical = MaterialTheme.spacing.pageSectionGapSmall,
                ),
    ) {
        Column(modifier = Modifier.animateContentSize()) {
            StatusLegendHeader(isExpanded = isExpanded, onToggle = { isExpanded = !isExpanded })
            if (isExpanded) {
                FlowRow(
                    modifier =
                        Modifier.padding(
                            start = MaterialTheme.spacing.medium,
                            end = MaterialTheme.spacing.medium,
                            bottom = MaterialTheme.spacing.medium,
                        ),
                    horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small),
                    verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small),
                ) {
                    LEGEND_ITEMS.forEach { (status, labelRes) ->
                        StatusPill(label = stringResource(labelRes), status = status)
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusLegendHeader(
    isExpanded: Boolean,
    onToggle: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggle)
                .heightIn(min = MaterialTheme.dimens.minTouchTarget)
                .padding(horizontal = MaterialTheme.spacing.medium),
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Outlined.Info,
            contentDescription = null,
            modifier = Modifier.size(MaterialTheme.dimens.iconMedium),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        CardTitle(text = stringResource(R.string.status_guide_title), modifier = Modifier.weight(1f))
        Icon(
            imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
            contentDescription = stringResource(if (isExpanded) R.string.action_collapse else R.string.action_expand),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
