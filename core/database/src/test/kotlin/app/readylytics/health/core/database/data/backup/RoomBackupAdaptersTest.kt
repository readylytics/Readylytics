package app.readylytics.health.core.database.data.backup

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.readylytics.health.core.database.data.local.HealthDatabase
import app.readylytics.health.core.database.data.mapper.WorkoutRecommendationCodec
import app.readylytics.health.core.databaseschema.data.local.entity.DailySummaryEntity
import app.readylytics.health.core.model.domain.sync.MaintenanceMarker
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RoomBackupAdaptersTest {
    private lateinit var db: HealthDatabase

    @Before
    fun setUp() {
        db =
            Room
                .inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), HealthDatabase::class.java)
                .allowMainThreadQueries()
                .build()
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun `asking whether maintenance is pending creates no state`() =
        runBlocking {
            assertFalse(markers().isPending())
            assertNull(db.healthMutationStateDao().get())
        }

    @Test
    fun `the marker tells a committed restore from one still loading`() =
        runBlocking {
            val markers = markers()
            assertEquals(MaintenanceMarker(operationId = null, databaseCommitted = false), markers.load())

            db.healthMutationStateDao().setMaintenance("restore_1", "ACTIVE")
            assertEquals(MaintenanceMarker("restore_1", databaseCommitted = false), markers.load())
            assertTrue(markers.isPending())

            db.healthMutationStateDao().setMaintenance("restore_1", DATABASE_COMMITTED_PHASE)
            assertEquals(MaintenanceMarker("restore_1", databaseCommitted = true), markers.load())

            markers.clear()
            assertFalse(markers.isPending())
        }

    @Test
    fun `an empty database lacks nothing`() =
        runBlocking {
            assertFalse(coverage().lacksWorkoutRecommendations(sinceMs = null))
        }

    @Test
    fun `an unreadable payload counts as missing`() =
        runBlocking {
            db.dailySummaryDao().upsert(summary(day = 1, payload = null))
            db.dailySummaryDao().upsert(summary(day = 2, payload = "not json"))

            assertTrue(coverage().lacksWorkoutRecommendations(sinceMs = null))
        }

    @Test
    fun `one covered day is enough, but only inside the requested range`() =
        runBlocking {
            mockkObject(WorkoutRecommendationCodec)
            try {
                every { WorkoutRecommendationCodec.decode(null) } returns null
                every { WorkoutRecommendationCodec.decode("stored") } returns mockk()
                db.dailySummaryDao().upsert(summary(day = 1, payload = "stored"))
                db.dailySummaryDao().upsert(summary(day = 2, payload = null))

                assertFalse(coverage().lacksWorkoutRecommendations(sinceMs = null))
                assertFalse(coverage().lacksWorkoutRecommendations(sinceMs = DAY_MS))
                assertTrue(coverage().lacksWorkoutRecommendations(sinceMs = 2 * DAY_MS))
            } finally {
                unmockkObject(WorkoutRecommendationCodec)
            }
        }

    private fun markers() = RoomMaintenanceMarkerStore(db.healthMutationStateDao())

    private fun coverage() = RoomBackupCoverageInspector(db.dailySummaryDao())

    private fun summary(
        day: Int,
        payload: String?,
    ) = DailySummaryEntity(dateMidnightMs = day * DAY_MS, workoutRecommendationJson = payload)

    private companion object {
        const val DAY_MS = 86_400_000L
    }
}
