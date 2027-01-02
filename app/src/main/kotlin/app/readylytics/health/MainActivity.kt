package app.readylytics.health

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.splashscreen.SplashScreen
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import app.readylytics.health.benchmark.applyBenchmarkTestTagSemantics
import app.readylytics.health.core.database.data.security.SqlCipherKeyManager
import app.readylytics.health.core.model.data.preferences.AppTheme
import app.readylytics.health.core.model.di.IoDispatcher
import app.readylytics.health.core.model.domain.date.ScoringZoneClock
import app.readylytics.health.core.model.domain.migration.DatabaseReadiness
import app.readylytics.health.core.model.domain.util.logE
import app.readylytics.health.core.ui.common.LocalClock
import app.readylytics.health.core.ui.common.LocalScoringZone
import app.readylytics.health.crashreport.CachePrune
import app.readylytics.health.crashreport.DiagnosticLogFileExport
import app.readylytics.health.crashreport.buildLogFileShareIntent
import app.readylytics.health.di.ReleaseLogSink
import app.readylytics.health.domain.migration.DatabaseMigrationController
import app.readylytics.health.domain.migration.DatabaseMigrationUiState
import app.readylytics.health.ui.crashreport.CrashReportPrompt
import app.readylytics.health.ui.migration.DatabaseReadinessContent
import app.readylytics.health.ui.migration.shouldKeepStartupSplash
import app.readylytics.health.ui.navigation.AppNavHost
import app.readylytics.health.ui.recovery.DatabaseRecoveryScreen
import app.readylytics.health.ui.recovery.DatabaseRecoveryUiState
import app.readylytics.health.ui.recovery.DatabaseRecoveryViewModel
import app.readylytics.health.ui.sync.SyncViewModel
import app.readylytics.health.ui.theme.FitDashboardTheme
import app.readylytics.health.util.SecureFileLogSink
import dagger.Lazy
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private companion object {
        // Upper bound on how long the splash screen may block the first frame while
        // waiting for user preferences. Prevents an indefinite splash (and Espresso
        // idle deadlock) if the DataStore read stalls.
        const val SPLASH_MAX_WAIT_MS = 2000L
    }

    @Inject
    lateinit var sqlCipherKeyManager: Lazy<SqlCipherKeyManager>

    @Inject
    lateinit var scoringZoneClock: ScoringZoneClock

    @Inject
    lateinit var databaseMigrationController: DatabaseMigrationController

    @Inject
    @ReleaseLogSink
    lateinit var secureLogSink: SecureFileLogSink

    @Inject
    @IoDispatcher
    lateinit var ioDispatcher: CoroutineDispatcher

    private var isKeyValidationComplete by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // Hold the splash through key validation and the initial readiness probe so the migration
        // card is never flashed for the transient Checking state. ReadylyticsContent and the key
        // recovery path replace this condition once they take over.
        val splashStartMillis = android.os.SystemClock.elapsedRealtime()
        splashScreen.setKeepOnScreenCondition {
            shouldKeepStartupSplash(
                isKeyValidationComplete = isKeyValidationComplete,
                readiness = databaseMigrationController.state.value.readiness,
                elapsedMs = android.os.SystemClock.elapsedRealtime() - splashStartMillis,
                maxWaitMs = SPLASH_MAX_WAIT_MS,
            )
        }

        lifecycleScope.launch(ioDispatcher) {
            runCatching { sqlCipherKeyManager.get().validateKeyDecryption() }
            CachePrune.pruneCacheDirectories(this@MainActivity)
            isKeyValidationComplete = true
        }

        setContent {
            if (!isKeyValidationComplete) return@setContent

            // Applied once at the composition root: no-op outside the "benchmark" build type,
            // and required inside it so UiAutomator's By.res(...) selectors can find
            // Modifier.testTag-ed Compose nodes (see BenchmarkSemantics.kt).
            Box(modifier = Modifier.applyBenchmarkTestTagSemantics()) {
                ActivityContent(splashScreen)
            }
        }
    }

    @Composable
    private fun ActivityContent(splashScreen: SplashScreen) {
        val migrationState by databaseMigrationController.state.collectAsStateWithLifecycle()
        val isKeyCorrupted by sqlCipherKeyManager.get().isKeyCorrupted.collectAsStateWithLifecycle()
        val recoveryViewModel: DatabaseRecoveryViewModel = hiltViewModel()
        val recoveryState by recoveryViewModel.state.collectAsStateWithLifecycle()

        // Recovery makes the database readable before it is done, so it keeps the screen until restart.
        val isRecovering = isKeyCorrupted || recoveryState != DatabaseRecoveryUiState.Idle
        DatabaseReadinessContent(
            state = if (isRecovering) DatabaseMigrationUiState(DatabaseReadiness.KeyCorrupted) else migrationState,
            onStartOrResume = databaseMigrationController::startOrResume,
            onSendDiagnostics = ::sendMigrationDiagnostics,
            readyContent = {
                val scoringZone by scoringZoneClock.scoringZone.collectAsStateWithLifecycle()
                CompositionLocalProvider(
                    LocalScoringZone provides scoringZone,
                    LocalClock provides scoringZoneClock,
                ) { ReadylyticsContent(splashScreen) }
            },
            keyRecoveryContent = {
                splashScreen.setKeepOnScreenCondition { false }
                DatabaseRecoveryScreen(
                    state = recoveryState,
                    onReset = recoveryViewModel::reset,
                    onRestartApp = ::restartProcess,
                )
            },
        )
    }

    /** A new process, not a new activity: singletons of this one still hold the old database state. */
    private fun restartProcess() {
        packageManager.getLaunchIntentForPackage(packageName)?.component?.let {
            startActivity(Intent.makeRestartActivityTask(it))
        }
        Runtime.getRuntime().exit(0)
    }

    @Composable
    private fun ReadylyticsContent(splashScreen: SplashScreen) {
        val viewModel: SyncViewModel = hiltViewModel()
        val prefs by viewModel.userPreferences.collectAsStateWithLifecycle(initialValue = null)

        // Keep splash screen on until preferences are loaded to prevent theme
        // flash, but bound the wait so a stalled/slow DataStore read can never
        // trap the app (or an instrumented test) on the splash indefinitely.
        // While the keep-condition returns true the first frame is withheld,
        // which keeps the main looper busy and blocks Espresso idle sync.
        val splashStartMillis = remember { android.os.SystemClock.elapsedRealtime() }
        splashScreen.setKeepOnScreenCondition {
            (!isKeyValidationComplete || prefs == null) &&
                android.os.SystemClock.elapsedRealtime() - splashStartMillis < SPLASH_MAX_WAIT_MS
        }

        val appTheme = prefs?.appTheme ?: AppTheme.SYSTEM

        FitDashboardTheme(
            appTheme = appTheme,
        ) {
            // Trigger permission check every time the activity comes to the foreground
            val lifecycleOwner = LocalLifecycleOwner.current
            DisposableEffect(lifecycleOwner) {
                val observer =
                    LifecycleEventObserver { _, event ->
                        if (event == Lifecycle.Event.ON_RESUME) {
                            viewModel.onAppForeground()
                        }
                    }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose {
                    lifecycleOwner.lifecycle.removeObserver(observer)
                }
            }

            AppNavHost(viewModel = viewModel)
            CrashReportPrompt()
        }
    }

    private fun sendMigrationDiagnostics() {
        lifecycleScope.launch {
            runCatching {
                val logText = withContext(ioDispatcher) { secureLogSink.readLogsDecrypted() }
                val file =
                    withContext(ioDispatcher) {
                        DiagnosticLogFileExport.write(cacheDir, logText)
                    }
                startActivity(buildLogFileShareIntent(this@MainActivity, file))
            }.onFailure { throwable ->
                if (throwable is CancellationException) throw throwable
                logE("DatabaseMigration", throwable) { "Failed to prepare diagnostic log" }
                Toast
                    .makeText(
                        this@MainActivity,
                        R.string.database_migration_diagnostics_error,
                        Toast.LENGTH_LONG,
                    ).show()
            }
        }
    }
}
