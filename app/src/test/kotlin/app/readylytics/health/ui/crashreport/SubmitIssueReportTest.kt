package app.readylytics.health.ui.crashreport

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.readylytics.health.core.model.domain.githubissue.GitHubIssueType
import app.readylytics.health.core.model.domain.githubissue.IssueReportRequest
import app.readylytics.health.core.model.domain.githubissue.ReportChannel
import app.readylytics.health.crashreport.GITHUB_ISSUE_URL_MAX_LENGTH
import app.readylytics.health.testutil.FIXED_TEST_CLOCK
import app.readylytics.health.ui.logcat.LogcatCaptureViewModel
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class SubmitIssueReportTest {
    private val startedIntents = mutableListOf<Intent>()
    private val context =
        object : ContextWrapper(ApplicationProvider.getApplicationContext<Context>()) {
            override fun startActivity(intent: Intent) {
                startedIntents += intent
            }
        }
    private val crashReports =
        mockk<CrashReportViewModel>(relaxed = true) {
            every { clock } returns FIXED_TEST_CLOCK
            every { reportFile() } returns File("crash.txt")
        }
    private val logcat = mockk<LogcatCaptureViewModel>(relaxed = true)

    @Test
    fun `a report that fits is opened and uses up the crash report`() =
        runTest {
            every { crashReports.reportText() } returns "short crash"

            val oversized = submitIssueReport(context, request(hasCrashReport = true), crashReports, logcat)

            assertNull(oversized)
            assertEquals(1, startedIntents.size)
            verify(exactly = 1) { crashReports.consumeReport() }
        }

    @Test
    fun `an oversized report is returned and keeps the crash report until it is saved`() =
        runTest {
            every { crashReports.reportText() } returns "a".repeat(GITHUB_ISSUE_URL_MAX_LENGTH)

            val oversized = submitIssueReport(context, request(hasCrashReport = true), crashReports, logcat)

            assertTrue(checkNotNull(oversized).includesCrashReport)
            assertTrue(startedIntents.isEmpty())
            verify(exactly = 0) { crashReports.consumeReport() }
        }

    @Test
    fun `logs are captured only when requested`() =
        runTest {
            coEvery { logcat.capture(any()) } returns "log line"

            submitIssueReport(context, request(includeLogcat = false), crashReports, logcat)
            coVerify(exactly = 0) { logcat.capture(any()) }

            submitIssueReport(context, request(includeLogcat = true), crashReports, logcat)
            coVerify(exactly = 1) { logcat.capture(LOG_MINUTES) }
            verify(exactly = 0) { crashReports.consumeReport() }
        }

    private fun request(
        hasCrashReport: Boolean = false,
        includeLogcat: Boolean = false,
    ) = IssueReportRequest(
        issueType = GitHubIssueType.BUG_REPORT,
        channel = ReportChannel.GITHUB,
        hasCrashReport = hasCrashReport,
        includeLogcat = includeLogcat,
        logcatDurationMinutes = LOG_MINUTES,
    )

    private companion object {
        const val LOG_MINUTES = 5
    }
}
