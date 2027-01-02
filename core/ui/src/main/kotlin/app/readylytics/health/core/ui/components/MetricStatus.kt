package app.readylytics.health.core.ui.components

import androidx.annotation.StringRes
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import app.readylytics.health.core.designsystem.LocalExtendedColors
import app.readylytics.health.core.designsystem.cardContainer
import app.readylytics.health.core.model.domain.model.MetricStatus
import app.readylytics.health.core.ui.R

internal fun MetricStatus.containerTone(): MetricContainerTone =
    when (this) {
        MetricStatus.NO_DATA,
        MetricStatus.CALIBRATING,
        MetricStatus.NEUTRAL,
        -> MetricContainerTone.DEFAULT_CARD
        MetricStatus.OPTIMAL -> MetricContainerTone.PRIMARY
        MetricStatus.WARNING -> MetricContainerTone.WARNING
        MetricStatus.POOR -> MetricContainerTone.ERROR
    }

/** Container of a whole card with this status. */
@Composable
fun MetricStatus.containerColor(): Color =
    when (containerTone()) {
        MetricContainerTone.DEFAULT_CARD -> MaterialTheme.colorScheme.cardContainer
        MetricContainerTone.PRIMARY -> MaterialTheme.colorScheme.primaryContainer
        MetricContainerTone.WARNING -> LocalExtendedColors.current.warningContainer
        MetricContainerTone.ERROR -> MaterialTheme.colorScheme.errorContainer
    }

/** Container of a pill or chip that sits on a neutral card, so a neutral status stays visible there. */
@Composable
fun MetricStatus.pillContainerColor(): Color =
    if (containerTone() == MetricContainerTone.DEFAULT_CARD) {
        MaterialTheme.colorScheme.surfaceContainerHighest
    } else {
        containerColor()
    }

/** Titles and values on [containerColor]. */
@Composable
fun MetricStatus.onContainerColor(): Color =
    when (this) {
        MetricStatus.NO_DATA, MetricStatus.CALIBRATING -> MaterialTheme.colorScheme.onSurfaceVariant
        MetricStatus.NEUTRAL -> MaterialTheme.colorScheme.onSurface
        MetricStatus.OPTIMAL -> MaterialTheme.colorScheme.onPrimaryContainer
        MetricStatus.WARNING -> LocalExtendedColors.current.onWarningContainer
        MetricStatus.POOR -> MaterialTheme.colorScheme.onErrorContainer
    }

/** Units, captions and other secondary text on [containerColor]. */
@Composable
fun MetricStatus.supportingColor(): Color =
    if (this == MetricStatus.NEUTRAL) MaterialTheme.colorScheme.onSurfaceVariant else onContainerColor()

/** Active part of a gauge, bar or chart on [containerColor]. */
@Composable
fun MetricStatus.gaugeColor(): Color = supportingColor()

/** This status as a colour on a neutral surface, where no status container is behind it. */
@Composable
fun MetricStatus.contentColor(): Color =
    when (this) {
        MetricStatus.NO_DATA, MetricStatus.CALIBRATING, MetricStatus.NEUTRAL,
        -> MaterialTheme.colorScheme.onSurfaceVariant
        MetricStatus.OPTIMAL -> MaterialTheme.colorScheme.primary
        MetricStatus.WARNING -> LocalExtendedColors.current.warning
        MetricStatus.POOR -> MaterialTheme.colorScheme.error
    }

@StringRes
fun MetricStatus.labelRes(): Int =
    when (this) {
        MetricStatus.OPTIMAL -> R.string.metric_status_optimal
        MetricStatus.NEUTRAL -> R.string.metric_status_neutral
        MetricStatus.WARNING -> R.string.metric_status_warning
        MetricStatus.POOR -> R.string.metric_status_poor
        MetricStatus.NO_DATA, MetricStatus.CALIBRATING -> R.string.metric_status_calibrating
    }
