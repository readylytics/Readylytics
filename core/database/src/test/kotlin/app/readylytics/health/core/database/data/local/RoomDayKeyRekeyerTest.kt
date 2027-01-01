package app.readylytics.health.core.database.data.local

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.readylytics.health.core.databaseschema.data.local.entity.DailySummaryEntity
import app.readylytics.health.core.databaseschema.data.local.entity.InsightDismissalEntity
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
class RoomDayKeyRekeyerTest {
    private val db =
        Room
            .inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), HealthDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    private val rekeyer =
        RoomDayKeyRekeyer(RoomTransactionRunner(db), db.dailySummaryDao(), db.insightDismissalDao())

    // Spans the start of daylight saving time in both Berlin and New York.
    private val days = (0L..40L).map { LocalDate.of(2026, 3, 1).plusDays(it) }

    @After
    fun tearDown() = db.close()

    @Test
    fun `every day keeps its date, its steps and its dismissals`() =
        runTest {
            store(BERLIN)

            rekeyer.rekey(from = BERLIN, to = NEW_YORK)

            assertStoredIn(NEW_YORK)
        }

    @Test
    fun `a day without a midnight is keyed by its first instant`() =
        runTest {
            // Beirut moves its clocks forward at midnight, so 29 March starts at 01:00.
            store(BERLIN)

            rekeyer.rekey(from = BERLIN, to = BEIRUT)

            assertStoredIn(BEIRUT)
        }

    @Test
    fun `running it again after an interruption does not shift days`() =
        runTest {
            store(AUCKLAND)

            repeat(2) { rekeyer.rekey(from = AUCKLAND, to = HONOLULU) }

            assertStoredIn(HONOLULU)
        }

    private suspend fun store(zone: ZoneId) {
        db.dailySummaryDao().upsertAll(
            days.mapIndexed { index, day -> DailySummaryEntity(dateMidnightMs = day.key(zone), stepCount = index) },
        )
        db.insightDismissalDao().dismiss(InsightDismissalEntity(days.first().key(zone), "ANY"))
    }

    private suspend fun assertStoredIn(zone: ZoneId) {
        val stored = db.dailySummaryDao().getAllSummaries()
        assertEquals(days.map { it.key(zone) }, stored.map { it.dateMidnightMs })
        assertEquals(days.indices.toList(), stored.map { it.stepCount })
        assertEquals(listOf(days.first().key(zone)), db.insightDismissalDao().getAll().map { it.dateMidnightMs })
    }

    private fun LocalDate.key(zone: ZoneId): Long = atStartOfDay(zone).toInstant().toEpochMilli()

    private companion object {
        val BERLIN: ZoneId = ZoneId.of("Europe/Berlin")
        val NEW_YORK: ZoneId = ZoneId.of("America/New_York")
        val BEIRUT: ZoneId = ZoneId.of("Asia/Beirut")
        val AUCKLAND: ZoneId = ZoneId.of("Pacific/Auckland")
        val HONOLULU: ZoneId = ZoneId.of("Pacific/Honolulu")
    }
}
