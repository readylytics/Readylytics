package app.readylytics.health.core.ui.components.metriccard

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import app.readylytics.health.core.model.domain.model.MetricStatus
import app.readylytics.health.core.ui.common.DeltaOutcome

/**
 * A [UniversalMetricCard] for a value on a scale from zero to [maxValue], which is what the gauge
 * and bar modes fill.
 *
 * @param usesDeltaPill whether [secondaryText] sits in a pill beside the value or below it as a caption.
 * @param onClick ignored while the card is being edited.
 */
@Composable
fun ScaleMetricCard(
    title: String,
    valueText: String,
    status: MetricStatus,
    tooltip: String,
    modifier: Modifier = Modifier,
    unitText: String = "",
    secondaryText: String? = null,
    deltaOutcome: DeltaOutcome? = null,
    usesDeltaPill: Boolean = secondaryText != null,
    rawValue: Float? = null,
    maxValue: Float = 100f,
    modeState: CardModeState = CardModeState(),
    onClick: (() -> Unit)? = null,
) {
    UniversalMetricCard(
        presentation =
            UniversalMetricPresentation(
                title = title,
                valueText = valueText,
                unitText = unitText,
                secondaryText = secondaryText,
                deltaOutcome = deltaOutcome,
                status = status,
                tooltip = tooltip,
                accessibilityDescription = "$title: $valueText $unitText".trimEnd(),
                visual = UniversalMetricScalePreparer.score(rawValue, 0f, maxValue),
            ),
        specification =
            UniversalMetricCardSpec(
                supportedModes = modeState.supportedModes,
                usesDeltaPill = usesDeltaPill,
            ),
        requestedMode = modeState.requestedMode,
        isEditing = modeState.isEditing,
        onModeSelected = modeState.onModeSelected,
        history = modeState.history,
        modifier = modifier,
        onClick = if (modeState.isEditing) null else onClick,
    )
}
