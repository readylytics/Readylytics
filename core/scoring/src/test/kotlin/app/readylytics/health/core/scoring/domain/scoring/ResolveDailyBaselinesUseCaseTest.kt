package app.readylytics.health.core.scoring.domain.scoring

import app.readylytics.health.core.scoring.domain.scoring.BaselineComputer
import app.readylytics.health.core.scoring.domain.scoring.ResolveDailyBaselinesUseCase

import app.readylytics.health.core.model.domain.scoring.ScoringConstants

import app.readylytics.health.core.model.domain.model.DailySummary
import app.readylytics.health.core.model.domain.preferences.UserPreferences
import app.readylytics.health.core.scoring.domain.scoring.sleep.SleepDayPolicy
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.assertFailsWith

class ResolveDailyBaselinesUseCaseTest {
    private val baselineComputer = mockk<BaselineComputer>()
    private lateinit var useCase: ResolveDailyBaselinesUseCase
    private val zoneId = ZoneId.of("UTC")
    private val defaultPrefs = UserPreferences()
    private val policy =
        SleepDayPolicy(
            coreMergeGapMinutes = defaultPrefs.coreMergeGapMinutes,
            supplementalCutoffMinutesOfDay = defaultPrefs.supplementalCutoffMinutesOfDay,
            minimumCountedSleepSegmentMinutes = defaultPrefs.minimumCountedSleepSegmentMinutes,
            supplementalArchitectureCoveragePercent = defaultPrefs.supplementalArchitectureCoveragePercent,
            scoringZoneId = zoneId,
        )

    @Before
    fun setup() {
        useCase = ResolveDailyBaselinesUseCase(baselineComputer)
        stubLiveBaselines(wakeRhr = WakeRhrBaseline(bpm = 49f, sigma = 1.8f), sleepingHr = 44f)
    }

    private fun stubLiveBaselines(
        wakeRhr: WakeRhrBaseline,
        sleepingHr: Float?,
    ) {
        coEvery {
            baselineComputer.computeHeartRateBaselinesBetween(any(), any(), any(), any(), any(), any(), any(), any())
        } returns HeartRateBaselines(wakeRhr, sleepingHr)
    }

    private suspend fun resolve(
        prefs: UserPreferences,
        dailySummary: DailySummary? = null,
    ) = useCase.resolveInitialBaselines(
        dayMidnightMs = 1000L,
        nextDayMidnightMs = 2000L,
        prefs = prefs,
        dailySummary = dailySummary,
        sleepDayPolicy = policy,
        prefetchedSessions = null,
    )

    @Test
    fun `resolveInitialBaselines uses frozen snapshot if available`() =
        runTest {
            val date = LocalDate.of(2026, 6, 1)
            val frozenSnapshot =
                DailySummary(
                    date = date,
                    baselineCalculatedAtDate = date,
                    hrMax = 185f,
                    rasScalingFactor = 0.22f,
                    rhrBpm = 52f,
                    rhrSigma = 2.1f,
                    sleepingHrBaselineBpm = 47f,
                )
            val prefs = UserPreferences(maxHeartRate = 190, rhrBaselineOverride = 55f)

            val result =
                useCase.resolveInitialBaselines(
                    dayMidnightMs = 1000L,
                    nextDayMidnightMs = 2000L,
                    prefs = prefs,
                    dailySummary = frozenSnapshot,
                    sleepDayPolicy = policy,
                    prefetchedSessions = null,
                )

            assertEquals(185f, result.hrMax)
            assertEquals(185f, result.frozenHrMax)
            assertEquals(0.22f, result.frozenRasScalingFactor)
            assertEquals(52f, result.rhrBaselineValue)
            assertEquals(2.1f, result.rhrSigma)
            assertEquals(47f, result.sleepingHrBaselineValue)
            assertEquals(frozenSnapshot, result.frozenSnapshot)
        }

    @Test
    fun `resolveInitialBaselines throws when hrMax is invalid`() =
        runTest {
            val prefs = UserPreferences(autoCalculateMaxHr = false, maxHeartRate = 0, rhrBaselineOverride = 55f)

            assertFailsWith<IllegalStateException> {
                useCase.resolveInitialBaselines(
                    dayMidnightMs = 1000L,
                    nextDayMidnightMs = 2000L,
                    prefs = prefs,
                    dailySummary = null,
                    sleepDayPolicy = policy,
                    prefetchedSessions = null,
                )
            }
        }

    @Test
    fun `resolveInitialBaselines throws when rhrBaselineValue is invalid`() =
        runTest {
            val prefs = UserPreferences(autoCalculateMaxHr = false, maxHeartRate = 190, rhrBaselineOverride = 0f)

            assertFailsWith<IllegalStateException> {
                useCase.resolveInitialBaselines(
                    dayMidnightMs = 1000L,
                    nextDayMidnightMs = 2000L,
                    prefs = prefs,
                    dailySummary = null,
                    sleepDayPolicy = policy,
                    prefetchedSessions = null,
                )
            }
        }

    @Test
    fun `resolveInitialBaselines uses rhrBaselineOverride when not frozen`() =
        runTest {
            val prefs = UserPreferences(autoCalculateMaxHr = false, maxHeartRate = 190, rhrBaselineOverride = 58f)

            val result =
                useCase.resolveInitialBaselines(
                    dayMidnightMs = 1000L,
                    nextDayMidnightMs = 2000L,
                    prefs = prefs,
                    dailySummary = null,
                    sleepDayPolicy = policy,
                    prefetchedSessions = null,
                )

            assertEquals(190f, result.hrMax)
            assertNull(result.frozenHrMax)
            assertNull(result.frozenRasScalingFactor)
            assertEquals(58f, result.rhrBaselineValue)
            assertEquals(44f, result.sleepingHrBaselineValue)
            assertNull(result.frozenSnapshot)
        }

    @Test
    fun `without an override each baseline comes from its own nights`() =
        runTest {
            val result = resolve(UserPreferences(maxHeartRate = 190, rhrBaselineOverride = null))

            assertEquals(49f, result.rhrBaselineValue)
            assertEquals(49f, result.personalRhrBaseline)
            assertEquals(1.8f, result.rhrSigma)
            assertEquals(44f, result.sleepingHrBaselineValue)
        }

    @Test
    fun `without prior nights the load formulas use the default but no personal baseline is claimed`() =
        runTest {
            stubLiveBaselines(wakeRhr = WakeRhrBaseline(bpm = null, sigma = null), sleepingHr = null)

            val result = resolve(UserPreferences(maxHeartRate = 190, rhrBaselineOverride = null))

            assertEquals(ScoringConstants.DEFAULT_RHR_BPM, result.rhrBaselineValue)
            assertNull(result.personalRhrBaseline)
            assertNull(result.rhrSigma)
            assertEquals(ScoringConstants.DEFAULT_RHR_BPM, result.sleepingHrBaselineValue)
        }

    @Test
    fun `resolveFinalBaselines preserves frozen values over summary values`() =
        runTest {
            val date = LocalDate.of(2026, 6, 1)
            val frozenSnapshot =
                DailySummary(
                    date = date,
                    baselineCalculatedAtDate = date,
                    hrvMuMssd = 3.8f,
                    hrvSigmaMssd = 0.25f,
                    rhrBpm = 50f,
                    rhrSigma = 1.5f,
                    sleepingHrBaselineBpm = 45f,
                    sleepingHrSigma = 1.7f,
                )

            val result =
                useCase.resolveFinalBaselines(
                    initialBaselines = resolve(UserPreferences(maxHeartRate = 190), frozenSnapshot),
                    scoredSummary = scoredSummary(date),
                    nightWasScored = true,
                )

            assertEquals(3.8f, result.hrvMuMssd)
            assertEquals(0.25f, result.hrvSigmaMssd)
            assertEquals(50f, result.rhrBpm)
            assertEquals(1.5f, result.rhrSigma)
            assertEquals(45f, result.sleepingHrBaselineBpm)
            assertEquals(1.7f, result.sleepingHrSigma)
        }

    @Test
    fun `resolveFinalBaselines stores what a scored night was compared with`() =
        runTest {
            val result =
                useCase.resolveFinalBaselines(
                    initialBaselines = resolve(UserPreferences(maxHeartRate = 190)),
                    scoredSummary = scoredSummary(LocalDate.of(2026, 6, 1)),
                    nightWasScored = true,
                )

            assertEquals(4.2f, result.hrvMuMssd)
            assertEquals(0.35f, result.hrvSigmaMssd)
            assertEquals(49f, result.rhrBpm)
            assertEquals(1.8f, result.rhrSigma)
            assertEquals(43f, result.sleepingHrBaselineBpm)
            assertEquals(2.0f, result.sleepingHrSigma)
        }

    @Test
    fun `resolveFinalBaselines never freezes the population default for a scored night`() =
        runTest {
            stubLiveBaselines(wakeRhr = WakeRhrBaseline(bpm = null, sigma = null), sleepingHr = 60f)
            val initialBaselines = resolve(UserPreferences(maxHeartRate = 190))
            val firstNight = DailySummary(date = LocalDate.of(2026, 6, 1), sleepScore = 80f)

            val scored = useCase.resolveFinalBaselines(initialBaselines, firstNight, nightWasScored = true)
            val notScored = useCase.resolveFinalBaselines(initialBaselines, firstNight, nightWasScored = false)

            assertNull(scored.rhrBpm)
            assertNull(scored.sleepingHrBaselineBpm)
            assertEquals(ScoringConstants.DEFAULT_RHR_BPM, notScored.rhrBpm)
            assertEquals(ScoringConstants.DEFAULT_RHR_BPM, notScored.sleepingHrBaselineBpm)
        }

    private fun scoredSummary(date: LocalDate) =
        DailySummary(
            date = date,
            sleepScore = 80f,
            hrvMuMssd = 4.2f,
            hrvSigmaMssd = 0.35f,
            sleepingHrBaselineBpm = 43f,
            sleepingHrSigma = 2.0f,
        )

    @Test
    fun `a frozen day computes no baselines, even when it has no stored sleeping HR`() =
        runTest {
            val day = LocalDate.of(2026, 5, 1)
            val frozen =
                DailySummary(
                    date = day,
                    baselineCalculatedAtDate = day,
                    rhrBpm = 52f,
                    sleepingHrBaselineBpm = null,
                )

            val result = resolve(UserPreferences(), frozen)

            assertEquals(52f, result.rhrBaselineValue)
            assertEquals(ScoringConstants.DEFAULT_RHR_BPM, result.sleepingHrBaselineValue)
            coVerify(exactly = 0) {
                baselineComputer.computeHeartRateBaselinesBetween(
                    any(), any(), any(), any(), any(), any(), any(), any(),
                )
            }
        }
}
