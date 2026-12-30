package app.readylytics.health.core.scoring.domain.scoring

import app.readylytics.health.core.model.domain.preferences.RestingHrWindow
import app.readylytics.health.core.model.domain.model.DailySummary
import app.readylytics.health.core.model.domain.model.SleepSession
import app.readylytics.health.core.model.domain.repository.ScoringHistoryRepository
import app.readylytics.health.core.model.domain.repository.WakeRestingHrCache
import app.readylytics.health.core.model.domain.repository.WalkForwardBaselineContext
import app.readylytics.health.core.model.domain.scoring.ScoringConstants
import app.readylytics.health.core.model.domain.util.logD
import app.readylytics.health.core.scoring.domain.scoring.sleep.SleepDayPolicy
import app.readylytics.health.core.scoring.domain.scoring.sleep.WakeRestingHrCalculator
import app.readylytics.health.core.scoring.domain.util.median
import app.readylytics.health.core.scoring.domain.util.medianOrNull
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

/**
 * Computes physiological rolling-window baselines used by the scoring pipeline.
 *
 * Extracted from [ScoringRepository] to isolate baseline-window construction
 * (sleeping-HR and wake-up RHR medians, HRV mu/sigma windows) from orchestration concerns.
 * REF: plan_scoring.md §15 — Extract BaselineComputer.
 *
 * Freeze enforcement (US-B6): [computeHrvWindows] and [computeSleepingHrBaselineBetween]
 * return null when the DailySummary for [dayMidnight] already has a frozen baseline
 * (i.e. baselineCalculatedAtDate is set). Callers must interpret null as "use stored
 * baseline, do not recompute."
 */
@Singleton
class BaselineComputer
    @Inject
    constructor(
        private val scoringHistoryRepository: ScoringHistoryRepository,
        private val scoringCalculator: ScoringCalculator,
    ) {
        companion object {
            private const val TAG = "BaselineComputer"
        }

        // UI-002/WP-22: the sleep-session -> HistoricalSleepDay aggregation machinery shared by
        // every windowed and live baseline method below lives in this extracted assembler.
        private val sleepDayAssembler = HistoricalSleepDayAssembler(scoringHistoryRepository, scoringCalculator)
        private val restingHrBaselineComputer =
            RestingHrBaselineComputer(WakeRestingHrCalculator(scoringHistoryRepository))

        suspend fun sleepingHrHistoryBetween(
            fromMs: Long,
            toMs: Long,
            percentile: Int,
            zoneId: ZoneId,
            sleepDayPolicy: SleepDayPolicy? = null,
            prefetchedSessions: List<SleepSession>? = null,
            baselineContext: WalkForwardBaselineContext? = null,
            sourceGen: Long = 0L,
            snapshotId: String = "",
        ): List<Int> {
            val inclusiveToMs = (toMs - 1).coerceAtLeast(0)
            val baselineFromMs =
                Instant
                    .ofEpochMilli(fromMs)
                    .minus(ScoringConstants.BASELINE_DAYS, ChronoUnit.DAYS)
                    .toEpochMilli()
            val sessions =
                sessionsBetween(prefetchedSessions, baselineFromMs.coerceAtLeast(0), inclusiveToMs)
            val historicalSleepDays =
                sleepDayAssembler.buildHistoricalSleepDays(
                    sessions = sessions,
                    percentile = percentile,
                    zoneId = zoneId,
                    sleepDayPolicy = sleepDayPolicy,
                    assumeCoverageValid = true,
                    baselineContext = baselineContext,
                    sourceGen = sourceGen,
                    snapshotId = snapshotId,
                )
            // WP-11: same membership selector as the backfill and baseline paths.
            val targetScoreDay = Instant.ofEpochMilli(fromMs).atZone(zoneId).toLocalDate()
            return restingHrBaselineComputer.sleepingHrHistory(historicalSleepDays, targetScoreDay)
        }

        /**
         * Baseline of the wake-up resting HR for the day starting at [fromMs]: median and spread over
         * the same prior nights as [computeSleepingHrBaselineBetween], measured in
         * [restingHrWindow] instead of across the whole sleep.
         *
         * [percentile] only decides night validity, exactly as for the sleeping-HR baseline.
         */
        suspend fun computeWakeRhrBaselineBetween(
            fromMs: Long,
            toMs: Long,
            percentile: Int,
            restingHrWindow: RestingHrWindow,
            zoneId: ZoneId,
            sleepDayPolicy: SleepDayPolicy? = null,
            prefetchedSessions: List<SleepSession>? = null,
            baselineContext: WalkForwardBaselineContext? = null,
            sourceGen: Long = 0L,
            snapshotId: String = "",
        ): WakeRhrBaseline {
            val baselineFromMs =
                Instant
                    .ofEpochMilli(fromMs)
                    .minus(ScoringConstants.BASELINE_DAYS, ChronoUnit.DAYS)
                    .toEpochMilli()
            val days =
                sleepDayAssembler.buildHistoricalSleepDays(
                    sessions =
                        sessionsBetween(
                            prefetchedSessions,
                            baselineFromMs.coerceAtLeast(0),
                            (toMs - 1).coerceAtLeast(0),
                        ),
                    percentile = percentile,
                    zoneId = zoneId,
                    sleepDayPolicy = sleepDayPolicy,
                    assumeCoverageValid = true,
                    baselineContext = baselineContext,
                    sourceGen = sourceGen,
                    snapshotId = snapshotId,
                )
            val history =
                restingHrBaselineComputer.wakeRhrHistory(
                    days = days,
                    scoreDay = Instant.ofEpochMilli(fromMs).atZone(zoneId).toLocalDate(),
                    window = restingHrWindow,
                    zoneId = zoneId,
                    cache = baselineContext?.wakeRestingHrCache,
                )
            return WakeRhrBaseline(bpm = history.medianOrNull(), sigma = history.flooredRhrSigma())
        }

        /**
         * Freeze enforcement (US-B6): a day whose baseline is already frozen must not have it
         * recomputed, because the stored snapshot is what the user was scored against.
         *
         * The `ignoreFrozenSnapshot` opt-out on the two `*Between` methods exists for callers that
         * are *not* re-deriving the day's stored baseline — currently only the morning
         * workout-recommendation path, which needs the same windows evaluated at a different upper
         * bound (wake time instead of next-day midnight) and never persists what it computes.
         */
        private suspend fun isBaselineFrozen(
            fromMs: Long,
            zoneId: ZoneId,
        ): Boolean {
            val frozenSummary = scoringHistoryRepository.getDailySummaryByDate(fromMs, zoneId)
            val frozen = frozenSummary?.baselineCalculatedAtDate
            if (frozen != null) {
                logD(TAG) { "Baseline frozen for date=$frozen; skipping baseline recompute" }
            }
            return frozen != null
        }

        /**
         * Computes the sleeping-HR baseline bounded to [fromMs, toMs] (for backfill: no look-ahead):
         * the median of the prior nights' sleeping HR, or [ScoringConstants.DEFAULT_RHR_BPM] without
         * a qualifying night. Null when the day's baseline is already frozen.
         *
         * PERF-002/WP-22: pass [prefetchedSessions] (ascending by `startTime`, covering at least
         * `[fromMs - BASELINE_DAYS, toMs)`) to slice in memory instead of re-querying the DB --
         * see [WalkForwardBaselineContext]. Omit it (the default) for the single-day/live path.
         */
        suspend fun computeSleepingHrBaselineBetween(
            fromMs: Long,
            toMs: Long,
            percentile: Int,
            zoneId: ZoneId,
            sleepDayPolicy: SleepDayPolicy? = null,
            prefetchedSessions: List<SleepSession>? = null,
            ignoreFrozenSnapshot: Boolean = false,
            baselineContext: WalkForwardBaselineContext? = null,
            sourceGen: Long = 0L,
            snapshotId: String = "",
        ): Float? {
            if (!ignoreFrozenSnapshot && isBaselineFrozen(fromMs, zoneId)) return null
            return sleepingHrHistoryBetween(
                fromMs = fromMs,
                toMs = toMs,
                percentile = percentile,
                zoneId = zoneId,
                sleepDayPolicy = sleepDayPolicy,
                prefetchedSessions = prefetchedSessions,
                baselineContext = baselineContext,
                sourceGen = sourceGen,
                snapshotId = snapshotId,
            ).medianOrNull() ?: ScoringConstants.DEFAULT_RHR_BPM
        }

        /**
         * Computes the 30-day HRV baseline (median of nightly RMSSD averages) point-in-time correctly.
         *
         * PERF-002/WP-22: pass [prefetchedSessions] (ascending by `startTime`, covering at least
         * `[fromMs - BASELINE_DAYS, toMs)`) to slice in memory instead of re-querying the DB --
         * see [WalkForwardBaselineContext]. Omit it (the default) for the single-day/live path.
         */
        suspend fun computeHrvBaselineBetween(
            fromMs: Long,
            toMs: Long,
            hrvBaselineOverride: Float?,
            zoneId: ZoneId,
            sleepDayPolicy: SleepDayPolicy? = null,
            prefetchedSessions: List<SleepSession>? = null,
            baselineContext: WalkForwardBaselineContext? = null,
            sourceGen: Long = 0L,
            snapshotId: String = "",
        ): Int? =
            hrvBaselineOverride?.roundToInt() ?: run {
                val frozenSummary =
                    scoringHistoryRepository.getDailySummaryByDate(
                        fromMs,
                        zoneId,
                    )
                if (frozenSummary?.baselineCalculatedAtDate != null) {
                    frozenSummary.hrvBaseline
                } else {
                    val inclusiveToMs = (toMs - 1).coerceAtLeast(0)
                    val baselineFromMs =
                        Instant
                            .ofEpochMilli(
                                fromMs,
                            ).minus(ScoringConstants.BASELINE_DAYS, ChronoUnit.DAYS)
                            .toEpochMilli()
                    val historicalSessions =
                        sessionsBetween(prefetchedSessions, baselineFromMs.coerceAtLeast(0), inclusiveToMs)
                    val historicalSleepDays =
                        sleepDayAssembler.buildHistoricalSleepDays(
                            sessions = historicalSessions,
                            percentile = 50,
                            zoneId = zoneId,
                            sleepDayPolicy = sleepDayPolicy,
                            assumeCoverageValid = true,
                            baselineContext = baselineContext,
                            sourceGen = sourceGen,
                            snapshotId = snapshotId,
                        )
                    val nightlyAverages =
                        historicalSleepDays
                            .filter { it.canContributeToBaseline }
                            .mapNotNull { it.hrvMean }
                    nightlyAverages.takeIf { it.isNotEmpty() }?.median()?.roundToInt()
                }
            }

        /**
         * Computes HRV windows bounded to [fromMs, toMs] (for backfill: no look-ahead).
         * Used by historical baseline backfill to enforce point-in-time correctness.
         *
         * PERF-002/WP-22: pass [prefetchedSessions] (ascending by `startTime`, covering at least
         * `[fromMs - HRV_SIGMA_WINDOW_DAYS, toMs)`) to slice in memory instead of re-querying the
         * DB -- see [WalkForwardBaselineContext]. Omit it (the default) for the single-day/live path.
         */
        suspend fun computeHrvWindowsBetween(
            fromMs: Long,
            toMs: Long,
            zoneId: ZoneId,
            excludeSessionIds: Set<String> = emptySet(),
            sleepDayPolicy: SleepDayPolicy? = null,
            prefetchedSessions: List<SleepSession>? = null,
            ignoreFrozenSnapshot: Boolean = false,
            baselineContext: WalkForwardBaselineContext? = null,
            sourceGen: Long = 0L,
            snapshotId: String = "",
        ): HrvWindows? {
            val inclusiveToMs = (toMs - 1).coerceAtLeast(0)
            if (!ignoreFrozenSnapshot && isBaselineFrozen(fromMs, zoneId)) return null
            val sigmaWindowFromMs =
                Instant
                    .ofEpochMilli(
                        fromMs,
                    ).minus(ScoringConstants.HRV_SIGMA_WINDOW_DAYS.toLong(), ChronoUnit.DAYS)
                    .toEpochMilli()
            val historicalSessions =
                sessionsBetween(prefetchedSessions, sigmaWindowFromMs.coerceAtLeast(0), inclusiveToMs)
                    .filterNot { it.id in excludeSessionIds }
            val historicalSleepDays =
                sleepDayAssembler.buildHistoricalSleepDays(
                    sessions = historicalSessions,
                    percentile = 50,
                    zoneId = zoneId,
                    sleepDayPolicy = sleepDayPolicy,
                    assumeCoverageValid = true,
                    baselineContext = baselineContext,
                    sourceGen = sourceGen,
                    snapshotId = snapshotId,
                )
            val targetScoreDay = Instant.ofEpochMilli(fromMs).atZone(zoneId).toLocalDate()
            val priorHistoricalSleepDays =
                historicalSleepDays.filter { it.scoreDay < targetScoreDay }
            val sigmaHistory =
                priorHistoricalSleepDays
                    .filter { it.canContributeToBaseline }
                    .mapNotNull { it.hrvMean }
            val muHistory = sigmaHistory.takeLast(ScoringConstants.HRV_MU_WINDOW_DAYS)
            return HrvWindows(
                muHistory = muHistory,
                sigmaHistory = sigmaHistory,
                historicalSessions = historicalSessions,
                validHistoricalSessionIds =
                    priorHistoricalSleepDays
                        .filter { it.canContributeToBaseline }
                        .flatMap { it.coreSessionIds },
                validHistoricalDayCount =
                    priorHistoricalSleepDays.count { it.canContributeToBaseline },
            )
        }

        /**
         * Builds the (mu, sigma) HRV history windows used by sleep-metric scoring.
         *
         * - sigma window: last [ScoringConstants.HRV_SIGMA_WINDOW_DAYS] days of valid nights
         * - mu window:    last [ScoringConstants.HRV_MU_WINDOW_DAYS] entries of the sigma window
         *
         * Excludes [excludeSessionId] (typically the current night) and pollution
         * from invalid nights (gating via [ScoringCalculator.validateNight]).
         *
         * Freeze enforcement (US-B6): Returns null if the DailySummary for [dayMidnight]
         * already has a frozen baseline. Callers must use the stored baseline values instead.
         */
        suspend fun computeHrvWindows(
            dayMidnight: Instant,
            zoneId: ZoneId,
            excludeSessionId: String?,
        ): HrvWindows? =
            computeHrvWindowsBetween(
                fromMs = dayMidnight.toEpochMilli(),
                toMs = dayMidnight.plus(1, ChronoUnit.DAYS).toEpochMilli(),
                zoneId = zoneId,
                excludeSessionIds = excludeSessionId?.let(::setOf).orEmpty(),
            )

        /**
         * Batched, point-in-time-correct baseline inputs for the historical backfill.
         *
         * Equivalent to invoking [computeHrvWindowsBetween] (excluding the day's own session) plus
         * [computeSleepingHrBaselineBetween] for every day in [summaries] — but performs a
         * fixed, small number of DB reads for the whole range instead of ~11 queries per day
         * (a classic N+1). It pre-fetches the widest window (the 56-day HRV sigma window) once and
         * derives each day's rolling windows in memory.
         *
         * Equivalence is by construction: the prefetch is a superset [ScoringHistoryRepository.getSleepSessionsBetween]
         * over `[min(day) − 56d .. max(day) end]`, and each day re-applies the identical
         * `startTime >= from AND endTime <= to` predicate in the same start-ASC order, so per-day
         * membership, validity gating ([ScoringCalculator.validateNight]), session ordering and the
         * percentile math are byte-identical to the per-day methods. The sleeping-HR and wake-up RHR
         * windows exclude the scored day itself, as the per-day methods do.
         *
         * No freeze-skip is applied here: the historical backfill wipes derived baselines before
         * calling, so the per-day methods' freeze guard never fires in practice.
         */
        suspend fun computeBackfillBaselines(
            summaries: List<DailySummary>,
            percentile: Int,
            zoneId: ZoneId,
            sleepDayPolicy: SleepDayPolicy? = null,
            restingHrWindow: RestingHrWindow = RestingHrWindow.DEFAULT,
        ): Map<LocalDate, BackfillBaseline> {
            if (summaries.isEmpty()) return emptyMap()

            val minMidnightMs = summaries.minOf { it.date.atStartOfDay(zoneId).toInstant().toEpochMilli() }
            val maxMidnightMs = summaries.maxOf { it.date.atStartOfDay(zoneId).toInstant().toEpochMilli() }
            val maxDayEndMs =
                Instant.ofEpochMilli(maxMidnightMs).plus(1, ChronoUnit.DAYS).toEpochMilli() - 1
            val prefetchFromMs =
                Instant
                    .ofEpochMilli(minMidnightMs)
                    .minus(ScoringConstants.HRV_SIGMA_WINDOW_DAYS.toLong(), ChronoUnit.DAYS)
                    .toEpochMilli()
                    .coerceAtLeast(0)

            val sessionsAsc = scoringHistoryRepository.getSleepSessionsBetween(prefetchFromMs, maxDayEndMs)
            val historicalSleepDays =
                sleepDayAssembler.buildHistoricalSleepDays(
                    sessions = sessionsAsc,
                    percentile = percentile,
                    zoneId = zoneId,
                    sleepDayPolicy = sleepDayPolicy,
                    assumeCoverageValid = true,
                )

            val wakeRhrCache = WakeRestingHrCache()
            return summaries.associate { summary ->
                summary.date to
                    computeDayBackfillBaseline(summary.date, historicalSleepDays).copy(
                        wakeRhrHistory =
                            restingHrBaselineComputer.wakeRhrHistory(
                                days = historicalSleepDays,
                                scoreDay = summary.date,
                                window = restingHrWindow,
                                zoneId = zoneId,
                                cache = wakeRhrCache,
                            ),
                    )
            }
        }

        private fun computeDayBackfillBaseline(
            scoreDay: LocalDate,
            historicalSleepDays: List<HistoricalSleepDay>,
        ): BackfillBaseline {
            val sigmaWindowStartDay = scoreDay.minusDays(ScoringConstants.HRV_SIGMA_WINDOW_DAYS.toLong())
            val priorSleepDays = historicalSleepDays.filter { it.scoreDay < scoreDay }
            val sigmaHistory =
                priorSleepDays
                    .asSequence()
                    .filter {
                        it.scoreDay >= sigmaWindowStartDay &&
                            it.canContributeToBaseline
                    }.mapNotNull { it.hrvMean }
                    .toList()
            val muHistory = sigmaHistory.takeLast(ScoringConstants.HRV_MU_WINDOW_DAYS)

            return BackfillBaseline(
                muHistory = muHistory,
                sigmaHistory = sigmaHistory,
                sleepingHrHistory = restingHrBaselineComputer.sleepingHrHistory(historicalSleepDays, scoreDay),
            )
        }

        /**
         * PERF-002/WP-22: fetches sleep sessions once, covering the widest baseline lookback
         * (the maximum of [ScoringConstants.HRV_SIGMA_WINDOW_DAYS], 56 days, and
         * [ScoringConstants.CIRCADIAN_CONSISTENCY_WINDOW_DAYS], 60 days) every day in
         * `[startDate, endDate]` will need. The lower bound is a fixed-duration superset matching
         * the per-day consumers, including across DST transitions. Callers slice the result per day
         * via the `prefetchedSessions` parameter on [computeSleepingHrBaselineBetween]/
         * [computeHrvBaselineBetween]/[computeHrvWindowsBetween] instead of each of those
         * independently re-querying its own 30-, 56-, or 60-day window.
         */
        suspend fun prefetchWalkForwardSessions(
            startDate: LocalDate,
            endDate: LocalDate,
            zoneId: ZoneId,
        ): List<SleepSession> {
            val fromMs =
                startDate
                    .atStartOfDay(zoneId)
                    .toInstant()
                    .minus(
                        maxOf(
                            ScoringConstants.HRV_SIGMA_WINDOW_DAYS,
                            ScoringConstants.CIRCADIAN_CONSISTENCY_WINDOW_DAYS,
                        ).toLong(),
                        ChronoUnit.DAYS,
                    )
                    .toEpochMilli()
            val inclusiveToMs =
                endDate
                    .plusDays(1)
                    .atStartOfDay(zoneId)
                    .toInstant()
                    .toEpochMilli() - 1
            return scoringHistoryRepository.getSleepSessionsBetween(fromMs.coerceAtLeast(0), inclusiveToMs)
        }

        /**
         * Slices [prefetchedSessions] to the exact `startTime >= fromMs AND endTime <= inclusiveToMs`
         * bound [SleepSessionDao.getBetween] uses, or falls back to querying the DB directly when no
         * prefetched superset was supplied (the single-day/live call sites).
         */
        private suspend fun sessionsBetween(
            prefetchedSessions: List<SleepSession>?,
            fromMs: Long,
            inclusiveToMs: Long,
        ): List<SleepSession> =
            prefetchedSessions?.filter { it.startTime >= fromMs && it.endTime <= inclusiveToMs }
                ?: scoringHistoryRepository.getSleepSessionsBetween(fromMs, inclusiveToMs)

        /**
         * HRV history windows + supporting session metadata returned from
         * [computeHrvWindows].
         */
        data class HrvWindows(
            val muHistory: List<Float>,
            val sigmaHistory: List<Float>,
            val historicalSessions: List<SleepSession>,
            val validHistoricalSessionIds: List<String>,
            val validHistoricalDayCount: Int = validHistoricalSessionIds.size,
        )

        /**
         * Per-day baseline inputs produced by [computeBackfillBaselines]: the HRV mu/sigma history
         * windows and the prior nights' sleeping HR and wake-up RHR.
         *
         * The two baselines are null without a qualifying night, NOT
         * [ScoringConstants.DEFAULT_RHR_BPM]: freezing a population default as the day's mu would
         * replay a non-neutral z-score forever.
         */
        data class BackfillBaseline(
            val muHistory: List<Float>,
            val sigmaHistory: List<Float>,
            val sleepingHrHistory: List<Int> = emptyList(),
            val wakeRhrHistory: List<Int> = emptyList(),
        ) {
            val sleepingHrBpm: Float? get() = sleepingHrHistory.medianOrNull()
            val rhrBpm: Float? get() = wakeRhrHistory.medianOrNull()
        }
    }
