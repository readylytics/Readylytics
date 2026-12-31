package app.readylytics.health.core.ui.components.metriccard

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.readylytics.health.core.designsystem.dimens
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.core.ui.R
import app.readylytics.health.core.ui.components.containerColor
import app.readylytics.health.core.ui.components.onContainerColor

@Composable
fun UniversalMetricCard(
    presentation: UniversalMetricPresentation,
    specification: UniversalMetricCardSpec,
    requestedMode: UniversalCardDisplayMode,
    modifier: Modifier = Modifier,
    isEditing: Boolean = false,
    onModeSelected: (UniversalCardDisplayMode) -> Unit = {},
    onClick: (() -> Unit)? = null,
    history: UniversalMetricHistory? = null,
) {
    val contentDesc = resolveCardAccessibilityDescription(presentation, requestedMode, isEditing, history)
    val contentColor = presentation.colorStatus.onContainerColor()
    val cardModifier =
        modifier
            .fillMaxWidth()
            .height(MaterialTheme.dimens.cardHeight)
            .testTag(UNIVERSAL_METRIC_CARD_TAG)
    val colors =
        CardDefaults.cardColors(
            containerColor = presentation.colorStatus.containerColor(),
            contentColor = contentColor,
        )

    val contentComposable = @Composable {
        UniversalMetricCardContent(
            presentation = presentation,
            specification = specification,
            requestedMode = requestedMode,
            isEditing = isEditing,
            cardContentDescription = contentDesc,
            contentColor = contentColor,
            onModeSelected = onModeSelected,
            history = history,
        )
    }

    if (onClick != null) {
        Card(
            onClick = onClick,
            modifier = cardModifier,
            shape = MaterialTheme.shapes.largeIncreased,
            colors = colors,
        ) {
            contentComposable()
        }
    } else {
        Card(
            modifier = cardModifier,
            shape = MaterialTheme.shapes.largeIncreased,
            colors = colors,
        ) {
            contentComposable()
        }
    }
}

@Composable
private fun resolveCardAccessibilityDescription(
    presentation: UniversalMetricPresentation,
    requestedMode: UniversalCardDisplayMode,
    isEditing: Boolean,
    history: UniversalMetricHistory?,
): String {
    val historyContext = historyAccessibilitySuffix(requestedMode, history)
    val modeStringRes =
        requestedMode.labelRes
    val modeContext = stringResource(id = modeStringRes)
    val description = presentation.accessibilityDescription + historyContext
    return if (isEditing) {
        description +
            stringResource(R.string.semantics_edit_mode_separator, modeContext)
    } else {
        description
    }
}

@Composable
private fun UniversalMetricCardContent(
    presentation: UniversalMetricPresentation,
    specification: UniversalMetricCardSpec,
    requestedMode: UniversalCardDisplayMode,
    isEditing: Boolean,
    cardContentDescription: String,
    contentColor: Color,
    onModeSelected: (UniversalCardDisplayMode) -> Unit,
    history: UniversalMetricHistory? = null,
) {
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .semantics { contentDescription = cardContentDescription }
                .padding(
                    horizontal = MaterialTheme.spacing.medium,
                    vertical = MaterialTheme.spacing.smallMedium,
                ),
    ) {
        UniversalMetricCardHeader(
            presentation = presentation,
            specification = specification,
            requestedMode = requestedMode,
            isEditing = isEditing,
            contentColor = contentColor,
            onModeSelected = onModeSelected,
        )

        Spacer(modifier = Modifier.height(MaterialTheme.spacing.extraSmall))

        UniversalMetricCardBody(
            presentation = presentation,
            specification = specification,
            requestedMode = requestedMode,
            isEditing = isEditing,
            contentColor = contentColor,
            modifier = Modifier.fillMaxSize(),
            history = history,
        )
    }
}

@Composable
private fun UniversalMetricCardBody(
    presentation: UniversalMetricPresentation,
    specification: UniversalMetricCardSpec,
    requestedMode: UniversalCardDisplayMode,
    isEditing: Boolean,
    contentColor: Color,
    modifier: Modifier = Modifier,
    history: UniversalMetricHistory? = null,
) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        when (requestedMode) {
            UniversalCardDisplayMode.GAUGE ->
                UniversalGaugeRenderer(
                    presentation = presentation,
                    secondaryUsesPill = specification.usesDeltaPill,
                    animateMarker = !isEditing,
                    contentColor = contentColor,
                )
            UniversalCardDisplayMode.BAR ->
                UniversalBarRenderer(
                    presentation = presentation,
                    secondaryUsesPill = specification.usesDeltaPill,
                    contentColor = contentColor,
                )
            UniversalCardDisplayMode.VALUE ->
                UniversalValueRenderer(
                    presentation = presentation,
                    contentColor = contentColor,
                    secondaryUsesPill = specification.usesDeltaPill,
                )
            UniversalCardDisplayMode.TREND, UniversalCardDisplayMode.DAILY_BARS ->
                UniversalHistoryRenderer(
                    presentation = presentation,
                    history = history,
                    chartMode = requestedMode,
                    secondaryUsesPill = specification.usesDeltaPill,
                    contentColor = contentColor,
                )
        }
    }
}
