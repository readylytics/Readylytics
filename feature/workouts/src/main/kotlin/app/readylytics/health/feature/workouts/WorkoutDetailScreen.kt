package app.readylytics.health.feature.workouts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.core.model.domain.model.DomainRouteLocation
import app.readylytics.health.core.model.domain.workouts.detail.WorkoutDetailItemCatalog
import app.readylytics.health.core.model.domain.workouts.detail.WorkoutDetailItemConfiguration
import app.readylytics.health.core.model.domain.workouts.detail.WorkoutDetailItemId
import app.readylytics.health.core.ui.components.CustomizeButton
import app.readylytics.health.core.ui.components.DetailScaffold
import app.readylytics.health.core.ui.components.EditModeToolbar
import app.readylytics.health.core.ui.components.rememberManageLayoutState
import app.readylytics.health.core.ui.components.reorder.ReorderableGrid
import app.readylytics.health.feature.workouts.R

@Composable
fun WorkoutDetailRoute(
    workoutId: String,
    onBack: () -> Unit,
    onRequestRoutePermission: (onGranted: (List<DomainRouteLocation>) -> Unit) -> Unit = {},
    viewModel: WorkoutDetailViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(workoutId) {
        viewModel.loadWorkout(workoutId)
    }

    DetailScaffold(title = stringResource(R.string.label_workout_details), onBack = onBack) { innerPadding ->
        if (uiState.isLoading) {
            Box(Modifier.padding(innerPadding).fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else {
            WorkoutDetailScreen(
                uiState = uiState,
                onGrantPermissionClick = {
                    onRequestRoutePermission { grantedRoutePoints ->
                        viewModel.onRoutePermissionResult(grantedRoutePoints)
                    }
                },
                onToggleLayoutManagement = viewModel::onToggleLayoutManagement,
                onCancelLayoutManagement = viewModel::onCancelLayoutManagement,
                onToggleItemVisibility = viewModel::onToggleItemVisibility,
                onReorderItems = viewModel::onReorderItems,
                onResetLayoutToDefaults = viewModel::onResetLayoutToDefaults,
                modifier = Modifier.padding(innerPadding),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkoutDetailScreen(
    uiState: WorkoutDetailUiState,
    modifier: Modifier = Modifier,
    onGrantPermissionClick: () -> Unit = {},
    onToggleLayoutManagement: () -> Unit = {},
    onCancelLayoutManagement: () -> Unit = {},
    onToggleItemVisibility: (WorkoutDetailItemId, Boolean) -> Unit = { _, _ -> },
    onReorderItems: (List<WorkoutDetailItemConfiguration>) -> Unit = {},
    onResetLayoutToDefaults: () -> Unit = {},
) {
    val workout = uiState.workout
    if (workout == null) {
        // The referenced workout was deleted (or never existed): show an explicit unavailable
        // state rather than a blank screen or navigating anywhere by approximate date/type.
        WorkoutDetailUnavailable(modifier = modifier)
        return
    }
    val scrollState = rememberScrollState()
    val manageState = rememberManageLayoutState()

    val items =
        rememberDetailItems(
            uiState = uiState,
            onGrantPermissionClick = onGrantPermissionClick,
            parentScrollInProgress = { scrollState.isScrollInProgress },
        )

    Box(modifier = modifier.fillMaxSize()) {
        if (manageState.isManageOpen) {
            WorkoutDetailManagementBottomSheet(
                layoutType = uiState.layoutType,
                itemConfigurations = uiState.itemConfigurations,
                onItemVisibilityChanged = onToggleItemVisibility,
                onResetToDefaults = onResetLayoutToDefaults,
                onDismiss = manageState.closeManage,
                sheetState = manageState.sheetState,
            )
        }

        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
                    .padding(MaterialTheme.spacing.medium),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small),
        ) {
            WorkoutDetailHeader(workout)

            ReorderableGrid(
                items = items.configurations,
                dataMap = items.renderers,
                isEditing = uiState.isManagingLayout,
                onItemReorder = onReorderItems,
                onItemDropToRemove = { itemId -> onToggleItemVisibility(itemId, false) },
                fullWidthIds = WorkoutDetailItemCatalog.FULL_WIDTH_ITEMS,
            )

            if (!uiState.isManagingLayout) {
                CustomizeButton(onClick = onToggleLayoutManagement)
            }
        }

        EditModeToolbar(
            isVisible = uiState.isManagingLayout,
            onDoneClick = onToggleLayoutManagement,
            onCancelClick = onCancelLayoutManagement,
            onManageClick = manageState.openManage,
            modifier = Modifier.align(Alignment.BottomCenter).padding(MaterialTheme.spacing.pageHorizontal),
        )
    }
}

private class DetailItems(
    val configurations: List<WorkoutDetailItemConfiguration>,
    val renderers: Map<WorkoutDetailItemId, @Composable (WorkoutDetailItemConfiguration) -> Unit>,
)

/** The items to lay out: all visible ones while editing, otherwise only those with data. */
@Composable
private fun rememberDetailItems(
    uiState: WorkoutDetailUiState,
    onGrantPermissionClick: () -> Unit,
    parentScrollInProgress: () -> Boolean,
): DetailItems {
    val itemDataMap =
        remember(uiState, onGrantPermissionClick) {
            buildWorkoutDetailItemDataMap(
                uiState = uiState,
                onGrantPermissionClick = onGrantPermissionClick,
                parentScrollInProgress = parentScrollInProgress,
            )
        }

    val available =
        remember(uiState) {
            WorkoutDetailItemAvailability.available(WorkoutDetailItemAvailability.inputFrom(uiState))
        }

    val renderedConfigs =
        remember(uiState.itemConfigurations, uiState.isManagingLayout, available) {
            uiState.itemConfigurations
                .sortedBy { it.position }
                .filter { it.isVisible && (uiState.isManagingLayout || it.itemId in available) }
        }

    val displayDataMap =
        remember(itemDataMap, uiState.isManagingLayout, available) {
            itemDataMap.withPlaceholders(uiState.isManagingLayout, available)
        }

    return DetailItems(configurations = renderedConfigs, renderers = displayDataMap)
}

@Composable
private fun WorkoutDetailUnavailable(modifier: Modifier = Modifier) {
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(
            text = stringResource(R.string.workout_detail_not_found),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * In edit mode, ensures every detail item has a renderer in the data map so unavailable items
 * stay draggable: real renderers for available items, a [WorkoutDetailItemPlaceholder] for the
 * rest. Outside edit mode the map is returned unchanged and the grid drops missing ids.
 */
private fun Map<WorkoutDetailItemId, @Composable (WorkoutDetailItemConfiguration) -> Unit>.withPlaceholders(
    isManagingLayout: Boolean,
    available: Set<WorkoutDetailItemId>,
): Map<WorkoutDetailItemId, @Composable (WorkoutDetailItemConfiguration) -> Unit> =
    if (!isManagingLayout) {
        this
    } else {
        buildMap {
            WorkoutDetailItemId.entries.forEach { id ->
                val renderer = this@withPlaceholders[id]
                put(
                    id,
                    if (renderer != null && id in available) {
                        renderer
                    } else {
                        { WorkoutDetailItemPlaceholder(label = stringResource(id.displayNameResId)) }
                    },
                )
            }
        }
    }
