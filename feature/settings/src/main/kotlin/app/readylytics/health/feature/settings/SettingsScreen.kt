package app.readylytics.health.feature.settings

import android.content.Context
import android.content.Intent
import androidx.compose.animation.AnimatedContentTransitionScope.SlideDirection
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import app.readylytics.health.core.model.domain.githubissue.GitHubIssueType
import app.readylytics.health.core.model.domain.githubissue.IssueReportRequest
import app.readylytics.health.core.ui.navigation.rememberScreenTransitions
import app.readylytics.health.feature.settings.LocalBackupViewModel.SideEffect
import app.readylytics.health.feature.settings.R
import app.readylytics.health.feature.settings.category.BackupRestoreCategoryScreen
import app.readylytics.health.feature.settings.category.DataSourcesSyncCategoryScreen
import app.readylytics.health.feature.settings.category.DisplayCategoryScreen
import app.readylytics.health.feature.settings.category.PhysiologyProfileCategoryScreen
import app.readylytics.health.feature.settings.category.SleepCategoryScreen
import app.readylytics.health.feature.settings.category.SupportAboutCategoryScreen
import app.readylytics.health.feature.settings.category.TrainingCategoryScreen
import app.readylytics.health.feature.settings.category.VitalsCategoryScreen
import app.readylytics.health.feature.settings.common.resyncGateEnabled
import app.readylytics.health.feature.settings.nav.SettingsCategoryId
import app.readylytics.health.feature.settings.nav.SettingsDestination
import app.readylytics.health.feature.settings.nav.SettingsHomeScreen
import com.google.android.gms.oss.licenses.v2.OssLicensesMenuActivity
import kotlinx.coroutines.flow.collectLatest
import app.readylytics.health.core.ui.R as CoreUiR

private fun openOssLicenses(
    context: Context,
    licensesTitle: String,
) {
    OssLicensesMenuActivity.setActivityTitle(licensesTitle)
    context.startActivity(
        Intent(context, OssLicensesMenuActivity::class.java),
    )
}

private fun openPrivacyPolicy(context: Context) {
    val url = context.getString(R.string.privacy_policy_url)
    context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
}

private fun openSourceCode(context: Context) {
    val url = context.getString(R.string.source_code_url)
    context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
}

@Composable
fun SettingsRoute(
    thresholdViewModel: ThresholdSettingsViewModel = hiltViewModel(),
    sleepViewModel: SleepSettingsViewModel = hiltViewModel(),
    physiologyViewModel: PhysiologySettingsViewModel = hiltViewModel(),
    heartRateViewModel: HeartRateZonesViewModel = hiltViewModel(),
    localBackupViewModel: LocalBackupViewModel = hiltViewModel(),
    syncViewModel: SyncSettingsViewModel = hiltViewModel(),
    uiViewModel: UISettingsViewModel = hiltViewModel(),
    dashboardCardsViewModel: DashboardCardsSettingsViewModel = hiltViewModel(),
    crashReportViewModel: CrashReportSettingsViewModel = hiltViewModel(),
    onNavigateToAbout: () -> Unit = {},
    onSendIssueReport: (IssueReportRequest) -> Unit = {},
) {
    val context = LocalContext.current
    val licensesTitle = stringResource(R.string.settings_item_licenses_title)

    LocalBackupSideEffects(localBackupViewModel)
    SettingsScreen(
        states =
            SettingsStates(
                thresholdState = thresholdViewModel.consolidatedState.collectAsStateWithLifecycle().value,
                sleepState = sleepViewModel.uiState.collectAsStateWithLifecycle().value,
                physiologyState = physiologyViewModel.uiState.collectAsStateWithLifecycle().value,
                heartRateState = heartRateViewModel.uiState.collectAsStateWithLifecycle().value,
                localBackupState = localBackupViewModel.uiState.collectAsStateWithLifecycle().value,
                syncState = syncViewModel.uiState.collectAsStateWithLifecycle().value,
                uiState = uiViewModel.uiState.collectAsStateWithLifecycle().value,
                dashboardCardsState = dashboardCardsViewModel.uiState.collectAsStateWithLifecycle().value,
                hasCrashReport = crashReportViewModel.hasCrashReport.collectAsStateWithLifecycle().value,
            ),
        intents =
            SettingsIntents(
                onThresholdEvent = thresholdViewModel::onEvent,
                onSleepEvent = sleepViewModel::onEvent,
                onPhysiologyEvent = physiologyViewModel::onEvent,
                onHeartRateEvent = heartRateViewModel::onEvent,
                onLocalBackupEvent = localBackupViewModel::onEvent,
                onSyncEvent = syncViewModel::onEvent,
                onUIEvent = uiViewModel::onEvent,
                onDashboardCardsEvent = dashboardCardsViewModel::onEvent,
                onNavigateToAbout = onNavigateToAbout,
                onNavigateToLicenses = { openOssLicenses(context, licensesTitle) },
                onOpenPrivacyPolicy = { openPrivacyPolicy(context) },
                onOpenSourceCode = { openSourceCode(context) },
                onSendIssueReport = { request ->
                    onSendIssueReport(request)
                    if (request.hasCrashReport) crashReportViewModel.markSent()
                },
            ),
    )
}

@Composable
private fun LocalBackupSideEffects(viewModel: LocalBackupViewModel) {
    val context = LocalContext.current
    LaunchedEffect(viewModel.sideEffect) {
        viewModel.sideEffect.collectLatest { effect ->
            when (effect) {
                SideEffect.RestartApp -> restartApp(context)
                is SideEffect.TakePersistableUriPermission ->
                    context.contentResolver.takePersistableUriPermission(
                        effect.uri.toUri(),
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                    )
            }
        }
    }
}

private fun restartApp(context: Context) {
    val restartIntent = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return
    restartIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
    context.startActivity(restartIntent)
}

@Composable
internal fun SettingsScreen(
    states: SettingsStates,
    intents: SettingsIntents,
    modifier: Modifier = Modifier,
) {
    var pendingReportType by remember { mutableStateOf<GitHubIssueType?>(null) }
    val controlsEnabled = resyncGateEnabled(states.syncState.isResyncing)
    val navController = rememberNavController()
    val transitions = rememberScreenTransitions()
    var searchQuery by rememberSaveable { mutableStateOf("") }

    RestoreConfirmDialog(states = states, intents = intents)
    IssueReportDialogHandler(
        pendingReportType = pendingReportType,
        hasCrashReport = states.hasCrashReport,
        onDismiss = { pendingReportType = null },
        onSendIssueReport = intents.onSendIssueReport,
    )

    NavHost(
        navController = navController,
        startDestination = SettingsDestination.Home,
        modifier = modifier.fillMaxSize(),
        enterTransition = { with(transitions) { slideIn(SlideDirection.Start) } },
        exitTransition = { with(transitions) { slideOut(SlideDirection.Start) } },
        popEnterTransition = { with(transitions) { slideIn(SlideDirection.End) } },
        popExitTransition = { with(transitions) { slideOut(SlideDirection.End) } },
        predictivePopEnterTransition = { transitions.predictivePopEnter() },
        predictivePopExitTransition = { transitions.predictivePopExit() },
    ) {
        composable<SettingsDestination.Home> {
            SettingsHomeScreen(
                searchQuery = searchQuery,
                onSearchQueryChanged = { searchQuery = it },
                onCategorySelected = { navController.navigate(SettingsDestination.Category(it)) },
                onSearchResultSelected = {
                    navController.navigate(SettingsDestination.Category(it.categoryId, highlightItemId = it.id))
                },
            )
        }
        composable<SettingsDestination.Category> { backStackEntry ->
            val destination: SettingsDestination.Category = backStackEntry.toRoute()
            CategoryScreenHost(
                categoryId = destination.id,
                highlightItemId = destination.highlightItemId,
                states = states,
                intents = intents,
                controlsEnabled = controlsEnabled,
                onReportTypeSelected = { pendingReportType = it },
                onNavigateBack = { navController.popBackStack() },
            )
        }
    }
}

@Composable
private fun CategoryScreenHost(
    categoryId: SettingsCategoryId,
    highlightItemId: String?,
    states: SettingsStates,
    intents: SettingsIntents,
    controlsEnabled: Boolean,
    onReportTypeSelected: (GitHubIssueType) -> Unit,
    onNavigateBack: () -> Unit,
) {
    when (categoryId) {
        SettingsCategoryId.PHYSIOLOGY_PROFILE ->
            PhysiologyProfileCategoryScreen(states, intents, controlsEnabled, highlightItemId, onNavigateBack)
        SettingsCategoryId.SLEEP ->
            SleepCategoryScreen(states, intents, controlsEnabled, highlightItemId, onNavigateBack)
        SettingsCategoryId.TRAINING ->
            TrainingCategoryScreen(states, intents, controlsEnabled, highlightItemId, onNavigateBack)
        SettingsCategoryId.VITALS ->
            VitalsCategoryScreen(states, intents, controlsEnabled, highlightItemId, onNavigateBack)
        SettingsCategoryId.DATA_SOURCES_SYNC ->
            DataSourcesSyncCategoryScreen(states, intents, highlightItemId, onNavigateBack)
        SettingsCategoryId.BACKUP_RESTORE ->
            BackupRestoreCategoryScreen(states, intents, highlightItemId, onNavigateBack)
        SettingsCategoryId.DISPLAY ->
            DisplayCategoryScreen(states, intents, highlightItemId, onNavigateBack)
        SettingsCategoryId.SUPPORT_ABOUT ->
            SupportAboutCategoryScreen(intents, onReportTypeSelected, highlightItemId, onNavigateBack)
    }
}

@Composable
private fun RestoreConfirmDialog(
    states: SettingsStates,
    intents: SettingsIntents,
) {
    if (states.localBackupState.showRestoreConfirmDialog) {
        AlertDialog(
            onDismissRequest = { intents.onLocalBackupEvent(SettingsEvent.RestoreDismissed) },
            title = { Text(stringResource(R.string.dialog_restore_backup_title)) },
            text = {
                val filename =
                    states.localBackupState.pendingRestoreFile?.name
                        ?: stringResource(R.string.backup_this_backup)
                Text(stringResource(R.string.dialog_restore_backup_body, filename))
            },
            confirmButton = {
                Button(
                    onClick = { intents.onLocalBackupEvent(SettingsEvent.RestoreConfirmed) },
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Text(stringResource(R.string.action_restore))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { intents.onLocalBackupEvent(SettingsEvent.RestoreDismissed) },
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Text(stringResource(CoreUiR.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun IssueReportDialogHandler(
    pendingReportType: GitHubIssueType?,
    hasCrashReport: Boolean,
    onDismiss: () -> Unit,
    onSendIssueReport: (IssueReportRequest) -> Unit,
) {
    pendingReportType?.let { reportType ->
        IssueReportDialog(
            reportType = reportType,
            hasCrashReport = hasCrashReport,
            onDismiss = onDismiss,
            onSubmit = onSendIssueReport,
        )
    }
}
