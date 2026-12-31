package app.readylytics.health.feature.dashboard

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import app.readylytics.health.core.ui.common.DeltaDirection
import app.readylytics.health.core.ui.common.assessDeltaOutcome
import app.readylytics.health.core.ui.common.formatRoundedScoreDelta
import app.readylytics.health.core.ui.common.resolveOrNull
import app.readylytics.health.core.ui.components.metriccard.UniversalMetricPresentation
import app.readylytics.health.core.ui.components.metriccard.UniversalMetricVisual
import kotlin.math.roundToInt

/** Adds the change against yesterday's score. A higher score is better for every score card. */
@Composable
internal fun UniversalMetricPresentation.withScoreDelta(previousRounded: Int?): UniversalMetricPresentation {
    val currentRounded = (visual as? UniversalMetricVisual.Score)?.rawValue?.roundToInt()
    val deltaText = formatRoundedScoreDelta(currentRounded, previousRounded).resolveOrNull() ?: return this
    return copy(
        secondaryText = deltaText,
        deltaOutcome = assessDeltaOutcome(currentRounded, previousRounded, DeltaDirection.HIGHER_IS_BETTER),
    )
}
