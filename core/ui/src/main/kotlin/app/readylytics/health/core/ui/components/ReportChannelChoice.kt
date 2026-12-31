package app.readylytics.health.core.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.readylytics.health.core.model.domain.githubissue.ReportChannel
import app.readylytics.health.core.ui.R

/** Lets the user choose where a report goes. */
@Composable
fun ReportChannelChoice(
    selected: ReportChannel,
    onSelected: (ReportChannel) -> Unit,
    modifier: Modifier = Modifier,
) {
    ConnectedChoiceRow(
        options = ReportChannel.entries,
        selected = selected,
        onSelected = onSelected,
        label = { channel ->
            stringResource(
                when (channel) {
                    ReportChannel.EMAIL -> R.string.report_channel_email
                    ReportChannel.GITHUB -> R.string.report_channel_github
                },
            )
        },
        modifier = modifier,
    )
}
