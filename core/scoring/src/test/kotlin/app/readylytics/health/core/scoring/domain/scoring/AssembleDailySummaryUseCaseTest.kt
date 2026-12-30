package app.readylytics.health.core.scoring.domain.scoring

import app.readylytics.health.core.scoring.domain.scoring.AssembleDailySummaryUseCase
import app.readylytics.health.core.scoring.domain.scoring.ResolveDailyBaselinesUseCase

import app.readylytics.health.core.model.domain.model.DailySummary
import app.readylytics.health.core.model.domain.preferences.PhysiologyProfile
import app.readylytics.health.core.model.domain.preferences.UserPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate

class AssembleDailySummaryUseCaseTest {
    private lateinit var useCase: AssembleDailySummaryUseCase

    private val initialBaselines =
        ResolveDailyBaselinesUseCase.InitialBaselines(
            hrMax = 190f,
            frozenHrMax = null,
            frozenRasScalingFactor = null,
            rhrBaselineValue = 58f,
            frozenSnapshot = null,
            personalRhrBaseline = 58f,
            rhrSigma = null,
            sleepingHrBaselineValue = 51f,
        )

    @Before
    fun setup() {
        useCase = AssembleDailySummaryUseCase()
    }

    @Test
    fun `assembleUncalibrated creates calibrating summary without session`() {
        val date = LocalDate.of(2026, 6, 15)
        val result =
            useCase.assembleUncalibrated(
                baseSummary = DailySummary(date = date),
                hasSession = false,
                avgSpo2 = 97f,
                avgBodyTemp = 36.5f,
                calibHrvBaseline = 50,
                initialBaselines = initialBaselines,
            )

        assertTrue(result.isCalibrating)
        assertEquals("CALIBRATION", result.snapshotCalibrationPhase)
        assertEquals(50, result.hrvBaseline)
        assertEquals(58f, result.rhrBpm)
        assertEquals(51f, result.sleepingHrBaselineBpm)
        assertEquals(97f, result.avgSleepingSpo2)
        assertEquals(36.5f, result.avgSleepingBodyTemp)
    }

    @Test
    fun `assembleUncalibrated creates calibrating summary with session`() {
        val date = LocalDate.of(2026, 6, 15)
        val result =
            useCase.assembleUncalibrated(
                baseSummary = DailySummary(date = date),
                hasSession = true,
                avgSpo2 = 97f,
                avgBodyTemp = 36.5f,
                calibHrvBaseline = 50,
                initialBaselines = initialBaselines,
                nocturnalHrv = 45,
                restingHeartRate = 55,
                sleepingHeartRate = 49,
                sleepDurationMinutes = 480,
                deepSleepPercent = 20f,
                remSleepPercent = 25f,
            )

        assertTrue(result.isCalibrating)
        assertEquals("CALIBRATION", result.snapshotCalibrationPhase)
        assertEquals(50, result.hrvBaseline)
        assertEquals(58f, result.rhrBpm)
        assertEquals(51f, result.sleepingHrBaselineBpm)
        assertEquals(97f, result.avgSleepingSpo2)
        assertEquals(36.5f, result.avgSleepingBodyTemp)
        assertEquals(45, result.nocturnalHrv)
        assertEquals(55, result.restingHeartRate)
        assertEquals(49, result.sleepingHeartRate)
        assertEquals(480, result.sleepDurationMinutes)
        assertEquals(20f, result.deepSleepPercent)
        assertEquals(25f, result.remSleepPercent)
    }

    @Test
    fun `assembleCalibrated sets all load sleep and baseline metrics`() {
        val date = LocalDate.of(2026, 6, 15)
        val prefs = UserPreferences(physiologyProfile = PhysiologyProfile.ATHLETE)
        val finalBaselines =
            ResolveDailyBaselinesUseCase.FinalBaselines(
                hrvMuMssd = 4.0f,
                hrvSigmaMssd = 0.3f,
                rhrBpm = 50f,
                rhrSigma = 1.2f,
                sleepingHrBaselineBpm = 46f,
                sleepingHrSigma = 1.6f,
            )

        val result =
            useCase.assembleCalibrated(
                baseSummary = DailySummary(date = date),
                targetDate = date,
                computedHrvBaseline = 65,
                finalBaselines = finalBaselines,
                avgSpo2 = 98f,
                avgBodyTemp = 36.6f,
                scoringInputs =
                    AssembleDailySummaryUseCase.ScoringInputs(
                        hrMax = 192f,
                        rasScalingFactor = 0.25f,
                        physiologyProfile = prefs.physiologyProfile,
                    ),
            )

        assertEquals(date, result.baselineCalculatedAtDate)
        assertEquals(65, result.hrvBaseline)
        assertEquals(4.0f, result.hrvMuMssd)
        assertEquals(0.3f, result.hrvSigmaMssd)
        assertEquals(50f, result.rhrBpm)
        assertEquals(1.2f, result.rhrSigma)
        assertEquals(46f, result.sleepingHrBaselineBpm)
        assertEquals(1.6f, result.sleepingHrSigma)
        assertEquals(192f, result.hrMax)
        assertEquals(0.25f, result.rasScalingFactor)
        assertEquals(PhysiologyProfile.ATHLETE.name, result.snapshotProfile)
        assertFalse(result.isCalibrating)
    }

    @Test
    fun `assembleCalibrated preserves existing frozen hrMax rasScalingFactor and profile`() {
        val date = LocalDate.of(2026, 6, 15)
        val prefs = UserPreferences(physiologyProfile = PhysiologyProfile.ATHLETE)
        val finalBaselines =
            ResolveDailyBaselinesUseCase.FinalBaselines(
                hrvMuMssd = 4.0f,
                hrvSigmaMssd = 0.3f,
                rhrBpm = 50f,
                rhrSigma = 1.2f,
                sleepingHrBaselineBpm = 46f,
                sleepingHrSigma = 1.6f,
            )

        val existingSummary =
            DailySummary(
                date = date,
                hrMax = 200f,
                rasScalingFactor = 0.30f,
                snapshotProfile = "CUSTOM",
                hrvSigmaPrior = 0.5f,
                baselineObservationCount = 14,
            )

        val result =
            useCase.assembleCalibrated(
                baseSummary = existingSummary,
                targetDate = date,
                computedHrvBaseline = 65,
                finalBaselines = finalBaselines,
                avgSpo2 = 98f,
                avgBodyTemp = 36.6f,
                scoringInputs =
                    AssembleDailySummaryUseCase.ScoringInputs(
                        hrMax = 192f,
                        rasScalingFactor = 0.25f,
                        physiologyProfile = prefs.physiologyProfile,
                    ),
            )

        assertEquals(200f, result.hrMax)
        assertEquals(0.30f, result.rasScalingFactor)
        assertEquals("CUSTOM", result.snapshotProfile)
        assertEquals(0.5f, result.hrvSigmaPrior)
        assertEquals(14, result.baselineObservationCount)
        assertFalse(result.isCalibrating)
    }

    @Test
    fun `assembleCalibrated clears a stale isCalibrating flag carried over from baseSummary`() {
        // Task C2: this branch is only ever reached once CalibrationGate has already determined
        // the user IS calibrated, so a stale `true` left on the persisted row (e.g. from a prior
        // still-calibrating write) must never leak through uncleared.
        val date = LocalDate.of(2026, 6, 15)
        val prefs = UserPreferences(physiologyProfile = PhysiologyProfile.ATHLETE)
        val finalBaselines =
            ResolveDailyBaselinesUseCase.FinalBaselines(
                hrvMuMssd = 4.0f,
                hrvSigmaMssd = 0.3f,
                rhrBpm = 50f,
                rhrSigma = 1.2f,
                sleepingHrBaselineBpm = 46f,
                sleepingHrSigma = 1.6f,
            )
        val staleSummary = DailySummary(date = date, isCalibrating = true)

        val result =
            useCase.assembleCalibrated(
                baseSummary = staleSummary,
                targetDate = date,
                computedHrvBaseline = 65,
                finalBaselines = finalBaselines,
                avgSpo2 = 98f,
                avgBodyTemp = 36.6f,
                scoringInputs =
                    AssembleDailySummaryUseCase.ScoringInputs(
                        hrMax = 192f,
                        rasScalingFactor = 0.25f,
                        physiologyProfile = prefs.physiologyProfile,
                    ),
            )

        assertFalse(result.isCalibrating)
    }
}
