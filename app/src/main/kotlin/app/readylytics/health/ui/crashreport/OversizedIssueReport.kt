package app.readylytics.health.ui.crashreport

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import app.readylytics.health.core.model.domain.githubissue.IssueReportRequest
import app.readylytics.health.crashreport.CrashReportFileExport
import app.readylytics.health.crashreport.GithubIssueIntentResult
import app.readylytics.health.crashreport.buildIssueReportIntent
import app.readylytics.health.crashreport.buildOversizedFallbackIntent
import app.readylytics.health.ui.logcat.LogcatCaptureViewModel

/**
 * A report that does not fit into a GitHub link and waits to be saved as a file.
 * [includesCrashReport] tells whether the stored crash report is used up once the issue is opened.
 */
internal data class OversizedIssueReport(
    val content: GithubIssueIntentResult.Oversized,
    val includesCrashReport: Boolean,
)

/** Opens the requested report, or returns it when it has to be saved with [OversizedReportSaver] first. */
internal suspend fun submitIssueReport(
    context: Context,
    request: IssueReportRequest,
    crashReportViewModel: CrashReportViewModel,
    logcatCaptureViewModel: LogcatCaptureViewModel,
): OversizedIssueReport? {
    val crashText = if (request.hasCrashReport) crashReportViewModel.reportText() else null
    val crashFile = if (request.hasCrashReport) crashReportViewModel.reportFile() else null
    val logcatText =
        if (request.includeLogcat) logcatCaptureViewModel.capture(request.logcatDurationMinutes) else null
    val logcatFile = if (logcatText != null) logcatCaptureViewModel.captureFile() else null
    val result =
        buildIssueReportIntent(
            context,
            request,
            crashText,
            crashFile,
            logcatText,
            logcatFile,
            crashReportViewModel.clock,
        )
    return when (result) {
        is GithubIssueIntentResult.Ready -> {
            context.startActivity(result.intent)
            if (request.hasCrashReport) crashReportViewModel.consumeReport()
            null
        }
        is GithubIssueIntentResult.Oversized -> OversizedIssueReport(result, request.hasCrashReport)
    }
}

/**
 * Asks where to save [report], writes it there, and opens an issue that names the saved file.
 * Shows nothing while [report] is null.
 */
@Composable
internal fun OversizedReportSaver(
    report: OversizedIssueReport?,
    onFinished: () -> Unit,
    onConsumeCrashReport: () -> Unit,
) {
    val context = LocalContext.current
    var isChoosingFile by remember(report) { mutableStateOf(false) }
    val saveLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
            onFinished()
            if (uri == null || report == null) return@rememberLauncherForActivityResult
            val filename =
                CrashReportFileExport
                    .writeReport(context, uri, report.content.fullReport)
                    .getOrElse { report.content.suggestedFilename }
            context.startActivity(buildOversizedFallbackIntent(context, report.content, filename))
            if (report.includesCrashReport) onConsumeCrashReport()
        }

    OversizedReportDialog(
        isShown = report != null && !isChoosingFile,
        onDismiss = onFinished,
        onSaveFile = { filename ->
            isChoosingFile = true
            saveLauncher.launch(filename)
        },
        suggestedFilename = report?.content?.suggestedFilename.orEmpty(),
    )
}
