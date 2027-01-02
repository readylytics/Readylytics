package app.readylytics.health.core.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.core.model.domain.model.MetricStatus
import app.readylytics.health.core.model.domain.model.needsAttention

// Digits of equal width keep the value from jittering while it changes under the finger.
private const val TABULAR_DIGITS = "tnum"

/** One large number of a chart header. [caption] names it when there are several. */
@Immutable
data class HeadlineValue(
    val value: String,
    val unit: String? = null,
    val caption: String? = null,
)

@Immutable
data class HeadlineStatus(
    val label: String,
    val status: MetricStatus,
)

/** What a chart currently points at: its value, how to judge it, and when it was measured. */
@Composable
fun ChartHeader(
    values: List<HeadlineValue>,
    supportingText: String?,
    modifier: Modifier = Modifier,
    status: HeadlineStatus? = null,
) {
    Column(
        modifier = modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.extraSmall),
    ) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.large)) {
                values.forEach { Headline(it) }
            }
            if (status != null) HeadlinePill(status)
        }
        if (supportingText != null) {
            Text(
                text = supportingText,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun Headline(headline: HeadlineValue) {
    Column {
        Row(horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.extraSmallMedium)) {
            Text(
                text = headline.value,
                style = MaterialTheme.typography.displaySmallEmphasized.copy(fontFeatureSettings = TABULAR_DIGITS),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.alignByBaseline(),
            )
            if (headline.unit != null) {
                Text(
                    text = headline.unit,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.alignByBaseline(),
                )
            }
        }
        if (headline.caption != null) {
            Text(
                text = headline.caption,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Everything that needs no attention shares the calm primary tone; only its label differs. */
@Composable
private fun HeadlinePill(status: HeadlineStatus) {
    StatusPill(
        label = status.label,
        status = if (status.status.needsAttention) status.status else MetricStatus.OPTIMAL,
        modifier = Modifier.padding(vertical = MaterialTheme.spacing.extraSmall),
    )
}

/** Names one of several stacked panels. */
@Composable
fun ChartPanelTitle(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        modifier = modifier,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
