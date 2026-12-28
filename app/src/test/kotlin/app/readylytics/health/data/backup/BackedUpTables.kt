package app.readylytics.health.data.backup

import android.database.Cursor
import androidx.sqlite.db.SupportSQLiteDatabase

/** Archive section name to the table it holds. */
internal val BACKED_UP_TABLES =
    linkedMapOf(
        // Parents first, so rows can be inserted in this order.
        "healthSourceRecords" to "health_source_records",
        "workouts" to "workout_records",
        "sleepSessions" to "sleep_sessions",
        "workoutRoutePoints" to "workout_route_points",
        "heartRateRecords" to "heart_rate_records",
        "hrvRecords" to "hrv_records",
        "hrMinuteBuckets" to "hr_minute_buckets",
        "minuteCoverage" to "minute_coverage",
        "hrSourceMinuteContributions" to "hr_source_minute_contributions",
        "dailySummaries" to "daily_summaries",
        "weightRecords" to "weight_records",
        "bodyFatRecords" to "body_fat_records",
        "bloodPressureRecords" to "blood_pressure_records",
        "oxygenSaturationRecords" to "oxygen_saturation_records",
        "bodyTemperatureRecords" to "body_temperature_records",
        "stepRecords" to "step_records",
        "vo2MaxRecords" to "vo2_max_records",
    )

/**
 * Fills every column of every backed-up table with a distinct value. Columns are read from the
 * database itself, so a new column is covered without touching this file.
 */
internal fun SupportSQLiteDatabase.fillBackedUpTables(rowsPerTable: Int) {
    BACKED_UP_TABLES.values.forEach { table ->
        val columns = columnsOf(table)
        val names = columns.joinToString { "`${it.name}`" }
        val placeholders = columns.joinToString { "?" }
        for (row in 1..rowsPerTable) {
            val values = columns.mapIndexed { index, column -> valueFor(table, column, index, row, columns) }
            execSQL("INSERT INTO $table ($names) VALUES ($placeholders)", values.toTypedArray())
        }
    }
}

/** Every row of [table] as `column=value` pairs, in primary-key order. */
internal fun SupportSQLiteDatabase.dumpTable(table: String): List<Map<String, String?>> {
    val order = columnsOf(table).filter { it.isKey }.joinToString { "`${it.name}`" }
    return query("SELECT * FROM $table ORDER BY $order").use { cursor ->
        buildList {
            while (cursor.moveToNext()) {
                add(cursor.columnNames.indices.associate { cursor.getColumnName(it) to cursor.textAt(it) })
            }
        }
    }
}

internal fun SupportSQLiteDatabase.tableNames(): Set<String> =
    query("SELECT name FROM sqlite_master WHERE type = 'table'").use { cursor ->
        buildSet {
            while (cursor.moveToNext()) {
                val name = cursor.getString(0)
                if (!name.startsWith("sqlite_") && name !in setOf("android_metadata", "room_master_table")) add(name)
            }
        }
    }

private data class Column(
    val name: String,
    val type: String,
    val isKey: Boolean,
)

private fun SupportSQLiteDatabase.columnsOf(table: String): List<Column> =
    query("PRAGMA table_info(`$table`)").use { cursor ->
        buildList {
            while (cursor.moveToNext()) {
                add(Column(cursor.getString(1), cursor.getString(2), isKey = cursor.getInt(5) > 0))
            }
        }
    }

private fun Cursor.textAt(index: Int): String? =
    when (getType(index)) {
        Cursor.FIELD_TYPE_NULL -> null
        Cursor.FIELD_TYPE_FLOAT -> getDouble(index).toString()
        else -> getString(index)
    }

/** SQLite stores booleans as integers, and only 0 and 1 survive a round trip. List new ones here. */
private val BOOLEAN_COLUMNS = Regex("(diag_)?(lateNadir|stagesSuspicious|isCalibrating|hrvMissing|timezoneJump)")

private fun valueFor(
    table: String,
    column: Column,
    index: Int,
    row: Int,
    columns: List<Column>,
): Any =
    when {
        column.name == "sourceRecordRef" -> row
        column.name == "workoutId" -> "workout_records_id_$row"
        BOOLEAN_COLUMNS.matches(column.name) -> 1
        column.name == "baseline_calculated_at_date" -> "2026-01-0${1 + row % 9}"
        column.type == "TEXT" -> "${table}_${column.name}_$row"
        column.type == "REAL" -> row + index + 0.5
        // Rows share a timestamp in pairs, so paging has to break ties; a lone key stays unique.
        column.name.endsWith("Ms") || column.name.endsWith("Time") ->
            BASE_TIME_MS + MINUTE_MS * if (column.isKey && columns.count { it.isKey } == 1) row else row / 2
        else -> row + if (column.isKey) 0 else index
    }

private const val BASE_TIME_MS = 1_767_225_600_000L
private const val MINUTE_MS = 60_000L
