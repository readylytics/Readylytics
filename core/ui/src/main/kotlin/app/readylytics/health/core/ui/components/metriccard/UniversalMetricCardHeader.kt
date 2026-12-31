package app.readylytics.health.core.ui.components.metriccard

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import app.readylytics.health.core.designsystem.dimens
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.core.ui.R
import app.readylytics.health.core.ui.components.MetricTooltip
import app.readylytics.health.core.ui.components.TonalIconAction
import app.readylytics.health.core.ui.components.compactTouchTarget

/**
 * Card title with one action at the end: the info button, or the visualization menu while editing.
 * The row is as tall as that action's visible circle, so titles line up across a grid row.
 */
@Composable
internal fun UniversalMetricCardHeader(
    presentation: UniversalMetricPresentation,
    specification: UniversalMetricCardSpec,
    requestedMode: UniversalCardDisplayMode,
    isEditing: Boolean,
    contentColor: Color,
    onModeSelected: (UniversalCardDisplayMode) -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = MaterialTheme.dimens.iconContainerLarge)
                .semantics { heading() },
    ) {
        Text(
            text = presentation.title,
            style = MaterialTheme.typography.titleMediumEmphasized,
            color = contentColor,
            modifier = Modifier.weight(1f).padding(end = MaterialTheme.spacing.extraSmall),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )

        if (isEditing && specification.supportedModes.size > 1) {
            UniversalDisplayModeMenu(
                specification = specification,
                requestedMode = requestedMode,
                isSelectionAvailable = presentation.visual.isSelectionAvailable,
                onModeSelected = onModeSelected,
                modifier = Modifier.compactTouchTarget(),
            )
        } else if (!isEditing && presentation.tooltip.isNotEmpty()) {
            // Its own semantics node, so assistive technology reaches it apart from the card's value.
            MetricTooltip(
                description = presentation.tooltip,
                iconTint = contentColor,
                modifier = Modifier.compactTouchTarget(),
            )
        }
    }
}

private val UniversalMetricVisual.isSelectionAvailable: Boolean
    get() =
        when (this) {
            is UniversalMetricVisual.Goal -> selectionAvailable
            is UniversalMetricVisual.PersonalBaseline -> selectionAvailable
            is UniversalMetricVisual.ReferenceRange -> selectionAvailable
            else -> true
        }

internal val UniversalCardDisplayMode.labelRes: Int
    get() =
        when (this) {
            UniversalCardDisplayMode.GAUGE -> R.string.mode_gauge
            UniversalCardDisplayMode.BAR -> R.string.mode_bar
            UniversalCardDisplayMode.VALUE -> R.string.mode_value
            UniversalCardDisplayMode.TREND -> R.string.mode_trend
            UniversalCardDisplayMode.DAILY_BARS -> R.string.mode_daily_bars
        }

@Composable
fun UniversalDisplayModeMenu(
    specification: UniversalMetricCardSpec,
    requestedMode: UniversalCardDisplayMode,
    isSelectionAvailable: Boolean,
    onModeSelected: (UniversalCardDisplayMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }

    Box {
        TonalIconAction(
            icon = Icons.Default.MoreVert,
            contentDescription = stringResource(R.string.menu_content_description_visualization_style),
            onClick = { expanded = true },
            modifier = modifier,
        )

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            specification.supportedModes.forEach { mode ->
                val textRes =
                    mode.labelRes

                val enabled =
                    when (mode) {
                        UniversalCardDisplayMode.GAUGE, UniversalCardDisplayMode.BAR -> isSelectionAvailable
                        UniversalCardDisplayMode.VALUE,
                        UniversalCardDisplayMode.TREND,
                        UniversalCardDisplayMode.DAILY_BARS,
                        -> true
                    }

                val isSelected = mode == requestedMode
                val modeName = stringResource(id = textRes)
                val itemDescription =
                    if (isSelected) {
                        stringResource(
                            R.string.menu_item_description_mode_selected,
                            modeName,
                        )
                    } else {
                        stringResource(R.string.menu_item_description_mode, modeName)
                    }

                DropdownMenuItem(
                    text = { Text(modeName) },
                    onClick = {
                        onModeSelected(mode)
                        expanded = false
                    },
                    enabled = enabled,
                    modifier =
                        Modifier.semantics {
                            selected = isSelected
                            contentDescription = itemDescription
                        },
                )
            }
        }
    }
}
