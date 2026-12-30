package app.readylytics.health.core.scoring.domain.scoring

import app.readylytics.health.core.model.data.preferences.PhysiologyProfile
import app.readylytics.health.core.model.data.preferences.UserPreferences
import app.readylytics.health.core.model.domain.model.DailySummary
import app.readylytics.health.core.model.domain.repository.ScoringHistoryRepository
import app.readylytics.health.core.model.domain.scoring.ScoringConstants
import app.readylytics.health.core.scoring.domain.scoring.strategies.LoadScoringStrategy
import app.readylytics.health.core.scoring.domain.util.stdevOrNull
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/**
 * Unit tests for [ComputeHistoricalBaselinesUseCase]. The per-day window math (no look-ahead,
 * exclusion of the day's own session, validity gating, percentile nadirs) now lives in
 * [BaselineComputer.computeBackfillBaselines] and is covered — together with byte-for-byte
 * equivalence against the per-day methods — by [BaselineComputerBackfillEquivalenceTest]. These
 * tests cover the use-case-level mapping/snapshot logic over the batched results.
 */
class ComputeHistoricalBaselinesUseCaseTest {
    private val baselineComputer = mockk<BaselineComputer>()
    private val loadScoringStrategy = mockk<LoadScoringStrategy>()
    private val scoringHistoryRepository = mockk<ScoringHistoryRepository>()
    private val useCase =
        ComputeHistoricalBaselinesUseCase(baselineComputer, loadScoringStrategy, scoringHistoryRepository)

    private fun stubEligibleDayCounts(counts: Map<LocalDate, Int?> = emptyMap()) {
        coEvery { scoringHistoryRepository.countEligibleSleepDaysThroughBatch(any(), any()) } returns counts
    }

    private fun fakeSummary(date: LocalDate): DailySummary = DailySummary(date = date)

    private fun fakeBaseline(
        mu: List<Float> = listOf(50f, 52f),
        sigma: List<Float> = listOf(5f),
        sleepingHrHistory: List<Int> = emptyList(),
        wakeRhrHistory: List<Int> = emptyList(),
    ) = BaselineComputer.BackfillBaseline(
        muHistory = mu,
        sigmaHistory = sigma,
        sleepingHrHistory = sleepingHrHistory,
        wakeRhrHistory = wakeRhrHistory,
    )

    @Test
    fun `all 5 dates processed — no 30-day cutoff`() =
        runTest {
            val day1 = LocalDate.of(2026, 1, 1)
            val summaries = (0..4).map { fakeSummary(day1.plusDays(it.toLong())) }

            coEvery { baselineComputer.computeBackfillBaselines(any(), any(), any(), any(), any()) } returns
                summaries.associate { it.date to fakeBaseline() }
            every { loadScoringStrategy.hrvSigma(any(), any()) } returns 0.18f
            stubEligibleDayCounts()

            val result = useCase.computeHistoricalBaselines(summaries, UserPreferences())

            assertEquals(5, result.size)
        }

    @Test
    fun `restingHrPercentile is forwarded to the batched computation`() =
        runTest {
            val summary = fakeSummary(LocalDate.of(2026, 1, 1))
            val percentileSlot = slot<Int>()
            coEvery {
                baselineComputer.computeBackfillBaselines(any(), capture(percentileSlot), any(), any(), any())
            } returns
                mapOf(summary.date to fakeBaseline())
            every { loadScoringStrategy.hrvSigma(any(), any()) } returns 0.18f
            stubEligibleDayCounts()

            useCase.computeHistoricalBaselines(listOf(summary), UserPreferences(restingHrPercentile = 9))

            assertEquals(9, percentileSlot.captured)
        }

    @Test
    fun `profile lnSigmaPrior flows to sigma computation and snapshot`() =
        runTest {
            val summary = fakeSummary(LocalDate.of(2026, 1, 1))

            coEvery { baselineComputer.computeBackfillBaselines(any(), any(), any(), any(), any()) } returns
                mapOf(summary.date to fakeBaseline())

            val capturedSigmaPrior = slot<Float>()
            every { loadScoringStrategy.hrvSigma(any(), capture(capturedSigmaPrior)) } returns 0.10f
            stubEligibleDayCounts()

            val athletePrefs = UserPreferences(physiologyProfile = PhysiologyProfile.ATHLETE)
            val result = useCase.computeHistoricalBaselines(listOf(summary), athletePrefs)

            assertNotNull(result.firstOrNull())
            assertEquals(PhysiologyProfile.ATHLETE.lnSigmaPrior, capturedSigmaPrior.captured)
            assertEquals(PhysiologyProfile.ATHLETE.name, result.first().snapshotProfile)
            assertEquals(PhysiologyProfile.ATHLETE.lnSigmaPrior, result.first().hrvSigmaPrior)
        }

    @Test
    fun `wake-up RHR and sleeping HR baselines are the medians of their own histories`() =
        runTest {
            val summary = fakeSummary(LocalDate.of(2026, 1, 1))
            coEvery { baselineComputer.computeBackfillBaselines(any(), any(), any(), any(), any()) } returns
                mapOf(
                    summary.date to
                        fakeBaseline(
                            sleepingHrHistory = listOf(48, 49, 52),
                            wakeRhrHistory = listOf(56, 57, 60),
                        ),
                )
            every { loadScoringStrategy.hrvSigma(any(), any()) } returns 0.18f
            stubEligibleDayCounts()

            val result = useCase.computeHistoricalBaselines(listOf(summary), UserPreferences())

            assertEquals(57f, result.first().rhrBpm)
            assertEquals(49f, result.first().sleepingHrBaselineBpm)
        }

    /**
     * Task C2 (OD-2): baselineObservationCount is the cumulative maturity counter from
     * [ScoringHistoryRepository.countEligibleSleepDaysThroughBatch] -- deliberately decoupled from
     * `windows.muHistory.size` (which stays capped at HRV_MU_WINDOW_DAYS for the statistical
     * window). A count far larger than the mu-history size proves the two are no longer conflated.
     */
    @Test
    fun `observation count comes from the cumulative counter, not the mu history window size`() =
        runTest {
            val summary = fakeSummary(LocalDate.of(2026, 1, 1))
            coEvery { baselineComputer.computeBackfillBaselines(any(), any(), any(), any(), any()) } returns
                mapOf(summary.date to fakeBaseline(mu = listOf(48f, 49f, 51f)))
            every { loadScoringStrategy.hrvSigma(any(), any()) } returns 0.18f
            stubEligibleDayCounts(mapOf(summary.date to 42))

            val result = useCase.computeHistoricalBaselines(listOf(summary), UserPreferences())

            assertEquals(42, result.first().baselineObservationCount)
        }

    @Test
    fun `observation count is null when the cumulative counter reports unknown`() =
        runTest {
            val summary = fakeSummary(LocalDate.of(2026, 1, 1))
            coEvery { baselineComputer.computeBackfillBaselines(any(), any(), any(), any(), any()) } returns
                mapOf(summary.date to fakeBaseline())
            every { loadScoringStrategy.hrvSigma(any(), any()) } returns 0.18f
            stubEligibleDayCounts(mapOf(summary.date to null))

            val result = useCase.computeHistoricalBaselines(listOf(summary), UserPreferences())

            assertEquals(null, result.first().baselineObservationCount)
        }

    @Test
    fun `each sigma is snapshotted from its own heart-rate history`() =
        runTest {
            val summary = fakeSummary(LocalDate.of(2026, 1, 1))
            val rhrHistory = listOf(52, 54, 56, 58)
            val sleepingHrHistory = listOf(44, 47, 50, 53)
            coEvery { baselineComputer.computeBackfillBaselines(any(), any(), any(), any(), any()) } returns
                mapOf(summary.date to fakeBaseline(sleepingHrHistory = sleepingHrHistory, wakeRhrHistory = rhrHistory))
            every { loadScoringStrategy.hrvSigma(any(), any()) } returns 0.18f
            stubEligibleDayCounts()

            val result = useCase.computeHistoricalBaselines(listOf(summary), UserPreferences())

            assertEquals(rhrHistory.stdevOrNull(), result.first().rhrSigma)
            assertEquals(sleepingHrHistory.stdevOrNull(), result.first().sleepingHrSigma)
        }

    @Test
    fun `rhr sigma is coerced to RHR_MIN_SIGMA_BPM when sample variance is small`() =
        runTest {
            val summary = fakeSummary(LocalDate.of(2026, 1, 1))
            val lowVarianceRhr = listOf(60, 61, 60, 61, 60)
            coEvery { baselineComputer.computeBackfillBaselines(any(), any(), any(), any(), any()) } returns
                mapOf(summary.date to fakeBaseline(wakeRhrHistory = lowVarianceRhr))
            every { loadScoringStrategy.hrvSigma(any(), any()) } returns 0.18f
            stubEligibleDayCounts()

            val result = useCase.computeHistoricalBaselines(listOf(summary), UserPreferences())

            assertEquals(ScoringConstants.Restoration.RHR_MIN_SIGMA_BPM, result.first().rhrSigma)
        }

    @Test
    fun `day with empty mu history is skipped`() =
        runTest {
            val withData = fakeSummary(LocalDate.of(2026, 1, 1))
            val noData = fakeSummary(LocalDate.of(2026, 1, 2))
            coEvery { baselineComputer.computeBackfillBaselines(any(), any(), any(), any(), any()) } returns
                mapOf(
                    withData.date to fakeBaseline(),
                    noData.date to fakeBaseline(mu = emptyList(), sigma = emptyList()),
                )
            every { loadScoringStrategy.hrvSigma(any(), any()) } returns 0.18f
            stubEligibleDayCounts()

            val result = useCase.computeHistoricalBaselines(listOf(withData, noData), UserPreferences())

            assertEquals(1, result.size)
            assertEquals(withData.date, result.first().date)
        }

    @Test
    fun `already-frozen summaries are not pre-skipped by the use case`() =
        runTest {
            val date = LocalDate.of(2026, 1, 1)
            val frozen = DailySummary(date = date, baselineCalculatedAtDate = date)

            coEvery { baselineComputer.computeBackfillBaselines(any(), any(), any(), any(), any()) } returns
                mapOf(frozen.date to fakeBaseline())
            every { loadScoringStrategy.hrvSigma(any(), any()) } returns 0.18f
            stubEligibleDayCounts()

            val result = useCase.computeHistoricalBaselines(listOf(frozen), UserPreferences())

            assertEquals(1, result.size)
        }

    @Test
    fun `empty input returns empty without invoking the computer`() =
        runTest {
            val result = useCase.computeHistoricalBaselines(emptyList(), UserPreferences())
            assertEquals(0, result.size)
        }
}
