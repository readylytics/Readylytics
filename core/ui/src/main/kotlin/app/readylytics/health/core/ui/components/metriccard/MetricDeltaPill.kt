package app.readylytics.health.core.ui.components.metriccard

import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import app.readylytics.health.core.designsystem.LocalExtendedColors
import app.readylytics.health.core.ui.common.DeltaOutcome
import app.readylytics.health.core.ui.components.MetricContainerTone
import app.readylytics.health.core.ui.components.TONAL_CONTAINER_ALPHA
import app.readylytics.health.core.ui.components.TonalPill
import app.readylytics.health.core.ui.components.containerTone

/**
 * Pill for a change against yesterday or the baseline. A neutral card shows whether the change is
 * good or bad by colour; a status-tinted card keeps the pill in its own colour. The arrow or sign in
 * [deltaText] carries the direction, so colour is never the only signal.
 */
@Composable
internal fun MetricDeltaPill(
    deltaText: String,
    presentation: UniversalMetricPresentation,
) {
    val extendedColors = LocalExtendedColors.current
    val cardContentColor = LocalContentColor.current
    val isOnNeutralCard = presentation.colorStatus.containerTone() == MetricContainerTone.DEFAULT_CARD
    val (containerColor, contentColor) =
        when (presentation.deltaOutcome.takeIf { isOnNeutralCard }) {
            DeltaOutcome.IMPROVED -> extendedColors.successContainer to extendedColors.onSuccessContainer
            DeltaOutcome.WORSENED -> extendedColors.warningContainer to extendedColors.onWarningContainer
            DeltaOutcome.NEUTRAL, null -> cardContentColor.copy(alpha = TONAL_CONTAINER_ALPHA) to cardContentColor
        }
    TonalPill(
        text = deltaText,
        containerColor = containerColor,
        contentColor = contentColor,
        textModifier = Modifier.testTag(UNIVERSAL_DELTA_PILL_TAG),
    )
}
