package app.readylytics.health.feature.insights

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.core.scoring.domain.insights.detail.InsightConfidence
import app.readylytics.health.core.scoring.domain.insights.detail.InsightDetailContent
import app.readylytics.health.core.scoring.domain.insights.detail.InsightDetailType
import app.readylytics.health.feature.insights.R

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InsightDetailSheet(
    content: InsightDetailContent,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, modifier = modifier) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(
                        horizontal = MaterialTheme.spacing.pageSectionGapLarge,
                        vertical = MaterialTheme.spacing.pageSectionGapSmall,
                    ),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.smallMedium),
        ) {
            Text(
                text = content.title,
                style = MaterialTheme.typography.headlineSmallEmphasized,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                text = content.cardDescription,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            InsightSections(content)
            Spacer(Modifier.height(MaterialTheme.spacing.pageBottom))
        }
    }
}

@Composable
private fun InsightSections(content: InsightDetailContent) {
    Section(content.observedSignalTitle, content.observedSignal)
    OptionalSection(content.meaningTitle, content.meaning)
    if (content.type == InsightDetailType.PHYSIOLOGY) {
        OptionalSection(
            title = stringResource(R.string.insight_detail_confidence),
            body = content.confidence?.let { stringResource(it.labelRes) },
        )
    }
    if (content.causes.isNotEmpty()) {
        ListSection(content.causesTitle, content.causes.map { "${it.title}: ${it.description}" })
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
    ListSection(content.recommendationsTitle, content.recommendations)
    ListSection(content.caveatsTitle, content.caveats)
    OptionalSection(
        title = stringResource(R.string.insight_detail_safety_note),
        body = content.safetyNote?.takeIf(String::isNotBlank),
    )
}

private val InsightConfidence.labelRes: Int
    @StringRes get() =
        when (this) {
            InsightConfidence.LOW -> R.string.confidence_low
            InsightConfidence.LOW_MEDIUM -> R.string.confidence_low_medium
            InsightConfidence.MEDIUM -> R.string.confidence_medium
            InsightConfidence.MEDIUM_HIGH -> R.string.confidence_medium_high
            InsightConfidence.HIGH -> R.string.confidence_high
        }

/** Shows nothing when the insight has no [title] or no [body]. */
@Composable
private fun OptionalSection(
    title: String?,
    body: String?,
) {
    if (title != null && body != null) Section(title, body)
}

@Composable
private fun Section(
    title: String,
    body: String,
) {
    Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.extraSmall)) {
        SectionTitle(title)
        Text(text = body, style = MaterialTheme.typography.bodyMedium)
    }
}

/** Shows nothing when the insight has no [title] or no [values]. */
@Composable
private fun ListSection(
    title: String?,
    values: List<String>,
) {
    if (title == null || values.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.extraSmallMedium)) {
        SectionTitle(title)
        values.forEach { value ->
            Text(text = "• $value", style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMediumEmphasized,
        modifier = Modifier.semantics { heading() },
    )
}
