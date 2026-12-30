package app.readylytics.health.core.scoring.domain.scoring

import app.readylytics.health.core.scoring.domain.scoring.AssembleDailySummaryUseCase
import app.readylytics.health.core.scoring.domain.scoring.ResolveDailyBaselinesUseCase

import app.readylytics.health.core.model.domain.model.DailySummary
import app.readylytics.health.core.model.data.preferences.PhysiologyProfile
import app.readylytics.health.core.scoring.domain.scoring.components.Phase
import java.time.LocalDate
import javax.inject.Inject

class AssembleDailySummaryUseCase
    @Inject
    constructor() {
        fun assembleUncalibrated(
            baseSummary: DailySummary,
            hasSession: Boolean,
            avgSpo2: Float?,
            avgBodyTemp: Float?,
            calibHrvBaseline: Int?,
            initialBaselines: ResolveDailyBaselinesUseCase.InitialBaselines,
            nocturnalHrv: Int? = null,
            restingHeartRate: Int? = null,
            sleepingHeartRate: Int? = null,
            sleepDurationMinutes: Int? = null,
            deepSleepPercent: Float? = null,
            remSleepPercent: Float? = null,
        ): DailySummary =
            baseSummary.copy(
                nocturnalHrv = if (hasSession) nocturnalHrv else baseSummary.nocturnalHrv,
                restingHeartRate = if (hasSession) restingHeartRate else baseSummary.restingHeartRate,
                sleepingHeartRate = if (hasSession) sleepingHeartRate else baseSummary.sleepingHeartRate,
                sleepDurationMinutes = if (hasSession) sleepDurationMinutes else baseSummary.sleepDurationMinutes,
                deepSleepPercent = if (hasSession) deepSleepPercent else baseSummary.deepSleepPercent,
                remSleepPercent = if (hasSession) remSleepPercent else baseSummary.remSleepPercent,
                isCalibrating = true,
                avgSleepingSpo2 = avgSpo2,
                avgSleepingBodyTemp = avgBodyTemp,
                snapshotCalibrationPhase = Phase.CALIBRATION.name,
                hrvBaseline = calibHrvBaseline,
                rhrBpm = initialBaselines.rhrBaselineValue,
                sleepingHrBaselineBpm = initialBaselines.sleepingHrBaselineValue,
            )

        /** What the day was scored with; frozen onto the row unless it already carries its own values. */
        data class ScoringInputs(
            val hrMax: Float,
            val rasScalingFactor: Float,
            val physiologyProfile: PhysiologyProfile,
        )

        fun assembleCalibrated(
            baseSummary: DailySummary,
            targetDate: LocalDate,
            computedHrvBaseline: Int?,
            finalBaselines: ResolveDailyBaselinesUseCase.FinalBaselines,
            avgSpo2: Float?,
            avgBodyTemp: Float?,
            scoringInputs: ScoringInputs,
        ): DailySummary =
            baseSummary.copy(
                hrvBaseline = computedHrvBaseline,
                rhrBpm = finalBaselines.rhrBpm,
                hrvMuMssd = finalBaselines.hrvMuMssd,
                hrvSigmaMssd = finalBaselines.hrvSigmaMssd,
                rhrSigma = finalBaselines.rhrSigma,
                sleepingHrBaselineBpm = finalBaselines.sleepingHrBaselineBpm,
                sleepingHrSigma = finalBaselines.sleepingHrSigma,
                baselineCalculatedAtDate = targetDate,
                avgSleepingSpo2 = avgSpo2,
                avgSleepingBodyTemp = avgBodyTemp,
                hrMax = baseSummary.hrMax ?: scoringInputs.hrMax,
                rasScalingFactor = baseSummary.rasScalingFactor ?: scoringInputs.rasScalingFactor,
                snapshotProfile = baseSummary.snapshotProfile ?: scoringInputs.physiologyProfile.name,
                hrvSigmaPrior = baseSummary.hrvSigmaPrior ?: scoringInputs.physiologyProfile.lnSigmaPrior,
                baselineObservationCount = baseSummary.baselineObservationCount,
                // Task C2: this branch is only ever reached once the day-level CalibrationGate has
                // determined the user IS calibrated, so isCalibrating must be explicitly cleared
                // here -- never left to whatever value happened to already be on baseSummary (a
                // stale DB row, or a value carried over from a still-calibrating state). Mirrors
                // assembleUncalibrated's explicit `isCalibrating = true` below.
                isCalibrating = false,
            )
    }
