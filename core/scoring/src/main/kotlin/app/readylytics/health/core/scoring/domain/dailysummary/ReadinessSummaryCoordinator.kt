package app.readylytics.health.core.scoring.domain.dailysummary

import app.readylytics.health.core.model.domain.model.DailySummary
import app.readylytics.health.core.model.domain.model.RecoveryFlag
import app.readylytics.health.core.model.domain.model.SleepSession
import app.readylytics.health.core.model.domain.model.getOrNull
import app.readylytics.health.core.model.domain.preferences.UserPreferences
import app.readylytics.health.core.model.domain.repository.ScoringDayStore
import app.readylytics.health.core.model.domain.repository.ScoringHistoryRepository
import app.readylytics.health.core.model.domain.repository.ScoringSeriesSource
import app.readylytics.health.core.model.domain.repository.WalkForwardBaselineContext
import app.readylytics.health.core.model.domain.repository.WalkForwardTrimpContext
import app.readylytics.health.core.model.domain.scoring.ScoringConstants
import app.readylytics.health.core.model.domain.sync.ScoringRunContext
import app.readylytics.health.core.scoring.domain.scoring.AssembleDailySummaryUseCase
import app.readylytics.health.core.scoring.domain.scoring.BaselineComputer
import app.readylytics.health.core.scoring.domain.scoring.BuildLoadSeriesUseCase
import app.readylytics.health.core.scoring.domain.scoring.ComputeSleepMetricsUseCase
import app.readylytics.health.core.scoring.domain.scoring.ResolveDailyBaselinesUseCase
import app.readylytics.health.core.scoring.domain.scoring.ScoringConfig
import app.readylytics.health.core.scoring.domain.scoring.SleepMetricsRequest
import app.readylytics.health.core.scoring.domain.scoring.TrimpDateBucketer
import app.readylytics.health.core.scoring.domain.scoring.sleep.CoreRecoveryInput
import app.readylytics.health.core.scoring.domain.scoring.sleep.CoreSleepSpan
import app.readylytics.health.core.scoring.domain.scoring.sleep.SleepDayPolicy
import app.readylytics.health.core.scoring.domain.scoring.sleep.SleepingHrCalculator
import app.readylytics.health.core.scoring.domain.scoring.sleep.WakeRestingHrCalculator
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ReadinessSummaryCoordinator
    @Inject
    constructor(
        private val dataLoader: ScoringDayStore,
        private val seriesLoader: ScoringSeriesSource,
        private val scoringHistoryRepository: ScoringHistoryRepository,
        private val baselineComputer: BaselineComputer,
        private val buildLoadSeriesUseCase: BuildLoadSeriesUseCase,
        private val computeSleepMetricsUseCase: ComputeSleepMetricsUseCase,
        private val resolveDailyBaselinesUseCase: ResolveDailyBaselinesUseCase,
        private val assembleDailySummaryUseCase: AssembleDailySummaryUseCase,
    ) {
        private val sleepingHrCalculator = SleepingHrCalculator(scoringHistoryRepository)
        private val wakeRestingHrCalculator = WakeRestingHrCalculator(scoringHistoryRepository)

        suspend fun resolveSleepAggregation(
            targetDate: LocalDate,
            zoneId: ZoneId,
            prefs: UserPreferences,
        ): SleepAggregationContext? {
            val fetchStartMs = targetDate.minusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
            val fetchEndMs = targetDate.plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
            val sessions = dataLoader.loadOverlappingSessions(fetchStartMs, fetchEndMs)
            val policy =
                SleepDayPolicy(
                    coreMergeGapMinutes = prefs.coreMergeGapMinutes,
                    supplementalCutoffMinutesOfDay = prefs.supplementalCutoffMinutesOfDay,
                    minimumCountedSleepSegmentMinutes = prefs.minimumCountedSleepSegmentMinutes,
                    supplementalArchitectureCoveragePercent = prefs.supplementalArchitectureCoveragePercent,
                    scoringZoneId = zoneId,
                )
            return if (sessions.isEmpty()) null else aggregateSleepDay(sessions, targetDate, policy)
        }

        suspend fun computeUncalibratedSummary(
            base: ReadinessBaseInputs,
            calibHrvBaseline: Int?,
            context: ScoringDayContext,
        ): DailySummary {
            if (base.session == null) {
                return assembleDailySummaryUseCase.assembleUncalibrated(
                    baseSummary = base.baseSummary,
                    hasSession = false,
                    avgSpo2 = base.avgSpo2,
                    avgBodyTemp = base.avgBodyTemp,
                    calibHrvBaseline = calibHrvBaseline,
                    initialBaselines = context.initialBaselines,
                ).withAbsentSleepDiagnostics()
            }
            val hrvValues = if (base.currentSessionIds.size <= 1) {
                scoringHistoryRepository.getSleepRmssdForSession(base.session.id)
            } else {
                scoringHistoryRepository.getSleepRmssdForSessionsMap(base.currentSessionIds.toList()).values.flatten()
            }
            val avgHrv = if (hrvValues.isNotEmpty()) (hrvValues.sum() / hrvValues.size).toInt() else null
            val sleepingHr =
                sleepingHrCalculator.calculate(
                    sessionIds = base.currentSessionIds.ifEmpty { setOf(base.session.id) },
                    percentile = context.prefs.restingHrPercentile,
                    baselineContext = context.baselineContext,
                    sourceGen = context.runContext.sourceGeneration,
                    snapshotId = context.runContext.scoringSnapshotId,
                )
            val deepSleepPercent =
                if (base.session.durationMinutes > 0) {
                    base.session.deepSleepMinutes / base.session.durationMinutes.toFloat() * 100f
                } else {
                    null
                }
            val remSleepPercent =
                if (base.session.durationMinutes > 0) {
                    base.session.remSleepMinutes / base.session.durationMinutes.toFloat() * 100f
                } else {
                    null
                }

            return assembleDailySummaryUseCase.assembleUncalibrated(
                baseSummary = base.baseSummary,
                hasSession = true,
                avgSpo2 = base.avgSpo2,
                avgBodyTemp = base.avgBodyTemp,
                calibHrvBaseline = calibHrvBaseline,
                initialBaselines = context.initialBaselines,
                nocturnalHrv = avgHrv,
                restingHeartRate =
                    base.currentWakeRestingHr(
                        context.targetDate,
                        context.zoneId,
                        context.prefs,
                        context.baselineContext,
                    ),
                sleepingHeartRate = sleepingHr,
                sleepDurationMinutes = base.session.durationMinutes,
                deepSleepPercent = deepSleepPercent,
                remSleepPercent = remSleepPercent,
            )
        }

        /** The day's wake-up RHR, measured around the end of the core sleep; null without a session. */
        private suspend fun ReadinessBaseInputs.currentWakeRestingHr(
            targetDate: LocalDate,
            zoneId: ZoneId,
            prefs: UserPreferences,
            baselineContext: WalkForwardBaselineContext?,
        ): Int? {
            val core = (coreRecoveryInput ?: session?.let(::fallbackCoreRecoveryInput))?.window ?: return null
            return wakeRestingHrCalculator.calculate(
                core = CoreSleepSpan(core.startTimeMs, core.endTimeMs, targetDate),
                window = prefs.restingHrWindow,
                zoneId = zoneId,
                cache = baselineContext?.wakeRestingHrCache,
            )
        }

        private suspend fun resolveTrimpSeries(
            context: CalibratedScoringContext,
        ): Pair<Map<LocalDate, Float>, Map<LocalDate, Float>> {
            val fromDate = context.targetDate.minusDays(ScoringConstants.LOAD_LOOKBACK_DAYS)
            val dailyTrimpByDate = (
                context.trimpContext?.dailyTrimpByDate?.subMap(fromDate, true, context.targetDate, true)
                    ?: TrimpDateBucketer.bucket(
                        seriesLoader.loadWorkoutTrimpPoints(
                            fromDate.atStartOfDay(context.zoneId).toInstant().toEpochMilli(),
                            context.nextDayMidnightMs,
                        ),
                        context.zoneId,
                    )
            ).toMutableMap().apply { put(context.targetDate, context.dailyTrimpRaw) }

            val everydayTrimpByDate = (
                context.trimpContext?.everydayTrimpByDate?.subMap(fromDate, true, context.targetDate, true)
                    ?: TrimpDateBucketer.bucket(
                        seriesLoader.loadEverydayTrimpPoints(
                            fromDate.atStartOfDay(context.zoneId).toInstant().toEpochMilli(),
                            context.nextDayMidnightMs,
                        ),
                        context.zoneId,
                    )
            ).toMutableMap().apply { put(context.targetDate, context.trimpEverydayHr) }
            return Pair(dailyTrimpByDate, everydayTrimpByDate)
        }

        /**
         * First-data day for the minimum-history guard. A walk-forward context carries it (a null
         * there definitively means "no data yet", so it is never re-queried per day); the
         * single-day path queries, skipping the workout lookup once the summary date alone proves
         * the guard satisfied.
         */
        private suspend fun resolveTrackingStart(context: CalibratedScoringContext): LocalDate? {
            val trimpContext = context.trimpContext
            if (trimpContext != null) return trimpContext.trackingStartDate
            return seriesLoader.loadTrackingStartDate(
                context.zoneId,
                satisfiedBefore = context.targetDate.minusDays(ScoringConstants.Strain.MIN_HISTORY_DAYS_FOR_LOAD - 1L),
            )
        }

        private fun DailySummary.withLoad(loadSeries: BuildLoadSeriesUseCase.LoadSeriesResult): DailySummary =
            copy(
                atlWorkoutOnly = loadSeries.atl,
                ctlWorkoutOnly = loadSeries.ctl,
                strainRatioWorkoutOnly = loadSeries.strainRatio,
                loadScoreWorkoutOnly = loadSeries.loadScore,
                atlEverydayHr = loadSeries.atlEverydayHr,
                ctlEverydayHr = loadSeries.ctlEverydayHr,
                strainRatioEverydayHr = loadSeries.strainRatioEverydayHr,
                loadScoreEverydayHr = loadSeries.loadScoreEverydayHr,
            )

        suspend fun computeCalibratedSummary(
            base: ReadinessBaseInputs,
            context: CalibratedScoringContext,
        ): DailySummary {
            val (dailyTrimpByDate, everydayTrimpByDate) = resolveTrimpSeries(context)
            val loadSeries =
                buildLoadSeriesUseCase.execute(
                    context.targetDate,
                    dailyTrimpByDate,
                    everydayTrimpByDate,
                    resolveTrackingStart(context),
                )
            val withLoadSummary = base.baseSummary.withLoad(loadSeries)

            val computedHrvBaseline = baselineComputer.computeHrvBaselineBetween(
                fromMs = context.targetDate.atStartOfDay(context.zoneId).toInstant().toEpochMilli(),
                toMs = context.nextDayMidnightMs,
                hrvBaselineOverride = context.prefs.hrvBaselineOverride,
                zoneId = context.zoneId,
                sleepDayPolicy = context.sleepDayPolicy,
                prefetchedSessions = context.baselineContext?.sessions,
                baselineContext = context.baselineContext,
                sourceGen = context.runContext.sourceGeneration,
                snapshotId = context.runContext.scoringSnapshotId,
            )
            val withHrvAndSleep =
                assembleHrvAndSleepMetrics(base, context, withLoadSummary, loadSeries, computedHrvBaseline)

            val finalBaselines = resolveDailyBaselinesUseCase.resolveFinalBaselines(
                initialBaselines = context.initialBaselines,
                scoredSummary = withHrvAndSleep,
                nightWasScored = base.session != null && withHrvAndSleep.sleepScore != null,
            )
            val wakeRhr =
                base.currentWakeRestingHr(
                    context.targetDate,
                    context.zoneId,
                    context.prefs,
                    context.baselineContext,
                )
            val personalRhrBaseline = context.initialBaselines.personalRhrBaseline

            return assembleDailySummaryUseCase.assembleCalibrated(
                baseSummary =
                    withHrvAndSleep.copy(
                        restingHeartRate = wakeRhr,
                        restingHrRatio = personalRhrBaseline?.let { baseline -> wakeRhr?.div(baseline) },
                    ),
                targetDate = context.targetDate,
                computedHrvBaseline = computedHrvBaseline,
                finalBaselines = finalBaselines,
                avgSpo2 = base.avgSpo2,
                avgBodyTemp = base.avgBodyTemp,
                scoringInputs =
                    AssembleDailySummaryUseCase.ScoringInputs(
                        hrMax = context.initialBaselines.hrMax,
                        rasScalingFactor = context.scoringConfig.rasScalingFactor,
                        physiologyProfile = context.prefs.physiologyProfile,
                    ),
            )
        }

        private suspend fun assembleHrvAndSleepMetrics(
            base: ReadinessBaseInputs,
            context: CalibratedScoringContext,
            withLoadSummary: DailySummary,
            loadSeries: BuildLoadSeriesUseCase.LoadSeriesResult,
            computedHrvBaseline: Int?,
        ): DailySummary {
            val withHrvBaseline = withLoadSummary.copy(hrvBaseline = computedHrvBaseline)
            return if (base.session != null) {
                computeSleepMetricsUseCase(
                    SleepMetricsRequest(
                        session = base.session,
                        core = base.coreRecoveryInput ?: fallbackCoreRecoveryInput(base.session),
                        dayMidnight = context.targetDate.atStartOfDay(context.zoneId).toInstant(),
                        targetDate = context.targetDate,
                        prefs = context.prefs,
                        summary = withHrvBaseline,
                        loadScore = loadSeries.loadScore,
                        loadScoreEverydayHr = loadSeries.loadScoreEverydayHr,
                        zoneId = context.zoneId,
                        sleepingHrBaselineValue = context.initialBaselines.sleepingHrBaselineValue,
                        dayEndMs = context.nextDayMidnightMs,
                        currentSessionIds = base.currentSessionIds,
                        prefetchedSessions = context.baselineContext?.sessions,
                        baselineContext = context.baselineContext,
                        runContext = context.runContext,
                        architectureDurationMinutes = base.architectureDurationMinutes ?: base.session.durationMinutes,
                    ),
                ).getOrNull() ?: withHrvBaseline
            } else {
                // C3 (WP-13): the day's only sleep session is confirmed absent -- explicitly flag
                // it as no-data rather than silently leaving withHrvBaseline's sleep fields at
                // whatever freshDaySummary left them (null). Independent inputs already folded
                // into withHrvBaseline (load, steps, vitals) are untouched.
                withHrvBaseline.withAbsentSleepDiagnostics()
            }
        }

        /**
         * Explicitly flags a day whose required source input (its sleep session) was confirmed
         * absent, reusing the existing [RecoveryFlag.HRV_MISSING] vocabulary (already surfaced to
         * the user via the RECOVERY_HRV_MISSING insight and AI-recommendation glossary) rather than
         * leaving sleep-related diagnostics silently null with no explanation.
         */
        private fun DailySummary.withAbsentSleepDiagnostics(): DailySummary =
            copy(
                readinessResult =
                    readinessResult.copy(
                        recoveryFlags = readinessResult.recoveryFlags + RecoveryFlag.HRV_MISSING,
                        diagnostics = readinessResult.diagnostics.copy(hrvMissing = true),
                    ),
            )
    }

/**
 * WP-14/C4: [ReadinessBaseInputs.coreRecoveryInput] is only ever null when
 * [ReadinessSummaryCoordinator.resolveSleepAggregation] itself returned null and the caller fell
 * back to a single raw session ([ScoringDayDataLoader.loadSessionEndingInRange]) with no
 * aggregation context at all -- there is no core/nap distinction to make in that case, so this
 * treats the raw session as its own (single-segment) core, with no previous-core offset evidence
 * available. Kept as a file-level function (rather than a member) to keep
 * [ReadinessSummaryCoordinator]'s own method count under detekt's `TooManyFunctions` threshold.
 */
private fun fallbackCoreRecoveryInput(session: SleepSession): CoreRecoveryInput =
    CoreRecoveryInput.fromSingleSession(
        sessionId = session.id,
        startTimeMs = session.startTime,
        endTimeMs = session.endTime,
        coreSleepDurationMinutes = session.durationMinutes,
        endZoneOffsetSeconds = session.endZoneOffsetSeconds,
        previousCoreEndZoneOffsetSeconds = null,
    )

data class ReadinessBaseInputs(
    val session: SleepSession?,
    val currentSessionIds: Set<String>,
    val baseSummary: DailySummary,
    val avgSpo2: Float?,
    val avgBodyTemp: Float?,
    val coreRecoveryInput: CoreRecoveryInput? = null,
    val architectureDurationMinutes: Int? = null,
)

data class CalibratedScoringContext(
    val targetDate: LocalDate,
    val zoneId: ZoneId,
    val nextDayMidnightMs: Long,
    val dailyTrimpRaw: Float,
    val trimpEverydayHr: Float,
    val initialBaselines: ResolveDailyBaselinesUseCase.InitialBaselines,
    val scoringConfig: ScoringConfig,
    val prefs: UserPreferences,
    val sleepDayPolicy: SleepDayPolicy,
    val trimpContext: WalkForwardTrimpContext?,
    val baselineContext: WalkForwardBaselineContext?,
    val runContext: ScoringRunContext,
)
