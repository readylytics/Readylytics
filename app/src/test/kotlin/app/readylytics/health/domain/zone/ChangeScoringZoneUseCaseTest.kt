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
    private var daysZone = BERLIN
    private val rekeyer =
        mockk<DayKeyRekeyer> {
            coEvery { rekey(any(), any()) } answers { daysZone = secondArg() }
        }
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
                // 20:00 UTC is already the next day in Tokyo.
                dirtyRanges.journalDirtyRange(any(), LocalDate.of(2026, 6, 2), any(), any())
                rekeyer.rekey(from = BERLIN, to = TOKYO)
                scheduler.scheduleResyncWorker(trigger = RecalcTrigger.SCORING_ZONE_CHANGE)
            }
        }

    @Test
    fun `a change that fails at any step leaves nothing behind that a later start would finish`() {
        val failures =
            listOf<() -> Unit>(
                { coEvery { dirtyRanges.journalDirtyRange(any(), any(), any(), any()) } throws IOException() },
                { coEvery { rekeyer.rekey(BERLIN, TOKYO) } throws IOException() },
                { store.failsToComplete = true },
            )
        failures.forEach { arrange ->
            arrange()
            runTest {
                assertTrue(runCatching { useCase().change(TOKYO) }.isFailure)
                useCase().finishInterruptedChange()
            }
            assertEquals(listOf(BERLIN, BERLIN, null), listOf(daysZone, store.saved, store.pending))
        }
        coVerify(exactly = 0) { scheduler.scheduleResyncWorker(any(), any(), any(), any()) }
    }

    @Test
    fun `a change that can neither finish nor be undone is finished at the next start`() =
        runTest {
            store.failsToComplete = true
            coEvery { rekeyer.rekey(TOKYO, BERLIN) } throws IOException()

            assertTrue(runCatching { useCase().change(TOKYO) }.isFailure)
            assertEquals(TOKYO, store.pending)

            store.failsToComplete = false
            useCase().finishInterruptedChange()
            assertEquals(listOf(TOKYO, TOKYO, null), listOf(daysZone, store.saved, store.pending))
        }

    @Test
    fun `an unfinished change is completed before the days move on to another zone`() =
        runTest {
            store.pending = TOKYO

            useCase().change(NEW_YORK)

            coVerifyOrder {
                rekeyer.rekey(from = BERLIN, to = TOKYO)
                rekeyer.rekey(from = TOKYO, to = NEW_YORK)
            }
            assertEquals(NEW_YORK, store.saved)
        }

    @Test
    fun `a resync that cannot be queued does not make a completed change look failed`() =
        runTest {
            coEvery { scheduler.scheduleResyncWorker(any(), any(), any(), any()) } throws IllegalStateException()

            useCase().change(TOKYO)

            assertEquals(TOKYO, store.saved)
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
        var failsToComplete = false

        override suspend fun pendingZone(): ZoneId? = pending

        override suspend fun beginChange(zone: ZoneId) {
            pending = zone
        }

        override suspend fun completeChange(zone: ZoneId) {
            if (failsToComplete) throw IOException("disk full")
            saved = zone
            pending = null
        }

        override suspend fun cancelChange() {
            pending = null
        }
    }

    private companion object {
        val BERLIN: ZoneId = ZoneId.of("Europe/Berlin")
        val NEW_YORK: ZoneId = ZoneId.of("America/New_York")
        val TOKYO: ZoneId = ZoneId.of("Asia/Tokyo")
    }
}
