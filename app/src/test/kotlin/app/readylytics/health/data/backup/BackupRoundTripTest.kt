package app.readylytics.health.data.backup

import android.net.Uri
import androidx.room.Room
import app.readylytics.health.core.database.data.backup.BackupStreamWriter
import app.readylytics.health.core.database.data.backup.CoverageBackupWriter
import app.readylytics.health.core.database.data.backup.RoomMaintenanceMarkerStore
import app.readylytics.health.core.database.data.local.HealthDatabase
import app.readylytics.health.core.database.data.local.HealthMutationCoordinatorImpl
import app.readylytics.health.core.model.domain.backup.BackupInventoryPolicy
import app.readylytics.health.core.model.domain.backup.RestoreResult
import app.readylytics.health.core.model.domain.preferences.UserPreferences
import app.readylytics.health.core.model.domain.preferences.UserPreferencesReader
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** A backup must bring back every value it was given, for every table it claims to cover. */
class BackupRoundTripTest : LocalRestoreManagerTestBase() {
    @Test
    fun `every backed-up table comes back row by row`() {
        withSourceDatabase { source ->
            source.openHelper.writableDatabase.fillBackedUpTables(ROWS_PER_TABLE)
            val archive = File(context.cacheDir, "round_trip.zip")
            runBlocking { exporter(source).captureEncrypted(archive, PASSWORD.toCharArray()) }

            assertEquals(RestoreResult.SuccessRequiresRestart, restore(archive))

            BACKED_UP_TABLES.values.forEach { table ->
                val expected = source.openHelper.readableDatabase.dumpTable(table)
                val actual = db.openHelper.readableDatabase.dumpTable(table)
                assertEquals("$table row count", ROWS_PER_TABLE, actual.size)
                expected.zip(actual).forEach { (before, after) -> assertEquals(table, before, after) }
            }
        }
    }

    @Test
    fun `an archive written by schema version 23 still restores every value`() {
        val archive = File(context.cacheDir, "fixture.zip")
        archive.writeBytes(resource("backup/full_backup_v23.zip"))
        val expected = JSONObject(resource("backup/full_backup_v23_rows.json").decodeToString())

        assertEquals(RestoreResult.SuccessRequiresRestart, restore(archive))

        BACKED_UP_TABLES.values.forEach { table ->
            val rows = expected.getJSONArray(table)
            val actual = db.openHelper.readableDatabase.dumpTable(table)
            assertEquals("$table row count", rows.length(), actual.size)
            actual.forEachIndexed { index, row ->
                // Later schema versions may add columns, so only the archived ones are compared.
                val before = rows.getJSONObject(index)
                before.keys().forEach { column ->
                    assertEquals("$table.$column", before.getString(column), row[column])
                }
            }
        }
    }

    @Test
    fun `every table is either backed up or left out on purpose`() {
        assertEquals(BackupInventoryPolicy.requiredTables(HealthDatabase.DATABASE_VERSION), BACKED_UP_TABLES.keys)

        val undecided = db.openHelper.readableDatabase.tableNames() - BACKED_UP_TABLES.values.toSet() - NOT_BACKED_UP
        assertTrue("Back these tables up or list them as left out: $undecided", undecided.isEmpty())
    }

    private fun restore(archive: File): RestoreResult =
        runBlocking { manager.applyRestore(Uri.fromFile(archive), PASSWORD) }

    private fun withSourceDatabase(block: (HealthDatabase) -> Unit) {
        val source =
            Room
                .inMemoryDatabaseBuilder(context, HealthDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        try {
            block(source)
        } finally {
            source.close()
        }
    }

    private fun exporter(source: HealthDatabase): BackupSnapshotExporter {
        val preferences =
            mockk<UserPreferencesReader> { every { userPreferences } returns flowOf(UserPreferences()) }
        return BackupSnapshotExporter(
            BackupStreamWriter(source, CoverageBackupWriter(source)),
            HealthMutationCoordinatorImpl(source.healthMutationStateDao()),
            RoomMaintenanceMarkerStore(source.healthMutationStateDao()),
            preferences,
            emptyLayoutRepositories(),
            clock,
        )
    }

    private fun emptyLayoutRepositories(): RestoreLayoutRepositories =
        RestoreLayoutRepositories(
            mockk { every { dashboardCardConfigurations() } returns flowOf(emptyList()) },
            mockk {
                every { vitalsCardConfigurations() } returns flowOf(emptyList())
                every { vitalsChartConfigurations() } returns flowOf(emptyList())
            },
            mockk {
                every { sleepTopCardConfigurations() } returns flowOf(emptyList())
                every { sleepChartConfigurations() } returns flowOf(emptyList())
                every { sleepMetricCardConfigurations() } returns flowOf(emptyList())
            },
            mockk {
                every { workoutCardConfigurations() } returns flowOf(emptyList())
                every { workoutChartConfigurations() } returns flowOf(emptyList())
                every { workoutHistoryConfigurations() } returns flowOf(emptyList())
            },
            mockk { every { allLayouts() } returns flowOf(emptyMap()) },
        )

    private fun resource(name: String): ByteArray =
        checkNotNull(javaClass.classLoader?.getResourceAsStream(name)) { "Missing test resource $name" }
            .use { it.readBytes() }

    private companion object {
        /** One more than the largest page and batch size, so both boundaries are crossed. */
        const val ROWS_PER_TABLE = 501

        /** Protects made-up test data only. */
        const val PASSWORD = "synthetic-test-data"

        val NOT_BACKED_UP =
            setOf(
                // A resync reads these from Health Connect again.
                "sleep_stages",
                // Work in progress on this device, rebuilt after a restore.
                "dirty_ranges",
                "health_mutation_state",
                "scan_seen_ids",
                "scan_type_state",
                "staged_hr_samples",
                "staged_hr_sources",
                // Belongs to this device and is kept during a restore.
                "audit_events",
                "insight_dismissals",
            )
    }
}
