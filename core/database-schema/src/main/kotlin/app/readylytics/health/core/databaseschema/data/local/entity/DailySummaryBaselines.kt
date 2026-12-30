package app.readylytics.health.core.databaseschema.data.local.entity

import androidx.room.ColumnInfo
import java.time.LocalDate

/** The frozen baseline columns of one [DailySummaryEntity] row; every other column is left as it is. */
data class DailySummaryBaselines(
    val dateMidnightMs: Long,
    @ColumnInfo(name = "hrv_mu_mssd")
    val hrvMuMssd: Float?,
    @ColumnInfo(name = "hrv_sigma_mssd")
    val hrvSigmaMssd: Float?,
    @ColumnInfo(name = "rhr_bpm")
    val rhrBpm: Float?,
    @ColumnInfo(name = "rhr_sigma")
    val rhrSigma: Float?,
    @ColumnInfo(name = "sleeping_hr_baseline_bpm")
    val sleepingHrBaselineBpm: Float?,
    @ColumnInfo(name = "sleeping_hr_sigma")
    val sleepingHrSigma: Float?,
    @ColumnInfo(name = "baseline_calculated_at_date")
    val baselineCalculatedAtDate: LocalDate?,
    @ColumnInfo(name = "hr_max")
    val hrMax: Float? = null,
    @ColumnInfo(name = "snapshot_profile")
    val snapshotProfile: String? = null,
    @ColumnInfo(name = "hrv_sigma_prior")
    val hrvSigmaPrior: Float? = null,
    @ColumnInfo(name = "ras_scaling_factor")
    val rasScalingFactor: Float? = null,
    @ColumnInfo(name = "baseline_observation_count")
    val baselineObservationCount: Int? = null,
)
