package app.readylytics.health.domain.zone

import app.readylytics.health.core.model.data.preferences.UserPreferences
import app.readylytics.health.core.model.domain.preferences.UserPreferencesReader
import app.readylytics.health.core.model.domain.sync.DayKeyRekeyer
import app.readylytics.health.core.model.domain.sync.DirtyRangeStore
import app.readylytics.health.core.model.domain.sync.HealthMutationCoordinator
import app.readylytics.health.core.model.domain.sync.RecalcTrigger
import app.readylytics.health.core.model.domain.sync.ScoringZoneStore
import app.readylytics.health.core.model.workers.WorkerScheduler
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

class ChangeScoringZoneUseCaseTest {
    private val rekeyer = mockk<DayKeyRekeyer>(relaxed = true)
    private val dirtyRanges = mockk<DirtyRangeStore>(relaxed = true)
    private val scheduler = mockk<WorkerScheduler>(relaxed = true)
    private val store = FakeZoneStore()
    private val coordinator =
        object : HealthMutationCoordinator {
            override suspend fun <T> withMutation(block: suspend () -> T): T = block()
        }

    @Test
    fun `a change moves the days, saves the zone and then resyncs`() =
        runTest {
            useCase().change(TOKYO)

            assertEquals(TOKYO, store.saved)
            assertEquals(null, store.pending)
            coVerifyOrder {
                rekeyer.rekey(from = BERLIN, to = TOKYO)
                // 20:00 UTC is already the next day in Tokyo.
                dirtyRanges.journalDirtyRange(any(), LocalDate.of(2026, 6, 2), any(), any())
                scheduler.scheduleResyncWorker(trigger = RecalcTrigger.SCORING_ZONE_CHANGE)
            }
        }

    @Test
    fun `a failed change keeps the old zone and is finished later`() =
        runTest {
            coEvery { rekeyer.rekey(any(), any()) } throws IOException("disk full") andThen Unit

            assertTrue(runCatching { useCase().change(TOKYO) }.isFailure)
            assertEquals(BERLIN, store.saved)
            coVerify(exactly = 0) { scheduler.scheduleResyncWorker(any(), any(), any(), any()) }

            useCase().finishInterruptedChange()
            assertEquals(TOKYO, store.saved)
            coVerify(exactly = 1) { scheduler.scheduleResyncWorker(trigger = RecalcTrigger.SCORING_ZONE_CHANGE) }
        }

    @Test
    fun `nothing happens at startup without an interrupted change`() =
        runTest {
            useCase().finishInterruptedChange()

            coVerify(exactly = 0) { rekeyer.rekey(any(), any()) }
            coVerify(exactly = 0) { scheduler.scheduleResyncWorker(any(), any(), any(), any()) }
        }

    // A supervisor-like scope: the app scope survives a failed change.
    private fun TestScope.useCase() =
        ChangeScoringZoneUseCase(
            preferences =
                mockk<UserPreferencesReader> {
                    every { userPreferences } answers { flowOf(UserPreferences(scoringZoneId = store.saved.id)) }
                },
            zoneStore = store,
            mutationCoordinator = coordinator,
            dayKeyRekeyer = rekeyer,
            dirtyRangeStore = dirtyRanges,
            workerScheduler = scheduler,
            clock = Clock.fixed(Instant.parse("2026-06-01T20:00:00Z"), ZoneOffset.UTC),
            appScope =
                kotlinx.coroutines.CoroutineScope(
                    coroutineContext.minusKey(kotlinx.coroutines.Job) + kotlinx.coroutines.SupervisorJob(),
                ),
        )

    private class FakeZoneStore : ScoringZoneStore {
        var saved: ZoneId = BERLIN
        var pending: ZoneId? = null

        override suspend fun pendingZone(): ZoneId? = pending

        override suspend fun beginChange(zone: ZoneId) {
            pending = zone
        }

        override suspend fun completeChange(zone: ZoneId) {
            saved = zone
            pending = null
        }
    }

    private companion object {
        val BERLIN: ZoneId = ZoneId.of("Europe/Berlin")
        val TOKYO: ZoneId = ZoneId.of("Asia/Tokyo")
    }
}
