package app.readylytics.health.feature.dashboard

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SheetState
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.core.model.domain.dashboard.CardConfiguration
import app.readylytics.health.core.model.domain.dashboard.CardId
import app.readylytics.health.core.model.domain.dashboard.DashboardCardDisplayMode
import app.readylytics.health.core.scoring.domain.insights.InsightParams
import app.readylytics.health.core.ui.components.CardConfigurationsList
import app.readylytics.health.core.ui.components.CardDataMap
import app.readylytics.health.core.ui.components.ReorderableCardGrid
import app.readylytics.health.core.ui.components.rememberManageLayoutState
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CardManagementSheet(
    isOpen: Boolean,
    cardConfigurations: List<CardConfiguration>,
    onCardVisibilityChanged: (CardId, Boolean) -> Unit,
    onCardDisplayModeChanged: (CardId, DashboardCardDisplayMode) -> Unit,
    onResetToDefaults: () -> Unit,
    onDismiss: () -> Unit,
    sheetState: SheetState,
    cardTitleOverrides: Map<CardId, String> = emptyMap(),
) {
    if (isOpen) {
        CardManagementBottomSheet(
            cards = cardConfigurations,
            onCardVisibilityChanged = onCardVisibilityChanged,
            onCardDisplayModeChanged = onCardDisplayModeChanged,
            onResetToDefaults = onResetToDefaults,
            onDismiss = onDismiss,
            sheetState = sheetState,
            titleOverrides = cardTitleOverrides,
        )
    }
}

@Composable
internal fun MetricGridSection(
    uiState: DashboardUiState,
    navigationCallbacks: DashboardNavigationCallbacks,
    actions: DashboardActions,
    insightsCard: InsightsCardSlot,
) {
    val cardInputs = uiState.cardInputs()
    val cardDataMap =
        remember(cardInputs) {
            CardDataMap(
                buildCardDataMap(
                    uiState = uiState,
                    onNavigateToSleep = navigationCallbacks.onNavigateToSleep,
                    onNavigateToWorkouts = navigationCallbacks.onNavigateToWorkouts,
                    onNavigateToRhr = navigationCallbacks.onNavigateToRhr,
                    onNavigateToSteps = navigationCallbacks.onNavigateToSteps,
                    onNavigateToHeartRate = navigationCallbacks.onNavigateToHeartRate,
                    onNavigateToHrv = navigationCallbacks.onNavigateToHrv,
                    onNavigateToWeight = navigationCallbacks.onNavigateToWeight,
                    onNavigateToBodyFat = navigationCallbacks.onNavigateToBodyFat,
                    onNavigateToBloodPressure = navigationCallbacks.onNavigateToBloodPressure,
                    onNavigateToVitals = navigationCallbacks.onNavigateToVitals,
                    onNavigateToCardioFitness = navigationCallbacks.onNavigateToCardioFitness,
                    onWorkoutClick = navigationCallbacks.onWorkoutClick,
                    isEditing = uiState.isManagingCards,
                    isLoading = uiState.isComputingMetrics,
                    onDismissInsight = actions.onDismissInsight,
                    onRestoreInsights = actions.onRestoreInsights,
                    onOpenInsight = actions.onOpenInsight,
                    onCardDisplayModeChanged = actions.onCardDisplayModeChanged,
                    onCopySetupPrompt = actions.onCopySetupPrompt,
                    onCopyDailyPrompt = actions.onCopyDailyPrompt,
                    insightsCard = insightsCard,
                    workoutRecommendationCard = navigationCallbacks.workoutRecommendationCard,
                ),
            )
        }
    ReorderableCardGrid(
        cardConfigurations = CardConfigurationsList(uiState.cardConfigurations),
        cardDataMap = cardDataMap,
        isEditing = uiState.isManagingCards,
        onCardRemove = { cardId ->
            actions.onCardVisibilityChanged(cardId, false)
        },
        onCardReorder = actions.onReorderCards,
        modifier = Modifier.padding(horizontal = MaterialTheme.spacing.pageHorizontal),
    )
}

@Composable
fun DashboardRoute(
    navigationCallbacks: DashboardNavigationCallbacks,
    onOpenInsight: (InsightParams) -> Unit = {},
    insightDetail: @Composable (() -> Unit)? = null,
    insightsCard: InsightsCardSlot = { _, _, _, _, _ -> },
    viewModel: DashboardViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val earliestDate by viewModel.earliestDate.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val clipboardManager = LocalClipboard.current
    val copiedMessage = stringResource(R.string.ai_recommendation_copied_snackbar)
    val setupPrompt = stringResource(R.string.ai_init_prompt)
    val clipLabel = stringResource(R.string.ai_recommendation_clip_label)

    DashboardSnackbarEffects(
        viewModel = viewModel,
        snackbarHostState = snackbarHostState,
        clipboardManager = clipboardManager,
        copiedMessage = copiedMessage,
        clipLabel = clipLabel,
        loadError = uiState.errorMessage,
    )

    DashboardScreen(
        uiState = uiState,
        snackbarHostState = snackbarHostState,
        actions =
            DashboardActions(
                onPreviousDay = viewModel::onPreviousDay,
                onNextDay = viewModel::onNextDay,
                onDateSelected = { viewModel.onEvent(DashboardEvent.DateSelected(it)) },
                onToggleCardManagement = viewModel::toggleCardManagement,
                onCancelCardManagement = viewModel::onCancelCardManagement,
                onCardVisibilityChanged = viewModel::onToggleCardVisibility,
                onReorderCards = viewModel::onReorderCards,
                onResetToDefaults = viewModel::onResetToDefaults,
                onCardDisplayModeChanged = viewModel::onCardDisplayModeChanged,
                onDismissInsight = { viewModel.onEvent(DashboardEvent.DismissInsight(it)) },
                onRestoreInsights = { viewModel.onEvent(DashboardEvent.RestoreInsights) },
                onOpenInsight = onOpenInsight,
                onCopySetupPrompt = {
                    copySetupPromptAndNotify(
                        scope,
                        clipboardManager,
                        clipLabel,
                        setupPrompt,
                        copiedMessage,
                        snackbarHostState,
                    )
                },
                onCopyDailyPrompt = { viewModel.onEvent(DashboardEvent.RequestDailyPromptCopy) },
            ),
        earliestDate = earliestDate,
        navigationCallbacks =
        navigationCallbacks,
        insightDetail = insightDetail,
        insightsCard = insightsCard,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    uiState: DashboardUiState,
    snackbarHostState: SnackbarHostState,
    actions: DashboardActions,
    modifier: Modifier = Modifier,
    navigationCallbacks: DashboardNavigationCallbacks = DashboardNavigationCallbacks(),
    onManageClick: (() -> Unit)? = null,
    earliestDate: LocalDate? = null,
    insightDetail: @Composable (() -> Unit)? = null,
    insightsCard: InsightsCardSlot = { _, _, _, _, _ -> },
) {
    val manageState = rememberManageLayoutState()

    Box(modifier = modifier.fillMaxSize()) {
        CardManagementSheet(
            isOpen = manageState.isManageOpen,
            cardConfigurations = uiState.cardConfigurations,
            onCardVisibilityChanged = actions.onCardVisibilityChanged,
            onCardDisplayModeChanged = actions.onCardDisplayModeChanged,
            onResetToDefaults = actions.onResetToDefaults,
            onDismiss = manageState.closeManage,
            sheetState = manageState.sheetState,
            cardTitleOverrides = navigationCallbacks.cardTitleOverrides,
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize().testTag("dashboard_lazy_column"),
            contentPadding = buildLazyColumnPadding(),
        ) {
            dashboardCardContentItems(
                uiState = uiState,
                navigationCallbacks = navigationCallbacks,
                actions = actions,
                earliestDate = earliestDate,
                insightsCard = insightsCard,
            )
        }

        DashboardSnackbarHost(
            hostState = snackbarHostState,
            isManagingCards = uiState.isManagingCards,
            modifier =
                Modifier
                    .align(Alignment.BottomCenter),
        )

        DashboardEditModeToolbar(
            isVisible = uiState.isManagingCards,
            onDoneClick = actions.onToggleCardManagement,
            onCancelClick = actions.onCancelCardManagement,
            onManageClick = onManageClick ?: manageState.openManage,
            modifier = Modifier.align(Alignment.BottomCenter),
        )

        insightDetail?.invoke()
    }
}
