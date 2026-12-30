package app.readylytics.health.core.database.data.local.migration

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Splits "resting heart rate" into two stored measures on `daily_summaries`.
 *
 * Through v23, `restingHeartRate`/`rhr_bpm`/`rhr_sigma` held a low percentile of the HR during
 * sleep. From v24 they hold the wake-up resting HR, and the sleeping HR has its own columns. The
 * existing values are therefore copied into the new columns, where they are already correct.
 *
 * The old columns keep their sleeping-HR values until the scoring-version recompute overwrites
 * them from the retained heart-rate samples: this migration has no samples to derive a wake-up
 * value from, and clearing them here would blank the user's history if that recompute never ran.
 */
object Migration23To24 : Migration(23, 24) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `daily_summaries` ADD COLUMN `sleepingHeartRate` INTEGER")
        db.execSQL("ALTER TABLE `daily_summaries` ADD COLUMN `sleeping_hr_baseline_bpm` REAL")
        db.execSQL("ALTER TABLE `daily_summaries` ADD COLUMN `sleeping_hr_sigma` REAL")
        db.execSQL(
            "UPDATE `daily_summaries` SET " +
                "`sleepingHeartRate` = `restingHeartRate`, " +
                "`sleeping_hr_baseline_bpm` = `rhr_bpm`, " +
                "`sleeping_hr_sigma` = `rhr_sigma`",
        )
    }
}
