package app.readylytics.health.core.database.data.local

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.platform.app.InstrumentationRegistry
import app.readylytics.health.core.database.data.local.migration.Migration23To24
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Before v24 the resting-HR columns held the sleeping percentile, so that is where it moves. */
@RunWith(RobolectricTestRunner::class)
class Migration23To24Test {
    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), HealthDatabase::class.java)

    @Test
    fun copiesTheOldValuesIntoTheSleepingColumnsAndLeavesEveryOtherColumnAlone() {
        val before =
            helper.createDatabase(TEST_DATABASE, 23).use { db ->
                db.insertSummary(DAY_WITH_VALUES) {
                    put("restingHeartRate", 51)
                    put("rhr_bpm", 52.25)
                    put("rhr_sigma", 1.75)
                    put("sleepScore", 81.5)
                }
                db.readSummary(DAY_WITH_VALUES)
            }

        val after =
            helper.runMigrationsAndValidate(TEST_DATABASE, 24, true, Migration23To24).use { db ->
                db.readSummary(DAY_WITH_VALUES)
            }

        assertEquals("51", after["sleepingHeartRate"])
        assertEquals("52.25", after["sleeping_hr_baseline_bpm"])
        assertEquals("1.75", after["sleeping_hr_sigma"])
        assertEquals(before, after - NEW_COLUMNS)
    }

    @Test
    fun keepsDaysWithoutARestingHeartRateEmpty() {
        helper.createDatabase(TEST_DATABASE, 23).use { db -> db.insertSummary(DAY_WITHOUT_VALUES) {} }

        val after =
            helper.runMigrationsAndValidate(TEST_DATABASE, 24, true, Migration23To24).use { db ->
                db.readSummary(DAY_WITHOUT_VALUES)
            }

        assertEquals(NEW_COLUMNS.associateWith { null }, after.filterKeys { it in NEW_COLUMNS })
    }

    /** Fills every mandatory column the test does not care about with 0. */
    private fun SupportSQLiteDatabase.insertSummary(
        day: Long,
        values: ContentValues.() -> Unit,
    ) {
        val row = ContentValues()
        query("PRAGMA table_info('daily_summaries')").use { cursor ->
            while (cursor.moveToNext()) {
                val required = cursor.getInt(cursor.getColumnIndexOrThrow("notnull")) == 1
                if (required) row.put(cursor.getString(cursor.getColumnIndexOrThrow("name")), 0)
            }
        }
        row.put("dateMidnightMs", day)
        row.values()
        insert("daily_summaries", SQLiteDatabase.CONFLICT_ABORT, row)
    }

    private fun SupportSQLiteDatabase.readSummary(day: Long): Map<String, String?> =
        query("SELECT * FROM daily_summaries WHERE dateMidnightMs = $day").use { cursor ->
            assertTrue(cursor.moveToFirst())
            cursor.columnNames.associateWith { cursor.getString(cursor.getColumnIndexOrThrow(it)) }
        }

    private companion object {
        const val TEST_DATABASE = "migration-23-24-test.db"
        const val DAY_WITH_VALUES = 1_780_000_000_000L
        const val DAY_WITHOUT_VALUES = 1_780_086_400_000L
        val NEW_COLUMNS = setOf("sleepingHeartRate", "sleeping_hr_baseline_bpm", "sleeping_hr_sigma")
    }
}
