package app.readylytics.health.feature.vitals.cardio

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.core.scoring.domain.cardio.CooperCategory
import app.readylytics.health.core.ui.common.valueWithUnit
import app.readylytics.health.core.ui.components.CardTitle
import app.readylytics.health.core.ui.components.NeutralCard
import app.readylytics.health.feature.vitals.R
import java.util.Locale
import app.readylytics.health.core.ui.R as CoreUiR

/** Age/sex-specific Cooper norms band edges, with the user's current band highlighted. */
@Composable
internal fun CooperLadderCard(
    uiState: CardioFitnessDetailUiState,
    modifier: Modifier = Modifier,
) {
    val thresholds = uiState.thresholds ?: return

    NeutralCard(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(MaterialTheme.spacing.medium)) {
            CardTitle(stringResource(R.string.label_cooper_normative_ladder))
            Spacer(Modifier.height(MaterialTheme.spacing.small))

            val rows =
                listOf(
                    CooperCategory.SUPERIOR to
                        String.format(Locale.US, "≥ %.1f", thresholds.superior),
                    CooperCategory.EXCELLENT to
                        String.format(Locale.US, "%.1f – %.1f", thresholds.excellent, thresholds.superior),
                    CooperCategory.GOOD to
                        String.format(Locale.US, "%.1f – %.1f", thresholds.good, thresholds.excellent),
                    CooperCategory.FAIR to
                        String.format(Locale.US, "%.1f – %.1f", thresholds.fair, thresholds.good),
                    CooperCategory.POOR to
                        String.format(Locale.US, "< %.1f", thresholds.fair),
                )

            rows.forEach { (category, range) ->
                CooperLadderRow(category, range, isCurrent = category == uiState.cooperCategory)
            }
        }
    }
}

@Composable
private fun CooperLadderRow(
    category: CooperCategory,
    range: String,
    isCurrent: Boolean,
) {
    val colors = MaterialTheme.colorScheme
    val contentColor = if (isCurrent) colors.onSecondaryContainer else colors.onSurface
    val typography = MaterialTheme.typography
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .background(
                    color = if (isCurrent) colors.secondaryContainer else Color.Transparent,
                    shape = MaterialTheme.shapes.medium,
                ).semantics(mergeDescendants = true) { selected = isCurrent }
                .padding(horizontal = MaterialTheme.spacing.smallMedium, vertical = MaterialTheme.spacing.small),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(categoryLabelRes(category)),
            style = if (isCurrent) typography.bodyLargeEmphasized else typography.bodyLarge,
            color = contentColor,
        )
        Text(
            text = valueWithUnit(range, CoreUiR.string.unit_ml_kg_min),
            style = typography.bodyMedium,
            color = if (isCurrent) contentColor else colors.onSurfaceVariant,
        )
    }
}

/** Static card crediting Uth et al. (2004) and Health Connect as the VO2 Max data sources. */
@Composable
internal fun MethodologyCard(modifier: Modifier = Modifier) {
    NeutralCard(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(MaterialTheme.spacing.medium)) {
            CardTitle(stringResource(R.string.label_scientific_methodology))
            Spacer(Modifier.height(MaterialTheme.spacing.small))
            Text(
                text = stringResource(R.string.cardio_fitness_methodology_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
