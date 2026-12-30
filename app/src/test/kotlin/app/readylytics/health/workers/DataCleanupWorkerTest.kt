package app.readylytics.health.workers

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.WorkerParameters
import app.readylytics.health.core.model.domain.maintenance.RetentionCleaner
import app.readylytics.health.core.model.domain.migration.DatabaseReadiness
import app.readylytics.health.core.model.domain.migration.DatabaseReadinessInspector
import app.readylytics.health.core.model.domain.preferences.UserPreferences
import app.readylytics.health.core.model.domain.preferences.UserPreferencesReader
import app.readylytics.health.core.model.domain.sync.ScoreInvalidation
import app.readylytics.health.core.model.domain.sync.ScoringRunContext
import dagger.Lazy
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
class DataCleanupWorkerTest {
    private lateinit var context: Context
    private lateinit var workerParams: WorkerParameters
    private val retentionCleaner = mockk<RetentionCleaner>(relaxed = true)
    private val retentionCleanerLazy = mockk<Lazy<RetentionCleaner>>()
    private val databaseReadinessGate = mockk<DatabaseReadinessInspector>()
    private val userPreferencesReader = mockk<UserPreferencesReader>()
    private val fixedClock = Clock.fixed(Instant.parse("2026-08-31T12:00:00Z"), ZoneId.of("UTC"))

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        workerParams = mockk(relaxed = true)
        every { workerParams.taskExecutor } returns mockk(relaxed = true)
        every { retentionCleanerLazy.get() } returns retentionCleaner
        every { databaseReadinessGate.inspect() } returns DatabaseReadiness.Ready
    }

    @Test
    fun `doWork returns success and deletes before cutoff when retention is enabled`() =
        runBlocking {
            val prefs = UserPreferences(retentionDaysEnabled = true, retentionDays = 30)
            every { userPreferencesReader.userPreferences } returns flowOf(prefs)

            val worker = createWorker()
            val result = worker.doWork()

            assertEquals(ListenableWorker.Result.success(), result)
            coVerify(exactly = 1) { retentionCleaner.deleteBefore(any(), any()) }
        }

    @Test
    fun `doWork returns success and does not delete when retention is disabled`() =
        runBlocking {
            val prefs = UserPreferences(retentionDaysEnabled = false)
            every { userPreferencesReader.userPreferences } returns flowOf(prefs)

            val worker = createWorker()
            val result = worker.doWork()

            assertEquals(ListenableWorker.Result.success(), result)
            coVerify(exactly = 0) { retentionCleaner.deleteBefore(any(), any()) }
        }

    @Test
    fun `doWork returns failure when cleanup throws an exception`() =
        runBlocking {
            val prefs = UserPreferences(retentionDaysEnabled = true, retentionDays = 30)
            every { userPreferencesReader.userPreferences } returns flowOf(prefs)
            coEvery { retentionCleaner.deleteBefore(any(), any()) } throws RuntimeException("Database error")

            val worker = createWorker()
            val result = worker.doWork()

            assertEquals(ListenableWorker.Result.failure(), result)
        }

    @Test
    fun `doWork retries without resolving Room dependency when database is not ready`() =
        runBlocking {
            every { databaseReadinessGate.inspect() } returns DatabaseReadiness.Failed("locked")

            val result = createWorker().doWork()

            assertEquals(ListenableWorker.Result.retry(), result)
            verify(exactly = 0) { retentionCleanerLazy.get() }
        }

    @Test
    fun `a cleanup that touched data still succeeds without scheduling a recompute`() =
        runBlocking {
            val prefs = UserPreferences(retentionDaysEnabled = true, retentionDays = 30)
            every { userPreferencesReader.userPreferences } returns flowOf(prefs)
            coEvery { retentionCleaner.deleteBefore(any(), any()) } returns
                ScoreInvalidation.AffectedRange(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31))

            val result = createWorker().doWork()

            assertEquals(ListenableWorker.Result.success(), result)
            coVerify(exactly = 1) { retentionCleaner.deleteBefore(any(), any()) }
        }

    @Test
    fun `cleanup uses the stored scoring zone for its run context`() =
        runBlocking {
            val prefs =
                UserPreferences(
                    retentionDaysEnabled = true,
                    retentionDays = 30,
                    scoringZoneId = "Pacific/Kiritimati",
                )
            every { userPreferencesReader.userPreferences } returns flowOf(prefs)
            val contextSlot = slot<ScoringRunContext>()
            coEvery { retentionCleaner.deleteBefore(any(), capture(contextSlot)) } returns
                ScoreInvalidation.AffectedRange(LocalDate.of(2026, 8, 31), LocalDate.of(2026, 9, 1))

            createWorker().doWork()

            assertEquals(LocalDate.of(2026, 9, 1), contextSlot.captured.today)
            assertEquals(ZoneId.of("Pacific/Kiritimati"), contextSlot.captured.zoneId)
        }

    private fun createWorker() =
        DataCleanupWorker(
            context = context,
            params = workerParams,
            retentionCleaner = retentionCleanerLazy,
            userPreferencesReader = userPreferencesReader,
            databaseReadinessGate = databaseReadinessGate,
            clock = fixedClock,
        )
}
