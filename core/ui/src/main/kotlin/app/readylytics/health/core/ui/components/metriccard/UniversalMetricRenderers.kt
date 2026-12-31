package app.readylytics.health.core.ui.components.metriccard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.readylytics.health.core.designsystem.dimens
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.core.ui.components.M3MetricBar
import app.readylytics.health.core.ui.components.M3MetricGaugeWithValue
import app.readylytics.health.core.ui.components.containerColor
import app.readylytics.health.core.ui.components.gaugeColor
import app.readylytics.health.core.ui.components.metricVisualizationTrackColor
import app.readylytics.health.core.ui.components.metriccard.UniversalMetricPresentation
import app.readylytics.health.core.ui.components.metriccard.UniversalMetricVisual
import app.readylytics.health.core.ui.components.supportingColor

const val UNIVERSAL_METRIC_CARD_TAG = "dashboard_metric_card"
const val UNIVERSAL_GAUGE_TAG = "dashboard_metric_gauge"
const val UNIVERSAL_BAR_TAG = "dashboard_metric_bar"
const val UNIVERSAL_DELTA_PILL_TAG = "dashboard_metric_delta_pill"

fun UniversalMetricVisual.progressFraction(): Float? =
    when (this) {
        is UniversalMetricVisual.Score -> markerFraction
        is UniversalMetricVisual.Goal -> markerFraction
        is UniversalMetricVisual.PersonalBaseline -> markerFraction
        is UniversalMetricVisual.ReferenceRange -> markerFraction
        is UniversalMetricVisual.ValueOnly -> null
    }

// Fixed slot below the gauge, kept out of the weighted gauge so it cannot be squeezed away at large
// font scales.
private val UNIVERSAL_SECONDARY_SLOT_HEIGHT = 24.dp
private val UNIVERSAL_BAR_TRACK_EXTRA_THICKNESS = 4.dp

// Single source of truth for the bar's rendered track height, so a future thickness tweak cannot
// resize the painted bar in one place while its reserved slot stays the same elsewhere.
private val universalBarTrackThickness: Dp
    @Composable get() = MaterialTheme.dimens.metricTrackThickness + UNIVERSAL_BAR_TRACK_EXTRA_THICKNESS

@Composable
fun UniversalGaugeRenderer(
    presentation: UniversalMetricPresentation,
    secondaryUsesPill: Boolean,
    animateMarker: Boolean,
    contentColor: Color,
    modifier: Modifier = Modifier,
) {
    val markerFraction = presentation.visual.progressFraction()
    val activeColor =
        if (markerFraction == null) {
            MaterialTheme.colorScheme.onSurfaceVariant
        } else {
            presentation.colorStatus.gaugeColor()
        }

    Column(
        modifier = modifier.fillMaxSize().testTag(UNIVERSAL_GAUGE_TAG),
        verticalArrangement = Arrangement.Bottom,
    ) {
        M3MetricGaugeWithValue(
            markerFraction = markerFraction,
            activeColor = activeColor,
            markerColor = presentation.colorStatus.containerColor(),
            valueText = presentation.gaugeValueText,
            unitText = presentation.gaugeUnitText,
            valueColor = contentColor,
            unitColor = presentation.colorStatus.supportingColor(),
            animateMarker = animateMarker,
            trackColor = metricVisualizationTrackColor(activeColor),
            modifier = Modifier.fillMaxWidth().weight(1f),
        )

        Spacer(modifier = Modifier.height(MaterialTheme.spacing.hairline))

        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(UNIVERSAL_SECONDARY_SLOT_HEIGHT),
            contentAlignment = Alignment.Center,
        ) {
            presentation.secondaryText?.takeIf(String::isNotBlank)?.let { deltaText ->
                if (secondaryUsesPill) {
                    MetricDeltaPill(deltaText, presentation)
                } else {
                    MetricCaption(deltaText, presentation)
                }
            }
        }
    }
}

@Composable
fun UniversalBarRenderer(
    presentation: UniversalMetricPresentation,
    secondaryUsesPill: Boolean,
    contentColor: Color,
    modifier: Modifier = Modifier,
) {
    val progressFraction = presentation.visual.progressFraction()
    val activeColor =
        if (progressFraction == null) {
            MaterialTheme.colorScheme.onSurfaceVariant
        } else {
            presentation.colorStatus.gaugeColor()
        }
    val trackColor = metricVisualizationTrackColor(activeColor)

    UniversalValueUnitColumn(
        presentation = presentation,
        contentColor = contentColor,
        secondaryUsesPill = secondaryUsesPill,
        modifier = modifier,
    ) {
        M3MetricBar(
            progressFraction = progressFraction,
            activeColor = activeColor,
            trackColor = trackColor,
            markerColor = presentation.colorStatus.containerColor(),
            barHeight = universalBarTrackThickness,
            showMarker = true,
            animateProgress = false,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .testTag(UNIVERSAL_BAR_TAG),
        )
    }
}

// Shared vertical structure for Bar and Value mode: the value row and an optional caption on top, the
// track slot at the bottom. Bar mode draws its Canvas into the track slot, Value mode leaves the same
// slot empty, so everything else stays put when switching between them.
@Composable
private fun UniversalValueUnitColumn(
    presentation: UniversalMetricPresentation,
    contentColor: Color,
    secondaryUsesPill: Boolean,
    modifier: Modifier = Modifier,
    track: @Composable () -> Unit,
) {
    val secondaryText = presentation.secondaryText?.takeIf(String::isNotBlank)
    Column(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.weight(1f)) {
            MetricValueRow(
                presentation = presentation,
                pillText = secondaryText.takeIf { secondaryUsesPill },
                contentColor = contentColor,
                // Elastic: gives way first at large font scales, so the caption and the fixed-height
                // track are never pushed out of the card.
                modifier = Modifier.weight(1f, fill = false),
            )
            if (secondaryText != null && !secondaryUsesPill) {
                MetricCaption(secondaryText, presentation)
            }
        }
        Spacer(modifier = Modifier.height(MaterialTheme.spacing.extraSmall))
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(universalBarTrackThickness),
        ) {
            track()
        }
        Spacer(modifier = Modifier.height(MaterialTheme.spacing.extraSmall))
    }
}

/** Secondary text that is not a delta, such as a time window or a target. */
@Composable
internal fun MetricCaption(
    text: String,
    presentation: UniversalMetricPresentation,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = presentation.colorStatus.supportingColor(),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
fun UniversalValueRenderer(
    presentation: UniversalMetricPresentation,
    contentColor: Color,
    secondaryUsesPill: Boolean,
    modifier: Modifier = Modifier,
) {
    UniversalValueUnitColumn(
        presentation = presentation,
        contentColor = contentColor,
        secondaryUsesPill = secondaryUsesPill,
        modifier = modifier,
    ) {
        // Value mode is Bar mode without the painted track: the slot is still reserved so the
        // value row and the secondary/delta row keep their position when the mode is switched.
        Spacer(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(universalBarTrackThickness),
        )
    }
}
