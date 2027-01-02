package app.readylytics.health.core.scoring.domain.recompute

import app.readylytics.health.core.model.domain.sync.DirtyRangeStore
import app.readylytics.health.core.model.domain.sync.DirtyTicket
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

class FailedDayJournalTest {
    private val day = LocalDate.of(2026, 3, 10)
    private val tickets = mutableListOf<DirtyTicket>()
    private val store =
        object : DirtyRangeStore {
            override suspend fun pending(limit: Int) = tickets.take(limit)

            override suspend fun journalDirtyRange(
                start: LocalDate,
                endInclusive: LocalDate,
                reason: String,
                snapshotId: String,
            ): Long {
                tickets += ticket(start, endInclusive, reason)
                return tickets.size.toLong()
            }

            override suspend fun extendTickets(
                reason: String,
                endInclusive: LocalDate,
            ) = tickets.replaceAll {
                if (it.reason == reason && it.endInclusive < endInclusive) it.copy(endInclusive = endInclusive) else it
            }
        }
    private val support =
        DailyRecomputeSupport(
            scoringRepository = mockk(),
            settingsRepo = mockk(),
            transactionRunner = mockk(),
            clock = Clock.fixed(Instant.parse("2026-03-20T12:00:00Z"), ZoneOffset.UTC),
            dirtyRangeStore = store,
        )

    @Test
    fun `a failed day and the days scored without it stay pending`() =
        runTest {
            support.journalFailedDay(day, day.plusDays(5))

            assertEquals(listOf(day to day.plusDays(5)), tickets.map { it.nextDay to it.endInclusive })
        }

    @Test
    fun `a day that keeps failing keeps its one ticket, which covers every day scored since`() =
        runTest {
            repeat(3) { run -> support.journalFailedDay(day, day.plusDays(run.toLong())) }

            assertEquals(listOf(day to day.plusDays(2)), tickets.map { it.nextDay to it.endInclusive })
        }

    @Test
    fun `a ticket for other work that ends earlier does not stand in for the failed day`() =
        runTest {
            tickets += ticket(day, day.plusDays(1), "WORKOUT")

            support.journalFailedDay(day, day.plusDays(5))

            assertEquals(2, tickets.size)
        }

    private fun ticket(
        start: LocalDate,
        end: LocalDate,
        reason: String,
    ) = DirtyTicket(
        id = tickets.size + 1L,
        sourceGeneration = 1,
        nextDay = start,
        endInclusive = end,
        scoringSnapshotId = "ACTIVE",
        reason = reason,
    )
}
