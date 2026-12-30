package app.readylytics.health.core.database.data.local.dao

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.readylytics.health.core.database.data.local.HealthDatabase
import app.readylytics.health.core.databaseschema.data.local.entity.DailySummaryBaselines
import app.readylytics.health.core.databaseschema.data.local.entity.DailySummaryEntity
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
class DailySummaryBaselinesUpdateTest {
    private lateinit var database: HealthDatabase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, HealthDatabase::class.java).allowMainThreadQueries().build()
    }

    @After
    fun tearDown() = database.close()

    private val baselines =
        DailySummaryBaselines(
            dateMidnightMs = 1_000L,
            hrvMuMssd = 4.1f,
            hrvSigmaMssd = 0.2f,
            rhrBpm = 58f,
            rhrSigma = 2f,
            sleepingHrBaselineBpm = 50f,
            sleepingHrSigma = 1.5f,
            baselineCalculatedAtDate = LocalDate.of(2026, 6, 2),
            hrMax = 190f,
            snapshotProfile = "ACTIVE",
            hrvSigmaPrior = 0.15f,
            rasScalingFactor = 0.3f,
            baselineObservationCount = 12,
        )

    @Test
    fun `only the frozen baseline columns of the addressed row change`() =
        runTest {
            val dao = database.dailySummaryDao()
            val row =
                DailySummaryEntity(
                    dateMidnightMs = 1_000L,
                    sleepScore = 81f,
                    restingHeartRate = 57,
                    sleepingHeartRate = 49,
                    rhrBpm = 99f,
                    snapshotCalibrationPhase = "OPERATIONAL",
                )
            val otherRow = row.copy(dateMidnightMs = 2_000L)
            dao.upsert(row)
            dao.upsert(otherRow)

            dao.updateBaselines(baselines)

            assertEquals(
                row.copy(
                    hrvMuMssd = 4.1f,
                    hrvSigmaMssd = 0.2f,
                    rhrBpm = 58f,
                    rhrSigma = 2f,
                    sleepingHrBaselineBpm = 50f,
                    sleepingHrSigma = 1.5f,
                    baselineCalculatedAtDate = LocalDate.of(2026, 6, 2),
                    hrMax = 190f,
                    snapshotProfile = "ACTIVE",
                    hrvSigmaPrior = 0.15f,
                    rasScalingFactor = 0.3f,
                    baselineObservationCount = 12,
                ),
                dao.getByDates(listOf(1_000L)).single(),
            )
            assertEquals(otherRow, dao.getByDates(listOf(2_000L)).single())
        }

    @Test
    fun `a missing row is not created`() =
        runTest {
            val dao = database.dailySummaryDao()

            dao.updateBaselines(baselines)

            assertEquals(0, dao.count())
        }
}
