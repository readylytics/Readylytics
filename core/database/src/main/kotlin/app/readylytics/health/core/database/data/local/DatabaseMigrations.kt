package app.readylytics.health.core.database.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import app.readylytics.health.core.database.data.local.migration.MIGRATION_10_11
import app.readylytics.health.core.database.data.local.migration.MIGRATION_11_12
import app.readylytics.health.core.database.data.local.migration.MIGRATION_12_13
import app.readylytics.health.core.database.data.local.migration.MIGRATION_13_14
import app.readylytics.health.core.database.data.local.migration.MIGRATION_14_15
import app.readylytics.health.core.database.data.local.migration.MIGRATION_15_16
import app.readylytics.health.core.database.data.local.migration.MIGRATION_16_17
import app.readylytics.health.core.database.data.local.migration.MIGRATION_17_18
import app.readylytics.health.core.database.data.local.migration.MIGRATION_18_19
import app.readylytics.health.core.database.data.local.migration.MIGRATION_19_20
import app.readylytics.health.core.database.data.local.migration.Migration20To21
import app.readylytics.health.core.database.data.local.migration.Migration21To22
import app.readylytics.health.core.database.data.local.migration.Migration22To23
import app.readylytics.health.core.database.data.local.migration.Migration23To24
import app.readylytics.health.core.database.data.local.migration.MIGRATION_9_10

private val CREATE_DAILY_SUMMARIES_V2_TABLE_SQL =
    """
    CREATE TABLE IF NOT EXISTS `daily_summaries` (
        `dateMidnightMs` INTEGER NOT NULL,
        `sleepScore` REAL,
        `nocturnalHrv` INTEGER,
        `sleepDurationMinutes` INTEGER,
        `deepSleepPercent` REAL,
        `remSleepPercent` REAL,
        `hrvBaseline` INTEGER,
        `restingHeartRate` INTEGER,
        `restingHrRatio` REAL,
        `stepCount` INTEGER,
        `zLnHrv` REAL,
        `zRhr` REAL,
        `recoveryFlags` TEXT,
        `hrvSigma` REAL,
        `rollingMu` REAL,
        `rhrDeltaBpm` REAL,
        `lateNadir` INTEGER,
        `stagesSuspicious` INTEGER,
        `isCalibrating` INTEGER,
        `hrvScoreContribution` REAL,
        `rhrScoreContribution` REAL,
        `durationScoreContribution` REAL,
        `architectureScoreContribution` REAL,
        `loadContribution` REAL,
        `sRest` REAL,
        `weightKg` REAL,
        `bodyFatPercent` REAL,
        `bloodPressureSystolic` INTEGER,
        `bloodPressureDiastolic` INTEGER,
        `avgSleepingSpo2` REAL,
        `hrv_mu_mssd` REAL,
        `hrv_sigma_mssd` REAL,
        `rhr_bpm` REAL,
        `rhr_sigma` REAL DEFAULT NULL,
        `baseline_calculated_at_date` TEXT,
        `hr_max` REAL,
        `snapshot_profile` TEXT,
        `snapshot_calibration_phase` TEXT,
        `hrv_sigma_prior` REAL,
        `ras_scaling_factor` REAL,
        `baseline_observation_count` INTEGER,
        `trimpWorkoutOnly` REAL,
        `trimpEverydayHr` REAL,
        `rasWorkoutOnly` REAL,
        `rasEverydayHr` REAL,
        `totalRasWorkoutOnly` REAL,
        `totalRasEverydayHr` REAL,
        `atlWorkoutOnly` REAL,
        `atlEverydayHr` REAL,
        `ctlWorkoutOnly` REAL,
        `ctlEverydayHr` REAL,
        `strainRatioWorkoutOnly` REAL,
        `strainRatioEverydayHr` REAL,
        `loadScoreWorkoutOnly` REAL,
        `loadScoreEverydayHr` REAL,
        `readinessWorkoutOnly` REAL,
        `readinessEverydayHr` REAL,
        `everydayCoverageMinutes` INTEGER,
        `everydayLoadConfidence` TEXT,
        `diag_zLnHrv` REAL,
        `diag_zRhr` REAL,
        `diag_lnSigma` REAL,
        `diag_rollingMu` REAL,
        `diag_rhrDeltaBpm` REAL,
        `diag_isCalibrating` INTEGER NOT NULL,
        `diag_stagesSuspicious` INTEGER NOT NULL,
        `diag_lateNadir` INTEGER NOT NULL,
        `diag_hrvMissing` INTEGER NOT NULL,
        `diag_timezoneJump` INTEGER NOT NULL,
        `diag_configHashCode` INTEGER,
        `diag_phaseName` TEXT,
        `contrib_hrvScore` REAL,
        `contrib_rhrScore` REAL,
        `contrib_durationScore` REAL,
        `contrib_architectureScore` REAL,
        `contrib_loadContribution` REAL,
        PRIMARY KEY(`dateMidnightMs`)
    )
    """.trimIndent()

object DatabaseMigrations {
    private val MIGRATION_1_2 =
        object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Drop and recreate the daily_summaries table to ensure it matches the full 76-column schema.
                // This is safe because it only acts as a computed cache; all scores are recalculated.
                db.execSQL("DROP TABLE IF EXISTS `daily_summaries`")
                db.execSQL(CREATE_DAILY_SUMMARIES_V2_TABLE_SQL)
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_daily_summaries_dateMidnightMs` " +
                        "ON `daily_summaries` (`dateMidnightMs`)",
                )
            }
        }

    private val MIGRATION_2_3 =
        object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `insight_dismissals` (
                        `dateMidnightMs` INTEGER NOT NULL,
                        `type` TEXT NOT NULL,
                        PRIMARY KEY(`dateMidnightMs`, `type`)
                    )
                    """.trimIndent()
                )
            }
        }

    private val MIGRATION_3_4 =
        object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `audit_events` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `type` TEXT NOT NULL,
                        `occurredAtEpochMs` INTEGER NOT NULL,
                        `detail` TEXT
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE INDEX IF NOT EXISTS `index_audit_events_occurredAtEpochMs`
                    ON `audit_events` (`occurredAtEpochMs`)
                    """.trimIndent(),
                )
            }
        }

    private val MIGRATION_4_5 =
        object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE daily_summaries ADD COLUMN supplementalSleepDurationMinutes INTEGER")
                db.execSQL("ALTER TABLE daily_summaries ADD COLUMN napCount INTEGER")
            }
        }

    private val MIGRATION_5_6 =
        object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                DatabaseUpgradeSql.V5_TO_V6.forEach(db::execSQL)
            }
        }

    private val MIGRATION_7_8 =
        object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `body_temperature_records` (
                        `id` TEXT NOT NULL,
                        `timestampMs` INTEGER NOT NULL,
                        `celsius` REAL NOT NULL,
                        `deviceName` TEXT,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_body_temperature_records_timestampMs` " +
                        "ON `body_temperature_records` (`timestampMs`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_body_temperature_records_timestampMs_deviceName` " +
                        "ON `body_temperature_records` (`timestampMs`, `deviceName`)",
                )
            }
        }

    private val MIGRATION_8_9 =
        object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE daily_summaries ADD COLUMN avgSleepingBodyTemp REAL")
            }
        }

    val all: Array<Migration> =
        arrayOf(
            MIGRATION_1_2,
            MIGRATION_2_3,
            MIGRATION_3_4,
            MIGRATION_4_5,
            MIGRATION_5_6,
            MIGRATION_7_8,
            MIGRATION_8_9,
            MIGRATION_9_10,
            MIGRATION_10_11,
            MIGRATION_11_12,
            MIGRATION_12_13,
            MIGRATION_13_14,
            MIGRATION_14_15,
            MIGRATION_15_16,
            MIGRATION_16_17,
            MIGRATION_17_18,
            MIGRATION_18_19,
            MIGRATION_19_20,
            Migration20To21,
            Migration21To22,
            Migration22To23,
            Migration23To24,
        )
}
