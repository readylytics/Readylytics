package app.readylytics.health.core.healthconnect.domain.sync

import app.readylytics.health.core.model.domain.util.DiagnosticFields
import app.readylytics.health.core.model.domain.util.DomainLogSink
import app.readylytics.health.core.model.domain.util.DomainLogger
import app.readylytics.health.core.model.domain.util.LogContext
import app.readylytics.health.core.model.domain.util.LogLevel
import app.readylytics.health.core.model.domain.util.SyncStatus
import app.readylytics.health.core.model.domain.util.SyncStep
import io.mockk.coEvery
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Pins what a release log shows about a daily sync: DEBUG lines never reach it. */
class DailySyncDiagnosticsTest : DailySyncUseCaseTestFixture() {
    private val fields = mutableListOf<DiagnosticFields>()

    @Before
    fun installSink() {
        DomainLogger.installSink(sink { fields.add(it) })
    }

    @After
    fun removeSink() {
        DomainLogger.installSink(sink { })
    }

    private fun sink(record: (DiagnosticFields) -> Unit) =
        object : DomainLogSink {
            override fun isLoggable(
                level: LogLevel,
                tag: String,
            ): Boolean = level != LogLevel.DEBUG

            override fun log(
                level: LogLevel,
                tag: String,
                message: String,
                throwable: Throwable?,
                context: LogContext,
            ) {
                if (tag == "DailySyncUseCase") context.fields?.let(record)
            }
        }

    @Test
    fun successfulSyncLogsEveryStepInOrderAndItsOutcome() =
        runTest {
            useCase.run(windowDays = 1, onProgress = null)

            assertEquals(
                listOf(
                    SyncStep.CHANGES,
                    SyncStep.INGEST_TODAY,
                    SyncStep.INGEST_BACK_DAY,
                    SyncStep.RECONCILE,
                    SyncStep.STEP_COUNTS,
                    SyncStep.SCORING_CONTEXT,
                    SyncStep.RECOMPUTE_DAY,
                    SyncStep.RECOMPUTE_DAY,
                    SyncStep.RECOMPUTE,
                ),
                fields.mapNotNull { it.step },
            )
            assertEquals(SyncStatus.STARTED, fields.first().status)
            assertEquals(SyncStatus.COMPLETED, fields.last().status)
            // Started and finished, so a log exported mid-day shows which day was in progress.
            assertEquals(
                listOf(0 to SyncStatus.STARTED, 0 to SyncStatus.COMPLETED),
                fields.filter { it.step == SyncStep.RECOMPUTE_DAY }.map { it.dayOffsetFromToday to it.status },
            )
        }

    @Test
    fun historicalResyncEscalationIsDistinguishableFromSuccess() =
        runTest {
            coEvery { changeSynchronizer.applyPendingChanges() } returns
                HealthChangeSyncOutcome.fullResync("Change token expired")

            useCase.run(windowDays = 1, onProgress = null)

            assertEquals(SyncStatus.HISTORICAL_RESYNC_REQUIRED, fields.last().status)
        }

    @Test
    fun cancelledSyncIsLoggedAndRethrown() =
        runTest {
            coEvery { changeSynchronizer.applyPendingChanges() } throws CancellationException("left the app")

            assertFailsWith<CancellationException> { useCase.run(windowDays = 1, onProgress = null) }

            assertEquals(SyncStatus.CANCELLED, fields.last().status)
        }
}
