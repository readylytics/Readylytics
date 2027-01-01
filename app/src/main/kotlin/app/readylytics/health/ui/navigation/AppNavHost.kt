package app.readylytics.health.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import app.readylytics.health.R
import app.readylytics.health.core.model.domain.githubissue.GitHubIssueType
import app.readylytics.health.core.model.domain.sync.RecalcProgress
import app.readylytics.health.core.ui.common.resolveOrNull
import app.readylytics.health.crashreport.buildLogFileShareIntent
import app.readylytics.health.feature.onboarding.OnboardingRoute
import app.readylytics.health.feature.settings.IssueReportDialog
import app.readylytics.health.ui.crashreport.CrashReportViewModel
import app.readylytics.health.ui.crashreport.OversizedIssueReport
import app.readylytics.health.ui.crashreport.OversizedReportSaver
import app.readylytics.health.ui.crashreport.submitIssueReport
import app.readylytics.health.ui.logcat.LogcatCaptureViewModel
import app.readylytics.health.ui.scaffold.MainScaffold
import app.readylytics.health.ui.sync.SyncUiState
import app.readylytics.health.ui.sync.SyncViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@Composable
fun AppNavHost(
    viewModel: SyncViewModel = hiltViewModel(),
    navController: NavHostController = rememberNavController(),
    crashReportViewModel: CrashReportViewModel = hiltViewModel(),
    logcatCaptureViewModel: LogcatCaptureViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val userPrefs by viewModel.userPreferences.collectAsStateWithLifecycle(initialValue = null)
    val hasCrashReport by crashReportViewModel.hasReport.collectAsStateWithLifecycle()
    val recalcProgress by viewModel.recalcProgress.collectAsStateWithLifecycle()
    val coroutineScope = rememberCoroutineScope()

    var syncBackgrounded by rememberSaveable { mutableStateOf(false) }
    var pendingReportType by remember { mutableStateOf<GitHubIssueType?>(null) }

    LaunchedEffect(uiState, userPrefs) {
        if (userPrefs == null) return@LaunchedEffect
        syncNavigationState(navController, uiState, syncBackgrounded)
    }

    IssueReportSection(
        pendingReportType = pendingReportType,
        hasCrashReport = hasCrashReport,
        crashReportViewModel = crashReportViewModel,
        logcatCaptureViewModel = logcatCaptureViewModel,
        onDismissReport = { pendingReportType = null },
    )

    AppNavGraph(
        navController = navController,
        onboardingArgs =
            OnboardingDestinationArgs(
                viewModel = viewModel,
                uiState = uiState,
                recalcProgress = recalcProgress,
                coroutineScope = coroutineScope,
                logcatCaptureViewModel = logcatCaptureViewModel,
                onSetSyncBackgrounded = { syncBackgrounded = true },
                onReportIssue = { pendingReportType = GitHubIssueType.BUG_REPORT },
            ),
    )
}

@Composable
private fun AppNavGraph(
    navController: NavHostController,
    onboardingArgs: OnboardingDestinationArgs,
) {
    NavHost(
        navController = navController,
        startDestination = AppDestination.MainShell,
    ) {
        composable<AppDestination.MainShell> {
            MainScaffold()
        }

        addOnboardingDestination(navController, onboardingArgs)

        composable<AppDestination.Unavailable> {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = stringResource(R.string.health_connect_unavailable_message),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
private fun IssueReportSection(
    pendingReportType: GitHubIssueType?,
    hasCrashReport: Boolean,
    crashReportViewModel: CrashReportViewModel,
    logcatCaptureViewModel: LogcatCaptureViewModel,
    onDismissReport: () -> Unit,
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var oversizedReport by remember { mutableStateOf<OversizedIssueReport?>(null) }

    pendingReportType?.let { reportType ->
        IssueReportDialog(
            reportType = reportType,
            hasCrashReport = hasCrashReport,
            onDismiss = onDismissReport,
            onSubmit = { request ->
                onDismissReport()
                coroutineScope.launch {
                    oversizedReport =
                        submitIssueReport(context, request, crashReportViewModel, logcatCaptureViewModel)
                }
            },
        )
    }

    OversizedReportSaver(
        report = oversizedReport,
        onFinished = { oversizedReport = null },
        onConsumeCrashReport = crashReportViewModel::consumeReport,
    )
}

private fun syncNavigationState(
    navController: NavHostController,
    uiState: SyncUiState,
    syncBackgrounded: Boolean,
) {
    val currentDest = navController.currentDestination
    when (uiState) {
        SyncUiState.NeedsPermissions -> {
            if (currentDest?.hasRoute<AppDestination.Onboarding>() != true) {
                navController.navigate(AppDestination.Onboarding) {
                    popUpTo(AppDestination.MainShell) {
                        inclusive = true
                        saveState = true
                    }
                    restoreState = true
                }
            }
        }
        SyncUiState.Unavailable -> {
            if (currentDest?.hasRoute<AppDestination.Unavailable>() != true) {
                navController.navigate(AppDestination.Unavailable) {
                    popUpTo(AppDestination.MainShell) { inclusive = true }
                }
            }
        }
        SyncUiState.PermissionsGranted -> {
            if (currentDest?.hasRoute<AppDestination.MainShell>() != true) {
                navController.navigate(AppDestination.MainShell) {
                    popUpTo(AppDestination.Onboarding) {
                        inclusive = true
                        saveState = true
                    }
                    restoreState = true
                }
            }
        }
        SyncUiState.SyncingCatchUp -> {
            if (syncBackgrounded && currentDest?.hasRoute<AppDestination.MainShell>() != true) {
                navController.navigate(AppDestination.MainShell) {
                    popUpTo(AppDestination.Onboarding) {
                        inclusive = true
                        saveState = true
                    }
                    restoreState = true
                }
            }
        }
        else -> Unit
    }
}

private class OnboardingDestinationArgs(
    val viewModel: SyncViewModel,
    val uiState: SyncUiState,
    val recalcProgress: RecalcProgress?,
    val coroutineScope: CoroutineScope,
    val logcatCaptureViewModel: LogcatCaptureViewModel,
    val onSetSyncBackgrounded: () -> Unit,
    val onReportIssue: () -> Unit,
)

private fun NavGraphBuilder.addOnboardingDestination(
    navController: NavHostController,
    args: OnboardingDestinationArgs,
) {
    composable<AppDestination.Onboarding> {
        val context = LocalContext.current
        val isSyncing = args.uiState is SyncUiState.SyncingCatchUp
        val isSyncError = args.uiState is SyncUiState.Error
        val syncError = (args.uiState as? SyncUiState.Error)?.message?.resolveOrNull()
        val syncStatus =
            app.readylytics.health.feature.onboarding.OnboardingSyncStatus(
                isSyncing = isSyncing,
                isSyncError = isSyncError,
                syncError = syncError,
                recalcProgress = args.recalcProgress,
                onRetrySync = { args.viewModel.onPermissionsGranted() },
                onSkipSync = { args.viewModel.skipSync() },
                onReportIssue = args.onReportIssue,
                onDownloadLogs = {
                    args.coroutineScope.launch {
                        val file = args.logcatCaptureViewModel.captureFile()
                        context.startActivity(buildLogFileShareIntent(context, file))
                    }
                },
                onContinueInBackground = {
                    args.onSetSyncBackgrounded()
                    navController.navigate(AppDestination.MainShell) {
                        popUpTo(AppDestination.Onboarding) {
                            inclusive = true
                            saveState = true
                        }
                        restoreState = true
                    }
                },
            )
        OnboardingRoute(
            userPreferencesFlow = args.viewModel.userPreferences,
            allPermissions = args.viewModel.allPermissions,
            requiredPermissions = args.viewModel.requiredPermissions,
            optionalPermissions = args.viewModel.optionalPermissions,
            onPermissionsGranted = { args.viewModel.onPermissionsGranted() },
            onPermissionsDenied = { args.viewModel.onPermissionsDenied() },
            syncStatus = syncStatus,
        )
    }
}
