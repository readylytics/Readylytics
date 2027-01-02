package app.readylytics.health.core.databaseschema.data.local.dao

import androidx.room.Dao
import androidx.room.Query

/** Row counts and table-wide deletes of the WP-17 coverage tables, for measuring what they cost on disk. */
@Dao
interface MinuteCoverageMaintenanceDao {

    @Query("SELECT COUNT(*) FROM minute_coverage")
    suspend fun countCoverage(): Int

    @Query("SELECT COUNT(*) FROM hr_source_minute_contributions")
    suspend fun countContributions(): Int

    @Query("DELETE FROM minute_coverage")
    suspend fun deleteAllCoverage(): Int

    @Query("DELETE FROM hr_source_minute_contributions")
    suspend fun deleteAllContributions(): Int
}
