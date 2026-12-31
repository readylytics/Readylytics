package app.readylytics.health.feature.settings.nav

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.stringResource
import app.readylytics.health.core.designsystem.cardContainer
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.core.ui.components.DetailScaffold
import kotlinx.coroutines.delay

fun resolveHighlightIndex(
    itemIds: List<String>,
    highlightItemId: String?,
): Int {
    if (highlightItemId == null) return -1
    return itemIds.indexOf(highlightItemId)
}

private const val HIGHLIGHT_PULSE_DURATION_MS = 1_200L
private const val HIGHLIGHT_FADE_MS = 400

data class SettingsCategoryListItem(
    val id: String,
    val content: @Composable () -> Unit,
)

@Composable
fun SettingsCategoryScaffold(
    titleRes: Int,
    items: List<SettingsCategoryListItem>,
    highlightItemId: String?,
    modifier: Modifier = Modifier,
    onNavigateBack: () -> Unit = {},
) {
    val listState = rememberLazyListState()
    var pulsingId by remember(highlightItemId) { mutableStateOf(highlightItemId) }

    LaunchedEffect(highlightItemId) {
        val targetIndex = resolveHighlightIndex(items.map { it.id }, highlightItemId)
        if (targetIndex >= 0) {
            listState.animateScrollToItem(targetIndex)
        }
    }

    LaunchedEffect(pulsingId) {
        if (pulsingId != null) {
            delay(HIGHLIGHT_PULSE_DURATION_MS)
            pulsingId = null
        }
    }

    DetailScaffold(
        title = stringResource(titleRes),
        onBack = onNavigateBack,
        modifier = modifier,
    ) { innerPadding ->
        LazyColumn(
            state = listState,
            modifier = Modifier.padding(innerPadding).fillMaxSize(),
            contentPadding = settingsListPadding(),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
        ) {
            itemsIndexed(items = items, key = { _, item -> item.id }) { index, item ->
                SettingsGroupItem(
                    shape = ListItemDefaults.segmentedShapes(index = index, count = items.size).shape,
                    isHighlighted = item.id == pulsingId,
                    content = item.content,
                )
            }
        }
    }
}

/** One container of a grouped settings list. The first and last one have larger outer corners. */
@Composable
private fun SettingsGroupItem(
    shape: Shape,
    isHighlighted: Boolean,
    content: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val containerColor by animateColorAsState(
        targetValue = if (isHighlighted) colors.primaryContainer else colors.cardContainer,
        animationSpec = tween(durationMillis = HIGHLIGHT_FADE_MS),
        label = "settingsItemHighlight",
    )
    Surface(
        shape = shape,
        color = containerColor,
        contentColor = colors.onSurface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Box(modifier = Modifier.padding(vertical = MaterialTheme.spacing.smallMedium)) { content() }
    }
}

/** Padding around every grouped settings list. */
@Composable
internal fun settingsListPadding(): PaddingValues =
    PaddingValues(
        start = MaterialTheme.spacing.pageHorizontal,
        end = MaterialTheme.spacing.pageHorizontal,
        top = MaterialTheme.spacing.pageSectionGapSmall,
        bottom = MaterialTheme.spacing.pageBottom,
    )
