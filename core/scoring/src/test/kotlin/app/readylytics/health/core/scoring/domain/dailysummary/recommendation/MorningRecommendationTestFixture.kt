package app.readylytics.health.core.scoring.domain.dailysummary.recommendation

import app.readylytics.health.core.model.domain.model.DailySummary
import app.readylytics.health.core.model.domain.model.RecoveryFlag
import app.readylytics.health.core.model.domain.model.Result
import app.readylytics.health.core.model.domain.model.SleepSession
import app.readylytics.health.core.model.domain.model.TimestampedTrimp
import app.readylytics.health.core.model.domain.preferences.UserPreferences
import app.readylytics.health.core.model.domain.recommendation.WorkoutRecommendationSnapshot
import app.readylytics.health.core.model.domain.repository.DailySummaryRepository
import app.readylytics.health.core.model.domain.repository.FatigueWorkoutInput
import app.readylytics.health.core.model.domain.repository.ScoringDayStore
import app.readylytics.health.core.model.domain.repository.ScoringHistoryRepository
import app.readylytics.health.core.model.domain.repository.ScoringSeriesSource
import app.readylytics.health.core.model.domain.repository.SleepSessionData
import app.readylytics.health.core.model.domain.repository.SleepSessionRepository
import app.readylytics.health.core.model.domain.repository.WorkoutData
import app.readylytics.health.core.model.domain.repository.WorkoutRepository
import app.readylytics.health.core.model.domain.scoring.WorkoutIntensityLevel
import app.readylytics.health.core.model.domain.scoring.WorkoutLoadLevel
import app.readylytics.health.core.model.domain.sync.ScoringRunContext
import app.readylytics.health.core.scoring.domain.dailysummary.CalibrationGate
import app.readylytics.health.core.scoring.domain.dailysummary.LoadSeriesResolver
import app.readylytics.health.core.scoring.domain.dailysummary.ResidualFatigueComputer
import app.readylytics.health.core.scoring.domain.dailysummary.ScoringDayContext
import app.readylytics.health.core.scoring.domain.scoring.BaselineComputer
import app.readylytics.health.core.scoring.domain.scoring.BuildLoadSeriesUseCase
import app.readylytics.health.core.scoring.domain.scoring.CompositeScoringCalculator
import app.readylytics.health.core.scoring.domain.scoring.ComputeResidualFatigueUseCase
import app.readylytics.health.core.scoring.domain.scoring.ComputeSleepMetricsUseCase
import app.readylytics.health.core.scoring.domain.scoring.GetWorkoutDisplayMetricsUseCase
import app.readylytics.health.core.scoring.domain.scoring.ResolveDailyBaselinesUseCase
import app.readylytics.health.core.scoring.domain.scoring.ScoringConfigFactory
import app.readylytics.health.core.scoring.domain.scoring.SleepMetricsRequest
import app.readylytics.health.core.scoring.domain.scoring.WorkoutDisplayMetrics
import app.readylytics.health.core.scoring.domain.scoring.WorkoutLoadClassification
import app.readylytics.health.core.scoring.domain.scoring.sleep.CurrentNightHrvResolver
import app.readylytics.health.core.scoring.domain.scoring.sleep.SleepDayPolicy
import app.readylytics.health.core.scoring.domain.scoring.strategies.LoadScoringStrategy
import app.readylytics.health.core.scoring.domain.scoring.strategies.RasScoringStrategy
import app.readylytics.health.core.scoring.domain.scoring.strategies.SleepScoringStrategy
import io.mockk.CapturingSlot
import io.mockk.coEvery
import io.mockk.mockk
import io.mockk.slot
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.assertNotNull

internal const val HOUR_MS = 3_600_000L
internal const val DAY_MS = 24 * HOUR_MS

/**
 * Shared graph for the composed morning snapshot tests. The sleep-metrics pass and the HRV
 * resolver are stubbed at their boundaries, but their stubs *derive their answers from the request*
 * — a leaked later-in-the-day session or an unbounded evaluation instant changes the stubbed
 * result, and therefore fails the assertions here.
 */
internal abstract class MorningRecommendationTestFixture {
    protected val zone = ZoneId.of("UTC")
    protected val date = LocalDate.of(2026, 9, 5)
    protected val wakeMs = date.atTime(7, 0).atZone(zone).toInstant().toEpochMilli()
    protected val dayMidnightMs = date.atStartOfDay(zone).toInstant().toEpochMilli()
    protected val nextMidnightMs = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()

    protected val prefs =
        UserPreferences(
            scoringZoneId = zone.id,
            residualFatigueHalfLifeHours = 24f,
            residualFatigueGain = 1f,
        )

    protected val sleepSessionRepository = mockk<SleepSessionRepository>()
    protected val computeSleepMetrics = mockk<ComputeSleepMetricsUseCase>()
    protected val hrvResolver = mockk<CurrentNightHrvResolver>()
    protected val fatigueDataLoader = mockk<ScoringDayStore>()
    protected val workoutRepository = mockk<WorkoutRepository>()
    protected val dailySummaryRepository = mockk<DailySummaryRepository>()
    protected val displayMetrics = mockk<GetWorkoutDisplayMetricsUseCase>()
    protected val baselineComputer = mockk<BaselineComputer>()
    protected val scoringHistoryRepository = mockk<ScoringHistoryRepository>()
    protected val seriesSource = mockk<ScoringSeriesSource>()

    protected val morningSession =
        sleepData("main", endMs = wakeMs, durationMinutes = 480)
    protected val priorNights =
        (1..4).map { sleepData("night-$it", endMs = wakeMs - it * DAY_MS, durationMinutes = 480) }
    protected val afternoonNap =
        sleepData("nap", endMs = date.atTime(14, 0).atZone(zone).toInstant().toEpochMilli(), durationMinutes = 200)

    protected val seedWorkout = FatigueWorkoutInput("seed", endTimeMs = wakeMs - DAY_MS, trimp = 40f)
    protected val eveningWorkout = FatigueWorkoutInput("evening", endTimeMs = wakeMs + 11 * HOUR_MS, trimp = 900f)

    protected val runningWorkout =
        workout("run", endMs = wakeMs - 6 * DAY_MS, durationMinutes = 45, exerciseType = "Running")
    protected val cyclingWorkout =
        workout("bike", endMs = wakeMs - DAY_MS, durationMinutes = 60, exerciseType = "Cycling")
    protected val eveningRow =
        workout("evening", endMs = wakeMs + 12 * HOUR_MS, durationMinutes = 50, exerciseType = "Rowing")


    protected fun sleepData(
        id: String,
        endMs: Long,
        durationMinutes: Int,
    ) = SleepSessionData(
        id = id,
        deviceName = "watch",
        startTime = endMs - durationMinutes * 60_000L,
        endTime = endMs,
        durationMinutes = durationMinutes,
        efficiency = 0.9f,
        deepSleepMinutes = 90,
        lightSleepMinutes = 280,
        remSleepMinutes = 90,
        awakeMinutes = 20,
    )

    protected fun workout(
        id: String,
        endMs: Long,
        durationMinutes: Int,
        exerciseType: String,
        avgHr: Float = 140f,
    ) = WorkoutData(
        id = id,
        startTime = endMs - durationMinutes * 60_000L,
        endTime = endMs,
        exerciseType = exerciseType,
        durationMinutes = durationMinutes,
        zone1Minutes = 0f,
        zone2Minutes = 0f,
        zone3Minutes = 0f,
        zone4Minutes = 0f,
        zone5Minutes = 0f,
        trimp = 60f,
        avgHr = avgHr,
    )

    protected fun context(
        summary: DailySummary? = null,
        prefs: UserPreferences = this.prefs,
    ): ScoringDayContext =
        ScoringDayContext(
            targetDate = date,
            zoneId = zone,
            dayMidnightMs = dayMidnightMs,
            nextDayMidnightMs = nextMidnightMs,
            sleepDayPolicy =
                SleepDayPolicy(
                    coreMergeGapMinutes = prefs.coreMergeGapMinutes,
                    supplementalCutoffMinutesOfDay = prefs.supplementalCutoffMinutesOfDay,
                    minimumCountedSleepSegmentMinutes = prefs.minimumCountedSleepSegmentMinutes,
                    supplementalArchitectureCoveragePercent = prefs.supplementalArchitectureCoveragePercent,
                    scoringZoneId = zone,
                ),
            dailySummary = summary,
            initialBaselines =
                ResolveDailyBaselinesUseCase.InitialBaselines(
                    hrMax = 190f,
                    frozenHrMax = null,
                    frozenRasScalingFactor = null,
                    rhrBaselineValue = 55f,
                    frozenSnapshot = null,
                    personalRhrBaseline = 55f,
                    rhrSigma = null,
                    sleepingHrBaselineValue = 52f,
                ),
            scoringConfig =
                ScoringConfigFactory().build(
                    userPreferences = prefs,
                    installDate = date.minusDays(400),
                    currentDate = date,
                ),
            prefs = prefs,
            runContext = ScoringRunContext.capture(prefs, date.atStartOfDay(zone).toInstant()),
        )

    /**
     * Stubs the sleep-metrics pass so its answer depends on the request bounds: any prefetched
     * session ending after the request's [SleepMetricsRequest.dayEndMs] poisons the result with a
     * strongly negative z-score, which would flip the decision to Rest/Easy.
     *
     * Readiness follows the real weighting from the load score the request carries, so a load
     * score of zero or one inflated by the day's own workouts drops it below 60.
     */
    protected fun stubSleepMetrics(
        zLnHrv: Float? = 0.1f,
        sleepScore: Float? = 80f,
        flags: Set<RecoveryFlag> = emptySet(),
        request: CapturingSlot<SleepMetricsRequest>? = null,
    ) {
        stubBaselines()
        val slot = request ?: slot()
        coEvery { computeSleepMetrics(capture(slot)) } answers {
            val req = slot.captured
            // Models the three ways the real pass can widen past the wake anchor: a leaked
            // session in the prefetch, a day-scoped RHR baseline, or honouring a frozen
            // (next-day-midnight) baseline snapshot instead of the live wake-bounded window.
            val leakedSession = req.prefetchedSessions.orEmpty().any { it.endTime > req.dayEndMs }
            val leakedRhrBaseline = req.sleepingHrBaselineValue > BOUNDED_RHR_BASELINE
            val honoursFreeze =
                !req.forceLiveBaselines && req.summary.baselineCalculatedAtDate != null
            val widened = leakedSession || leakedRhrBaseline || honoursFreeze
            Result.success(
                DailySummary(
                    date = req.targetDate,
                    zLnHrv = if (widened) LEAKED_Z else zLnHrv,
                    sleepScore = if (widened) LEAKED_SLEEP_SCORE else sleepScore,
                    readinessWorkoutOnly = readinessFor(sleepScore, req.loadScore),
                    readinessEverydayHr = readinessFor(sleepScore, req.loadScoreEverydayHr),
                    recoveryFlags = flags,
                ),
            )
        }
    }

    protected fun readinessFor(
        sleepScore: Float?,
        loadScore: Float?,
    ): Float = 0.4f * RESTORATION + 0.3f * (sleepScore ?: STRONG_SLEEP_SCORE) + 0.3f * (loadScore ?: 0f)

    /**
     * Steady training on every prior day, plus [workoutToday] on the target day itself. The
     * everyday series can be given a spike the day before.
     */
    protected fun stubLoadHistory(
        workoutToday: Float = 0f,
        everydayYesterday: Float = STEADY_TRIMP,
    ) {
        val prior = (1L..84L).map { TimestampedTrimp(wakeMs - it * DAY_MS, STEADY_TRIMP) }
        val today = TimestampedTrimp(wakeMs + 11 * HOUR_MS, workoutToday)
        coEvery { seriesSource.loadWorkoutTrimpPoints(any(), any()) } returns prior + today
        coEvery { seriesSource.loadEverydayTrimpPoints(any(), any()) } returns
            prior.drop(1) + TimestampedTrimp(wakeMs - DAY_MS, everydayYesterday) + today
        coEvery { seriesSource.loadTrackingStartDate(any(), any()) } returns date.minusDays(84)
    }

    /**
     * The wake-bounded RHR baseline the loader is expected to derive, plus enough valid historical
     * nights for the calibration gate to pass. Both answers are computed from the arguments the
     * loader passes, so widening either window changes the value the sleep-metrics stub sees.
     */
    protected fun stubBaselines(validHistoricalDayCount: Int = 6) {
        stubLoadHistory()
        coEvery {
            baselineComputer.computeHrvBaselineBetween(
                fromMs = any(),
                toMs = any(),
                hrvBaselineOverride = any(),
                zoneId = any(),
                sleepDayPolicy = any(),
                prefetchedSessions = any(),
                ignoreFrozenSnapshot = true,
                nightCache = any(),
            )
        } answers {
            // One leaked later session is enough to lift the baseline out of reach of Optimal.
            val leaked = arg<List<SleepSession>?>(5).orEmpty().count { it.endTime > wakeMs }
            HRV_BASELINE + leaked
        }
        coEvery {
            baselineComputer.computeSleepingHrBaselineBetween(
                fromMs = any(),
                toMs = any(),
                percentile = any(),
                zoneId = any(),
                sleepDayPolicy = any(),
                prefetchedSessions = any(),
                ignoreFrozenSnapshot = any(),
            )
        } answers {
            val upperBoundMs = arg<Long>(1)
            val offered = arg<List<SleepSession>?>(5).orEmpty()
            BOUNDED_RHR_BASELINE + offered.count { it.endTime > upperBoundMs }
        }
        coEvery {
            baselineComputer.computeHrvWindowsBetween(
                fromMs = any(),
                toMs = any(),
                zoneId = any(),
                excludeSessionIds = any(),
                sleepDayPolicy = any(),
                prefetchedSessions = any(),
                ignoreFrozenSnapshot = any(),
            )
        } returns
            BaselineComputer.HrvWindows(
                muHistory = emptyList(),
                sigmaHistory = emptyList(),
                historicalSessions = emptyList(),
                validHistoricalSessionIds = emptyList(),
                validHistoricalDayCount = validHistoricalDayCount,
            )
        // Task C2: CalibrationGate's prior-day count now comes from the cumulative
        // countEligibleSleepDaysThrough port rather than BaselineComputer's HRV window, so the
        // same validHistoricalDayCount value must be mirrored here for these tests to still
        // exercise the calibrating/calibrated boundary they were written for.
        coEvery {
            scoringHistoryRepository.countEligibleSleepDaysThrough(endDay = date.minusDays(1), zoneId = zone)
        } returns validHistoricalDayCount
    }

    protected fun stubHrv(mean: Float = 55f) {
        coEvery { hrvResolver.resolve(any(), any()) } returns
            CurrentNightHrvResolver.HrvResult(listOf(mean), mean)
    }

    protected fun stubFatigue(inputs: List<FatigueWorkoutInput>, unbackfilled: Int = 0) {
        coEvery { fatigueDataLoader.loadCanonicalFatigueInputsThrough(any()) } answers {
            inputs.filter { it.endTimeMs <= firstArg<Long>() }
        }
        coEvery {
            fatigueDataLoader.loadUnbackfilledCountThrough(retentionStartMs = any(), evaluationTimeMs = any())
        } returns unbackfilled
    }

    protected fun stubWorkouts(rows: List<WorkoutData>) {
        coEvery { workoutRepository.getInRange(any(), any()) } answers {
            val from = firstArg<Long>()
            val to = secondArg<Long>()
            rows.filter { it.startTime >= from && it.endTime <= to }
        }
        coEvery { dailySummaryRepository.getInRange(any(), any()) } returns emptyList()
        coEvery { displayMetrics.execute(any(), any(), any(), any()) } answers {
            val w = firstArg<WorkoutData>()
            metricsFor(if (w.id == "run") WorkoutLoadLevel.VERY_HARD else WorkoutLoadLevel.HARD)
        }
    }

    protected fun metricsFor(level: WorkoutLoadLevel) =
        WorkoutDisplayMetrics(
            preciseTrimp = 60f,
            computedTrimp = 60,
            trimpDisplay = "60",
            gainedStrain = 0.1f,
            gainedStrainDisplay = "0.1",
            classification =
                WorkoutLoadClassification(
                    totalTrimp = 60.0,
                    trimpPerMinute = 1.0,
                    baseLoad = level,
                    intensity = WorkoutIntensityLevel.MODERATE,
                    finalLoad = level,
                    wasPromoted = false,
                ),
        )

    protected fun scoringCalculator(): CompositeScoringCalculator {
        val loadStrategy = LoadScoringStrategy()
        return CompositeScoringCalculator(
            sleepStrategy = SleepScoringStrategy(loadStrategy),
            rasStrategy = RasScoringStrategy(),
            loadStrategy = loadStrategy,
        )
    }

    protected fun assembler(): MorningRecommendationAssembler {
        val fatigueComputer = ResidualFatigueComputer(fatigueDataLoader, ComputeResidualFatigueUseCase())
        return MorningRecommendationAssembler(
            sleepSessionRepository = sleepSessionRepository,
            recoveryLoader =
                MorningRecoveryLoader(
                    sleepSessionRepository = sleepSessionRepository,
                    computeSleepMetricsUseCase = computeSleepMetrics,
                    hrvResolver = hrvResolver,
                    residualFatigueComputer = fatigueComputer,
                    scoringConfigFactory = ScoringConfigFactory(),
                    baselineComputer = baselineComputer,
                    calibrationGate = CalibrationGate(scoringHistoryRepository),
                    loadSeriesResolver = LoadSeriesResolver(seriesSource, BuildLoadSeriesUseCase(scoringCalculator())),
                ),
            exampleLoader =
                WorkoutExampleLoader(
                    workoutRepository = workoutRepository,
                    dailySummaryRepository = dailySummaryRepository,
                    getWorkoutDisplayMetricsUseCase = displayMetrics,
                ),
        )
    }

    // Mirrors the bounded read the assembly now issues: the window ends at the day's end, so a
    // record that runs past it is never even fetched.
    protected fun stubSessions(sessions: List<SleepSessionData>) {
        coEvery { sleepSessionRepository.getInRange(any(), any()) } answers {
            val from = firstArg<Long>()
            val to = secondArg<Long>()
            sessions.filter { it.endTime >= from && it.endTime <= to }
        }
    }

    /** Every case that reaches this expects a snapshot; a null assembly is a failure, not a value. */
    protected suspend fun MorningRecommendationAssembler.assembleSnapshot(
        context: ScoringDayContext,
        previous: WorkoutRecommendationSnapshot? = null,
    ): WorkoutRecommendationSnapshot = assertNotNull(assemble(context, previous), "expected a snapshot")

    protected companion object {
        const val RESTORATION = 75f
        const val STRONG_SLEEP_SCORE = 80f
        const val STEADY_TRIMP = 60f
        const val HRV_BASELINE = 50
        const val LEAKED_Z = -9f
        const val LEAKED_SLEEP_SCORE = 10f
        const val BOUNDED_RHR_BASELINE = 50f
    }
}
